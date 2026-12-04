package com.zerotoone.bottlemap.data.owner.review

import android.content.Context
import android.util.Base64
import com.zerotoone.bottlemap.data.OwnerApiFixture
import com.zerotoone.bottlemap.data.owner.*
import com.zerotoone.bottlemap.network.*
import com.zerotoone.bottlemap.ui.owner.OwnerMockViewModel
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewRules
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewState
import com.zerotoone.bottlemap.ui.owner.review.ReviewOption
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class LivePhotoReviewRepositoryTest {
    private val context: Context get() = RuntimeEnvironment.getApplication()
    private fun jwt() = "header." + Base64.encodeToString("""{"sub":"test-owner"}""".toByteArray(),
        Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING) + ".signature"
    private suspend fun TestScope.setup(f: OwnerApiFixture): LivePhotoReviewRepository {
        f.token = jwt()
        val live = LiveOwnerScreenRepository(context, f.repository, { f.token }, backgroundScope)
        live.state.first { it is MockOwnerLoadState.Ready && it.snapshot.bars.isNotEmpty() }
        return LivePhotoReviewRepository(OwnerMockViewModel(live), "import", context, f.repository, { f.token })
    }
    private fun PhotoReviewState.edit(name: String) = copy(items = items.map { it.copy(name = name) })
    private fun OwnerApiFixture.acceptDrafts() {
        handlers["saveMenuReviewDraft"] = { args ->
            val request = args.last() as ReviewDraftSaveRequestDto
            job = job.copy(reviewDraft = ReviewDraftDto(request.draftVersion + 1, request.reviewVersion,
                "2026-11-29T00:00:00Z", request.content))
            ReviewDraftSavedResponseDto("import", request.draftVersion + 1, "2026-11-29T00:00:00Z")
        }
    }

    @Test fun loadUsesServerOcrAndRefreshesOnlyMatchingSourceVersions() = runTest {
        val f = OwnerApiFixture()
        val repo = setup(f)
        val state = repo.loadReview()
        assertEquals("line", state.items.single().id)
        assertEquals("Whisky", state.items.single().name)
        assertEquals(false, repo.checkPublishedStatus())
        f.job = f.job.copy(images = f.job.images.map { it.copy(imageUrl = "https://example.invalid/new.jpg") })
        assertEquals("https://example.invalid/new.jpg", repo.refreshSourcePhotoUrl("line"))
        assertNull(repo.refreshSourcePhotoUrl("missing"))
        f.job = f.job.copy(reviewVersion = 3)
        assertTrue(runCatching { repo.refreshSourcePhotoUrl("line") }.isFailure)
        assertNull(repo.checkPublishedStatus())
    }

    @Test fun savedDraftCannotRestoreThirtyMlWhenTheServerHasNoDefaultPour() = runTest {
        val f = OwnerApiFixture()
        f.job = f.job.copy(images = f.job.images.map { image ->
            image.copy(items = image.items.map { item ->
                item.copy(options = item.options.map { it.copy(extractedPourMl = null) })
            })
        })
        val initial = setup(f).loadReview()
        val draft = initial.copy(items = initial.items.map {
            it.copy(options = it.options + ReviewOption(volume = 60.0, price = 24000.0))
        })
        f.job = f.job.copy(reviewDraft = ReviewDraftDto(1, 2, "2026-11-29T00:00:00Z",
            ServerReviewDraftCodec.encode(draft)))
        f.bars = f.bars.map { it.copy(defaultPourMl = null) }

        val repo = setup(f)
        val restored = repo.loadReview()
        assertTrue(PhotoReviewRules.stats(restored).noDefault)
        assertTrue(restored.items.single().volume.isNaN())
        assertEquals(60.0, restored.items.single().options.single().volume, 0.0)
        assertTrue(f.callsTo("updateOwnedBar").isEmpty())

        f.handlers["updateOwnedBar"] = {
            f.bars = f.bars.map { it.copy(defaultPourMl = 45) }
            f.bars.single()
        }
        repo.saveDefaultPour(45)
        assertEquals(mapOf("defaultPourMl" to 45), f.callsTo("updateOwnedBar").single().args.last())
        val configured = repo.loadReview()
        assertFalse(PhotoReviewRules.stats(configured).noDefault)
        assertEquals(45.0, configured.items.single().volume, 0.0)
        assertEquals(60.0, configured.items.single().options.single().volume, 0.0)
    }

    @Test fun savedDraftIsRestoredAndRepeatedUnchangedSaveDoesNotPutAgain() = runTest {
        val f = OwnerApiFixture().apply { acceptDrafts() }
        val repo = setup(f)
        val edited = repo.loadReview().edit("Owner edit")
        repo.checkpointDraft(edited)
        assertTrue(repo.hasPendingLocalDraft())
        repo.saveDraft(edited)
        assertFalse(repo.hasPendingLocalDraft())
        repo.saveDraft(edited)
        assertEquals(1, f.callsTo("saveMenuReviewDraft").size)
        val restored = setup(f).loadReview()
        assertEquals("Owner edit", restored.items.single().name)
        repo.flushBeforePublish(edited)
        assertEquals(2, f.callsTo("saveMenuReviewDraft").size)
        assertEquals(1, (f.callsTo("saveMenuReviewDraft").last().args.last() as ReviewDraftSaveRequestDto).draftVersion)
    }

    @Test fun offlineSaveSurvivesRecreationAndRetriesAgainstSameCasVersion() = runTest {
        val f = OwnerApiFixture()
        f.handlers["saveMenuReviewDraft"] = { throw BottleMapApiException(code = "NETWORK_ERROR", message = "offline") }
        val repo = setup(f)
        val edited = repo.loadReview().edit("Offline edit")
        repo.checkpointDraft(edited)
        assertEquals("NETWORK_ERROR", (runCatching { repo.saveDraft(edited) }.exceptionOrNull() as BottleMapApiException).code)
        assertTrue(repo.hasPendingLocalDraft())
        val recreated = setup(f)
        val restored = recreated.loadReview()
        assertEquals("Offline edit", restored.items.single().name)
        f.acceptDrafts()
        recreated.saveDraft(restored)
        assertFalse(recreated.hasPendingLocalDraft())
        assertEquals(listOf(0,0), f.callsTo("saveMenuReviewDraft").map { (it.args.last() as ReviewDraftSaveRequestDto).draftVersion })
    }

    @Test fun lostPutAcknowledgementIsVerifiedAgainstFullServerContent() = runTest {
        val f = OwnerApiFixture()
        val repo = setup(f)
        val edited = repo.loadReview().edit("Committed edit")
        f.handlers["saveMenuReviewDraft"] = { args ->
            val request = args.last() as ReviewDraftSaveRequestDto
            f.job = f.job.copy(reviewDraft = ReviewDraftDto(1, 2, "2026-11-29T00:00:00Z", request.content))
            throw BottleMapApiException(code = "NETWORK_ERROR", message = "response lost")
        }
        repo.saveDraft(edited)
        assertFalse(repo.hasPendingLocalDraft())
        assertFalse(repo.hasPendingDraftConflict())
        assertEquals("Committed edit", setup(f).loadReview().items.single().name)
    }

    @Test fun foreignCasConflictPreservesDeviceCopyAndBlocksFurtherPuts() = runTest {
        val f = OwnerApiFixture()
        val repo = setup(f)
        val original = repo.loadReview()
        f.handlers["saveMenuReviewDraft"] = {
            f.job = f.job.copy(reviewDraft = ReviewDraftDto(1, 2, "2026-11-29T00:00:00Z",
                ServerReviewDraftCodec.encode(original.edit("Another owner device"))))
            throw BottleMapApiException(code = "REVIEW_DRAFT_OUTDATED", message = "conflict")
        }
        assertTrue(runCatching { repo.saveDraft(original.edit("Local edit")) }.exceptionOrNull() is ReviewDraftConflictException)
        assertTrue(repo.hasPendingLocalDraft())
        assertTrue(repo.hasPendingDraftConflict())
        assertTrue(runCatching { repo.saveDraft(original.edit("Newer edit")) }.exceptionOrNull() is ReviewDraftLocalEditingException)
        assertEquals(1, f.callsTo("saveMenuReviewDraft").size)
    }

    @Test fun oversizedDraftStaysLocalAndAppliedImportCannotResurrectPendingWork() = runTest {
        val f = OwnerApiFixture()
        val repo = setup(f)
        val huge = repo.loadReview().edit("x".repeat(300_000))
        assertTrue(runCatching { repo.saveDraft(huge) }.exceptionOrNull() is ReviewDraftTooLargeLocalException)
        assertTrue(repo.hasOversizedPendingDraft())
        assertTrue(f.callsTo("saveMenuReviewDraft").isEmpty())
        f.job = f.job.copy(status = "applied", appliedAt = "2026-11-29T00:00:00Z")
        assertEquals(true, repo.checkPublishedStatus())
        assertFalse(repo.hasPendingLocalDraft())
        assertFalse(repo.hasOversizedPendingDraft())
        assertTrue(runCatching { setup(f).loadReview() }.exceptionOrNull() is ReviewAlreadyAppliedException)
    }

    @Test fun exactCatalogMatchingHonorsAliasesActivationAndDuplicateIds() = runTest {
        val f = OwnerApiFixture()
        val repo = setup(f)
        val active = OwnerCatalogProductDto("p", "English name", "brand", "Brand", "whisky", matchedAlias = "한글 별칭")
        f.handlers["searchOwnerCatalogProducts"] = { OwnerCatalogProductsDto(listOf(active, active,
            active.copy(productId = "inactive", isActive = false))) }
        assertEquals(3, repo.searchCatalog("한글 별칭").size)
        assertEquals(listOf("p"), repo.exactMatches(" 한글 별칭 ").map { it.productId })
    }
    @Test fun actualAppliedResponseControlsWhiskyNoticeAndUnknownStatusDoesNotInventIt() = runTest {
        for(unlinked in listOf(0,2)) {
            val f=OwnerApiFixture()
            f.handlers["reviewAndApply"]={
                f.job=f.job.copy(status="applied")
                ReviewAppliedResponseDto("import","applied",2,"2026-11-29T00:00:00Z","board",
                    ReviewResultDto(1,0,0,0,0,0,unlinkedWhisky=unlinked))
            }
            val repo=setup(f)
            assertFalse(repo.hasNewWhiskyAfterPublish(true))
            val review=repo.loadReview()
            repo.publish(review)
            assertEquals(unlinked>0,repo.hasNewWhiskyAfterPublish(false))
            assertEquals(1,repo.publishedAddedCount())
        }
    }
}
