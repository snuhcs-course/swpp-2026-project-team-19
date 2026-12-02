package com.zerotoone.bottlemap.data.owner

import com.sun.net.httpserver.HttpServer
import com.zerotoone.bottlemap.data.OwnerRepository
import com.zerotoone.bottlemap.data.owner.review.LivePhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.PendingReviewDraftStore
import com.zerotoone.bottlemap.data.owner.review.ReviewDraftConflictException
import com.zerotoone.bottlemap.network.ApiClient
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.network.OwnerApi
import com.zerotoone.bottlemap.ui.owner.OwnerMockViewModel
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewState
import java.net.InetSocketAddress
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CopyOnWriteArrayList
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class OwnerRepositoryHttpTest {
    private val app get() = RuntimeEnvironment.getApplication()
    private val token = "header.eyJzdWIiOiJ0ZXN0LW93bmVyIn0.signature"
    private val barId = "00000000-0000-4000-8000-000000000001"
    private val importId = "00000000-0000-4000-8000-000000000002"
    private val itemId = "00000000-0000-4000-8000-000000000003"
    private val barPath = "/api/bars/$barId"
    private val importPath = "/api/menu-imports/$importId"
    private val draftPath = "$importPath/review-draft"
    private val savedAt = "2026-11-29T00:00:00Z"

    @Test
    fun ownerScreenSendsOnlyEditedFieldsAndDecodesValidationErrors() = runTest {
        FakeOwnerServer().use { server ->
            serveOwnerAccount(server)
            val repository = loadOwner(server)
            val original = repository.readyBar()

            val updated = barJson("Test bar", "Updated description")
            server.respond("PATCH", barPath, updated)
            server.respond("GET", "/api/me/bars", """{"items":[$updated]}""")
            repository.saveBarLive(original.copy(description = "Updated description"))
            assertEquals("Updated description", repository.readyBar().description)
            assertEquals(mapOf("description" to "Updated description"), server.requestsTo("PATCH", barPath).single().json())

            server.respond("PATCH", barPath, """
                {"error":{"code":"VALIDATION_FAILED","message":"Invalid bar",
                  "fieldErrors":[{"path":"description","code":"STRING_TOO_LONG","message":"Description is too long"}]}}
            """.trimIndent(), status = 422)
            val error = runCatching {
                repository.saveBarLive(repository.readyBar().copy(description = "x".repeat(101)))
            }.exceptionOrNull() as BottleMapApiException
            assertEquals(422, error.httpStatus)
            assertEquals("VALIDATION_FAILED", error.code)
            assertEquals("description", error.fieldErrors.single().path)
            assertEquals("STRING_TOO_LONG", error.fieldErrors.single().code)
            assertEquals("Updated description", repository.readyBar().description)
            assertEquals(2, server.requestsTo("PATCH", barPath).size)
            assertTrue(server.requestsTo("GET", "$barPath/menu").isNotEmpty())
            assertOwnerRequests(server)
        }
    }

    @Test
    fun barChangeRequestUsesItsOwnRoutesAndDoesNotPublishThePendingName() = runTest {
        FakeOwnerServer().use { server ->
            serveOwnerAccount(server)
            val repository = loadOwner(server)
            val requestId = "00000000-0000-4000-8000-000000000005"
            val path = "$barPath/change-requests"
            val pending = """{"changeRequestId":"$requestId","barId":"$barId","status":"pending","requested":{"name":"New name"}}"""
            server.respond("GET", path, """{"items":[]}""")
            repository.loadBarChange(barId)
            server.respond("POST", path, pending, status = 201)
            repository.requestBarChange(barId, OwnerBarChangeFields(name = "New name"))
            assertEquals(OwnerBarChangeStatus.PENDING, repository.readyChanges().getValue(barId).status)
            assertEquals("Test bar", repository.readyBar().name)
            assertEquals(mapOf("name" to "New name"), server.requestsTo("POST", path).single().json())
            assertTrue(server.requestsTo("PATCH", barPath).isEmpty())

            val canceled = pending.replace("pending", "canceled")
            server.respond("POST", "/api/bar-change-requests/$requestId/cancel", canceled)
            repository.cancelBarChange(repository.readyChanges().getValue(barId))
            assertEquals(OwnerBarChangeStatus.CANCELED, repository.readyChanges().getValue(barId).status)
            assertEquals("Test bar", repository.readyBar().name)

            val approved = pending.replace("pending", "approved")
                .replace(requestId, "00000000-0000-4000-8000-000000000006")
            server.respond("GET", path, """{"items":[$approved]}""")
            server.respond("GET", barPath, barJson("New name"))
            repository.loadBarChange(barId)
            assertEquals("New name", repository.readyBar().name)
            assertEquals(OwnerBarChangeStatus.APPROVED, repository.readyChanges().getValue(barId).status)
            assertOwnerRequests(server)
        }
    }

    @Test
    fun phoneReplacementRemovalAndRejectedDismissUseTheApprovalApi() = runTest {
        FakeOwnerServer().use { server ->
            serveOwnerAccount(server)
            val repository = loadOwner(server)
            val path = "$barPath/change-requests"
            val id = "00000000-0000-4000-8000-000000000005"
            fun response(status: String, phone: String, removed: Boolean) =
                """{"changeRequestId":"$id","barId":"$barId","status":"$status","requested":{"phone":$phone,"phoneRemoved":$removed}}"""
            val replace = OwnerBarChangeFields(phoneChanged = true, phone = "02-123-4567")
            server.respond("POST", path, response("pending", "\"02-123-4567\"", false), 201)
            repository.requestBarChange(barId, replace)
            assertEquals(replace, repository.readyChanges().getValue(barId).requested)
            val removal = OwnerBarChangeFields(phoneChanged = true)
            server.respond("POST", path, response("pending", "null", true), 201)
            repository.requestBarChange(barId, removal)
            assertEquals(removal, repository.readyChanges().getValue(barId).requested)
            assertEquals(listOf(mapOf("phone" to "02-123-4567"), mapOf("phone" to "")),
                server.requestsTo("POST", path).map { it.json() })
            server.respond("GET", path, """{"items":[${response("rejected", "null", true)}]}""")
            repository.loadBarChange(barId)
            server.respond("POST", "/api/bar-change-requests/$id/dismiss", "", 204)
            repository.cancelBarChange(repository.readyChanges().getValue(barId))
            assertTrue(repository.readyChanges().isEmpty())

            repository.loadBarChange(barId)
            assertTrue(repository.readyChanges().isEmpty())

            val older = response("rejected", "null", true)
                .replace(id, "00000000-0000-4000-8000-000000000004")
                .replace("\"status\":\"rejected\"", "\"status\":\"rejected\",\"dismissedAt\":\"$savedAt\"")
            server.respond("GET", path, """{"items":[$older]}""")
            repository.loadBarChange(barId)
            assertTrue(repository.readyChanges().isEmpty())

            val nextId = "00000000-0000-4000-8000-000000000006"
            val next = response("rejected", "null", true).replace(id, nextId)
            server.respond("GET", path, """{"items":[$next,$older]}""")
            repository.loadBarChange(barId)
            assertEquals(nextId, repository.readyChanges().getValue(barId).id)
            assertEquals(OwnerBarChangeStatus.REJECTED, repository.readyChanges().getValue(barId).status)
            assertOwnerRequests(server)
        }
    }

    @Test
    fun closureUsesServerDateAndClosedOnlyAccountCanRemoveItsCard() = runTest {
        FakeOwnerServer().use { server ->
            serveOwnerAccount(server)
            val repository = loadOwner(server)
            val card = """{"barId":"$barId","name":"Test bar","closedAt":"$savedAt"}"""
            server.respond("POST", "$barPath/close", barJson("Test bar").replace("\"active\"", "\"closed\",\"closedAt\":\"$savedAt\""))
            server.respond("GET", "/api/me/bars", """{"items":[],"closedBars":[$card]}""")
            repository.closeBar(barId)
            val snapshot = (repository.state.value as MockOwnerLoadState.Ready).snapshot
            assertTrue(snapshot.bars.isEmpty())
            assertEquals(java.time.Instant.parse(savedAt).toEpochMilli(), snapshot.closedBars.single().closedAtEpochMs)
            val reloaded = LiveOwnerScreenRepository(app, server.repository(token), { token }, backgroundScope)
            val loaded = reloaded.state.first { it is MockOwnerLoadState.Ready } as MockOwnerLoadState.Ready
            assertEquals(snapshot.closedBars, loaded.snapshot.closedBars)
            val hide = "/api/me/closed-bars/$barId/hide"
            server.respond("POST", hide, "", 204)
            server.respond("GET", "/api/me/bars", """{"items":[],"closedBars":[]}""")
            reloaded.hideClosedBar(barId)
            assertTrue(reloaded.state.value is MockOwnerLoadState.Empty)
            assertOwnerRequests(server)
        }
    }

    private fun LiveOwnerScreenRepository.readyChanges() =
        (state.value as MockOwnerLoadState.Ready).snapshot.barChangeRequests

    @Test
    fun photoReviewSendsDraftVersionsAndPreservesLocalEditOnConflict() = runTest {
        FakeOwnerServer().use { server ->
            serveOwnerAccount(server)
            server.respond("GET", importPath, reviewJson())
            val remote = server.repository(token)
            val owner = loadOwner(server, remote)
            val review = LivePhotoReviewRepository(OwnerMockViewModel(owner), importId, app, remote) { token }

            val loaded = review.loadReview()
            assertEquals("Whisky", loaded.items.single().name)
            server.respond("PUT", draftPath, """
                {"menuImportId":"$importId","draftVersion":1,"savedAt":"$savedAt"}
            """.trimIndent())
            review.saveDraft(loaded.renamed("First edit"))
            assertFalse(review.hasPendingLocalDraft())

            server.respond("PUT", draftPath, """
                {"error":{"code":"REVIEW_DRAFT_OUTDATED","message":"Draft changed",
                  "details":{"currentDraftVersion":2,"savedAt":"$savedAt","reviewUrl":"$importPath"}}}
            """.trimIndent(), status = 409)
            server.respond("GET", importPath, reviewJson("""
                {"draftVersion":2,"reviewVersion":3,"savedAt":"$savedAt","content":{}}
            """.trimIndent()))
            val readsBeforeConflict = server.requestsTo("GET", importPath).size
            val failure = runCatching { review.saveDraft(loaded.renamed("Second edit")) }.exceptionOrNull()
            assertTrue("Expected a draft conflict, got $failure", failure is ReviewDraftConflictException)
            assertTrue(review.hasPendingLocalDraft())
            assertTrue(review.hasPendingDraftConflict())
            assertEquals(readsBeforeConflict + 1, server.requestsTo("GET", importPath).size)

            val writes = server.requestsTo("PUT", draftPath).map { it.json() }
            assertEquals(listOf(0.0, 1.0), writes.map { it["draftVersion"] })
            assertEquals(listOf(3.0, 3.0), writes.map { it["reviewVersion"] })
            val pending = requireNotNull(PendingReviewDraftStore(app) { token }.read(importId))
            assertEquals(1, pending.expectedDraftVersion)
            assertEquals(writes.last()["content"], pending.content)
            val decisions = writes.map { request ->
                val content = request["content"] as Map<*, *>
                (content["itemDecisions"] as List<*>).single() as Map<*, *>
            }
            assertEquals(listOf(itemId, itemId), decisions.map { it["extractedItemId"] })
            assertEquals(listOf("First edit", "Second edit"), decisions.map { it["correctedProductName"] })
            assertOwnerRequests(server)
        }
    }

    private suspend fun TestScope.loadOwner(
        server: FakeOwnerServer,
        remote: OwnerRepository = server.repository(token),
    ): LiveOwnerScreenRepository {
        val owner = LiveOwnerScreenRepository(app, remote, { token }, backgroundScope)
        val state = owner.state.first {
            it is MockOwnerLoadState.Ready ||
                it is MockOwnerLoadState.Error || it == MockOwnerLoadState.NetworkUnavailable
        }
        check(state is MockOwnerLoadState.Ready) { "Owner account did not load: $state" }
        assertEquals(barId, owner.readyBar().barId)
        return owner
    }

    private fun LiveOwnerScreenRepository.readyBar() = (state.value as MockOwnerLoadState.Ready).snapshot.bars.single()

    private fun PhotoReviewState.renamed(name: String) = copy(items = items.map { it.copy(name = name) })

    private fun assertOwnerRequests(server: FakeOwnerServer) {
        assertTrue("Unexpected requests: ${server.unexpectedRequests}", server.unexpectedRequests.isEmpty())
        assertTrue(server.requests.all { it.authorization == "Bearer $token" })
    }

    private fun serveOwnerAccount(server: FakeOwnerServer) {
        server.respond("GET", "/api/me/bars", """{"items":[${barJson("Test bar")}]}""")
        server.respond("GET", "/api/me/owner-applications", """{"items":[]}""")
        server.respond("GET", "$barPath/menu", """
            {"barId":"$barId","name":"Test bar","address":"Seoul","latitude":37.0,"longitude":127.0,
              "phone":null,"menuBoardId":null,"publishedAt":null,"items":[]}
        """.trimIndent())
        server.respond("GET", "$barPath/menu-imports", """{"items":[]}""")
    }

    private fun barJson(name: String, description: String = "") = """
        {"barId":"$barId","name":"$name","address":"Seoul","latitude":37.0,"longitude":127.0,
          "status":"active","defaultPourMl":30,"description":"$description"}
    """.trimIndent()

    private fun reviewJson(draft: String = "null") = """
        {"menuImportId":"$importId","barId":"$barId","mode":"partial_update",
          "status":"ready_for_review","reviewVersion":3,"reviewDraft":$draft,
          "images":[{"imageId":"00000000-0000-4000-8000-000000000004","imageOrder":0,
            "imageUrl":"https://example.invalid/menu.jpg","items":[{"extractedItemId":"$itemId",
              "itemOrder":0,"rawText":"Whisky","extractedLineType":"product",
              "effectiveLineType":"product","extractedProductName":"Whisky"}]}]}
    """.trimIndent()

    // Handwritten response JSON keeps the fake independent of Android response DTOs.
    private class FakeOwnerServer : AutoCloseable {
        data class Request(val method: String, val path: String, val authorization: String?, val body: String) {
            fun json() = ApiClient.moshi.adapter(Any::class.java).fromJson(body) as Map<*, *>
        }

        private data class Response(val status: Int, val json: String)

        val requests = CopyOnWriteArrayList<Request>()
        val unexpectedRequests = CopyOnWriteArrayList<Request>()
        private val responses = ConcurrentHashMap<Pair<String, String>, Response>()
        private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/") { exchange ->
                try {
                    val request = Request(
                        exchange.requestMethod, exchange.requestURI.path,
                        exchange.requestHeaders.getFirst("Authorization"),
                        exchange.requestBody.bufferedReader(Charsets.UTF_8).use { it.readText() },
                    )
                    requests += request
                    val response = responses[request.method to request.path] ?: run {
                        unexpectedRequests += request
                        Response(404, """{"error":{"code":"UNEXPECTED_TEST_REQUEST","message":"No test response"}}""")
                    }
                    val body = response.json.toByteArray(Charsets.UTF_8)
                    exchange.responseHeaders.set("Content-Type", "application/json")
                    exchange.sendResponseHeaders(response.status, body.size.toLong())
                    exchange.responseBody.use { it.write(body) }
                } finally {
                    exchange.close()
                }
            }
            start()
        }

        fun respond(method: String, path: String, json: String, status: Int = 200) {
            responses[method to path] = Response(status, json)
        }

        fun requestsTo(method: String, path: String) = requests.filter { it.method == method && it.path == path }

        fun repository(token: String): OwnerRepository {
            val api = Retrofit.Builder()
                .baseUrl("http://127.0.0.1:${server.address.port}/")
                .addConverterFactory(MoshiConverterFactory.create(ApiClient.moshi))
                .build()
                .create(OwnerApi::class.java)
            return OwnerRepository(
                api = { api },
                accessToken = { token },
                refreshToken = { error("Unexpected token refresh") },
                logout = { error("Unexpected logout") },
            )
        }

        override fun close() = server.stop(0)
    }
}
