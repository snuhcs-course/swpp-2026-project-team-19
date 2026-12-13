package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.network.BarMenuDiscountDto
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.hasAnyAncestor
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** The menu type tabs of the customer bar detail (final design 시안 14). */
@RunWith(AndroidJUnit4::class)
class BarDetailMenuTabsComposeTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(highlightProductId: String? = null, bar: BarDetailUiModel = sampleBar()) {
        compose.setContent {
            I2CustomerSearchTheme {
                CustomerP18BarDetail(bar = bar, empty = null, onBack = {},
                    highlightProductId = highlightProductId)
            }
        }
    }

    @Test fun aVisitOpensTheWhiskyBackBarWithEveryTypeCounted() {
        show()
        compose.onNodeWithText("메뉴 31").assertIsSelected()
        compose.onNodeWithText("위스키 14").assertIsSelected()
        compose.onNodeWithText("기타 주류 7").assertIsDisplayed()
        compose.onNodeWithText("칵테일 6").assertIsDisplayed()
        compose.onNodeWithText("안주 4").assertIsDisplayed()
        compose.onNodeWithText("메뉴 갱신 2026.11.28").assertIsDisplayed()
        compose.onNodeWithTag("customer-back-bar").assertIsDisplayed()
        // Fourteen whiskies are two shelves; the second is a swipe away.
        compose.onNodeWithContentDescription("선반 1 / 2").assertIsDisplayed()
        compose.onNodeWithText("1 / 2").assertIsDisplayed()
        compose.onNodeWithTag("customer-back-bar").performTouchInput { swipeLeft() }
        compose.onNodeWithContentDescription("선반 2 / 2").assertIsDisplayed()
        compose.onNodeWithText("2 / 2").assertIsDisplayed()
    }

    @Test fun aLongShelfShowsItsLastPageAndFilteringResetsThePosition() {
        val bar = sampleBar()
        val item = bar.items.first()
        val entries = (1..97).map { index ->
            item.copy(menuBoardEntryId = "long-$index", productId = "long-$index",
                menuDisplayName = "테스트 위스키 $index")
        }
        show(highlightProductId = "long-97", bar = bar.copy(items = entries))
        compose.onNodeWithContentDescription("선반 9 / 9").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("9 / 9").assertIsDisplayed()
        compose.onNodeWithTag("customer-search-field").performScrollTo().performTextReplacement("테스트 위스키 97")
        compose.onNodeWithContentDescription("테스트 위스키 97, 찾은 메뉴").assertExists()
        compose.onNodeWithTag("customer-shelf-position").assertDoesNotExist()
    }

    @Test fun shelfSearchIsSharedWithListAndClearRestoresBottles() {
        show()
        val search = compose.onNodeWithTag("customer-search-field")
        search.performTextReplacement("글렌피딕 15")
        compose.onNodeWithContentDescription("글렌피딕 15, 품절").assertExists()
        compose.onNodeWithContentDescription("글렌드로낙 12").assertDoesNotExist()
        compose.onNodeWithTag("customer-menu-mode-list").performClick()
        val inMenuList = hasAnyAncestor(hasTestTag("customer-menu-list"))
        compose.onNode(hasText("글렌피딕 15") and inMenuList).assertExists()
        compose.onNode(hasText("글렌드로낙 12") and inMenuList).assertDoesNotExist()
        compose.onNodeWithTag("customer-menu-mode-shelf").performClick()
        search.performTextReplacement("")
        compose.onNodeWithContentDescription("글렌드로낙 12").assertExists()
    }

    @Test fun aBottleOpensItsPricesAndTheListShowsThemInPlace() {
        show()
        // TalkBack reads a bottle by its menu name, and says when it is sold out.
        compose.onNodeWithContentDescription("글렌피딕 15, 품절").assertIsDisplayed()
        compose.onNodeWithContentDescription("글렌드로낙 12").performClick()
        compose.onNodeWithTag("customer-menu-item-sheet").assertIsDisplayed()
    }

    @Test fun otherDrinksStandOnAShelfPerType() {
        show()
        compose.onNodeWithTag("customer-menu-type-OTHER_DRINKS").performClick()
        compose.onNodeWithTag("customer-shelf-gin").assertIsDisplayed()
        compose.onNodeWithText("진").assertIsDisplayed()
        compose.onNodeWithContentDescription("선반 1 / 4").assertIsDisplayed()
        compose.onNodeWithContentDescription("목록으로 보기").performClick()
        compose.onNodeWithTag("customer-menu-list").assertIsDisplayed()
        compose.onNodeWithText("종류 미확인").performScrollTo().assertIsDisplayed()
    }

    @Test fun cocktailsAreBlocksWithAGlassAndFoodIsAMenuBoard() {
        show()
        compose.onNodeWithTag("customer-menu-type-COCKTAIL").performClick()
        compose.onAllNodesWithTag("customer-cocktail-block").assertCountEquals(6)
        compose.onNodeWithTag("customer-glass-MULE").assertIsDisplayed()
        compose.onNodeWithTag("customer-menu-mode-shelf").assertDoesNotExist()
        compose.onNodeWithTag("customer-menu-type-FOOD").performClick()
        compose.onNodeWithTag("customer-food-board").assertIsDisplayed()
        compose.onAllNodesWithTag("customer-food-entry").assertCountEquals(4)
        compose.onNodeWithText("하프").assertIsDisplayed()
    }

    @Test fun aProductSearchOpensTheShelfAndTheListStillMarksTheFoundRow() {
        show(highlightProductId = "p-glenfiddich-12")
        compose.onNodeWithTag("customer-back-bar").assertIsDisplayed()
        val shelf = compose.onNodeWithTag("customer-menu-mode-shelf")
        val list = compose.onNodeWithTag("customer-menu-mode-list")
        shelf.assertIsSelected()
        org.junit.Assert.assertTrue(shelf.fetchSemanticsNode().boundsInRoot.left < list.fetchSemanticsNode().boundsInRoot.left)
        list.performClick()
        compose.onNodeWithTag("customer-menu-list").assertIsDisplayed()
        compose.onNodeWithText("찾은 메뉴").assertIsDisplayed()
    }

    @Test fun scrollToTopAppearsInTheScrolledListButNotOnTheShelf() {
        show(bar = sampleBar().let { bar ->
            val whiskies = bar.items.filter { it.menuCategory == "whisky" }
            bar.copy(items = (1..3).flatMap { index ->
                whiskies.map { it.copy(menuBoardEntryId = "${it.menuBoardEntryId}-$index", menuDisplayName = "${it.menuDisplayName} $index") }
            })
        })
        val scrollTop = compose.onNodeWithTag("customer-preview-scroll-top")
        scrollTop.assertDoesNotExist()
        compose.onNodeWithTag("customer-menu-mode-list").performClick()
        val search = compose.onNodeWithTag("customer-search-field")
        val types = compose.onNodeWithTag("customer-menu-type-WHISKY")
        val searchBounds = search.fetchSemanticsNode().boundsInRoot
        val typeBounds = types.fetchSemanticsNode().boundsInRoot
        compose.onNodeWithText("글렌피딕 12 3").performScrollTo()
        org.junit.Assert.assertEquals(searchBounds, search.fetchSemanticsNode().boundsInRoot)
        org.junit.Assert.assertEquals(typeBounds, types.fetchSemanticsNode().boundsInRoot)
        scrollTop.assertIsDisplayed().performClick()
        scrollTop.assertDoesNotExist()
        compose.onNodeWithTag("customer-menu-mode-shelf").performClick()
        compose.onNodeWithTag("customer-back-bar").assertIsDisplayed()
        scrollTop.assertDoesNotExist()
    }

    @Test fun aTypeWithoutAMenuSaysSo() {
        show(bar = sampleBar().let { it.copy(items = it.items.filter { item -> item.menuCategory != "food" }) })
        compose.onNodeWithTag("customer-menu-type-FOOD").performClick()
        compose.onNodeWithTag("customer-menu-tab-empty").assertIsDisplayed()
    }

    @Test fun aDiscountedPriceOnTheBoardsCarriesTheDiscountMark() {
        val discount = BarMenuDiscountDto(9000, "2000-01-01T00:00:00Z", "2999-01-01T00:00:00Z")
        val bar = sampleBar().let { bar ->
            bar.copy(items = bar.items.map { item ->
                if (item.menuDisplayName !in setOf("하이볼", "하몽 멜론", "감자튀김")) item
                else item.copy(options = item.options.take(1).map { it.copy(discount = discount) } + item.options.drop(1))
            })
        }
        show(bar = bar)
        compose.onNodeWithTag("customer-menu-type-COCKTAIL").performClick()
        compose.onAllNodesWithTag("customer-board-discount", useUnmergedTree = true).assertCountEquals(1)
        compose.onNodeWithText("9,000원").assertIsDisplayed()
        compose.onNodeWithTag("customer-menu-type-FOOD").performClick()
        // One on the single-price line, one on the first option of a menu with two.
        compose.onAllNodesWithTag("customer-board-discount", useUnmergedTree = true).assertCountEquals(2)
    }

    @Test fun everyControlOfTheMenuTabTakesTapsOnAtLeast48dp() {
        show()
        val tags = listOf("customer-detail-tab-menu", "customer-detail-tab-info", "customer-menu-mode-list",
            "customer-menu-mode-shelf") + P18MenuTab.entries.map { "customer-menu-type-${it.name}" }
        tags.forEach { tag ->
            compose.onNodeWithTag(tag).assertWidthIsAtLeast(48.dp).assertHeightIsAtLeast(48.dp)
        }
    }

    @Test fun storeInformationIsItsOwnTab() {
        show()
        compose.onNodeWithTag("customer-detail-tab-info").performClick()
        compose.onNodeWithTag("customer-info-tab").assertIsDisplayed()
        compose.onNodeWithTag("customer-hours-toggle").assertIsDisplayed()
        compose.onNodeWithTag("customer-menu-tab").assertDoesNotExist()
    }
}

private fun option(price: Int, label: String? = null, pourMl: Int? = null) =
    BarMenuOptionUiModel(text = "", pourMl = pourMl, label = label, priceKrw = price)

private fun whisky(name: String, brand: String, brandId: String?, productId: String, soldOut: Boolean = false) =
    BarMenuItemUiModel(menuBoardEntryId = productId, productId = productId, menuDisplayName = name,
        options = listOf(option(15000, pourMl = 30), option(210000, label = "병")), brandName = brand,
        brandId = brandId, soldOut = soldOut, menuCategory = "whisky")

private fun other(name: String, category: String, subtype: String? = null, glass: String? = null,
    soldOut: Boolean = false, options: List<BarMenuOptionUiModel> = listOf(option(12000))) =
    BarMenuItemUiModel(menuBoardEntryId = name, productId = null, menuDisplayName = name, options = options,
        category = "otherAlcohol", soldOut = soldOut, menuCategory = category, menuSubtype = subtype, glass = glass)

/** A bar with every kind of menu the detail screen draws. Brand ids are docs/bottle_icons/brands.json rows. */
internal fun sampleBar(): BarDetailUiModel {
    val glenfiddich = "c531941d-36e9-57b5-8e9f-bf8b01dea390"
    val glendronach = "8d4c19b1-a2f3-50bb-85a4-463169e3ef07"
    val lagavulin = "a1b116ce-a084-5941-87a8-7bf1959a5991"
    val whiskies = listOf(
        whisky("글렌드로낙 12", "Glendronach", glendronach, "p-glendronach-12"),
        whisky("글렌피딕 12", "Glenfiddich", glenfiddich, "p-glenfiddich-12"),
        whisky("글렌피딕 15", "Glenfiddich", glenfiddich, "p-glenfiddich-15", soldOut = true),
        whisky("라가불린 8년", "Lagavulin", lagavulin, "p-lagavulin-8"),
        whisky("라가불린 16년", "Lagavulin", lagavulin, "p-lagavulin-16"),
    ) + (1..8).map { whisky("하우스 캐스크 $it", "하우스", null, "p-house-$it", soldOut = it == 3) } +
        BarMenuItemUiModel(menuBoardEntryId = "unlinked", productId = null, menuDisplayName = "정체 모를 위스키",
            options = listOf(option(19000, pourMl = 30)), menuCategory = "whisky")
    val drinks = listOf(
        other("헨드릭스", "spirit", "gin"), other("봄베이", "spirit", "gin"),
        other("몽키 47", "spirit", "gin", soldOut = true), other("플랜테이션", "spirit", "rum"),
        other("하우스 와인", "wine"), other("콜라", "unknown"), other("오늘의 스피릿", "spirit", "other"),
    )
    val cocktails = listOf(
        other("올드 패션드", "cocktail", glass = "rock"), other("하이볼", "cocktail", glass = "highball"),
        other("드라이 마티니", "cocktail", glass = "martini"), other("마가리타", "cocktail", glass = "margarita"),
        other("모스코 뮬", "cocktail", glass = "mule"), other("오늘의 칵테일", "cocktail", soldOut = true),
    )
    val food = listOf(
        other("치즈 플레이트", "food", options = listOf(option(18000, "1인"), option(28000, "2인"))),
        other("하몽 멜론", "food", options = listOf(option(22000))),
        other("감자튀김", "food", options = listOf(option(9000, "하프"), option(14000, "레귤러"))),
        other("구운 견과류", "food", soldOut = true, options = listOf(option(8000))),
    )
    return BarDetailUiModel(
        barId = "sample-bar", name = "몰트하우스 봉천", address = "서울 관악구 봉천로 000, 2층",
        phone = "02-000-0000", latitude = null, longitude = null, publishedAtText = "갱신 2026.11.28",
        menuUpdatedText = "메뉴 갱신 2026.11.28", items = whiskies + drinks + cocktails + food,
    )
}
