package com.zerotoone.bottlemap.ux

import android.Manifest
import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ViewRootForTest
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.test.core.app.ActivityScenario
import com.zerotoone.bottlemap.data.MapPlace
import com.zerotoone.bottlemap.data.MapPlaceSearchSource
import com.zerotoone.bottlemap.data.owner.InMemoryMockOwnerStateStore
import com.zerotoone.bottlemap.data.owner.LocalOwnerMockRepository
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewRepository
import com.zerotoone.bottlemap.ui.customer.BarDetailScreen
import com.zerotoone.bottlemap.ui.customer.BarDetailViewModel
import com.zerotoone.bottlemap.ui.customer.CustomerP18Explore
import com.zerotoone.bottlemap.ui.customer.CustomerP18Home
import com.zerotoone.bottlemap.ui.customer.CustomerP18Results
import com.zerotoone.bottlemap.ui.customer.MapPlaceSearchViewModel
import com.zerotoone.bottlemap.ui.customer.MapViewport
import com.zerotoone.bottlemap.ui.customer.NearbyBarsScreen
import com.zerotoone.bottlemap.ui.customer.NearbyBarsViewModel
import com.zerotoone.bottlemap.ui.customer.P18ExploreViewModel
import com.zerotoone.bottlemap.ui.customer.P18PopularViewModel
import com.zerotoone.bottlemap.ui.customer.P18SearchViewModel
import com.zerotoone.bottlemap.ui.customer.rememberP18Search
import com.zerotoone.bottlemap.ui.mode.ModeSelectionScreen
import com.zerotoone.bottlemap.ui.owner.OwnerManagementHomeScreen
import com.zerotoone.bottlemap.ui.owner.OwnerManualMenuScreen
import com.zerotoone.bottlemap.ui.owner.OwnerMockViewModel
import com.zerotoone.bottlemap.ui.owner.RegistrationReviewDetails
import java.time.Duration
import kotlinx.coroutines.flow.MutableStateFlow
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewScenario
import com.zerotoone.bottlemap.navigation.BottomTabs
import com.zerotoone.bottlemap.navigation.MainTab
import com.zerotoone.bottlemap.ui.auth.LoginErrorScreen
import com.zerotoone.bottlemap.ui.auth.WelcomeScreen
import com.zerotoone.bottlemap.ui.common.UxColor
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewScreen
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewViewModel
import com.zerotoone.bottlemap.ui.common.THEME_TOGGLE_TAG
import com.zerotoone.bottlemap.ui.common.ThemeRevealHost
import com.zerotoone.bottlemap.ui.common.ThemeRevealMotion
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import com.zerotoone.bottlemap.ui.theme.ThemeMode
import com.zerotoone.bottlemap.ui.theme.ThemePreference
import java.io.File
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.ShadowChoreographer
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Renders every v18 screen state of this change at the prototype's 390dp width and saves
 * PNGs to app/build/ux-screenshots for the HTML comparison. Opt-in:
 * `./gradlew :app:testDebugUnitTest --tests '*UxV18ScreenshotTest*' -PbmUxScreenshots=true`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class UxV18ScreenshotTest {
    private val outDir = File(System.getProperty("bm.ux.screenshotDir") ?: "build/ux-screenshots")

    @Before fun enabled() {
        assumeTrue(System.getProperty("bm.ux.screenshots") == "true")
        outDir.mkdirs()
    }

    private fun idle() = repeat(6) { shadowOf(Looper.getMainLooper()).idle() }

    private fun capture(name: String, widthDp: Int, heightDp: Int, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp-xhdpi")
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                activity.setContent { BottleMapTheme { Box(Modifier.fillMaxSize().background(UxColor.bg)) { content() } } }
            }
            idle()
            scenario.onActivity { activity ->
                val view: View = activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                File(outDir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    private fun review(name: String, scenario: MockPhotoReviewScenario, heightDp: Int = 3400,
        prepare: (PhotoReviewViewModel) -> Unit = {}) {
        val vm = PhotoReviewViewModel(MockPhotoReviewRepository(scenario))
        idle()
        prepare(vm)
        idle()
        capture("review-$name", 390, heightDp) { PhotoReviewScreen(vm, onLeave = {}) }
    }

    @Test fun firstLaunchAndTabs() {
        capture("auth-welcome", 390, 744) {
            WelcomeScreen({}, {}, {}, ageConfirmed = true, onAgeConfirmed = { true }, onCloseApp = {})
        }
        capture("auth-login-fail", 390, 744) { LoginErrorScreen("Google 로그인에 실패했어요.", {}, {}, {}) }
        capture("auth-session-expired", 390, 744) { LoginErrorScreen("로그인이 만료됐어요.", {}, {}, {}) }
        capture("tabs-search", 390, 200) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f))
                BottomTabs(MainTab.SEARCH) {}
            }
        }
        capture("tabs-account", 390, 200) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f))
                BottomTabs(MainTab.ACCOUNT) {}
            }
        }
    }

    // ---- Baseline captures (`base-*.png`) for before/after pixel diffs of a refactor ----
    // Deterministic by construction: fixed fixtures (UxBaselineFixtures.kt), fakes instead
    // of network, no loading states, and only Robolectric's fake clock drives frames.

    /** Advance Robolectric's fake clock frame by frame so animations and scrolls finish. */
    private fun settle(ms: Long = 2_000) {
        val looper = shadowOf(Looper.getMainLooper())
        repeat((ms / 16).toInt()) { looper.idleFor(Duration.ofMillis(16)) }
        looper.idle()
    }

    private fun captureBase(name: String, heightDp: Int, widthDp: Int = 390,
        steps: List<(ComponentActivity) -> Unit> = emptyList(), content: @Composable () -> Unit) =
        captureFile("base-$name", heightDp, widthDp, steps, content)

    /** Stage 2 additions: same capture as [captureBase], saved as `extra-<name>.png`. */
    private fun captureExtra(name: String, heightDp: Int, widthDp: Int = 390,
        steps: List<(ComponentActivity) -> Unit> = emptyList(), content: @Composable () -> Unit) =
        captureFile("extra-$name", heightDp, widthDp, steps, content)

    private fun captureFile(fileName: String, heightDp: Int, widthDp: Int,
        steps: List<(ComponentActivity) -> Unit>, content: @Composable () -> Unit) {
        RuntimeEnvironment.setQualifiers("w${widthDp}dp-h${heightDp}dp-xhdpi")
        ActivityScenario.launch(ComponentActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                // Same root as MainActivity: theme + background Surface (sets content color).
                activity.setContent {
                    BottleMapTheme {
                        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { content() }
                    }
                }
            }
            settle()
            steps.forEach { step ->
                scenario.onActivity(step)
                settle()
            }
            scenario.onActivity { activity ->
                val view: View = activity.window.decorView
                val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
                view.draw(Canvas(bitmap))
                File(outDir, "$fileName.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
        }
    }

    private fun composeRoot(view: View): ViewRootForTest? {
        if (view is ViewRootForTest) return view
        if (view is ViewGroup) for (i in 0 until view.childCount) composeRoot(view.getChildAt(i))?.let { return it }
        return null
    }

    /** Clicks the first clickable node that contains [text] (or has test tag [text]) via semantics. */
    private fun click(text: String): (ComponentActivity) -> Unit = { activity ->
        val root = requireNotNull(composeRoot(activity.window.decorView)) { "No Compose root" }
        val nodes = mutableListOf<SemanticsNode>()
        fun walk(node: SemanticsNode) { nodes += node; node.children.forEach(::walk) }
        walk(root.semanticsOwner.unmergedRootSemanticsNode)
        var node: SemanticsNode? = nodes.firstOrNull { n ->
            n.config.getOrNull(SemanticsProperties.TestTag) == text ||
                n.config.getOrNull(SemanticsProperties.Text)?.any { it.text == text } == true
        } ?: error("No node '$text'")
        while (node != null && node.config.getOrNull(SemanticsActions.OnClick) == null) node = node.parent
        requireNotNull(node?.config?.get(SemanticsActions.OnClick)?.action) { "'$text' is not clickable" }.invoke()
    }

    @Test fun baseCustomerScreens() {
        captureBase("mode-selection", 844) { ModeSelectionScreen({}, {}) }
        captureBase("welcome", 844) { WelcomeScreen({}, {}, {}, ageConfirmed = true, onAgeConfirmed = { true }, onCloseApp = {}) }

        // Home with saved recent searches and a loaded popular row.
        val context = RuntimeEnvironment.getApplication()
        rememberP18Search(context, "Glenfiddich 12")
        rememberP18Search(context, "맥캘란 12년 셰리 오크")
        rememberP18Search(context, "글렌피딕 12년")
        val popular = P18PopularViewModel(BaselineDiscoverySource()).also { it.load() }
        settle()
        captureBase("customer-home", 844) {
            CustomerP18Home(onSearch = { _, _ -> }, onPopular = {}, onAccount = null, onMap = {},
                popularViewModel = popular)
        }

        // Brand query: "어떤 글렌피딕인가요?" candidate list.
        val choose = P18SearchViewModel(BaselineDiscoverySource())
        choose.load("글렌피딕", null, "input")
        settle()
        captureBase("search-choose", 844) {
            CustomerP18Results(initialQuery = "글렌피딕", initialProductId = null, source = "input",
                onBack = {}, onOpenBar = { _, _ -> }, viewModel = choose)
        }

        // Product results list (no location permission under Robolectric: banner + price sort).
        val results = P18SearchViewModel(BaselineDiscoverySource())
        results.load(null, UxBaseline.GLENFIDDICH_12, "popular")
        settle()
        captureBase("search-results", 1100) {
            CustomerP18Results(initialQuery = null, initialProductId = UxBaseline.GLENFIDDICH_12,
                source = "popular", onBack = {}, onOpenBar = { _, _ -> }, viewModel = results)
        }

        // Bar detail: top of the screen, then auto-scrolled to the searched (highlighted) whisky.
        val top = BarDetailViewModel(BaselineBarDetailSource()).also { it.load(UxBaseline.DETAIL_BAR_ID) }
        settle()
        captureBase("bar-detail-top", 844) {
            BarDetailScreen(barId = UxBaseline.DETAIL_BAR_ID, onBack = {}, viewModel = top)
        }
        val highlighted = BarDetailViewModel(BaselineBarDetailSource()).also { it.load(UxBaseline.DETAIL_BAR_ID) }
        settle()
        captureBase("bar-detail-menu", 844) {
            BarDetailScreen(barId = UxBaseline.DETAIL_BAR_ID, onBack = {}, viewModel = highlighted,
                highlightProductId = UxBaseline.LAPHROAIG_10)
        }

        // Live 주변 매장 route (CustomerP18Explore) in list mode. The Kakao map cannot render
        // here (no app key in unit tests), and the list fully covers it. Tags normally come
        // from Repositories.customer (network, no injection point): seed them instead.
        // No camera area here (the map does not render), so the list shows every bar.
        val explore = P18ExploreViewModel({ UxBaseline.mapBars })
        explore.start()
        settle()
        @Suppress("UNCHECKED_CAST")
        fun <T> field(name: String): T = P18ExploreViewModel::class.java.getDeclaredField(name)
            .apply { isAccessible = true }.get(explore) as T
        field<MutableSet<String>>("requestedTagIds") += UxBaseline.mapBars.map { it.barId }
        field<MutableStateFlow<Map<String, List<String>>>>("tagData").value = UxBaseline.mapTags
        // Built outside the composable (lint ViewModelConstructorInComposable).
        val exploreSearch = MapPlaceSearchViewModel(EmptyMapPlaceSearchSource)
        captureBase("map-explore-list", 844, steps = listOf(click("목록"))) {
            CustomerP18Explore(onBack = {}, onOpenBar = {}, viewModel = explore,
                searchViewModel = exploreSearch)
        }
    }

    /**
     * Stage 2 extra captures: bar-detail opening status (#240/#245) with weekly hours and a
     * pinned clock, the sticky bar header (#241), and a long popular whisky name (#246).
     */
    @Test fun extraCustomerScreens() {
        fun detail(fixture: () -> com.zerotoone.bottlemap.network.BarMenuResponseDto) =
            BarDetailViewModel(BaselineBarDetailSource(fixture)).also { it.load(UxBaseline.DETAIL_BAR_ID) }

        val open = detail { UxBaseline.barDetailNightly }
        settle()
        captureExtra("bar-detail-open", 844) {
            BarDetailScreen(barId = UxBaseline.DETAIL_BAR_ID, onBack = {}, viewModel = open,
                now = { UxBaseline.TUE_2000 })
        }
        val closedToday = detail { UxBaseline.barDetailNightly }
        settle()
        captureExtra("bar-detail-closed-today", 844) {
            BarDetailScreen(barId = UxBaseline.DETAIL_BAR_ID, onBack = {}, viewModel = closedToday,
                now = { UxBaseline.TUE_1500 })
        }
        val closedTomorrow = detail { UxBaseline.barDetailTuesdayOff }
        settle()
        captureExtra("bar-detail-closed-tomorrow", 844) {
            BarDetailScreen(barId = UxBaseline.DETAIL_BAR_ID, onBack = {}, viewModel = closedTomorrow,
                now = { UxBaseline.TUE_0300 })
        }
        // Opened from a search for 라프로익 10년: auto-scrolled to the menu row, sticky header shown.
        val sticky = detail { UxBaseline.barDetailNightly }
        settle()
        captureExtra("bar-detail-sticky", 844) {
            BarDetailScreen(barId = UxBaseline.DETAIL_BAR_ID, onBack = {}, viewModel = sticky,
                highlightProductId = UxBaseline.LAPHROAIG_10, now = { UxBaseline.TUE_2000 })
        }

        val popular = P18PopularViewModel(LongPopularDiscoverySource()).also { it.load() }
        settle()
        captureExtra("customer-home-long-popular", 844) {
            CustomerP18Home(onSearch = { _, _ -> }, onPopular = {}, onAccount = null, onMap = {},
                popularViewModel = popular)
        }
    }

    /** Separate test: location permission is granted here only (Robolectric resets per test). */
    @Test fun baseLegacyNearbyList() {
        shadowOf(RuntimeEnvironment.getApplication()).grantPermissions(
            Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
        val vm = NearbyBarsViewModel(BaselineLocationSource(), BaselineNearbyBarsSource(),
            SavedStateHandle(), BaselineMapBarsSource())
        val nearbySearch = MapPlaceSearchViewModel(EmptyMapPlaceSearchSource)
        captureBase("nearby-list", 844, steps = listOf(
            { _ -> vm.onViewportChanged(MapViewport(UxBaseline.gwanakBounds)) },
            click("목록보기"),
        )) {
            NearbyBarsScreen(onBack = {}, onOpenBarDetail = {}, viewModel = vm,
                placeSearchViewModel = nearbySearch)
        }
    }

    @Test fun baseOwnerScreens() {
        val home = OwnerMockViewModel(LocalOwnerMockRepository(InMemoryMockOwnerStateStore(UxBaseline.ownerHomeSnapshot)))
        captureBase("owner-home", 844) {
            OwnerManagementHomeScreen(state = home.state.collectAsState().value, viewModel = home,
                onRetry = {}, onBack = {}, onPreview = {}, onInfo = {}, onStatus = {}, onMenu = {},
                onAddBar = {}, onJob = {})
        }
        val menu = OwnerMockViewModel(LocalOwnerMockRepository(InMemoryMockOwnerStateStore(UxBaseline.ownerMenuSnapshot)))
        captureBase("owner-menu", 1500) {
            OwnerManualMenuScreen(menu.state.collectAsState().value, menu, onBack = {}, onNewPhoto = {},
                onExistingJob = {}, nowEpochMs = UxBaseline.NOW_EPOCH_MS)
        }
        captureBase("owner-menu-add", 1100,
            steps = listOf(click("manual-menu-add"), click("manual-menu-add-direct"))) {
            OwnerManualMenuScreen(menu.state.collectAsState().value, menu, onBack = {}, onNewPhoto = {},
                onExistingJob = {}, nowEpochMs = UxBaseline.NOW_EPOCH_MS)
        }
        captureBase("registration-review", 900) {
            Column(Modifier.fillMaxSize().padding(20.dp), verticalArrangement = Arrangement.spacedBy(24.dp)) {
                RegistrationReviewDetails(UxBaseline.registrationReview, readOnly = false, onEdit = {})
            }
        }
        val review = PhotoReviewViewModel(MockPhotoReviewRepository(MockPhotoReviewScenario.BASIC))
        settle()
        captureBase("photo-review", 3400) { PhotoReviewScreen(review, onLeave = {}) }
    }

    @Test fun everyReviewScenario() {
        MockPhotoReviewScenario.entries.forEach { review(it.id, it) }
    }

    @Test fun reviewDetailsAndModals() {
        review("default-pour-expanded", MockPhotoReviewScenario.DEFAULT_POUR) { it.toggleExpanded("glen12") }
        review("whisky-options-expanded", MockPhotoReviewScenario.WHISKY_OPTIONS) { it.toggleExpanded("glen12") }
        review("bad-inputs-expanded", MockPhotoReviewScenario.BAD_INPUTS) { it.toggleExpanded("glen12") }
        review("zero-option-expanded", MockPhotoReviewScenario.ZERO_OPTION) { it.toggleExpanded("glen15") }
        review("other-expanded", MockPhotoReviewScenario.OTHER) { it.toggleExpanded("gin") }
        review("candidate-selected", MockPhotoReviewScenario.CANDIDATES) { it.chooseCandidate("arran", "arran-sherry") }
        review("catalog-found-selected", MockPhotoReviewScenario.CATALOG_FOUND) {
            it.selectSearchResult("hakushu", "hakushu-12")
        }
        review("detail-name-editing", MockPhotoReviewScenario.LINKED_NAME) {
            it.editDetailName("glen12")
            it.toggleExpanded("glen12")
        }
        review("excluded", MockPhotoReviewScenario.EXCLUDE)
        review("publish-sheet", MockPhotoReviewScenario.READY, 744) { it.requestPublish() }
        review("exclude-sheet", MockPhotoReviewScenario.BASIC, 744) { it.requestExclude("ardbeg") }
        review("photo-modal", MockPhotoReviewScenario.BASIC, 744) { it.openSourcePhoto("glen15") }
        review("photo-modal-no-box", MockPhotoReviewScenario.SOURCE_NO_BOX, 744) { it.openSourcePhoto("arran") }
        review("photo-modal-merged", MockPhotoReviewScenario.MERGED_LINES, 744) { it.openSourcePhoto("glen12", 0) }
        review("viewport-basic", MockPhotoReviewScenario.BASIC, 744)
    }
}

private object EmptyMapPlaceSearchSource : MapPlaceSearchSource {
    override suspend fun search(query: String): List<MapPlace> = emptyList()
}
