package com.zerotoone.bottlemap.ux

import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.core.app.ActivityOptionsCompat
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertContentDescriptionContains
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import org.junit.Assert.assertNull
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasText
import com.zerotoone.bottlemap.data.CustomerDiscoverySource
import com.zerotoone.bottlemap.data.MapBounds
import com.zerotoone.bottlemap.data.MapPlace
import com.zerotoone.bottlemap.data.MapPlaceSearchSource
import com.zerotoone.bottlemap.data.owner.InMemoryMockOwnerStateStore
import com.zerotoone.bottlemap.data.owner.LocalOwnerMockRepository
import com.zerotoone.bottlemap.data.owner.MockOwnerLoadState
import com.zerotoone.bottlemap.data.owner.MockOwnerSnapshot
import com.zerotoone.bottlemap.data.owner.MockApplicationStatus
import com.zerotoone.bottlemap.data.owner.MockApplicationKind
import com.zerotoone.bottlemap.data.owner.MockOwnerApplication
import com.zerotoone.bottlemap.data.owner.MockPhoto
import com.zerotoone.bottlemap.data.owner.MockPhotoKind
import com.zerotoone.bottlemap.data.owner.MockRegistrationDraft
import com.zerotoone.bottlemap.ui.owner.ownerBusinessVerificationKey
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewScenario
import com.zerotoone.bottlemap.navigation.BottleMapNavHost
import com.zerotoone.bottlemap.navigation.BottomTabs
import com.zerotoone.bottlemap.navigation.MainTab
import com.zerotoone.bottlemap.network.PopularProductDto
import com.zerotoone.bottlemap.network.PopularProductsResponseDto
import com.zerotoone.bottlemap.network.SearchBarsResponseDto
import com.zerotoone.bottlemap.ui.auth.LoginErrorScreen
import com.zerotoone.bottlemap.ui.auth.FirstLaunchConsentDialog
import com.zerotoone.bottlemap.ui.auth.SharedPrefsFirstLaunchStore
import com.zerotoone.bottlemap.ui.auth.WelcomeScreen
import com.zerotoone.bottlemap.ui.customer.CustomerP18Home
import com.zerotoone.bottlemap.ui.customer.BarDetailUiModel
import com.zerotoone.bottlemap.ui.customer.BarMenuItemUiModel
import com.zerotoone.bottlemap.ui.customer.CustomerP18BarDetail
import com.zerotoone.bottlemap.ui.customer.CustomerP18Explore
import com.zerotoone.bottlemap.ui.customer.MapPlaceSearchViewModel
import com.zerotoone.bottlemap.ui.customer.MapViewport
import com.zerotoone.bottlemap.ui.customer.P18DefaultMapCenter
import com.zerotoone.bottlemap.ui.customer.P18ExploreViewModel
import com.zerotoone.bottlemap.ui.customer.P18_WHISKY_SHELF_SIZE
import com.zerotoone.bottlemap.ui.customer.P18PopularViewModel
import com.zerotoone.bottlemap.ui.customer.p18FirstPinZoom
import com.zerotoone.bottlemap.ui.customer.rememberP18Search
import com.zerotoone.bottlemap.ui.owner.OwnerMockViewModel
import com.zerotoone.bottlemap.ui.owner.OwnerOnboardingScreen
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewLoad
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewRules
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewScreen
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewViewModel
import com.zerotoone.bottlemap.ui.owner.review.ReviewGroup
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import org.junit.Assert.assertFalse
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** Compose behaviour of the v18 screens (Robolectric, so it runs with the unit tests). */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], qualifiers = "w390dp-h2600dp-xhdpi")
class UxV18ComposeTest {
    @get:Rule val rule = createComposeRule()

    private fun review(scenario: MockPhotoReviewScenario = MockPhotoReviewScenario.BASIC,
        repo: MockPhotoReviewRepository = MockPhotoReviewRepository(scenario), onLeave: () -> Unit = {}): PhotoReviewViewModel {
        val vm = PhotoReviewViewModel(repo)
        rule.setContent { BottleMapTheme { PhotoReviewScreen(vm, onLeave = onLeave) } }
        rule.waitForIdle()
        return vm
    }

    private fun PhotoReviewViewModel.group(id: String): ReviewGroup {
        val s = (load.value as PhotoReviewLoad.Ready).review
        return PhotoReviewRules.displayGroup(s, s.items.first { it.id == id })
    }

    @Test fun mapExplainsHiddenPinsOnlyBelowTheDotThreshold() {
        val explore = P18ExploreViewModel({ UxBaseline.mapBars })
        val search = MapPlaceSearchViewModel(object : MapPlaceSearchSource {
            override suspend fun search(query: String): List<MapPlace> = emptyList()
        })
        val firstDot = p18FirstPinZoom(selected = false)
        rule.setContent {
            BottleMapTheme {
                CustomerP18Explore(onBack = {}, onOpenBar = {}, viewModel = explore, searchViewModel = search)
            }
        }

        val hint = rule.onNodeWithText("지도를 확대하면 매장이 보여요")
        hint.assertDoesNotExist()
        rule.runOnIdle { explore.rememberCamera(P18DefaultMapCenter, firstDot - 1) }
        hint.assertIsDisplayed()
        rule.runOnIdle { explore.rememberCamera(P18DefaultMapCenter, firstDot) }
        hint.assertDoesNotExist()
        rule.runOnIdle { explore.rememberCamera(P18DefaultMapCenter, firstDot - 1) }
        hint.assertIsDisplayed()
        rule.onNodeWithText("역 · 매장 이름 · 주소").performClick()
        hint.assertDoesNotExist()
        rule.onNodeWithTag("customer-back").performClick()
        hint.assertIsDisplayed()
        rule.runOnIdle { explore.onViewport(MapViewport(MapBounds(35.0, 129.0, 35.2, 129.2))) }
        rule.onNodeWithText("이 지역에는 아직 등록된 매장이 없어요").assertIsDisplayed()
        hint.assertDoesNotExist()
    }

    @Test fun emptyOwnerDashboardStartsAndExitsRegistrationWithOneTapPerScreen() {
        val repo = LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot()))
        // Exercise the server-backed entry policy while keeping the data local.
        val owner = OwnerMockViewModel(repo, businessVerificationFixture = { _, _, _ -> "matched" })
        var exits = 0
        rule.setContent {
            BottleMapTheme {
                Box(Modifier.size(width = 390.dp, height = 500.dp)) {
                    OwnerOnboardingScreen(owner, onBack = { exits++ }, onManagerPreview = {})
                }
            }
        }

        val start = rule.onNodeWithText("시작하기")
        val pinnedPosition = start.assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        rule.onNodeWithText("미리 준비해 주세요").performScrollTo().assertIsDisplayed()
        assertEquals(pinnedPosition, start.fetchSemanticsNode().boundsInRoot)

        start.performClick()
        rule.onNodeWithText("사진으로 채우기").assertIsDisplayed()
        rule.onNodeWithText("직접 입력하기").assertIsDisplayed()
        start.assertDoesNotExist()

        rule.onNodeWithTag("registration-back").performClick()
        start.assertIsDisplayed()
        rule.onNodeWithTag("customer-back").performClick()
        rule.runOnIdle { assertEquals(1, exits) }
    }

    @Test fun registrationNextAdvancesPastEachManualBusinessStep() {
        val owner = OwnerMockViewModel(
            LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot())),
        )
        rule.setContent {
            BottleMapTheme {
                OwnerOnboardingScreen(owner, onBack = {}, onManagerPreview = {}, startRegistration = true)
            }
        }

        rule.onNodeWithText("시작하기").performClick()
        rule.onNodeWithText("직접 입력하기").performClick()
        rule.onNodeWithTag("registration-business-number").performTextInput("1234567891")
        rule.onNodeWithText("다음").performClick()
        rule.onNodeWithTag("registration-representative").performTextInput("김민준")
        // The same bottom button must act for the step now on screen, not the first one.
        rule.onNodeWithText("다음").performClick()
        rule.onNodeWithTag("registration-opening-date").assertExists()
    }

    private fun resumedAtStorePhone(verifiedKey: (MockRegistrationDraft) -> String?): MockRegistrationDraft {
        val draft = MockRegistrationDraft(
            businessNumberDigits = "1234567891", representativeName = "김민준",
            openingDateIso = "2019-05-14", proposedBarName = "이어 쓰는 매장",
            proposedBarAddress = "서울특별시 관악구 봉천로12길 8", storePhone = "025551234",
            contactPhone = "01012345678", resumePageKey = "BARPHONE",
            applicantGallery = listOf(MockPhoto("cover", "content://mock/cover", MockPhotoKind.BAR_GALLERY)),
            initialMenuPhotos = listOf(MockPhoto("menu", "content://mock/menu", MockPhotoKind.MENU_CAPTURE)),
        )
        return draft.copy(verifiedBusinessKey = verifiedKey(draft))
    }

    private fun answerPhoneLaterOn(draft: MockRegistrationDraft) {
        val owner = OwnerMockViewModel(
            LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot(registrationDraft = draft))),
            businessVerificationFixture = { _, _, _ -> "matched" },
        )
        rule.setContent {
            BottleMapTheme {
                OwnerOnboardingScreen(owner, onBack = {}, onManagerPreview = {}, startRegistration = true)
            }
        }
        rule.onNodeWithText("매장 전화번호를", substring = true).assertExists()
        rule.onNodeWithTag("registration-primary").performClick()
        rule.onNodeWithTag("registration-phone-later").performClick()
        rule.waitForIdle()
    }

    @Test fun aResumedDraftWithItsCheckedBusinessFieldsReachesReview() {
        answerPhoneLaterOn(resumedAtStorePhone { ownerBusinessVerificationKey(it) })
        rule.onNodeWithText("이렇게\n신청할게요").assertExists()
    }

    @Test fun readingACertificateWhosePhotoIsGoneAsksForItAgainInsteadOfExampleValues() {
        val owner = OwnerMockViewModel(
            LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot())),
            businessVerificationFixture = { _, _, _ -> "matched" },
        )
        // The picker returns a photo, then the draft loses it, as when the app was closed
        // while reading and the in-memory draft came back without it.
        val registry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(
                requestCode: Int, contract: ActivityResultContract<I, O>, input: I,
                options: ActivityOptionsCompat?,
            ) {
                dispatchResult(requestCode, Uri.parse("content://fixture/business-certificate"))
                val draft = (owner.state.value as MockOwnerLoadState.Ready).snapshot.registrationDraft!!
                owner.saveRegistrationDraft(draft.copy(certificatePhoto = null))
            }
        }
        val picker = object : ActivityResultRegistryOwner { override val activityResultRegistry = registry }
        rule.setContent {
            BottleMapTheme {
                CompositionLocalProvider(LocalActivityResultRegistryOwner provides picker) {
                    OwnerOnboardingScreen(owner, onBack = {}, onManagerPreview = {}, startRegistration = true)
                }
            }
        }
        rule.onNodeWithText("시작하기").performClick()
        rule.onNodeWithText("사진으로 채우기").performClick()
        rule.onNodeWithText("앨범에서 고르기").performClick()
        rule.waitForIdle()

        rule.onNodeWithText("사업자등록증 사진을 다시 골라 주세요", substring = true).assertExists()
        rule.onNodeWithText("직접 입력하기").assertExists()
        rule.runOnIdle {
            val draft = (owner.state.value as MockOwnerLoadState.Ready).snapshot.registrationDraft!!
            assertEquals("", draft.businessNumberDigits)
            assertEquals("", draft.representativeName)
            assertEquals("", draft.proposedBarName)
        }
    }

    @Test fun reviewTellsThatAPhoneKeptPrivateIsNotShownToCustomers() {
        // The store phone is the applicant's own number, so both rows are affected.
        answerPhoneLaterOn(resumedAtStorePhone { ownerBusinessVerificationKey(it) }
            .copy(storePhone = "01012345678", storePhoneMatchesContact = true))
        rule.onNodeWithText("이렇게\n신청할게요").assertExists()
        rule.onNodeWithText("손님에게 보이지 않아요").assertExists()
        rule.onNodeWithText("손님에게 보여요").assertDoesNotExist()
        rule.onNodeWithText("운영팀 연락용").assertExists()
        rule.onNodeWithText("손님에게도 공개", substring = true).assertDoesNotExist()
    }

    @Test fun reviewTellsThatAnAgreedPhoneIsShownToCustomers() {
        val owner = OwnerMockViewModel(
            LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot(
                registrationDraft = resumedAtStorePhone { ownerBusinessVerificationKey(it) }
                    .copy(storePhone = "01012345678", storePhoneMatchesContact = true),
            ))),
            businessVerificationFixture = { _, _, _ -> "matched" },
        )
        rule.setContent {
            BottleMapTheme {
                OwnerOnboardingScreen(owner, onBack = {}, onManagerPreview = {}, startRegistration = true)
            }
        }
        rule.onNodeWithTag("registration-primary").performClick()
        rule.onNodeWithTag("registration-phone-agree").performClick()

        rule.onNodeWithText("이렇게\n신청할게요").assertExists()
        rule.onNodeWithText("손님에게 보여요").assertExists()
        rule.onNodeWithText("운영팀 연락 · 손님에게도 공개").assertExists()
    }

    @Test fun aResumedDraftWhoseBusinessFieldsChangedAfterTheCheckIsCheckedAgain() {
        answerPhoneLaterOn(resumedAtStorePhone { ownerBusinessVerificationKey(it.copy(representativeName = "이전 이름")) })
        rule.onNodeWithText("이 정보로\n확인할게요").assertExists()
        rule.onNodeWithText("이렇게\n신청할게요").assertDoesNotExist()
    }

    @Test fun anAbandonedNewBarDraftLeavesThePendingApplicationOnTheDashboard() {
        val pending = MockOwnerApplication("pending-1", MockApplicationKind.NEW_BAR,
            MockApplicationStatus.PENDING, "심사 중인 매장")
        val owner = OwnerMockViewModel(
            LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot(
                applications = listOf(pending),
                registrationDraft = MockRegistrationDraft(resumePageKey = "METHOD"),
            ))),
            businessVerificationFixture = { _, _, _ -> "matched" },
        )
        rule.setContent {
            BottleMapTheme { OwnerOnboardingScreen(owner, onBack = {}, onManagerPreview = {}) }
        }

        rule.onNodeWithText("심사 중인 매장").assertExists()
        rule.onNodeWithText("1/4 사업자 정보").assertDoesNotExist()
        // The dashboard's new-bar action picks the draft up where it was left.
        rule.onNodeWithTag("registration-dashboard-add").performScrollTo().performClick()
        rule.onNodeWithText("1/4 사업자 정보").assertExists()
    }

    @Test fun resumingFromTheDashboardNeverShowsAGuessedCheckResult() {
        // Saved on the result page (say after the daily limit) with its fields' key kept.
        val draft = resumedAtStorePhone { ownerBusinessVerificationKey(it) }
            .copy(resumePageKey = "VERIFIED")
        val pending = MockOwnerApplication("pending-1", MockApplicationKind.NEW_BAR,
            MockApplicationStatus.PENDING, "심사 중인 매장")
        val owner = OwnerMockViewModel(
            LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot(
                applications = listOf(pending), registrationDraft = draft,
            ))),
            businessVerificationFixture = { _, _, _ -> "matched" },
        )
        rule.setContent {
            BottleMapTheme { OwnerOnboardingScreen(owner, onBack = {}, onManagerPreview = {}) }
        }

        rule.onNodeWithTag("registration-dashboard-add").performScrollTo().performClick()
        rule.onNodeWithText("이 정보로\n확인할게요").assertExists()
    }

    @Test fun welcomeButtonsReportEachChoice() {
        val calls = mutableListOf<String>()
        val confirmed = mutableStateOf(false)
        rule.setContent { BottleMapTheme {
            WelcomeScreen({ calls += "guest" }, { calls += "google" }, { calls += "owner" },
                ageConfirmed = confirmed.value,
                onAgeConfirmed = { usage -> assertFalse(usage); confirmed.value = true; true },
                onCloseApp = { calls += "close" })
        } }
        rule.onNodeWithTag("first-launch-consent").assertIsDisplayed()
        rule.onNodeWithTag("welcome-usage-consent").assertIsNotEnabled()
        rule.onNodeWithTag("first-launch-privacy").assertIsDisplayed()
        rule.onNodeWithTag("welcome-google").assertDoesNotExist()
        rule.onNodeWithTag("welcome-guest").assertDoesNotExist()
        rule.onNodeWithTag("welcome-owner").assertDoesNotExist()
        rule.onNodeWithTag("welcome-close-app").performClick()
        assertFalse(confirmed.value)
        rule.onNodeWithTag("welcome-age-confirmation").performClick()
        rule.onNodeWithTag("first-launch-consent").assertDoesNotExist()
        rule.onNodeWithText("Find the bottle first,\nthen the bar.").assertIsDisplayed()
        rule.onNodeWithTag("welcome-pin").assertIsDisplayed()
        rule.onNodeWithText("사장님이신가요?").assertIsDisplayed()
        rule.onNodeWithText("매장 등록하기").assertIsDisplayed()
        rule.onNodeWithText("BottleMap").assertDoesNotExist()
        rule.onNodeWithText("마시고 싶은 위스키, 어디에서 만날까요?").assertDoesNotExist()
        val first = rule.onNodeWithTag("welcome-google").fetchSemanticsNode().boundsInRoot
        val second = rule.onNodeWithTag("welcome-guest").fetchSemanticsNode().boundsInRoot
        assertTrue("Google must be above guest in v20", first.bottom < second.top)
        rule.onNodeWithTag("welcome-google").performClick()
        rule.onNodeWithTag("welcome-guest").performClick()
        rule.onNodeWithTag("welcome-owner").performClick()
        assertEquals(listOf("close", "google", "guest", "owner"), calls)
    }

    @Test fun firstLaunchSubmitsOptionalUsageOnlyWithAgeConfirmation() {
        val choices = mutableListOf<Boolean>()
        rule.setContent { BottleMapTheme {
            FirstLaunchConsentDialog(canSendUsageRecords = true, onConfirm = { choices += it; false },
                onCloseApp = {}, onOpenPolicy = {})
        } }
        rule.onNodeWithTag("welcome-age-confirmation").performClick()
        rule.onNodeWithText("설정을 저장하지 못했어요. 다시 시도해 주세요.").assertIsDisplayed()
        rule.onNodeWithTag("welcome-usage-consent").performClick()
        assertEquals(listOf(false), choices)
        rule.onNodeWithTag("welcome-age-confirmation").performClick()
        assertEquals(listOf(false, true), choices)
    }

    @Test fun longPopularProductNameUsesOneLineAndKeepsTheFullSemanticsText() {
        val name = "더 글렌리벳 파운더스 리저브 스페셜 에디션"
        val source = object : CustomerDiscoverySource {
            override suspend fun popularProducts(limit: Int) = PopularProductsResponseDto(
                listOf(PopularProductDto("whisky", name, "Glenlivet", barCount = 7)))
            override suspend fun searchProduct(query: String?, productId: String?, source: String): SearchBarsResponseDto =
                error("Home must not search by itself")
        }
        val popularViewModel = P18PopularViewModel(source)
        rule.setContent { BottleMapTheme {
            CustomerP18Home(onSearch = { _, _ -> }, onPopular = {}, onAccount = null,
                onMap = {}, popularViewModel = popularViewModel)
        } }
        val layouts = mutableListOf<TextLayoutResult>()
        rule.onNodeWithText(name, useUnmergedTree = true)
            .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
        val layout = layouts.single()
        assertEquals(1, layout.lineCount)
        assertEquals(1, layout.layoutInput.maxLines)
        assertEquals(TextOverflow.Ellipsis, layout.layoutInput.overflow)
    }

    @Test fun clearingRecentSearchesHidesExamplesUntilHomeIsReentered() {
        val context = RuntimeEnvironment.getApplication()
        SharedPrefsFirstLaunchStore(context).apply { confirmAge(); markDone() }
        rememberP18Search(context, "저장된 검색어")
        rule.setContent { BottleMapTheme { BottleMapNavHost() } }

        val recents = rule.onNodeWithText("최근 검색")
        val examples = rule.onNodeWithText("이렇게 찾아보세요")
        recents.assertIsDisplayed()
        rule.onNodeWithText("모두 지우기").performClick()
        recents.assertDoesNotExist()
        examples.assertDoesNotExist()

        rule.onNodeWithTag("customer-search-field").performTextReplacement("목록을 갱신")
        examples.assertDoesNotExist()
        rule.onNodeWithTag("bottom-tab-account").performClick()
        rule.onNodeWithTag("bottom-tab-search").performClick()
        recents.assertDoesNotExist()
        examples.assertIsDisplayed()
    }

    @Test fun openingWelcomeRegistrationDoesNotStartGoogleAndCancelReturnsToWelcome() {
        val context = RuntimeEnvironment.getApplication()
        SharedPrefsFirstLaunchStore(context).confirmAge()
        rule.setContent { BottleMapTheme { BottleMapNavHost() } }

        rule.onNodeWithTag("welcome-owner").performClick()
        rule.onNodeWithText("매장을 등록하려면 Google로 로그인해 주세요.").assertIsDisplayed()
        rule.onNodeWithTag("customer-google-button").assertIsEnabled()
        rule.onNodeWithText("취소").performClick()
        rule.onNodeWithTag("welcome-screen").assertIsDisplayed()
        rule.onNodeWithTag("welcome-guest").assertIsEnabled()
    }

    @Test fun longShelfUsesACompactPositionAndSharesItsQueryWithTheList() {
        val pageCount = 9
        val last = P18_WHISKY_SHELF_SIZE * (pageCount - 1) + 1
        val items = (1..last).map { index ->
            val name = if (index <= P18_WHISKY_SHELF_SIZE + 1) "묶음 위스키 $index" else "테스트 위스키 $index"
            BarMenuItemUiModel(menuBoardEntryId = "entry-$index", productId = "product-$index",
                menuDisplayName = name, options = emptyList(),
                menuCategory = "whisky", soldOut = index == last)
        }
        val bar = BarDetailUiModel(barId = "test-bar", name = "테스트 바", address = "서울",
            phone = null, latitude = null, longitude = null, publishedAtText = null, items = items)
        rule.setContent { BottleMapTheme {
            CustomerP18BarDetail(bar = bar, empty = null, onBack = {}, highlightProductId = "product-$last")
        } }

        rule.onNodeWithContentDescription("선반 $pageCount / $pageCount").assertIsDisplayed()
        rule.onNodeWithText("$pageCount / $pageCount").assertIsDisplayed()
        val search = rule.onNodeWithTag("customer-search-field")
        search.performTextReplacement("묶음")
        rule.onNodeWithContentDescription("선반 1 / 2").assertIsDisplayed()
        rule.onNodeWithText("1 / 2").assertIsDisplayed()
        search.performTextReplacement("테스트 위스키 $last")
        rule.onNodeWithContentDescription("테스트 위스키 $last, 품절, 찾은 메뉴").assertIsDisplayed()
        rule.onNodeWithTag("customer-shelf-position").assertDoesNotExist()

        rule.onNodeWithTag("customer-menu-mode-list").performClick()
        val inMenuList = hasAnyAncestor(hasTestTag("customer-menu-list"))
        rule.onNode(hasText("테스트 위스키 $last") and inMenuList).assertIsDisplayed()
        rule.onNode(hasText("묶음 위스키 1") and inMenuList).assertDoesNotExist()
        rule.onNodeWithTag("customer-menu-mode-shelf").performClick()
        search.performTextReplacement("")
        rule.onNodeWithContentDescription("선반 $pageCount / $pageCount").assertIsDisplayed()
    }

    @Test fun loginErrorOffersRetryAndGuest() {
        val calls = mutableListOf<String>()
        rule.setContent {
            BottleMapTheme { LoginErrorScreen("Google 로그인에 실패했어요.", { calls += "back" }, { calls += "retry" }, { calls += "guest" }) }
        }
        rule.onNodeWithText("Google 로그인에 실패했어요.").assertIsDisplayed()
        rule.onNodeWithTag("login-error-retry").performClick()
        rule.onNodeWithTag("login-error-guest").performClick()
        assertEquals(listOf("retry", "guest"), calls)
    }

    @Test fun bottomTabsShowTwoTabsAndSelect() {
        var selected = MainTab.SEARCH
        rule.setContent { BottleMapTheme { BottomTabs(selected) { selected = it } } }
        rule.onNodeWithText("검색").assertIsDisplayed()
        rule.onNodeWithText("내 정보").assertIsDisplayed()
        rule.onNodeWithTag("bottom-tab-search").assertIsSelected()
        rule.onNodeWithTag("bottom-tab-account").assertIsNotSelected().performClick()
        assertEquals(MainTab.ACCOUNT, selected)
    }

    @Test fun v20ReviewHasBackOnlyToolbarStepperAndHeader() {
        review()
        rule.onNodeWithTag("review-steps").assertIsDisplayed()
        val inStepper = hasAnyAncestor(hasTestTag("review-steps"))
        listOf("사진 올리기", "읽기", "검수", "최종 확인", "더하기").forEach { label ->
            val layouts = mutableListOf<TextLayoutResult>()
            rule.onNode(hasText(label) and inStepper).assertIsDisplayed()
                .performSemanticsAction(SemanticsActions.GetTextLayoutResult) { it(layouts) }
            assertEquals(TextAlign.Center, layouts.single().layoutInput.style.textAlign)
        }
        rule.onNodeWithText("메뉴 검수").assertIsDisplayed()
    }

    @Test fun cardsStartFoldedAndOpenOnlyByToggle() {
        review()
        rule.onNodeWithTag("review-details-glen15").assertDoesNotExist()
        rule.onNodeWithTag("review-toggle-glen15").performClick()
        rule.onNodeWithTag("review-details-glen15").assertIsDisplayed()
        rule.onNodeWithText("접기").assertIsDisplayed()
    }

    @Test fun choosingPriceKeepsTheCardInTheReviewList() {
        val vm = review()
        rule.onNodeWithTag("review-price-photo-glendronach").performClick()
        rule.waitForIdle()
        assertEquals(ReviewGroup.READY, vm.group("glendronach"))
        rule.onNodeWithTag("review-status-glendronach").assertTextContains("확인 완료")
    }

    @Test fun candidateConfirmNeedsASelection() {
        val vm = review()
        rule.onNodeWithTag("review-candidate-confirm-arran").assertIsNotEnabled()
        assertEquals(ReviewGroup.PENDING, vm.group("arran"))
        rule.onNodeWithTag("review-candidate-arran-arran-port").performClick()
        rule.onNodeWithTag("review-candidate-confirm-arran").performClick()
        rule.waitForIdle()
        assertEquals(ReviewGroup.READY, vm.group("arran"))
        rule.onNodeWithTag("review-status-arran").assertTextContains("확인 완료 · 아란 포트 캐스크")
        rule.onNodeWithTag("review-edit-arran").performClick()
        assertEquals(ReviewGroup.PENDING, vm.group("arran"))
        rule.onNodeWithTag("review-candidate-arran-arran-port")
            .assertContentDescriptionContains("선택됨", substring = true)
        rule.onNodeWithTag("review-candidate-confirm-arran").assertIsEnabled().performClick()
        rule.onNodeWithTag("review-status-arran").assertExists()
    }

    @Test fun newMenuCanBeConfirmedAndReopened() {
        val vm = review()
        val list = rule.onNodeWithTag("photo-review-list")
        list.performScrollToNode(hasTestTag("review-new-bookers-first"))
        rule.onNodeWithTag("review-new-bookers-first").performClick()
        assertEquals(ReviewGroup.READY, vm.group("bookers"))
        list.performScrollToNode(hasTestTag("review-edit-bookers"))
        rule.onNodeWithTag("review-edit-bookers").performClick()
        assertEquals(ReviewGroup.PENDING, vm.group("bookers"))
        rule.onNodeWithTag("review-new-bookers-first").assertExists()
    }

    @Test fun catalogSearchAndRegisterNew() {
        val vm = review(MockPhotoReviewScenario.CATALOG_EMPTY)
        rule.onNodeWithText("검색된 위스키가 없어요.").assertIsDisplayed()
        rule.onNodeWithTag("review-register-new-hakushu").performClick()
        rule.onNodeWithTag("review-name-input-hakushu").assertIsDisplayed()
        rule.onNodeWithTag("review-name-save-hakushu").performClick()
        rule.waitForIdle()
        assertEquals(ReviewGroup.READY, vm.group("hakushu"))
    }

    @Test fun missingWhiskyPriceIsEnteredInTheExpandedOption() {
        val vm = review()
        rule.onNodeWithTag("review-serving-edit-glen15").performClick()
        rule.onNodeWithTag("review-price-glen15-main").performTextReplacement("16,000")
        rule.onNodeWithTag("review-price-glen15-main").performImeAction()
        rule.waitForIdle()
        assertEquals(ReviewGroup.READY, vm.group("glen15"))
    }

    @Test
    @Config(qualifiers = "w390dp-h650dp-xhdpi")
    fun newWhiskyOptionScrollsIntoViewAndBothPricesReachFinalCheck() {
        review(MockPhotoReviewScenario.READY)
        val list = rule.onNodeWithTag("photo-review-list")
        val finalCheck = rule.onNodeWithTag("review-publish")
        list.performScrollToNode(hasTestTag("review-publish"))
        finalCheck.performClick()
        rule.onNodeWithTag("final-check-line-glendronach").performClick()
        val addOption = "review-add-option-glendronach"
        list.performScrollToNode(hasTestTag(addOption))
        rule.onNodeWithTag(addOption).performClick()

        val newVolume = rule.onNodeWithTag("review-volume-glendronach-0")
        val newPrice = rule.onNodeWithTag("review-price-glendronach-0")
        newVolume.assertIsDisplayed()
        newPrice.assertIsDisplayed()
        assertTrue(newPrice.getUnclippedBoundsInRoot().bottom <= list.getUnclippedBoundsInRoot().bottom)
        newVolume.performTextReplacement("60")
        newPrice.performTextReplacement("22000")
        rule.onNodeWithTag("review-price-save-glendronach").assertDoesNotExist()
        rule.onNodeWithTag("review-volume-save-glendronach").assertDoesNotExist()

        list.performScrollToNode(hasTestTag("review-publish"))
        finalCheck.assertTextContains("확인 완료").performClick()
        val menuLine = hasAnyAncestor(hasTestTag("final-check-line-glendronach"))
        rule.onNode(hasText("15,000") and menuLine, useUnmergedTree = true).assertExists()
        rule.onNode(hasText("22,000") and menuLine, useUnmergedTree = true).assertExists()
    }

    @Test fun photoModalClosesWithX() {
        review()
        rule.onNodeWithTag("review-source-glen15").performClick()
        rule.onNodeWithTag("review-photo-modal").assertIsDisplayed()
        rule.onNodeWithText("3번째 장 1번째 줄", useUnmergedTree = true)
        rule.onNodeWithTag("review-photo-close").performClick()
        rule.onNodeWithTag("review-photo-modal").assertDoesNotExist()
    }

    @Test fun excludeAsksFirstAndCanBeUndone() {
        val vm = review()
        val list = rule.onNodeWithTag("photo-review-list")
        list.performScrollToNode(hasTestTag("review-toggle-arran"))
        rule.onNodeWithTag("review-toggle-arran").performClick()
        list.performScrollToNode(hasTestTag("review-exclude-arran"))
        rule.onNodeWithTag("review-exclude-arran").performClick()
        rule.onNodeWithText("기존에 등록된 메뉴는 삭제하지 않아요.").assertIsDisplayed()
        rule.onNodeWithTag("review-exclude-sheet-confirm").performClick()
        rule.waitForIdle()
        assertEquals(ReviewGroup.EXCLUDED, vm.group("arran"))
        list.performScrollToNode(hasTestTag("review-edit-arran"))
        rule.onNodeWithTag("review-status-arran").assertTextContains("게시 제외")
        rule.onNodeWithTag("review-edit-arran").performClick()
        rule.waitForIdle()
        assertEquals(ReviewGroup.PENDING, vm.group("arran"))
        rule.onNodeWithTag("review-candidate-confirm-arran").assertExists()
    }

    @Test fun reclassifiedCardStaysInPlaceAndOtherMenusUseTheFinalCheck() {
        val vm = review()
        val list = rule.onNodeWithTag("photo-review-list")
        list.performScrollToNode(hasTestTag("review-toggle-arran"))
        rule.onNodeWithTag("review-toggle-arran").performClick()
        list.performScrollToNode(hasTestTag("review-reclassify-arran"))
        rule.onNodeWithTag("review-reclassify-arran").performClick()
        assertEquals(ReviewGroup.OTHER, vm.group("arran"))
        list.performScrollToNode(hasTestTag("review-edit-arran"))
        rule.onNodeWithTag("review-status-arran").assertTextContains("그 외 메뉴 · 게시 예정")
        rule.onNodeWithTag("review-group-ready").assertDoesNotExist()
        rule.onNodeWithTag("review-group-other").assertDoesNotExist()
        rule.onNodeWithTag("review-item-gin").assertDoesNotExist()
        rule.onNodeWithTag("review-edit-arran").performClick()
        assertEquals(ReviewGroup.PENDING, vm.group("arran"))
    }

    @Test fun publishIsBlockedUntilEverythingIsChecked() {
        val vm = review()
        rule.onNodeWithTag("photo-review-list").performScrollToNode(hasTestTag("review-publish"))
        rule.onNodeWithText("검수 0/5 완료").assertIsDisplayed()
        // Scrolling the publish action into view may clip the preceding helper
        // text with the new v20 stepper height; assert content, not viewport.
        rule.onNodeWithText("확인이 필요한 메뉴 5개를 먼저 검수해 주세요.").assertExists()
        rule.onNodeWithTag("review-publish").performClick()
        assertTrue((vm.load.value as PhotoReviewLoad.Ready).review.modal == null)
    }

    @Test fun missingDefaultPourExplainsWhyPublishIsBlocked() {
        val vm = review(MockPhotoReviewScenario.NO_DEFAULT)
        rule.onNodeWithTag("review-default-pour-panel").assertIsDisplayed()
        rule.onNodeWithTag("photo-review-list").performScrollToNode(hasTestTag("review-publish"))
        rule.onNodeWithText("매장 기본 잔 용량을 입력해주세요.").assertIsDisplayed()
        rule.onNodeWithTag("review-default-pour-input").performTextReplacement("45")
        rule.onNodeWithTag("review-default-pour-save").performClick()
        rule.onNodeWithTag("review-default-pour-panel").assertDoesNotExist()
        val state = (vm.load.value as PhotoReviewLoad.Ready).review
        assertEquals(45.0, state.items.single { it.id == "glen12" }.volume, 0.0)
    }

    @Test fun finalCheckShowsTheMenuBoardAndALineGoesBackToItsCard() {
        val repo = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        review(repo = repo)
        rule.onNodeWithTag("photo-review-list").performScrollToNode(hasTestTag("review-publish"))
        rule.onNodeWithText("모두 확인했어요.").assertExists()
        rule.onNodeWithTag("review-jump-publish").assertDoesNotExist()
        rule.onNodeWithTag("review-publish").assertTextContains("확인 완료").performClick()
        rule.onNodeWithTag("final-check-page").assertTextContains("메뉴판 사진 1")
        rule.onNodeWithText("메뉴를 누르면 수정할 수 있어요.").assertIsDisplayed()
        rule.onNodeWithTag("final-check-legend").assertDoesNotExist()
        rule.onNodeWithTag("review-publish-sheet-confirm").assertTextContains("게시하기", substring = true)

        rule.onNodeWithTag("final-check-line-gin").performClick()
        rule.waitForIdle()

        // Nothing was published; the board is closed and the review list is back.
        rule.onNodeWithTag("review-publish-sheet").assertDoesNotExist()
        rule.onNodeWithTag("review-publish-result").assertDoesNotExist()
        assertNull(repo.published)
    }

    @Test fun publishConfirmShowsResultBeforeMenuManagement() {
        val repo = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        var left = false
        review(repo = repo, onLeave = { left = true })
        rule.onNodeWithTag("photo-review-list").performScrollToNode(hasTestTag("review-publish"))
        rule.onNodeWithTag("review-publish").performClick()
        // The publish step is the final check board (시안 12), not a count-only sheet.
        rule.onNodeWithTag("final-check-title").assertIsDisplayed()
        rule.onNodeWithTag("final-check-page").assertIsDisplayed()
        rule.onNodeWithText("연결 없이 등록할 메뉴", substring = true).assertDoesNotExist()
        rule.onNodeWithText("게시 후 운영자 확인", substring = true).assertDoesNotExist()
        rule.onNodeWithText("기존 가격 변경", substring = true).assertDoesNotExist()
        rule.onNodeWithText("여러 줄을 합친 위스키", substring = true).assertDoesNotExist()
        rule.onNodeWithTag("review-publish-sheet-confirm").performClick()
        rule.waitForIdle()
        assertFalse(left)
        rule.onNodeWithTag("review-publish-result").assertExists()
        rule.onNodeWithText("메뉴를 추가했어요.").assertIsDisplayed()
        assertTrue(repo.published != null)
        rule.onNodeWithTag("review-result-leave").performClick()
        rule.waitForIdle()
        assertTrue(left)
    }

    @Test fun laterLeavesWithoutPublishing() {
        val repo = MockPhotoReviewRepository()
        var left = false
        review(repo = repo, onLeave = { left = true })
        rule.onNodeWithTag("review-later").performClick()
        rule.waitForIdle()
        assertTrue(left)
        assertTrue(repo.published == null)
    }

    @Test fun mergedLinesShowTheMergeNoticeAndConflictAsksToChoose() {
        review(MockPhotoReviewScenario.MERGED_CONFLICT)
        rule.onNodeWithText("가격을 선택해 주세요.").assertIsDisplayed()
        rule.onNodeWithText("같은 위스키가 두 줄 있어 하나로 합쳤어요.").assertIsDisplayed()
    }
}
