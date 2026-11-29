package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.data.OwnerApiFixture
import com.zerotoone.bottlemap.network.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class ExtractionReviewViewModelTest {
    @Before fun mainDispatcher() { Dispatchers.setMain(StandardTestDispatcher()) }
    @After fun resetDispatcher() { Dispatchers.resetMain() }

    @Test fun readyReviewMapsPagesOptionsAndAvoidsDuplicateLoads() = runTest {
        val f = OwnerApiFixture()
        val vm = ExtractionReviewViewModel(f.repository)
        vm.load("import")
        assertEquals(ExtractionReviewUiState.Loading, vm.state.value)
        runCurrent()
        val s = vm.state.value as ExtractionReviewUiState.Ready
        assertEquals(2, s.review.reviewVersion)
        assertEquals(listOf("line"), s.review.pages.single().itemIds)
        assertEquals("Whisky", s.review.items.single().title)
        assertEquals("₩12,000", s.review.items.single().options.single().priceText)
        vm.load("import"); runCurrent()
        assertEquals(1, f.callsTo("getMenuImport").size)
        vm.load("import", force = true); runCurrent()
        assertEquals(2, f.callsTo("getMenuImport").size)
    }

    @Test fun publishUsesOneAtomicRequestAndShowsServerCounts() = runTest {
        val f = OwnerApiFixture()
        f.handlers["reviewAndApply"] = { ReviewAppliedResponseDto("import", "applied", 2,
            "2026-11-29T00:00:00Z", "board", ReviewResultDto(1,2,0,3,0,0)) }
        val vm = ExtractionReviewViewModel(f.repository)
        vm.applyDefaultReview()
        assertTrue(f.calls.isEmpty())
        vm.load("import"); runCurrent()
        vm.applyDefaultReview()
        assertTrue(vm.state.value is ExtractionReviewUiState.Applying)
        runCurrent()
        val result = (vm.state.value as ExtractionReviewUiState.Applied).result
        assertEquals(1, result.added); assertEquals(2, result.updated); assertEquals(3, result.ignored)
        val request = f.callsTo("reviewAndApply").single().args.last() as ReviewAndApplyRequestDto
        assertEquals(2, request.reviewVersion)
        assertEquals("product", request.itemDecisions.single()["productId"])
        vm.applyDefaultReview(); runCurrent()
        assertEquals(1, f.callsTo("reviewAndApply").size)
    }

    @Test fun outdatedReviewReloadsProposalAndTransientConflictCanRetry() = runTest {
        val f = OwnerApiFixture()
        val vm = ExtractionReviewViewModel(f.repository)
        vm.load("import"); runCurrent()
        f.handlers["reviewAndApply"] = { throw BottleMapApiException(code = "REVIEW_OUTDATED", message = "outdated") }
        vm.applyDefaultReview(); runCurrent()
        assertEquals(2, f.callsTo("getMenuImport").size)
        assertTrue((vm.state.value as ExtractionReviewUiState.Ready).message!!.contains("refreshed"))
        f.handlers["reviewAndApply"] = { throw BottleMapApiException(code = "TEMPORARY_WRITE_CONFLICT", message = "retry") }
        vm.applyDefaultReview(); runCurrent()
        assertTrue((vm.state.value as ExtractionReviewUiState.Ready).message!!.contains("safe"))
    }

    @Test fun invalidProposalNeverReachesPublishAndLoadFailureCanRetry() = runTest {
        val f = OwnerApiFixture()
        val vm = ExtractionReviewViewModel(f.repository)
        f.handlers["getMenuImport"] = { error("offline") }
        vm.load("import"); runCurrent()
        assertEquals("offline", (vm.state.value as ExtractionReviewUiState.Error).message)
        f.job = f.job.copy(images = f.job.images.map { image -> image.copy(items = image.items.map {
            it.copy(proposedProductId = null, newProductDraft = null)
        }) })
        f.handlers["getMenuImport"] = { f.job }
        vm.load("import"); runCurrent()
        vm.applyDefaultReview(); runCurrent()
        assertTrue((vm.state.value as ExtractionReviewUiState.Ready).message!!.contains("No product proposal"))
        assertTrue(f.callsTo("reviewAndApply").isEmpty())
    }

    @Test fun terminalAndIncompleteImportsHaveExplicitStates() = runTest {
        val f = OwnerApiFixture()
        val vm = ExtractionReviewViewModel(f.repository)
        for (status in listOf("processing", "failed", "ready_for_review", "applied")) {
            f.job = f.job.copy(status = status, reviewVersion = null)
            vm.load("import", force = true); runCurrent()
            if (status == "applied") assertTrue(vm.state.value is ExtractionReviewUiState.Applied)
            else assertTrue(vm.state.value is ExtractionReviewUiState.Error)
        }
    }
}
