package com.zerotoone.bottlemap.ui.common

import com.zerotoone.bottlemap.R
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrandBottlesTest {
    @Test fun menuBrandIdAndSearchBrandNamePickTheSameIllustration() {
        val menu = brandBottleDrawable(brandId = "3a5e3ef8-5e08-5bbe-b240-5d9497acef86")
        val search = brandBottleDrawable(brandName = " Ardbeg ")
        assertEquals(R.drawable.bm_bottle_ardbeg, menu)
        assertEquals(menu, search)
    }

    @Test fun missingAndUnknownBrandsUseTheSharedDefault() {
        assertNull(brandBottleDrawable())
        assertNull(brandBottleDrawable(brandId = "unlisted", brandName = "하우스"))
    }
}
