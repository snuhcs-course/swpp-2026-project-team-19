package com.zerotoone.bottlemap.ui.customer

import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.zerotoone.bottlemap.network.SearchOptionDto
import com.zerotoone.bottlemap.network.SearchResultDto
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.ZoneId
import java.time.ZonedDateTime
import kotlin.math.abs

/** Galaxy S23 feedback: status belongs next to the name, not beneath it. */
@RunWith(AndroidJUnit4::class)
class CustomerStockBadgeComposeTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()

    private fun assertBadgeBeside(name:String) {
        val label=compose.onNodeWithText(name,useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        val badge=compose.onNodeWithTag("customer-sold-out",useUnmergedTree=true).fetchSemanticsNode().boundsInRoot
        assertTrue("품절 배지는 이름 오른쪽에 있어야 한다",badge.left>=label.right)
        assertTrue("이름과 품절 배지는 같은 줄이어야 한다",abs(badge.center.y-label.center.y)<=1f)
    }

    @Test fun detailMenuBadgeIsInlineAndOriginalPriceRemainsVisible() {
        val item=BarMenuItemUiModel("entry","product","QA single malt",
            listOf(BarMenuOptionUiModel("17,000원",30,priceKrw=17000)),soldOut=true)
        compose.setContent {
            MaterialTheme { P18OwnerParityMenuRow(item,false,ZonedDateTime.of(
                2026,11,29,21,0,0,0,ZoneId.of("Asia/Seoul"))) }
        }
        assertBadgeBeside(item.menuDisplayName)
        compose.onNodeWithText("17,000원").assertExists()
    }

    @Test fun searchCardBadgeIsInlineWithTheBarName() {
        val item=SearchResultDto("bar","QA bar","서울",37.48,126.95,
            productId="product",productDisplayName="QA whisky",menuDisplayName="QA whisky",
            options=listOf(SearchOptionDto(null,30,17000,0)),
            menuUpdatedAt="2026-11-29T00:00:00Z",soldOut=true)
        compose.setContent { MaterialTheme { P18BarRow(item,false,{}) } }
        assertBadgeBeside(item.barName)
        compose.onNodeWithText("17,000원").assertExists()
    }
}
