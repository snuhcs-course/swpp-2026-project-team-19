package com.zerotoone.bottlemap.ux

import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewScenario
import com.zerotoone.bottlemap.navigation.BottomTabs
import com.zerotoone.bottlemap.navigation.MainTab
import com.zerotoone.bottlemap.ui.auth.LoginErrorScreen
import com.zerotoone.bottlemap.ui.auth.WelcomeScreen
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewScreen
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewViewModel
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Every tappable element on the photo review, welcome, login-error and bottom-tab UI has a
 * touch area of at least 48x48dp (DESIGN.md sections 4 and 11).
 */
@RunWith(RobolectricTestRunner::class)
// Native graphics so text is measured with real fonts (legacy mode measures text far too narrow).
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h2600dp-xhdpi")
class TouchTargetSizeTest {
    @get:Rule val rule = createComposeRule()

    /** Clickable nodes smaller than 48dp on either axis, described by tag or text. */
    private fun smallTargets(): List<String> {
        val density = rule.density.density
        val nodes = mutableListOf<SemanticsNode>()
        fun walk(node: SemanticsNode) { nodes += node; node.children.forEach(::walk) }
        walk(rule.onRoot(useUnmergedTree = true).fetchSemanticsNode())
        return nodes.filter { SemanticsActions.OnClick in it.config }
            // The name field's clear button is invisible and inert until the field is focused.
            .filter { it.config.getOrNull(SemanticsProperties.ContentDescription)?.firstOrNull() != "메뉴 이름 모두 지우기" }
            .filter { it.size.width / density < 47.5f || it.size.height / density < 47.5f }
            .map { node ->
                val name = node.config.getOrNull(SemanticsProperties.TestTag)
                    ?: node.config.getOrNull(SemanticsProperties.Text)?.joinToString()
                    ?: node.config.getOrNull(SemanticsProperties.ContentDescription)?.joinToString()
                    ?: "node ${node.id}"
                "$name ${(node.size.width / density).toInt()}x${(node.size.height / density).toInt()}dp"
            }
    }

    private fun assertNoSmallTargets(screen: String) {
        val small = smallTargets()
        assertTrue("$screen has targets under 48dp: $small", small.isEmpty())
    }

    private fun review(scenario: MockPhotoReviewScenario, setUp: (PhotoReviewViewModel) -> Unit = {}) {
        val vm = PhotoReviewViewModel(MockPhotoReviewRepository(scenario))
        rule.setContent { BottleMapTheme { PhotoReviewScreen(vm, onLeave = {}) } }
        rule.waitForIdle()
        setUp(vm)
        rule.waitForIdle()
    }

    @Test fun photoReviewCardsAndIssues() {
        review(MockPhotoReviewScenario.BASIC)
        assertNoSmallTargets("BASIC review")
    }

    @Test fun photoReviewCatalogSearchWithoutResults() {
        review(MockPhotoReviewScenario.CATALOG_EMPTY)
        assertNoSmallTargets("CATALOG_EMPTY review")
    }

    @Test fun photoReviewCandidates() {
        review(MockPhotoReviewScenario.CANDIDATES)
        assertNoSmallTargets("CANDIDATES review")
    }

    @Test fun photoReviewOptionEditor() {
        review(MockPhotoReviewScenario.WHISKY_OPTIONS) { it.toggleExpanded("glen12") }
        assertNoSmallTargets("WHISKY_OPTIONS details")
    }

    @Test fun photoReviewInlineInputs() {
        review(MockPhotoReviewScenario.BAD_INPUTS) { it.toggleExpanded("glen12") }
        assertNoSmallTargets("BAD_INPUTS details")
    }

    @Test fun photoReviewOtherMenuDetails() {
        review(MockPhotoReviewScenario.OTHER) { it.toggleExpanded("gin") }
        assertNoSmallTargets("OTHER details")
    }

    @Test fun photoReviewSourcePhotoModal() {
        review(MockPhotoReviewScenario.BASIC) { it.openSourcePhoto("glen15") }
        assertNoSmallTargets("source photo modal")
    }

    @Test fun welcome() {
        rule.setContent { BottleMapTheme { WelcomeScreen({}, {}, {}, ageConfirmed = true, onAgeConfirmed = { true }, onCloseApp = {}) } }
        rule.waitForIdle()
        assertNoSmallTargets("welcome")
    }

    @Test fun loginError() {
        rule.setContent { BottleMapTheme { LoginErrorScreen("로그인이 만료됐어요.", {}, {}, {}) } }
        rule.waitForIdle()
        assertNoSmallTargets("login error")
    }

    @Test fun bottomTabs() {
        rule.setContent { BottleMapTheme { BottomTabs(MainTab.SEARCH) {} } }
        rule.waitForIdle()
        assertNoSmallTargets("bottom tabs")
    }
}
