package com.zerotoone.bottlemap.ui.owner.review

import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewScenario
import com.zerotoone.bottlemap.data.owner.review.PhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.ReviewAlreadyAppliedException
import com.zerotoone.bottlemap.data.owner.review.ReviewVersionConflictException
import com.zerotoone.bottlemap.data.owner.review.ReviewDraftConflictException
import com.zerotoone.bottlemap.data.owner.review.ReviewDraftLocalEditingException
import com.zerotoone.bottlemap.data.owner.review.ReviewDraftTooLargeLocalException
import com.zerotoone.bottlemap.network.BottleMapApiException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** Every button of the v18 review, driven through the ViewModel with the mock repository. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoReviewViewModelTest {
    private val dispatcher = UnconfinedTestDispatcher()

    @Before fun setUp() = Dispatchers.setMain(dispatcher)
    @After fun tearDown() = Dispatchers.resetMain()

    private fun vm(scenario: MockPhotoReviewScenario = MockPhotoReviewScenario.BASIC,
        repository: MockPhotoReviewRepository = MockPhotoReviewRepository(scenario)) = PhotoReviewViewModel(repository)

    private val PhotoReviewViewModel.state get() = (load.value as PhotoReviewLoad.Ready).review
    private fun PhotoReviewViewModel.item(id: String) = state.items.first { it.id == id }
    private fun PhotoReviewViewModel.group(id: String) = PhotoReviewRules.displayGroup(state, item(id))

    private fun PhotoReviewViewModel.collectEvents(scope: kotlinx.coroutines.CoroutineScope): MutableList<PhotoReviewEvent> {
        val events = mutableListOf<PhotoReviewEvent>()
        scope.launch(dispatcher) { this@collectEvents.events.collect { events += it } }
        return events
    }

    @Test fun offlineLoadExposesKoreanReviewErrorInsteadOfRawRetrofitText() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
            val repo = object : PhotoReviewRepository by base {
                override suspend fun loadReview(): PhotoReviewState {
                    throw BottleMapApiException(
                        code = "NETWORK_ERROR",
                        message = "Cannot reach the BottleMap backend. Check the server and network.")
                }
            }
            val vm = PhotoReviewViewModel(repo)
            val state = vm.load.value as PhotoReviewLoad.Error
            assertEquals(ReviewLoadErrorKind.NETWORK, state.kind)
            assertEquals("인터넷 연결을 확인한 뒤 다시 시도해 주세요.", state.message)
            val events = vm.collectEvents(backgroundScope)
            vm.leave()
            assertTrue(PhotoReviewEvent.Leave in events)
        }

    @Test fun offlineInteractionIsIgnoredAndShowsExistingNetworkErrorPage() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        var connected = true
        var checkpoint: PhotoReviewState? = null
        val repo = object : PhotoReviewRepository by base {
            override fun hasUsableNetwork(): Boolean = connected
            override suspend fun checkpointDraft(state: PhotoReviewState) {
                checkpoint = state
            }
        }
        val vm = PhotoReviewViewModel(repo)
        val before = vm.state
        val events = vm.collectEvents(backgroundScope)
        connected = false
        vm.toggleExpanded("glen12")
        val error = vm.load.value as PhotoReviewLoad.Error
        assertEquals(ReviewLoadErrorKind.NETWORK, error.kind)
        // Do not accept the attempted input; protect the previous review.
        assertEquals(before, checkpoint)
        assertTrue(events.none { it is PhotoReviewEvent.Toast })
    }

    @Test fun networkSaveFailureShowsRetryPageWithoutOfflineToast() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by base {
            override fun hasPendingLocalDraft() = true
            override suspend fun saveDraft(state: PhotoReviewState) {
                throw BottleMapApiException(code = "NETWORK_ERROR",
                    message = "Cannot reach the BottleMap backend.")
            }
        }
        val vm = PhotoReviewViewModel(repo)
        val events = vm.collectEvents(backgroundScope)
        vm.toggleExpanded("glen12")
        val error = vm.load.value as PhotoReviewLoad.Error
        assertEquals(ReviewLoadErrorKind.NETWORK, error.kind)
        assertTrue(events.none { it is PhotoReviewEvent.Toast })
    }

    @Test fun reviewLoadHttpFailureDoesNotExposeServerExceptionDetails() {
        val state = reviewLoadError(BottleMapApiException(
            httpStatus = 500, code = "HTTP_500",
            message = "Internal server stack trace with secrets"))
        assertEquals(ReviewLoadErrorKind.OTHER, state.kind)
        assertFalse(state.message.contains("stack trace"))
    }

    @Test fun cardsStartFoldedAndExpandOnlyWhenAsked() = runTest(dispatcher) {
        val vm = vm()
        assertTrue(vm.state.items.none { it.expanded })
        vm.toggleExpanded("glen12")
        assertTrue(vm.item("glen12").expanded)
        vm.toggleExpanded("glen12")
        assertFalse(vm.item("glen12").expanded)
    }

    @Test fun choosingThePhotoPriceMovesTheCardAndSaysDone() = runTest(dispatcher) {
        val vm = vm()
        val events = vm.collectEvents(backgroundScope)
        vm.choosePrice("glendronach", PriceChoice.PHOTO)
        assertEquals(15000.0, vm.item("glendronach").price, 0.0)
        assertEquals(ReviewGroup.READY, vm.group("glendronach"))
        assertTrue(PhotoReviewEvent.Toast("확인 완료") in events)
    }

    @Test fun ambiguousYesLinksTheCandidate() = runTest(dispatcher) {
        val vm = vm()
        vm.confirmMatch("hakushu")
        assertEquals("hakushu-dr", vm.item("hakushu").linkedProductId)
        assertFalse(vm.item("hakushu").operatorPending)
        assertEquals(ReviewGroup.READY, vm.group("hakushu"))
    }

    @Test fun ambiguousNoOpensCatalogSearchWithResultsAndExplicitConfirm() = runTest(dispatcher) {
        val vm = vm()
        vm.startCatalogSearch("hakushu")
        assertTrue(vm.item("hakushu").searchMode)
        assertEquals("하쿠슈 DR", vm.item("hakushu").searchDraft)
        vm.typeCatalogQuery("hakushu", "하쿠슈 12")
        vm.searchCatalog("hakushu")
        assertEquals(listOf("hakushu-12"), vm.item("hakushu").searchResults?.map { it.productId })
        vm.selectSearchResult("hakushu", "hakushu-12")
        assertEquals(ReviewGroup.PENDING, vm.group("hakushu"))
        vm.confirmSelectedSearch("hakushu")
        assertEquals("hakushu-12", vm.item("hakushu").linkedProductId)
        assertEquals(ReviewGroup.READY, vm.group("hakushu"))
    }

    @Test fun emptySearchKeepsTheOriginalMenuNameAndLinksItsExactMatch() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.CATALOG_EMPTY)
        val events = vm.collectEvents(backgroundScope)
        vm.startCatalogSearch("hakushu")
        vm.typeCatalogQuery("hakushu", "하쿠슈 XX 시음 / Hakushu Special")
        vm.searchCatalog("hakushu")
        runCurrent()
        assertEquals(emptyList<CatalogProduct>(), vm.item("hakushu").searchResults)
        vm.registerAsNew("hakushu")
        val x = vm.item("hakushu")
        assertEquals(ReviewMatch.NEW, x.match)
        assertEquals("하쿠슈 DR", x.newProductName)
        assertEquals("하쿠슈 DR", x.reviewNameDraft)
        assertTrue(PhotoReviewEvent.FocusReviewName("hakushu") in events)
        vm.saveReviewName("hakushu")
        runCurrent()
        assertEquals("하쿠슈 DR", vm.item("hakushu").name)
        assertTrue(vm.item("hakushu").nameSaved)
        assertEquals("hakushu-dr", vm.item("hakushu").linkedProductId)
        assertFalse(vm.item("hakushu").operatorPending)
        assertNull(vm.item("hakushu").reviewNameDraft)
    }

    @Test fun candidateNeedsSelectionThenConfirm() = runTest(dispatcher) {
        val vm = vm()
        val events = vm.collectEvents(backgroundScope)
        vm.confirmSelectedCandidate("arran")
        assertTrue(PhotoReviewEvent.Toast("위스키를 먼저 선택해 주세요.") in events)
        vm.chooseCandidate("arran", "arran-sherry")
        assertEquals(ReviewGroup.PENDING, vm.group("arran"))
        vm.confirmSelectedCandidate("arran")
        assertEquals("arran-sherry", vm.item("arran").linkedProductId)
        assertFalse(vm.item("arran").operatorPending)
    }

    @Test fun editionConflictHonorsChosenLinkForServerOperatorCheck() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.EDITION_CONFLICT)
        vm.confirmSelectedCandidate("arran")
        assertEquals("arran-port", vm.item("arran").linkedProductId)
        assertFalse(vm.item("arran").operatorPending)
    }

    @Test fun newMenuConfirmGoesToOperatorWithoutCatalogInput() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by base {
            override suspend fun loadReview(): PhotoReviewState {
                val state = base.loadReview()
                return state.copy(items = state.items.map { item ->
                    if (item.id == "bookers") item.copy(newProductName = "부커스 25.1E / Booker's 25.1E")
                    else item
                })
            }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.confirmNew("bookers")
        val x = vm.item("bookers")
        assertEquals("부커스 25.1E", x.name)
        assertNull(x.linkedProductId)
        assertEquals(OperatorReason.NEW, x.operatorReason)
        assertEquals(ReviewGroup.READY, vm.group("bookers"))
    }

    @Test fun newMenuNameEditClearAndSave() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.MANUAL_NAME)
        val events = vm.collectEvents(backgroundScope)
        vm.clearReviewName("bookers")
        vm.saveReviewName("bookers")
        assertTrue(PhotoReviewEvent.Toast("메뉴 이름을 다시 확인해 주세요.") in events)
        vm.typeReviewName("bookers", "부커스 2025")
        vm.saveReviewName("bookers")
        val x = vm.item("bookers")
        assertEquals("부커스 2025", x.name)
        assertTrue(x.operatorPending)
        assertTrue(PhotoReviewEvent.Toast("메뉴 이름 저장 · 상품 연결은 관리자 검토 대상이에요.") in events)
    }

    @Test fun detailRenameRematchesAndQueuesChangedLink() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.LINKED_NAME)
        vm.editDetailName("glen12")
        // As in v18: the card moves to "확인이 필요해요" folded, saying "세부사항에서 저장을 눌러 주세요."
        assertEquals(ReviewGroup.PENDING, vm.group("glen12"))
        assertFalse(vm.item("glen12").expanded)
        assertEquals(listOf(ReviewIssue.DETAIL_NAME), PhotoReviewRules.problems(vm.item("glen12")))
        vm.toggleExpanded("glen12")
        vm.typeDetailName("glen12", "글렌피딕 15")
        vm.saveDetailName("glen12")
        val x = vm.item("glen12")
        assertEquals("gf15", x.linkedProductId)
        assertEquals(OperatorReason.CHANGED, x.operatorReason)
        // §8.12 merges lines that end at the same final product.
        // No manual copying or exclusion is required. The other OCR line
        // still needs its own missing price fixed independently.
        assertEquals(ReviewGroup.READY, vm.group("glen12"))
        assertFalse(PhotoReviewRules.duplicatePhotoPriceConflicts(vm.state).containsKey("glen12"))
        assertEquals(ReviewGroup.PENDING, vm.group("glen15"))
    }

    @Test fun conflictPriceChoice() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.MERGED_CONFLICT)
        vm.chooseConflictPrice("glen12", 14000.0)
        assertEquals(14000.0, vm.item("glen12").price, 0.0)
        assertEquals(ReviewGroup.READY, vm.group("glen12"))
    }

    @Test fun inlinePriceRejectsBadInputAndCreatesAnOptionForZeroOptionLine() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.ZERO_OPTION)
        val events = vm.collectEvents(backgroundScope)
        vm.typeInlinePrice("glen15", "abc")
        vm.commitInlinePrice("glen15")
        assertTrue(PhotoReviewEvent.Toast("가격을 확인해 주세요.") in events)
        vm.typeInlinePrice("glen15", "18,000원")
        vm.commitInlinePrice("glen15")
        val x = vm.item("glen15")
        assertTrue(x.primaryHasOption)
        assertEquals(30.0, x.volume, 0.0)
        assertEquals(VolumeSource.DEFAULT, x.volumeSource)
        assertEquals(ReviewGroup.READY, vm.group("glen15"))
    }

    @Test fun inlineVolumeRejectsDecimal() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.BAD_INPUTS)
        val events = vm.collectEvents(backgroundScope)
        vm.typeInlineVolume("glen12", "22.5")
        vm.commitInlineVolume("glen12")
        assertTrue(PhotoReviewEvent.Toast("1 ~ 32767 사이의 숫자를 입력해주세요.") in events)
        vm.typeInlineVolume("glen12", "30")
        vm.commitInlineVolume("glen12")
        assertEquals(ReviewGroup.READY, vm.group("glen12"))
    }

    @Test fun inlineRowsAfterAddingAnOptionFillTheNewOptionNotTheExtractedOne() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.READY)
        val extracted = PhotoReviewRules.optionSummary(vm.item("glen12"))
        assertTrue(PhotoReviewRules.problems(vm.item("glen12")).isEmpty())
        assertTrue(extracted.isNotEmpty() && extracted.size < PhotoReviewRules.MAX_PICKED_VOLUMES)
        vm.addOption("glen12")
        // The new empty option leaves the card with "용량/가격을 입력해 주세요" rows.
        val issues = PhotoReviewRules.problems(vm.item("glen12"))
        assertTrue(ReviewIssue.VOLUME in issues && ReviewIssue.PRICE in issues)
        vm.typeInlineVolume("glen12", "45")
        vm.commitInlineVolume("glen12")
        vm.typeInlinePrice("glen12", "21000")
        vm.commitInlinePrice("glen12")
        val after = PhotoReviewRules.optionSummary(vm.item("glen12"))
        assertEquals(extracted, after.dropLast(1))
        assertEquals(45.0, after.last().volume, 0.0)
        assertEquals(21000.0, after.last().price, 0.0)
        assertEquals(ReviewGroup.READY, vm.group("glen12"))
    }

    @Test fun inlineRowsFillTheOnlyOptionLeftAfterTheFirstIsRemoved() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.WHISKY_OPTIONS)
        vm.removeOption("glen12", null)
        vm.removeOption("glen12", 1)
        vm.typeOptionField("glen12", PhotoReviewRules.OptionField.VOLUME, 0, "")
        vm.typeOptionField("glen12", PhotoReviewRules.OptionField.PRICE, 0, "")
        vm.commitOptionField()
        vm.typeInlineVolume("glen12", "60")
        vm.commitInlineVolume("glen12")
        vm.typeInlinePrice("glen12", "24000")
        vm.commitInlinePrice("glen12")
        val x = vm.item("glen12")
        assertFalse(x.primaryHasOption)
        assertEquals(listOf(60.0 to 24000.0),
            PhotoReviewRules.optionSummary(x).map { it.volume to it.price })
        assertEquals(ReviewGroup.READY, vm.group("glen12"))
    }

    @Test fun defaultPourIsRequiredAndFillsDefaultGlasses() = runTest(dispatcher) {
        val repo = MockPhotoReviewRepository(MockPhotoReviewScenario.NO_DEFAULT)
        val vm = vm(repository = repo)
        val events = vm.collectEvents(backgroundScope)
        assertTrue(PhotoReviewRules.stats(vm.state).noDefault)
        vm.saveDefaultPour("1000")
        assertTrue(PhotoReviewEvent.Toast("1 ~ 999 사이의 숫자를 입력해주세요.") in events)
        vm.saveDefaultPour("45")
        assertEquals(45.0, vm.item("glen12").volume, 0.0)
        assertFalse(PhotoReviewRules.stats(vm.state).noDefault)
        assertEquals(45, repo.savedDefaultPour)
    }

    @Test fun failedLiveDefaultPourSaveDoesNotUnlockPublish() = runTest(dispatcher) {
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.NO_DEFAULT)
        val failing = object : PhotoReviewRepository by mock {
            override suspend fun saveDefaultPour(ml: Int) {
                error("서버 저장 실패")
            }
        }
        val vm = PhotoReviewViewModel(failing)
        val events = vm.collectEvents(backgroundScope)
        assertTrue(PhotoReviewRules.stats(vm.state).noDefault)
        vm.saveDefaultPour("45")
        assertTrue(PhotoReviewRules.stats(vm.state).noDefault)
        assertTrue(PhotoReviewEvent.Toast("기본 잔 용량을 저장하지 못했어요. 다시 시도해 주세요.") in events)
        assertFalse(PhotoReviewEvent.Toast("서버 저장 실패") in events)
    }

    @Test fun typingKeepsTheCardInPlaceUntilTheFieldIsLeft() = runTest(dispatcher) {
        val vm = vm()
        vm.toggleExpanded("glen15")
        vm.typeOptionField("glen15", PhotoReviewRules.OptionField.PRICE, null, "16000")
        assertEquals(ReviewGroup.PENDING, vm.group("glen15"))
        vm.commitOptionField()
        assertEquals(ReviewGroup.READY, vm.group("glen15"))
        assertFalse("A card that moved starts folded", vm.item("glen15").expanded)
        assertTrue("The resolved card stays in the list", "glen15" in vm.state.reviewedItemIds)
    }

    @Test fun ownerCanEnter1000MlServingButNot1000MlBarDefault() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.READY)
        val events = vm.collectEvents(backgroundScope)
        val originalDefault = vm.state.defaultPour
        vm.typeInlineVolume("glen12", "1000")
        vm.commitInlineVolume("glen12")
        assertEquals(1000.0, vm.item("glen12").volume, 0.0)
        vm.typeInlineVolume("glen12", "32768")
        vm.commitInlineVolume("glen12")
        assertEquals(1000.0, vm.item("glen12").volume, 0.0)
        assertTrue(PhotoReviewEvent.Toast("1 ~ 32767 사이의 숫자를 입력해주세요.") in events)
        vm.saveDefaultPour("1000")
        assertEquals(originalDefault, vm.state.defaultPour, 0.0)
        assertTrue(PhotoReviewEvent.Toast("1 ~ 999 사이의 숫자를 입력해주세요.") in events)
    }

    @Test fun optionAddRemoveAndLimit() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.WHISKY_OPTIONS)
        val events = vm.collectEvents(backgroundScope)
        // Whisky publication supports at most three distinct servings.
        assertEquals(3, PhotoReviewRules.countOptions(vm.item("glen12")))
        vm.addOption("glen12")
        assertEquals(3, PhotoReviewRules.countOptions(vm.item("glen12")))
        assertTrue(PhotoReviewEvent.Toast("용량은 최대 3가지까지 설정 가능해요.") in events)
        vm.removeOption("glen12", 1)
        assertEquals(2, PhotoReviewRules.countOptions(vm.item("glen12")))
        vm.addOption("glen12")
        assertEquals(3, PhotoReviewRules.countOptions(vm.item("glen12")))
        assertEquals(ReviewGroup.PENDING, vm.group("glen12"))
        vm.removeOption("glen12", null)
        assertFalse(vm.item("glen12").primaryHasOption)
        vm.addOption("gin")
        assertTrue(PhotoReviewRules.countOptions(vm.item("gin")) >= 2)
        repeat(10) { vm.addOption("gin") }
        assertEquals(3, PhotoReviewRules.countOptions(vm.item("gin")))
        assertTrue(PhotoReviewEvent.Toast("검수 옵션은 최대 3개까지 등록할 수 있어요.") in events)
    }

    @Test fun reclassifyMovesToOtherAndBackRestoringOptions() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.RECLASSIFY)
        val options = vm.item("glen12").options
        vm.reclassify("glen12")
        assertEquals(ReviewGroup.OTHER, vm.group("glen12"))
        vm.reclassify("glen12")
        assertEquals(options, vm.item("glen12").options)
        assertEquals(ReviewGroup.READY, vm.group("glen12"))
    }

    @Test fun excludeNeedsConfirmationAndCanBeUndone() = runTest(dispatcher) {
        val vm = vm()
        vm.requestExclude("ardbeg")
        assertEquals(ReviewModalType.EXCLUDE, vm.state.modal?.type)
        vm.dismissModal()
        assertNull(vm.state.modal)
        vm.requestExclude("ardbeg")
        vm.confirmExclude("ardbeg")
        assertEquals(ReviewGroup.EXCLUDED, vm.group("ardbeg"))
        vm.editReviewedItem("ardbeg")
        assertEquals(ReviewGroup.READY, vm.group("ardbeg"))
    }

    @Test fun otherMenuNameCheck() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.OTHER_TYPO)
        assertEquals(listOf(ReviewIssue.NAME), PhotoReviewRules.problems(vm.item("gin")))
        vm.confirmName("gin")
        assertEquals(ReviewGroup.OTHER, vm.group("gin"))
    }

    @Test fun sourcePhotoOpensAndCloses() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.MERGED_LINES)
        vm.openSourcePhoto("glen12", 0)
        assertEquals(ReviewModal(ReviewModalType.SOURCE_PHOTO, "glen12", 0), vm.state.modal)
        vm.dismissModal()
        assertNull(vm.state.modal)
    }

    @Test fun editingFromTheFinalCheckClosesItAndOpensThatCard() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.READY)
        val id = PhotoReviewRules.stats(vm.state).ready.first().id
        vm.toggleReviewList()
        vm.requestPublish()
        assertEquals(ReviewModalType.PUBLISH, vm.state.modal?.type)

        vm.editFromFinalCheck(listOf(id))

        assertNull(vm.state.modal)
        assertTrue(vm.item(id).expanded)
        assertTrue(vm.state.reviewListExpanded)
    }

    @Test fun aBoardLineOfSeveralReviewLinesOpensEveryOneOfThem() = runTest(dispatcher) {
        val vm = vm(MockPhotoReviewScenario.READY)
        val stats = PhotoReviewRules.stats(vm.state)
        val ids = listOf(stats.ready.first().id, stats.other.first().id, "not-a-line")
        vm.toggleReviewList()
        vm.requestPublish()

        vm.editFromFinalCheck(ids)

        assertNull(vm.state.modal)
        assertTrue(ids.take(2).all { vm.item(it).expanded })
        assertTrue(vm.state.reviewListExpanded)
        // Nothing to open leaves the board as it is.
        vm.requestPublish()
        vm.editFromFinalCheck(listOf("not-a-line"))
        assertEquals(ReviewModalType.PUBLISH, vm.state.modal?.type)
    }

    @Test fun publishOnlyWhenReadyAndShowsSuccessBeforeLeaving() = runTest(dispatcher) {
        val blocked = vm()
        blocked.requestPublish()
        assertNull(blocked.state.modal)
        val repo = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val vm = vm(repository = repo)
        val events = vm.collectEvents(backgroundScope)
        vm.requestPublish()
        assertEquals(ReviewModalType.PUBLISH, vm.state.modal?.type)
        vm.confirmPublish()
        assertNotNull(repo.published)
        assertTrue(vm.publishOutcome.value is PublishOutcome.Success)
        assertFalse(PhotoReviewEvent.Leave in events)
        vm.leave()
        assertTrue(PhotoReviewEvent.Leave in events)
    }

    @Test fun autosaveConflictAutomaticallyLoadsLatestServerDraftWithoutToast() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
            var reads = 0
            var attemptedWrites = 0
            val repo = object : PhotoReviewRepository by base {
                override suspend fun loadReview(): PhotoReviewState {
                    reads++
                    val state = base.loadReview()
                    return if (reads == 1) state else state.copy(
                        items = state.items.map { if (it.id == "glen12")
                            it.copy(name = "다른 기기에서 고친 최신 이름") else it },
                    )
                }
                override suspend fun saveDraft(state: PhotoReviewState) {
                    attemptedWrites++
                    if (attemptedWrites == 1) throw ReviewDraftConflictException()
                }
            }
            val vm = PhotoReviewViewModel(repo)
            assertEquals(1, reads)
            vm.typeInlinePrice("glen12", "22000")
            assertEquals(2, reads)
            assertEquals(1, attemptedWrites)
            assertFalse(vm.draftConflictChoice.value)
            assertEquals("다른 기기에서 고친 최신 이름",
                vm.state.items.first { it.id == "glen12" }.name)
            assertNull(vm.draftProblem.value)
            assertTrue(vm.load.value is PhotoReviewLoad.Ready)
            assertFalse(vm.draftRetryable.value)
        }

    @Test fun oversizedDeviceOnlyDraftBlocksPublishButAllowsSafeLeave() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
            var savedLocally = false
            var attempted = 0
            val repo = object : PhotoReviewRepository by base {
                override fun hasPendingLocalDraft() = savedLocally
                override fun hasOversizedPendingDraft() = savedLocally
                override suspend fun saveDraft(state: PhotoReviewState) {
                    attempted++
                    savedLocally = true
                    throw ReviewDraftTooLargeLocalException()
                }
            }
            val vm = PhotoReviewViewModel(repo)
            val events = vm.collectEvents(backgroundScope)
            vm.typeInlinePrice("glen12", "9".repeat(270_000))
            assertEquals(1, attempted)
            assertFalse(vm.draftRetryable.value)
            assertTrue(vm.draftProblem.value.orEmpty().contains("256KB"))
            vm.requestPublish()
            assertNull(vm.publishOutcome.value)
            vm.retryDraftSave()
            assertEquals(1, attempted)
            vm.leave()
            assertEquals(2, attempted)
            assertTrue(PhotoReviewEvent.Leave in events)
        }

    @Test fun oversizedConflictedLocalDraftCanBeEditedWithoutAutomaticServerPut() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
            val originalLocal = base.loadReview().copy(items = base.loadReview().items.map {
                if (it.id == "glen12") it.copy(name = "기기에서 편집한 메뉴",
                    draftPriceText = "9".repeat(270_000)) else it
            })
            var localEditing = false
            var oversized = true
            var working: PhotoReviewState? = null
            var serverPuts = 0
            var explicitChoice = 0
            val repo = object : PhotoReviewRepository by base {
                override fun hasPendingDraftConflict() = true
                override fun hasPendingLocalDraft() = true
                override fun hasOversizedPendingDraft() = oversized
                override suspend fun startEditingLocalDraft(): PhotoReviewState {
                    localEditing = true
                    return originalLocal
                }
                override suspend fun saveDraft(state: PhotoReviewState) {
                    if (!localEditing) throw ReviewDraftConflictException()
                    working = state // The real repository writes to a separate AtomicFile.
                    oversized = state.items.first { it.id == "glen12" }.draftPriceText.length > 262_144
                    throw ReviewDraftLocalEditingException()
                }
                override suspend fun chooseLocalDraft() {
                    assertFalse("Only a reduced local working copy can be sent", oversized)
                    assertNotNull(working)
                    assertEquals("기기에서 편집한 메뉴",
                        working!!.items.first { it.id == "glen12" }.name)
                    serverPuts++
                    explicitChoice++
                }
            }
            val vm = PhotoReviewViewModel(repo)
            assertTrue(vm.draftConflictChoice.value)
            vm.editConflictedLocalDraft()
            assertTrue(vm.draftEditingLocal.value)
            assertTrue(vm.draftOversized.value)
            assertEquals("기기에서 편집한 메뉴",
                vm.state.items.first { it.id == "glen12" }.name)
            assertEquals(0, serverPuts)
            vm.typeInlinePrice("glen12", "19000")
            assertNotNull(working)
            assertFalse(vm.draftOversized.value)
            assertTrue(vm.draftConflictChoice.value)
            assertNotNull(vm.draftProblem.value)
            assertEquals(0, serverPuts)
            vm.resolveDraftConflict(useLocal = true)
            assertEquals(1, explicitChoice)
        }

    @Test fun confirmLocalConflictFlushesLastVisibleEditBeforeCasEvenWhenAutosaveIsQueued() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
            val firstSaveGate = CompletableDeferred<Unit>()
            var localEditing = false
            var saves = 0
            var workingCopy: PhotoReviewState? = null
            var appliedCopy: PhotoReviewState? = null
            var confirmed = 0
            val repo = object : PhotoReviewRepository by base {
                override fun hasPendingDraftConflict() = true
                override suspend fun startEditingLocalDraft(): PhotoReviewState {
                    localEditing = true
                    return base.loadReview()
                }
                override suspend fun saveDraft(state: PhotoReviewState) {
                    if (!localEditing) throw ReviewDraftConflictException()
                    saves++
                    if (saves == 1) firstSaveGate.await()
                    workingCopy = state
                    throw ReviewDraftLocalEditingException()
                }
                override suspend fun chooseLocalDraft() {
                    confirmed++
                    appliedCopy = workingCopy
                }
            }
            val vm = PhotoReviewViewModel(repo)
            vm.editConflictedLocalDraft()
            assertTrue(vm.draftEditingLocal.value)

            vm.typeInlinePrice("glen12", "21000")
            assertEquals(1, saves) // first save suspended under draftSaveMutex
            vm.typeInlinePrice("glen12", "22000") // queued, not yet persisted
            vm.resolveDraftConflict(useLocal = true)
            assertEquals(0, confirmed)
            // The confirmed snapshot is frozen while its working file flushes.
            vm.typeInlinePrice("glen12", "33000")
            assertEquals("22000",
                vm.state.items.first { it.id == "glen12" }.draftPriceText)
            firstSaveGate.complete(Unit)
            assertEquals(1, confirmed)
            assertEquals(2, saves) // stale queued save was skipped, final edit flushed
            assertEquals("22000",
                appliedCopy!!.items.first { it.id == "glen12" }.draftPriceText)
        }

    @Test fun leavingDuringLocalDraftCasCannotOverwriteChosenDeviceSnapshot() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
            val casStarted = CompletableDeferred<Unit>()
            val releaseCas = CompletableDeferred<Unit>()
            var conflict = true
            var writes = 0
            val repo = object : PhotoReviewRepository by base {
                override fun hasPendingDraftConflict() = conflict
                override suspend fun chooseLocalDraft() {
                    casStarted.complete(Unit)
                    releaseCas.await()
                    conflict = false
                }
                override suspend fun saveDraft(state: PhotoReviewState) {
                    writes++
                }
            }
            val vm = PhotoReviewViewModel(repo)
            val events = vm.collectEvents(backgroundScope)
            assertTrue(vm.draftConflictChoice.value)
            vm.resolveDraftConflict(useLocal = true)
            casStarted.await()
            assertTrue(vm.draftResolving.value)
            vm.leave()
            // The stale remote-preview screen must not be saved or exited
            // while explicit "use device draft" is committing its CAS.
            assertEquals(0, writes)
            assertFalse(PhotoReviewEvent.Leave in events)
            releaseCas.complete(Unit)
            assertFalse(vm.draftResolving.value)
            assertFalse(vm.draftConflictChoice.value)
            assertFalse(PhotoReviewEvent.Leave in events)
        }

    @Test fun failedWorkingCopyFlushNeverReachesExplicitCas() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var writes = 0
        var casCalls = 0
        val repo = object : PhotoReviewRepository by base {
            override fun hasPendingDraftConflict() = true
            override suspend fun startEditingLocalDraft() = base.loadReview()
            override suspend fun saveDraft(state: PhotoReviewState) {
                writes++
                if (writes == 1) throw ReviewDraftLocalEditingException()
                throw IllegalStateException("기기 저장 공간에 오류가 있어요.")
            }
            override suspend fun chooseLocalDraft() { casCalls++ }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.editConflictedLocalDraft()
        vm.typeInlinePrice("glen12", "20000")
        assertEquals(1, writes)
        vm.resolveDraftConflict(useLocal = true)
        assertEquals(2, writes)
        assertEquals(0, casCalls)
        assertTrue(vm.draftConflictChoice.value)
        assertEquals("초안 선택에 실패했어요. 최신 서버 검수를 확인해 주세요.", vm.draftProblem.value)
    }

    @Test fun pendingConflictBlocksSavesUntilOwnerExplicitlyChoosesServer() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var unresolved = true
        var attempts = 0
        var choices = 0
        val repo = object : PhotoReviewRepository by base {
            override fun hasPendingDraftConflict() = unresolved
            override suspend fun saveDraft(state: PhotoReviewState) {
                attempts++
                if (unresolved) throw ReviewDraftConflictException()
            }
            override suspend fun chooseServerDraft() {
                choices++
                unresolved = false
            }
        }
        val vm = PhotoReviewViewModel(repo)
        assertTrue(vm.draftConflictChoice.value)
        assertNotNull(vm.draftProblem.value)
        assertFalse(vm.draftRetryable.value)
        vm.typeInlinePrice("glen12", "21000")
        assertEquals(1, attempts)
        assertTrue(vm.draftConflictChoice.value)
        vm.resolveDraftConflict(useLocal = false)
        assertEquals(1, choices)
        assertFalse(vm.draftConflictChoice.value)
        assertNull(vm.draftProblem.value)
        vm.typeInlinePrice("glen12", "22000")
        assertEquals(2, attempts)
    }

    @Test fun explicitLocalOverwriteConflictStaysBlockedUntilCasSucceeds() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var unresolved = true
        var calls = 0
        val repo = object : PhotoReviewRepository by base {
            override fun hasPendingDraftConflict() = unresolved
            override suspend fun chooseLocalDraft() {
                calls++
                if (calls == 1) throw ReviewDraftConflictException()
                unresolved = false
            }
        }
        val vm = PhotoReviewViewModel(repo)
        assertTrue(vm.draftConflictChoice.value)
        vm.resolveDraftConflict(useLocal = true)
        assertEquals(1, calls)
        assertTrue(vm.draftConflictChoice.value)
        assertNotNull(vm.draftProblem.value)
        vm.resolveDraftConflict(useLocal = true)
        assertEquals(2, calls)
        assertFalse(vm.draftConflictChoice.value)
        assertNull(vm.draftProblem.value)
    }

    @Test fun transientDraftFailureShowsExistingRetryPageAndReloadRestoresDraft() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var attempts = 0
        var pending = false
        var deviceDraft: PhotoReviewState? = null
        val repo = object : PhotoReviewRepository by base {
            override fun hasPendingLocalDraft(): Boolean = pending
            override suspend fun checkpointDraft(state: PhotoReviewState) {
                deviceDraft = state
            }
            override suspend fun loadReview(): PhotoReviewState = deviceDraft ?: base.loadReview()
            override suspend fun saveDraft(state: PhotoReviewState) {
                attempts++
                pending = true
                if (attempts == 1) throw BottleMapApiException(
                    code = "NETWORK_ERROR", message = "offline")
                pending = false
            }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.typeInlinePrice("glen12", "21000")
        assertEquals(1, attempts)
        assertTrue(vm.load.value is PhotoReviewLoad.Error)
        assertTrue(vm.draftRetryable.value)
        assertTrue(vm.draftProblem.value.orEmpty().contains("이 기기에는 저장"))
        vm.reload() // Existing error-screen Retry button, not a hidden footer method.
        assertEquals(2, attempts)
        assertTrue(vm.load.value is PhotoReviewLoad.Ready)
        assertFalse(vm.draftRetryable.value)
        assertNull(vm.draftProblem.value)
        assertEquals(deviceDraft, vm.state)
    }

    @Test fun locallyRestoredDraftSynchronizesAutomaticallyOnEntry() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var pending = true
        var saveCalls = 0
        val repo = object : PhotoReviewRepository by base {
            override fun hasPendingLocalDraft() = pending
            override suspend fun saveDraft(state: PhotoReviewState) {
                saveCalls++
                pending = false
            }
        }
        val vm = PhotoReviewViewModel(repo)
        assertTrue(vm.load.value is PhotoReviewLoad.Ready)
        assertEquals(1, saveCalls)
        assertFalse(vm.draftRetryable.value)
        assertNull(vm.draftProblem.value)
    }

    @Test fun networkFailureOnBackLeavesWithDurableLocalDraft() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var checkpointed = false
        val repo = object : PhotoReviewRepository by base {
            override suspend fun checkpointDraft(state: PhotoReviewState) {
                checkpointed = true
            }
            override fun hasPendingLocalDraft() = checkpointed
            override suspend fun saveDraft(state: PhotoReviewState) {
                throw BottleMapApiException(
                    code = "NETWORK_ERROR", message = "offline")
            }
        }
        val vm = PhotoReviewViewModel(repo)
        val events = vm.collectEvents(backgroundScope)
        vm.leave()
        assertTrue(checkpointed)
        assertTrue(PhotoReviewEvent.Leave in events)
    }

    @Test fun laterLeavesWithoutPublishingAndKeepsTheDraft() = runTest(dispatcher) {
        val repo = MockPhotoReviewRepository()
        val vm = vm(repository = repo)
        vm.choosePrice("glendronach", PriceChoice.OLD)
        val first = vm.events.first().let { it }
        assertEquals(PhotoReviewEvent.Toast("확인 완료"), first)
        vm.leave()
        assertNull(repo.published)
        assertEquals(PriceChoice.OLD, repo.savedDraft?.items?.first { it.id == "glendronach" }?.priceChoice)
        assertEquals(PriceChoice.OLD, PhotoReviewViewModel(repo).item("glendronach").priceChoice)
    }
    @Test fun finalPublishUsesExplicitCasFlushAndBlocksOnRemoteConflict() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var flushes = 0
        var submissions = 0
        val repository = object : PhotoReviewRepository by base {
            override suspend fun flushBeforePublish(state: PhotoReviewState) {
                flushes++
                throw ReviewDraftConflictException()
            }
            override suspend fun publish(state: PhotoReviewState) {
                submissions++
            }
        }
        val viewModel = PhotoReviewViewModel(repository)
        viewModel.requestPublish()
        viewModel.confirmPublish()
        assertEquals(1, flushes)
        assertEquals(0, submissions)
        assertNull(viewModel.publishOutcome.value)
        assertTrue(viewModel.load.value is PhotoReviewLoad.Ready)
        // Draft-only CAS mismatch automatically reloads the server editor;
        // it never opens a conflict result/choice UI.
    }

    @Test fun doublePublishTapSubmitsExactlyOnceAndDisablesWhileSaving() = runTest(dispatcher) {
        val gate = CompletableDeferred<Unit>()
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var submits = 0
        val source = object : PhotoReviewRepository by base {
            override suspend fun publish(state: PhotoReviewState) {
                submits++
                gate.await()
            }
        }
        val vm = PhotoReviewViewModel(source)
        vm.requestPublish()
        vm.confirmPublish()
        vm.confirmPublish()
        assertEquals(1, submits)
        assertTrue(vm.publishing.value)
        vm.dismissModal()
        assertNull(vm.state.modal)
        assertTrue(vm.publishOutcome.value is PublishOutcome.Submitting)
        gate.complete(Unit)
        assertFalse(vm.publishing.value)
    }

    @Test fun networkFailureChecksSameImportBeforeRetrying() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var attempts = 0
        var published = false
        val source = object : PhotoReviewRepository by base {
            override suspend fun publish(state: PhotoReviewState) {
                attempts++
                if (attempts == 1) throw BottleMapApiException(
                    code = "NETWORK_ERROR", message = "offline")
                published = true
            }
            override suspend fun checkPublishedStatus(): Boolean = published
        }
        val vm = PhotoReviewViewModel(source)
        vm.requestPublish()
        vm.confirmPublish()
        assertFalse(vm.publishing.value)
        assertEquals(PublishFailure.NETWORK,
            (vm.publishOutcome.value as PublishOutcome.Failed).reason)
        vm.requestPublish()
        vm.confirmPublish()
        assertEquals(1, attempts) // no second POST without a GET
        vm.checkPublishStatus(retryWhenReady = true)
        assertEquals(2, attempts)
        assertTrue(vm.publishOutcome.value is PublishOutcome.Success)
    }

    @Test fun unknownResultNeverSubmitsTwiceWithoutStatusConfirmation() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var attempts = 0
        val source = object : PhotoReviewRepository by base {
            override suspend fun publish(state: PhotoReviewState) {
                attempts++
                throw BottleMapApiException(httpStatus = 500, code = "HTTP_500", message = "error")
            }
            override suspend fun checkPublishedStatus(): Boolean? = null
        }
        val vm = PhotoReviewViewModel(source)
        vm.requestPublish()
        vm.confirmPublish()
        assertEquals(PublishFailure.SERVER,
            (vm.publishOutcome.value as PublishOutcome.Failed).reason)
        vm.checkPublishStatus()
        assertEquals(PublishFailure.UNKNOWN,
            (vm.publishOutcome.value as PublishOutcome.Failed).reason)
        assertEquals(1, attempts)
        vm.returnToReview()
        assertEquals(1, attempts)
        assertTrue(vm.publishOutcome.value is PublishOutcome.Failed)
    }

    @Test fun appliedStatusReturnsSuccessWithoutNewPost() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var attempts = 0
        val source = object : PhotoReviewRepository by base {
            override suspend fun publish(state: PhotoReviewState) {
                attempts++
                throw BottleMapApiException(httpStatus = 500, code = "HTTP_500", message = "error")
            }
            override suspend fun checkPublishedStatus(): Boolean = true
        }
        val vm = PhotoReviewViewModel(source)
        vm.requestPublish()
        vm.confirmPublish()
        vm.checkPublishStatus()
        assertTrue(vm.publishOutcome.value is PublishOutcome.Success)
        assertNull((vm.publishOutcome.value as PublishOutcome.Success).confirmedAddedCount)
        assertEquals(1, attempts)
    }

    @Test fun successfulPublishOnlyDisplaysAddedCountWhenServerConfirmed() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
            val noResponseCount = object : PhotoReviewRepository by base {
                override suspend fun publish(state: PhotoReviewState) = Unit
                override fun publishedAddedCount(): Int? = null
            }
            val vm = PhotoReviewViewModel(noResponseCount)
            vm.requestPublish()
            vm.confirmPublish()
            assertNull((vm.publishOutcome.value as PublishOutcome.Success).confirmedAddedCount)

            val acknowledged = object : PhotoReviewRepository by base {
                override suspend fun publish(state: PhotoReviewState) = Unit
                override fun publishedAddedCount(): Int? = 4
            }
            val withServerResult = PhotoReviewViewModel(acknowledged)
            withServerResult.requestPublish()
            withServerResult.confirmPublish()
            assertEquals(4,
                (withServerResult.publishOutcome.value as PublishOutcome.Success)
                    .confirmedAddedCount)
        }

    @Test fun authAndConflictFailuresPreserveReviewState() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val source = object : PhotoReviewRepository by base {
            override suspend fun publish(state: PhotoReviewState) {
                throw BottleMapApiException(httpStatus = 401, code = "HTTP_401", message = "auth")
            }
        }
        val vm = PhotoReviewViewModel(source)
        val before = vm.state.items
        vm.requestPublish()
        vm.confirmPublish()
        assertEquals(PublishFailure.AUTH,
            (vm.publishOutcome.value as PublishOutcome.Failed).reason)
        vm.returnToReview()
        assertNull(vm.publishOutcome.value)
        assertEquals(before, vm.state.items)
        assertEquals(PublishFailure.CONFLICT, classifyPublishFailure(
            BottleMapApiException(httpStatus = 409, code = "VERSION_CONFLICT", message = "conflict")))
    }

    @Test fun failedRematchDoesNotClearExistingProductLink() = runTest(dispatcher) {
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.LINKED_NAME)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun exactMatches(name: String): List<CatalogProduct> =
                error("offline")
        }
        val vm = PhotoReviewViewModel(repo)
        val beforeId = vm.item("glen12").linkedProductId
        vm.editDetailName("glen12")
        vm.typeDetailName("glen12", "다른 이름")
        vm.saveDetailName("glen12")
        assertEquals(beforeId, vm.item("glen12").linkedProductId)
        assertTrue(vm.item("glen12").detailNameEditing)
        assertEquals("다른 이름", vm.item("glen12").detailNameDraft)
    }

    @Test fun restoredAppliedImportIsNotADeadEndError() = runTest(dispatcher) {
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun loadReview(): PhotoReviewState =
                throw ReviewAlreadyAppliedException()
        }
        val vm = PhotoReviewViewModel(repo)
        assertEquals(PhotoReviewLoad.Applied, vm.load.value)
    }

    @Test fun ownerCanSplitFalsePositiveGroupingWithoutLosingRawLines() = runTest(dispatcher) {
        val original = ReviewOption(30.0, 12000.0, sourceOptionId = "ocr-main")
        val master = ReviewItem(id = "main-line", name = "위스키 12년",
            price = 15000.0, volume = 30.0,
            primarySourceOptionId = "ocr-main",
            linkedProductId = "shared",
            mergeSources = listOf(MergedLine(1, "위스키 15년",
                "위스키 15년 60ml", emptyList(), sourceItemId = "child-line")),
            preMergeOptions = listOf(original),
            options = listOf(ReviewOption(60.0, 22000.0)),
            required = true)
        val child = ReviewItem(id = "child-line", name = "위스키 15년",
            price = 22000.0, volume = 60.0, linkedProductId = "shared",
            excluded = true, required = false, mergedInto = "main-line")
        val fake = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val repo = object : PhotoReviewRepository by fake {
            override suspend fun loadReview(): PhotoReviewState =
                PhotoReviewState(items = listOf(master, child))
        }
        val vm = PhotoReviewViewModel(repo)
        assertEquals(1, PhotoReviewRules.stats(vm.state).ready.size)
        vm.splitMerged("main-line")
        assertEquals(2, vm.state.items.count { it.mergedInto == null })
        assertTrue(vm.state.items.all { !it.excluded && it.manuallySplitGroup })
        assertEquals(12000.0, vm.item("main-line").price,0.0)
        assertEquals("ocr-main", vm.item("main-line").primarySourceOptionId)
        assertTrue(vm.item("main-line").options.isEmpty())
        assertEquals(60.0, vm.item("child-line").volume,0.0)
        assertTrue(PhotoReviewRules.stats(vm.state).canPublish) // §8.12 merges distinct servings
    }

    @Test fun latestDeviceCheckpointIsWrittenBeforeSlowFirstServerSaveFinishes() =
        runTest(dispatcher) {
            val serverBlocked = CompletableDeferred<Unit>()
            val serverStarted = CompletableDeferred<Unit>()
            val local = mutableListOf<String>()
            var saves = 0
            val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
            val repo = object : PhotoReviewRepository by mock {
                override suspend fun checkpointDraft(state: PhotoReviewState) {
                    local += state.items.first { it.id == "glen15" }.draftPriceText
                }
                override suspend fun saveDraft(state: PhotoReviewState) {
                    saves++
                    if (saves == 1) {
                        serverStarted.complete(Unit)
                        serverBlocked.await()
                    }
                }
            }
            val vm = PhotoReviewViewModel(repo)
            vm.typeInlinePrice("glen15", "12000")
            serverStarted.await()
            vm.typeInlinePrice("glen15", "24000")
            assertEquals("24000", local.last())
            assertEquals(1, saves) // the prior remote PUT is still in flight
            serverBlocked.complete(Unit)
            assertEquals("24000", vm.state.items.first { it.id == "glen15" }.draftPriceText)
        }

    @Test fun failedDeviceCheckpointNeverStartsRemotePutOrLeavesScreen() =
        runTest(dispatcher) {
            var serverCalls = 0
            val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
            val repo = object : PhotoReviewRepository by mock {
                override suspend fun checkpointDraft(state: PhotoReviewState) {
                    error("device full")
                }
                override suspend fun saveDraft(state: PhotoReviewState) {
                    serverCalls++
                }
            }
            val vm = PhotoReviewViewModel(repo)
            val events = vm.collectEvents(backgroundScope)
            vm.typeInlinePrice("glen15", "24000")
            vm.leave()
            assertEquals(0, serverCalls)
            assertFalse(PhotoReviewEvent.Leave in events)
            assertTrue(PhotoReviewEvent.Toast("기기 검수 초안 저장에 실패했어요.") in events)
            assertFalse(PhotoReviewEvent.Toast("device full") in events)
        }

    @Test fun leaveWaitsForLastDraftEvenWhenAnEarlierSaveIsSlow() = runTest(dispatcher) {
        val firstSave = CompletableDeferred<Unit>()
        val snapshots = mutableListOf<PhotoReviewState>()
        var writes = 0
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun saveDraft(state: PhotoReviewState) {
                writes++
                if (writes == 1) firstSave.await()
                snapshots += state
            }
        }
        val vm = PhotoReviewViewModel(repo)
        val events = vm.collectEvents(backgroundScope)
        vm.typeInlinePrice("glen15", "12000")
        vm.typeInlinePrice("glen15", "24000")
        vm.leave()
        assertFalse(PhotoReviewEvent.Leave in events)
        firstSave.complete(Unit)
        assertTrue(PhotoReviewEvent.Leave in events)
        assertEquals("24000", snapshots.last().items.first { it.id == "glen15" }.draftPriceText)
        assertEquals("24000", vm.state.items.first { it.id == "glen15" }.draftPriceText)
    }

    @Test fun failedFinalDraftSavePreventsSilentExit() = runTest(dispatcher) {
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun saveDraft(state: PhotoReviewState) {
                error("out of space")
            }
        }
        val vm = PhotoReviewViewModel(repo)
        val events = vm.collectEvents(backgroundScope)
        vm.leave()
        assertFalse(PhotoReviewEvent.Leave in events)
        assertTrue(PhotoReviewEvent.Toast("검수 초안 저장에 실패했어요.") in events)
        assertFalse(PhotoReviewEvent.Toast("out of space") in events)
    }


    @Test fun latestNameEditWinsWhenOldCatalogRequestFinishesLast() = runTest(dispatcher) {
        val first = CompletableDeferred<List<CatalogProduct>>()
        val second = CompletableDeferred<List<CatalogProduct>>()
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun exactMatches(name: String): List<CatalogProduct> =
                when (name) {
                    "첫 번째 이름" -> first.await()
                    "두 번째 이름" -> second.await()
                    else -> emptyList()
                }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.editDetailName("glen12")
        vm.typeDetailName("glen12", "첫 번째 이름")
        vm.saveDetailName("glen12")
        vm.typeDetailName("glen12", "두 번째 이름")
        vm.saveDetailName("glen12")
        second.complete(emptyList())
        first.complete(listOf(CatalogProduct("wrong-product", "첫 번째 이름")))
        assertEquals("두 번째 이름", vm.item("glen12").name)
        assertFalse(vm.item("glen12").linkedProductId == "wrong-product")
    }

    @Test fun staleReviewVersionTriggersReloadAndPreservesErrorExplanation() = runTest(dispatcher) {
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var loads = 0
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun loadReview(): PhotoReviewState {
                loads++
                return mock.loadReview()
            }
            override suspend fun publish(state: PhotoReviewState) {
                throw BottleMapApiException(httpStatus = 409,
                    code = "REVIEW_OUTDATED", message = "REVIEW_OUTDATED")
            }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.requestPublish()
        vm.confirmPublish()
        assertEquals(PublishFailure.CONFLICT,
            (vm.publishOutcome.value as PublishOutcome.Failed).reason)
        vm.returnToReview()
        assertEquals(2, loads)
        assertNull(vm.publishOutcome.value)
        assertTrue(vm.load.value is PhotoReviewLoad.Ready)
        assertEquals(PublishFailure.CONFLICT,
            classifyPublishFailure(IllegalArgumentException("REVIEW_OUTDATED")))
    }

    @Test fun publishValidationFailureRetainsTheActionableMessage() = runTest(dispatcher) {
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun publish(state: PhotoReviewState) {
                throw BottleMapApiException(httpStatus = 422,
                    code = "VALIDATION_FAILED", message = "검수 옵션 오류")
            }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.requestPublish()
        vm.confirmPublish()
        val result = vm.publishOutcome.value as PublishOutcome.Failed
        assertEquals(PublishFailure.VALIDATION, result.reason)
        assertEquals("입력한 내용을 확인한 뒤 다시 시도해 주세요.", result.detail)
    }

    @Test fun queuedDraftWritesCannotSaveOldReviewUnderReloadedVersion() = runTest(dispatcher) {
        val firstSaveStarted = CompletableDeferred<Unit>()
        val unblockFirstSave = CompletableDeferred<Unit>()
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var loads = 0
        var writes = 0
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun loadReview(): PhotoReviewState {
                loads++
                return mock.loadReview()
            }
            override suspend fun saveDraft(state: PhotoReviewState) {
                writes++
                if (writes == 1) {
                    firstSaveStarted.complete(Unit)
                    unblockFirstSave.await()
                }
                assertEquals("No stale draft may commit after reloading new version", 1, loads)
            }
            override suspend fun flushBeforePublish(state: PhotoReviewState) = saveDraft(state)
            override suspend fun publish(state: PhotoReviewState) {
                throw ReviewVersionConflictException()
            }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.requestPublish()
        firstSaveStarted.await()
        vm.confirmPublish()
        // The final CAS save is now serialized BEFORE publishing. A conflicting
        // publish cannot run while a prior autosave is still suspended.
        assertTrue(vm.publishOutcome.value is PublishOutcome.Submitting)
        unblockFirstSave.complete(Unit)
        assertEquals(PublishFailure.CONFLICT,
            (vm.publishOutcome.value as PublishOutcome.Failed).reason)
        vm.returnToReview()
        assertEquals(2,loads)
        assertEquals(2,writes) // first autosave + final CAS; modal-close save skipped
        assertTrue(vm.load.value is PhotoReviewLoad.Ready)
    }

    @Test fun typedPreflightReviewVersionConflictIsNotValidation() {
        assertEquals(PublishFailure.CONFLICT,
            classifyPublishFailure(ReviewVersionConflictException()))
    }


    @Test fun correctedUnlinkedWhiskyNameRebindsSavedPriceBeforePublish() = runTest(dispatcher) {
        val initial = ReviewItem(
            id = "renamed-whisky", name = "OCR 잘못된 이름",
            type = ReviewItemType.WHISKY, linkedProductId = null,
            match = ReviewMatch.NEW, newConfirmed = true, nameSaved = true,
            primaryOptionLabel = "잔", volume = 30.0, price = 14000.0,
        )
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun loadReview() = PhotoReviewState(items = listOf(initial))
            override suspend fun exactMatches(name: String) = emptyList<CatalogProduct>()
            override fun existingUnlinkedServingPrices(name: String) =
                if (name == "글렌피딕 12년") listOf(ReviewPriceCandidate(
                    servingKey = "ml:30", volumeMl = 30, label = "잔",
                    priceKrw = 12000, existing = true,
                )) else emptyList()
        }
        val vm = PhotoReviewViewModel(repo)
        vm.editDetailName("renamed-whisky")
        vm.typeDetailName("renamed-whisky", "글렌피딕 12년")
        vm.saveDetailName("renamed-whisky")
        assertEquals("글렌피딕 12년", vm.item("renamed-whisky").name)
        assertEquals(setOf("ml:30"), PhotoReviewRules.pendingPriceServings(
            vm.item("renamed-whisky")))
        assertEquals(setOf(12000, 14000), PhotoReviewRules.priceCandidatesForServing(
            vm.item("renamed-whisky"), "ml:30").map { it.priceKrw }.toSet())
        vm.chooseServingPrice("renamed-whisky", "ml:30", 12000)
        assertTrue(PhotoReviewRules.pendingPriceServings(vm.item("renamed-whisky")).isEmpty())
        assertEquals(12000.0, vm.item("renamed-whisky").price, 0.0)
    }

    @Test fun correctedOtherNameAlsoRebindsSavedPriceWithoutCatalogSearch() = runTest(dispatcher) {
        val initial = ReviewItem(id = "renamed-other", name = "콜라 OCR",
            type = ReviewItemType.OTHER, linkedProductId = null,
            primaryOptionLabel = "잔", volume = 30.0, price = 14000.0,
        )
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun loadReview() = PhotoReviewState(items = listOf(initial))
            override fun existingUnlinkedServingPrices(name: String) =
                if (name == "콜라") listOf(ReviewPriceCandidate(
                    servingKey = "ml:30", volumeMl = 30, label = "잔",
                    priceKrw = 12000, existing = true,
                )) else emptyList()
        }
        val vm = PhotoReviewViewModel(repo)
        vm.editDetailName("renamed-other")
        vm.typeDetailName("renamed-other", "콜라")
        vm.saveDetailName("renamed-other")
        assertTrue(ReviewIssue.PRICE_CHOICE in PhotoReviewRules.problems(
            vm.item("renamed-other")))
        assertFalse(PhotoReviewRules.stats(vm.state).canPublish)
        vm.chooseServingPrice("renamed-other", "ml:30", 12000)
        assertFalse(ReviewIssue.PRICE_CHOICE in PhotoReviewRules.problems(
            vm.item("renamed-other")))
    }

    @Test fun renamedUnlinkedMenuDiscardsSavedCandidatesOfPreviousName() = runTest(dispatcher) {
        val initial = ReviewItem(id = "row", name = "구 메뉴",
            type = ReviewItemType.OTHER, linkedProductId = null,
            volume = 30.0, price = 14000.0,
            priceCandidates = listOf(
                ReviewPriceCandidate("ml:30", volumeMl = 30, priceKrw = 12000, existing = true),
                ReviewPriceCandidate("ml:30", volumeMl = 30, priceKrw = 14000),
            ),
        )
        val mock = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by mock {
            override suspend fun loadReview() = PhotoReviewState(items = listOf(initial))
        }
        val vm = PhotoReviewViewModel(repo)
        vm.editDetailName("row")
        vm.typeDetailName("row", "새 메뉴")
        vm.saveDetailName("row")
        assertTrue(vm.item("row").priceCandidates.none { it.existing })
        assertTrue(PhotoReviewRules.pendingPriceServings(vm.item("row")).isEmpty())
    }



    @Test fun staleCatalogSearchResponseCannotReplaceNewerQueryOrSelection() = runTest(dispatcher) {
        val requestA = CompletableDeferred<List<CatalogProduct>>()
        val requestB = CompletableDeferred<List<CatalogProduct>>()
        val source = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by source {
            override suspend fun searchCatalog(query: String): List<CatalogProduct> =
                when (query) {
                    "A" -> requestA.await()
                    "B" -> requestB.await()
                    else -> emptyList()
                }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.startCatalogSearch("hakushu")
        vm.typeCatalogQuery("hakushu", "A")
        vm.searchCatalog("hakushu")
        vm.typeCatalogQuery("hakushu", "B")
        vm.searchCatalog("hakushu")
        requestB.complete(listOf(CatalogProduct("new-b", "위스키 B")))
        requestA.complete(listOf(CatalogProduct("stale-a", "위스키 A")))
        assertEquals("B", vm.item("hakushu").searchDraft)
        assertEquals(listOf("new-b"),
            vm.item("hakushu").searchResults?.map { it.productId })
        vm.selectSearchResult("hakushu", "stale-a")
        assertNull(vm.item("hakushu").selectedSearchId)
        vm.selectSearchResult("hakushu", "new-b")
        assertEquals("new-b", vm.item("hakushu").selectedSearchId)
    }

    @Test fun inactiveCatalogProductIsVisibleButCannotBeConfirmed() = runTest(dispatcher) {
        val source = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
        val repo = object : PhotoReviewRepository by source {
            override suspend fun searchCatalog(query: String) =
                listOf(CatalogProduct("inactive-p", "비활성 위스키", isActive = false))
        }
        val vm = PhotoReviewViewModel(repo)
        vm.startCatalogSearch("hakushu")
        vm.typeCatalogQuery("hakushu", "비활성")
        vm.searchCatalog("hakushu")
        assertEquals(false, vm.item("hakushu").searchResults?.single()?.isActive)
        vm.selectSearchResult("hakushu", "inactive-p")
        assertNull(vm.item("hakushu").selectedSearchId)
        vm.confirmSelectedSearch("hakushu")
        assertFalse(vm.item("hakushu").linkedProductId == "inactive-p")
    }


    @Test fun reclassifyingLinkedWhiskyToOtherRechecksSavedUnlinkedDiscountPrice() = runTest(dispatcher) {
        val original = ReviewItem(
            id = "item", name = "바 메뉴 1", type = ReviewItemType.WHISKY,
            linkedProductId = "whisky-p", linkedProductName = "위스키 P",
            volume = 30.0, price = 15000.0, primaryOptionLabel = "잔",
        )
        val fake = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val repo = object : PhotoReviewRepository by fake {
            override suspend fun loadReview() = PhotoReviewState(items = listOf(original))
            override fun existingUnlinkedServingPrices(name: String) =
                listOf(ReviewPriceCandidate(
                    servingKey = "ml:30", volumeMl = 30, label = "샷",
                    priceKrw = 12000, existing = true,
                ))
        }
        val vm = PhotoReviewViewModel(repo)
        vm.reclassify("item")
        val other = vm.item("item")
        assertEquals(ReviewItemType.OTHER, other.type)
        assertNull(other.linkedProductId)
        assertEquals(30.0, other.volume, 0.0)
        assertEquals(setOf("ml:30"), PhotoReviewRules.pendingPriceServings(other))
        assertFalse(PhotoReviewRules.stats(vm.state).canPublish)
        vm.chooseServingPrice("item", "ml:30", 12000)
        assertTrue(PhotoReviewRules.pendingPriceServings(vm.item("item")).isEmpty())
        vm.reclassify("item")
        assertEquals("whisky-p", vm.item("item").linkedProductId)
        assertTrue(vm.item("item").priceCandidates.none { it.existing })
    }


    @Test fun splitUnlinkedGroupKeepsMastersExistingPriceConflict() = runTest(dispatcher) {
        val master = ReviewItem(
            id = "master", name = "글렌피딕 12년",
            type = ReviewItemType.WHISKY,
            match = ReviewMatch.NEW, newConfirmed = true, nameSaved = true,
            price = 15000.0, volume = 30.0,
            preMergeOptions = listOf(ReviewOption(
                30.0, 15000.0, sourceOptionId = "ocr-main", label = "잔")),
            mergeSources = listOf(MergedLine(
                1, "다른 메뉴", "다른 메뉴 60ml", emptyList(), sourceItemId = "child")),
            options = listOf(ReviewOption(60.0, 20000.0)),
            priceCandidates = listOf(ReviewPriceCandidate(
                "ml:30", 30, label = "잔", priceKrw = 15000, sourceItemId = "master")),
        )
        val child = ReviewItem(id = "child", name = "다른 메뉴",
            price = 20000.0, volume = 60.0, excluded = true,
            mergedInto = "master", match = ReviewMatch.NEW,
            newConfirmed = true, nameSaved = true)
        val fake = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val repo = object : PhotoReviewRepository by fake {
            override suspend fun loadReview() =
                PhotoReviewState(items = listOf(master, child))
            override fun existingUnlinkedServingPrices(name: String) =
                if (name == "글렌피딕 12년") listOf(
                    ReviewPriceCandidate("ml:30", 30, label = "샷",
                        priceKrw = 12000, existing = true))
                else emptyList()
        }
        val vm = PhotoReviewViewModel(repo)
        vm.splitMerged("master")
        assertEquals(2, vm.state.items.count { it.mergedInto == null })
        assertEquals(setOf("ml:30"),
            PhotoReviewRules.pendingPriceServings(vm.item("master")))
        assertEquals(setOf(12000, 15000),
            PhotoReviewRules.priceCandidatesForServing(vm.item("master"), "ml:30")
                .map { it.priceKrw }.toSet())
        assertTrue(vm.item("child").priceCandidates.none { it.existing })
        assertFalse(PhotoReviewRules.stats(vm.state).canPublish)
    }


    @Test fun serverDraftVersionConflictPreventsFinalPublish() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var writes = 0
        var publishes = 0
        val repo = object : PhotoReviewRepository by base {
            override suspend fun saveDraft(state: PhotoReviewState) {
                writes++
                if (writes >= 2) throw ReviewDraftConflictException()
            }
            override suspend fun flushBeforePublish(state: PhotoReviewState) =
                saveDraft(state) // Test double must intercept the final CAS path.
            override suspend fun publish(state: PhotoReviewState) { publishes++ }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.requestPublish() // first save succeeds
        vm.confirmPublish() // final pre-submit CAS detects remote conflict
        assertEquals(0, publishes)
        assertNull(vm.publishOutcome.value)
        assertTrue(vm.load.value is PhotoReviewLoad.Ready)
        assertTrue(writes >= 2)
    }

    @Test fun pendingDefaultPourWriteBlocksPublishAndUsesLatestServingSize() = runTest(dispatcher) {
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val held = CompletableDeferred<Unit>()
        var published: PhotoReviewState? = null
        val repo = object : PhotoReviewRepository by base {
            override suspend fun saveDefaultPour(ml: Int) {
                held.await()
                base.saveDefaultPour(ml)
            }
            override suspend fun publish(state: PhotoReviewState) { published = state }
        }
        val vm = PhotoReviewViewModel(repo)
        vm.saveDefaultPour("60")
        assertTrue(vm.savingDefaultPour.value)
        vm.requestPublish()
        assertNull(vm.state.modal)
        held.complete(Unit)
        assertFalse(vm.savingDefaultPour.value)
        assertEquals(60.0, vm.state.defaultPour, 0.0)
        vm.requestPublish()
        assertEquals(ReviewModalType.PUBLISH, vm.state.modal?.type)
        vm.confirmPublish()
        assertEquals(60.0, published?.defaultPour ?: -1.0, 0.0)
    }

    @Test fun uatReviewBackLeavesWhenCasConflictsButDeviceBackupIsSafe() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
            var checkpointed = false
            var remoteWrites = 0
            val repo = object : PhotoReviewRepository by base {
                override suspend fun checkpointDraft(state: PhotoReviewState) {
                    checkpointed = true
                }
                override fun hasPendingLocalDraft(): Boolean = checkpointed
                override suspend fun saveDraft(state: PhotoReviewState) {
                    remoteWrites++
                    throw ReviewDraftConflictException()
                }
            }
            val vm = PhotoReviewViewModel(repo)
            val events = vm.collectEvents(backgroundScope)
            vm.leave()
            assertTrue(checkpointed)
            assertEquals(1, remoteWrites)
            assertTrue(PhotoReviewEvent.Leave in events)
            assertFalse(vm.draftRetryable.value)
        }

    @Test fun uatReviewBackStillBlocksWhenCasConflictHasNoDeviceBackup() =
        runTest(dispatcher) {
            val base = MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC)
            val repo = object : PhotoReviewRepository by base {
                override suspend fun checkpointDraft(state: PhotoReviewState) = Unit
                override fun hasPendingLocalDraft(): Boolean = false
                override suspend fun saveDraft(state: PhotoReviewState) {
                    throw ReviewDraftConflictException()
                }
            }
            val vm = PhotoReviewViewModel(repo)
            val events = vm.collectEvents(backgroundScope)
            vm.leave()
            assertFalse(PhotoReviewEvent.Leave in events)
        }

    @Test fun finalServerResultControlsNewWhiskyNoticeInsteadOfLocalReviewDecision() = runTest(dispatcher) {
        val base=MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        for(serverHasNewWhisky in listOf(false,true)) {
            val repository=object:PhotoReviewRepository by base {
                override suspend fun publish(state:PhotoReviewState)=Unit
                override fun hasNewWhiskyAfterPublish(mockDecision:Boolean)=serverHasNewWhisky
            }
            val subject=PhotoReviewViewModel(repository)
            subject.requestPublish()
            subject.confirmPublish()
            assertEquals(serverHasNewWhisky,
                (subject.publishOutcome.value as PublishOutcome.Success).newWhisky)
        }
    }
}

