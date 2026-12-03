package com.zerotoone.bottlemap.ui.owner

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
        compose.onNodeWithTag("final-check-page").assertTextContains("메뉴판 1번째 장", substring = true)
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
}
