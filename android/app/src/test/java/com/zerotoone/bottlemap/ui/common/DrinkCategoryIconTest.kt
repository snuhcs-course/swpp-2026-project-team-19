package com.zerotoone.bottlemap.ui.common

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.content.res.ResourcesCompat
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.util.Locale

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class DrinkCategoryIconTest {
    @Test fun everyDrawableRendersAtActualHeaderSize() {
        val app = RuntimeEnvironment.getApplication()
        DrinkCategoryIconId.entries.forEach { id ->
            val drawable = requireNotNull(ResourcesCompat.getDrawable(app.resources, id.drawable, app.theme))
            val bitmap = Bitmap.createBitmap(22, 22, Bitmap.Config.ARGB_8888)
            drawable.setBounds(0, 0, 22, 22)
            drawable.draw(Canvas(bitmap))
            val pixels = IntArray(22 * 22)
            bitmap.getPixels(pixels, 0, 22, 0, 0, 22, 22)
            assertTrue("${id.name} must not be invisible", pixels.any { it ushr 24 != 0 })
        }
    }

    @Test fun koreanAndApiAliasesResolveEvenWithWhitespaceOrTurkishLocale() {
        val original = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("tr-TR"))
            for ((label, code) in listOf("위스키" to "WHISKEY", "맥주" to "BEER",
                "와인" to "WINE", "진" to "GIN", "안주" to "FOOD", "사케" to "SAKE")) {
                assertEquals(drinkCategoryIconId(label), drinkCategoryIconId(" $code "))
                assertNotEquals(DrinkCategoryIconId.OTHER, drinkCategoryIconId(label))
            }
            assertEquals(DrinkCategoryIconId.COCKTAIL, drinkCategoryIconId("하이볼"))
            assertEquals(DrinkCategoryIconId.OTHER, drinkCategoryIconId("우리 매장 특제 주류"))
            assertEquals(DrinkCategoryIconId.OTHER, drinkCategoryIconId(""))
        } finally { Locale.setDefault(original) }
    }
}
