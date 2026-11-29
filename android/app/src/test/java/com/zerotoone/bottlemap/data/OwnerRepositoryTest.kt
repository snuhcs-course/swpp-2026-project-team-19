package com.zerotoone.bottlemap.data

import com.zerotoone.bottlemap.network.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import okhttp3.MultipartBody
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class OwnerRepositoryTest {
    @Test fun noSessionRejectsBeforeAnyOwnerApiCall() = runTest {
        val f = OwnerApiFixture().apply { token = null }
        val error = runCatching { f.repository.getOwnedBars() }.exceptionOrNull() as BottleMapApiException
        assertEquals("UNAUTHENTICATED", error.code)
        assertTrue(f.calls.isEmpty())
        assertEquals(0, f.refreshes)
    }

    @Test fun expiredTokenRefreshesOnceAndReplaysTheSameWrite() = runTest {
        val f = OwnerApiFixture()
        val body = mapOf<String, Any?>("name" to "New name")
        f.handlers["updateOwnedBar"] = { args ->
            if (args[0] == "Bearer test-token") throw BottleMapApiException(code = "UNAUTHENTICATED", message = "expired")
            assertEquals(body, args[2]); f.bars.single().copy(name = "New name")
        }
        assertEquals("New name", f.repository.updateBar("bar", body).name)
        assertEquals(listOf("Bearer test-token", "Bearer refreshed-token"), f.calls.map { it.args[0] })
        assertEquals(1, f.refreshes)
        assertEquals(0, f.logouts)
    }

    @Test fun refreshFailureAndSecond401DoNotLoopOrHideTheError() = runTest {
        val f = OwnerApiFixture()
        f.handlers["getMyBars"] = { throw BottleMapApiException(code = "UNAUTHENTICATED", message = "expired") }
        f.refreshedToken = null
        assertEquals("NETWORK_ERROR", (runCatching { f.repository.getOwnedBars() }.exceptionOrNull() as BottleMapApiException).code)
        assertEquals(1, f.calls.size)
        assertEquals(0, f.logouts)
        f.refreshedToken = "new"
        assertEquals("UNAUTHENTICATED", (runCatching { f.repository.getOwnedBars() }.exceptionOrNull() as BottleMapApiException).code)
        assertEquals(3, f.calls.size)
        assertEquals(1, f.logouts)
    }

    @Test fun forbiddenAndCancellationNeverRefreshOrReplay() = runTest {
        val f = OwnerApiFixture()
        for (error in listOf(BottleMapApiException(code = "FORBIDDEN", message = "denied"), CancellationException("cancel"))) {
            f.handlers["getMyBars"] = { throw error }
            assertSame(error, runCatching { f.repository.getOwnedBars() }.exceptionOrNull())
        }
        assertEquals(0, f.refreshes)
        assertEquals(0, f.logouts)
    }

    @Test fun menuMutationsPreserveVersionIdentityAndNullableResetVersion() = runTest {
        val f = OwnerApiFixture()
        listOf("addOwnedMenuItem", "updateOwnedMenuItem", "removeOwnedMenuItem", "resetOwnedMenu",
            "setOwnedItemSoldOut").forEach { name -> f.handlers[name] = { f.menu } }
        f.handlers["confirmOwnedMenu"] = { f.bars.single() }
        val body = mapOf<String, Any?>("menuVersion" to 7, "displayName" to "Whisky")
        assertEquals(f.menu, f.repository.addMenuItem("bar", body))
        f.repository.updateMenuItem("bar", "row", body)
        f.repository.deleteMenuItem("bar", "row", 7)
        f.repository.resetMenu("bar", null)
        f.repository.setSoldOut("bar", "row", true)
        f.repository.confirmMenu("bar", 7)
        assertEquals(listOf("Bearer test-token", "bar", "row", 7), f.callsTo("removeOwnedMenuItem").single().args)
        assertEquals(mapOf("menuVersion" to null), f.callsTo("resetOwnedMenu").single().args.last())
        assertEquals(mapOf("soldOut" to true), f.callsTo("setOwnedItemSoldOut").single().args.last())
        assertEquals(mapOf("menuVersion" to 7), f.callsTo("confirmOwnedMenu").single().args.last())
    }

    @Test fun multipartUploadKeepsAllImagesAndTheIdempotencyKey() = runTest {
        val f = OwnerApiFixture()
        val accepted = MenuImportAcceptedDto("import", "uploaded", 2, "/api/menu-imports/import", 1000)
        f.handlers["uploadMenuImport"] = { accepted }
        val images = listOf(PreparedMenuImage("one.jpg", "image/jpeg", byteArrayOf(1,2)),
            PreparedMenuImage("two.png", "image/png", byteArrayOf(3,4)))
        assertEquals(accepted, f.repository.uploadMenuImport("bar", images, "partial_update", "stable-key"))
        val args = f.callsTo("uploadMenuImport").single().args
        assertEquals(listOf("Bearer test-token", "stable-key", "bar"), args.take(3))
        @Suppress("UNCHECKED_CAST") val parts = args[3] as List<MultipartBody.Part>
        assertEquals(2, parts.size)
        assertArrayEquals(images[0].bytes, Buffer().also { parts[0].body.writeTo(it) }.readByteArray())
        assertTrue(parts[1].headers.toString().contains("two.png"))
        assertTrue(runCatching { f.repository.uploadMenuImport("bar", emptyList(), "partial_update", "key") }.isFailure)
        assertEquals(1, f.callsTo("uploadMenuImport").size)
    }

    @Test fun catalogAndAccountReadsKeepServerFieldsAndHistoryBounds() = runTest {
        val f = OwnerApiFixture()
        f.bars = f.bars.map { it.copy(activeMenuImport = OwnedMenuImportDto("import", "processing")) }
        f.handlers["searchOwnerCatalogBrands"] = { OwnerCatalogBrandsDto(listOf(OwnerCatalogBrandDto("brand", "Brand", "alias"))) }
        f.handlers["searchOwnerCatalogProducts"] = { OwnerCatalogProductsDto(listOf(OwnerCatalogProductDto("product", "Whisky", "brand", "Brand", "whisky"))) }
        assertEquals("import", f.repository.getBars().single().activeMenuImport?.menuImportId)
        assertEquals("alias", f.repository.searchCatalogBrands("Br").single().matchedAlias)
        assertEquals("product", f.repository.searchCatalogProducts("Whisky").single().productId)
        assertTrue(f.repository.getMyApplications().isEmpty())
        f.repository.getMenuImports("bar")
        assertEquals(listOf("Bearer test-token", "bar", "all", 20, null), f.callsTo("getMenuImports").single().args)
    }
}
