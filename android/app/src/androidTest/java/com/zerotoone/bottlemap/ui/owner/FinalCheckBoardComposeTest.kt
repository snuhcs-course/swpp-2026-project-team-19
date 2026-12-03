package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.ui.owner.review.ReviewOption
import com.zerotoone.bottlemap.ui.owner.review.ReviewItem
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewState
import com.zerotoone.bottlemap.data.owner.review.PhotoReviewRepository
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Box
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewScenario
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewLoad
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewScreen
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewViewModel
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** 최종 확인 (시안 12): the menu board the owner sees before publishing. */
@RunWith(AndroidJUnit4::class)
class FinalCheckBoardComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun open(): Pair<MockPhotoReviewRepository, PhotoReviewViewModel> {
        val repository = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val vm = PhotoReviewViewModel(repository)
        compose.setContent { BottleMapTheme { PhotoReviewScreen(vm = vm, onLeave = {}) } }
        compose.runOnIdle { vm.requestPublish() }
        return repository to vm
    }

    @Test fun theBoardShowsThePhotoPageAndPublishesOnlyOnItsButton() {
        val (repository, _) = open()

        compose.onNodeWithTag("final-check-title").assertIsDisplayed()
        compose.onNodeWithTag("final-check-page").assertTextContains("메뉴판 사진 1 · 1 / ", substring = true)
        compose.onNodeWithTag("final-check-board-1").assertIsDisplayed()
        assertNull(repository.published)

        compose.onNodeWithTag("review-publish-sheet-confirm").performClick()
        compose.onNodeWithTag("review-publish-result").assertExists()
    }

    @Test fun aLineOnTheBoardGoesBackToItsCardOpened() {
        val (repository, vm) = open()

        compose.onNodeWithTag("final-check-line-gin").performClick()
        compose.waitForIdle()

        compose.onNodeWithTag("review-publish-sheet").assertDoesNotExist()
        val review = (vm.load.value as PhotoReviewLoad.Ready).review
        assertNull(review.modal)
        assertTrue(review.items.first { it.id == "gin" }.expanded)
        assertNull(repository.published)
    }

    @Test fun aWhiskyWithManyServingSizesKeepsItsNameAndEveryPriceInView() {
        // Four serving columns do not fit beside a name on a narrow phone: each row lists its own.
        val items = listOf(
            ReviewItem(id = "a", name = "글렌드로낙 12년 셰리 캐스크", linkedProductId = "p-a", price = 12000.0,
                volume = 30.0, options = listOf(ReviewOption(45.0, 17000.0), ReviewOption(700.0, 180000.0, bottle = true))),
            ReviewItem(id = "b", name = "라가불린 16년", linkedProductId = "p-b", price = 9000.0, volume = 15.0,
                sourceLine = 2, options = listOf(ReviewOption(60.0, 30000.0))))
        val base = MockPhotoReviewRepository(MockPhotoReviewScenario.READY)
        val vm = PhotoReviewViewModel(object : PhotoReviewRepository by base {
            override suspend fun loadReview() = PhotoReviewState(items = items)
        })
        compose.setContent {
            BottleMapTheme { Box(Modifier.width(320.dp)) { PhotoReviewScreen(vm = vm, onLeave = {}) } }
        }
        compose.runOnIdle { vm.requestPublish() }

        compose.onNodeWithTag("final-check-name-a", useUnmergedTree = true).assertIsDisplayed().assertWidthIsAtLeast(100.dp)
        listOf("12,000", "17,000", "180,000", "9,000", "30,000").forEach { price ->
            compose.onNodeWithText(price, useUnmergedTree = true).assertIsDisplayed()
        }
    }
}
