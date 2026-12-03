package com.zerotoone.bottlemap.ui.customer

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.isRoot
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.MockPhotoReviewScenario
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewScreen
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewViewModel
import com.zerotoone.bottlemap.ui.theme.BottleMapLightColors
import com.zerotoone.bottlemap.ui.theme.BottleMapTheme
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/**
 * The light theme on the bar detail menu tabs (시안 14) and the owner's final check (시안 12).
 * Each test also saves what it drew under the app's external files, `light/<name>.png`, to look at.
 */
@RunWith(AndroidJUnit4::class)
class LightThemeComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    /** Saves the screen and checks that its page colour is the light canvas, not the dark one. */
    private fun capture(name: String) {
        compose.waitForIdle()
        val bitmap = compose.onAllNodes(isRoot()).onLast().captureToImage().asAndroidBitmap()
        val folder = File(InstrumentationRegistry.getInstrumentation().targetContext.getExternalFilesDir(null), "light")
        folder.mkdirs()
        File(folder, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val corner = bitmap.getPixel(2, bitmap.height / 2)
        assertTrue("the page is not light", androidx.compose.ui.graphics.Color(corner).luminance() > 0.5f)
        assertTrue(BottleMapLightColors.canvas.toArgb() == corner || BottleMapLightColors.surface.toArgb() == corner)
    }

    private fun showBar() = compose.setContent {
        BottleMapTheme(darkTheme = false) {
            I2CustomerSearchTheme { CustomerP18BarDetail(bar = sampleBar(), empty = null, onBack = {}, highlightProductId = null) }
        }
    }

    @Test fun theWhiskyBackBarAndItsPriceSheetAreLight() {
        showBar()
        compose.onNodeWithText("위스키 14").assertIsDisplayed()
        capture("bar-detail-whisky")
        compose.onAllNodesWithTag("customer-shelf-bottle").onFirst().performClick()
        compose.onNodeWithTag("customer-menu-item-sheet").assertIsDisplayed()
        capture("bar-detail-price-sheet")
    }

    @Test fun theOtherMenuTypesAreLight() {
        showBar()
        compose.onNodeWithText("기타 주류 7").performClick()
        capture("bar-detail-other-drinks")
        compose.onNodeWithText("칵테일 6").performClick()
        capture("bar-detail-cocktails")
        compose.onNodeWithText("안주 4").performClick()
        capture("bar-detail-food")
    }

    @Test fun theOwnersFinalCheckIsLight() {
        val vm = PhotoReviewViewModel(MockPhotoReviewRepository(MockPhotoReviewScenario.READY))
        compose.setContent { BottleMapTheme(darkTheme = false) { PhotoReviewScreen(vm = vm, onLeave = {}) } }
        capture("photo-review")
        compose.runOnIdle { vm.requestPublish() }
        compose.onNodeWithTag("final-check-title").assertIsDisplayed()
        capture("final-check")
    }
}
