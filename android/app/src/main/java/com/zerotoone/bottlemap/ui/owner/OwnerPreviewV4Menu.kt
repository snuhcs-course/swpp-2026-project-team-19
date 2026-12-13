package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import androidx.compose.ui.platform.testTag
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.data.owner.MockBar
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockBrand
import com.zerotoone.bottlemap.data.owner.MockPreview
import com.zerotoone.bottlemap.network.BarMenuDiscountDto
import com.zerotoone.bottlemap.ui.customer.BarMenuItemUiModel
import com.zerotoone.bottlemap.ui.customer.BarMenuOptionUiModel
import com.zerotoone.bottlemap.ui.customer.P18BackBar
import com.zerotoone.bottlemap.ui.customer.P18CocktailBlocks
import com.zerotoone.bottlemap.ui.customer.P18DetailCategoryChevron
import com.zerotoone.bottlemap.ui.customer.P18FoodBoard
import com.zerotoone.bottlemap.ui.customer.P18MenuItemSheet
import com.zerotoone.bottlemap.ui.customer.P18MenuModeToggle
import com.zerotoone.bottlemap.ui.customer.P18MenuTab
import com.zerotoone.bottlemap.ui.customer.P18MenuTypeChips
import com.zerotoone.bottlemap.ui.customer.formatBarMenuOption
import com.zerotoone.bottlemap.ui.customer.p18InitialMenuTab
import com.zerotoone.bottlemap.ui.customer.p18MenuTab
import com.zerotoone.bottlemap.ui.customer.p18Shelves
import com.zerotoone.bottlemap.ui.customer.p18TabCounts
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize

internal fun ownerV4Category(category: String): String = when (category.lowercase()) {
    "whisky", "whiskey" -> "위스키"
    "brandy" -> "브랜디"
    "cocktail" -> "칵테일"
    "snack" -> "안주"
    "otheralcohol" -> "기타 주류"
    "gin" -> "진"
    "rum" -> "럼"
    "wine" -> "와인"
    "beer" -> "맥주"
    "other" -> "기타"
    else -> category
}

/** UI-only grouping. Other-alcohol subtypes do not change a product's API category. */
internal fun ownerV4Category(product: MockCatalogProduct?): String {
    if (product?.category?.equals("otherAlcohol", ignoreCase = true) == true) {
        val subtype = product.otherAlcoholKind?.trim()
        if (!subtype.isNullOrEmpty()) return subtype
    }
    return ownerV4Category(product?.category ?: "기타")
}

/** The menu category the customer screens use (API 2.3), from the published row or its product. */
internal fun ownerPreviewMenuCategory(item: MockBarMenuItem, product: MockCatalogProduct?): String =
    item.menuCategory?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        ?: when (product?.category?.trim()?.lowercase()) {
            "whisky", "whiskey" -> "whisky"
            "cocktail" -> "cocktail"
            "snack", "food" -> "food"
            "beer" -> "beer"
            "wine" -> "wine"
            "brandy", "gin", "rum" -> "spirit"
            else -> "unknown"
        }

/**
 * The spirit shelf a customer sees: the published subtype, else (a local row) the catalogue
 * category. An unlinked live row's product is only "otherAlcohol", so it never decides the shelf.
 */
internal fun ownerPreviewMenuSubtype(
    item: MockBarMenuItem, product: MockCatalogProduct?, category: String,
): String? = if (category != "spirit") null
    else item.menuSubtype?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        ?: product?.category?.trim()?.lowercase()?.takeIf { it in setOf("brandy", "gin", "rum") }

/** The preview's menu as the customer bar screen models it, for its shelves (CustomerP18MenuTabs.kt). */
internal fun ownerPreviewMenuItems(
    preview: MockPreview?, brandCatalog: List<MockBrand>,
): List<BarMenuItemUiModel> = preview?.visibleMenu.orEmpty().map { item ->
    val product = preview?.products?.firstOrNull { it.productId == item.productId }
    val category = ownerPreviewMenuCategory(item, product)
    BarMenuItemUiModel(
        menuBoardEntryId = item.barMenuItemId,
        productId = item.productId,
        menuDisplayName = item.displayNameOverride ?: product?.displayName.orEmpty(),
        options = item.options.map { option ->
            BarMenuOptionUiModel(
                text = formatBarMenuOption(option.label, option.pourMl, option.priceKrw),
                pourMl = option.pourMl, label = option.label, priceKrw = option.priceKrw,
                discount = option.discount?.let {
                    BarMenuDiscountDto(it.discountedPriceKrw,
                        Instant.ofEpochMilli(it.startAtEpochMs).toString(),
                        Instant.ofEpochMilli(it.endAtEpochMs).toString())
                },
            )
        },
        brandName = brandCatalog.firstOrNull { it.brandId == product?.brandId }?.name,
        category = product?.category ?: "whisky",
        soldOut = item.soldOut,
        brandId = product?.brandId,
        menuCategory = category,
        menuSubtype = ownerPreviewMenuSubtype(item, product, category),
    )
}

/** Customer and Owner use identical menu rows; customer never displays sold-out products. */
@Composable
internal fun OwnerPreviewV4Menu(
    bar: MockBar, preview: MockPreview?, brandCatalog: List<MockBrand>, nowEpochMs: Long,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var openCategories by rememberSaveable { mutableStateOf(listOf("위스키")) }
    // The customer bar screen's back-bar shelves; the list stays the default view here.
    var shelfMode by rememberSaveable { mutableStateOf(false) }
    val details = preview?.visibleMenu.orEmpty().map { item ->
        val product = preview?.products?.firstOrNull { it.productId == item.productId }
        item to product
    }
    val found = details.filter { (item, product) ->
        val brand = brandCatalog.firstOrNull { it.brandId == product?.brandId }?.name.orEmpty()
        query.isBlank() || listOfNotNull(item.displayNameOverride, product?.displayName, brand)
            .any { it.contains(query.trim(), ignoreCase = true) }
    }
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("메뉴", color = V4Color.text, fontSize = BottleMapTextSize.legacySectionTitle16,
                fontWeight = FontWeight.Bold)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("최근 갱신 " + ownerDisplayDate(bar.lastMenuPublishedAtEpochMs),
                    color = V4Color.sub, fontSize = BottleMapTextSize.legacyMeta11)
                P18MenuModeToggle(shelfMode) { shelfMode = it }
            }
        }
        V4SearchField(query, { query = it }, "owner-preview-menu-search", "메뉴 검색")
        if (shelfMode) {
            val shown = found.map { it.first.barMenuItemId }.toSet()
            OwnerPreviewShelves(
                ownerPreviewMenuItems(preview, brandCatalog).filter { it.menuBoardEntryId in shown },
                nowEpochMs,
            )
            return@Column
        }
        if (found.isEmpty()) {
            Text(if (query.isBlank()) "등록된 메뉴가 없어요." else "검색 결과가 없어요.",
                color = V4Color.sub, fontSize = BottleMapTextSize.caption)
        }
        val groups = found.groupBy { (_, product) ->
            ownerV4Category(product)
        }
        groups.forEach { (category, entries) ->
            val open = query.isNotBlank() || category in openCategories
            Column(Modifier.fillMaxWidth()) {
                Row(Modifier.fillMaxWidth()
                    .heightIn(min = BottleMapSizes.minTouchTarget)
                    .clip(RoundedCornerShape(8.dp))
                    .background(V4Color.surface)
                    .ownerQuietClick {
                        openCategories = if (open) openCategories - category
                            else openCategories + category
                    }.padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(category, color = V4Color.text,
                        fontWeight = FontWeight.Bold, fontSize = BottleMapTextSize.legacySectionLabel14,
                        modifier = Modifier.weight(1f))
                    P18DetailCategoryChevron(open=open)
                }
                if (open) {
                    val byBrand = if (category == "위스키" || category == "브랜디") {
                        entries.groupBy { (_, product) ->
                            brandCatalog.firstOrNull { it.brandId == product?.brandId }?.name
                                ?: "기타 브랜드"
                        }
                    } else mapOf("" to entries)
                    byBrand.entries.forEachIndexed { groupIndex, group ->
                        if (category == "위스키" || category == "브랜디") {
                            Text(group.key, modifier = Modifier.padding(
                                start = 4.dp, top = 18.dp, bottom = 8.dp),
                                fontSize = BottleMapTextSize.legacySectionLabel13, fontWeight = FontWeight.Bold,
                                color = V4Color.primary)
                        } else Spacer(Modifier.height(8.dp))
                        group.value.forEachIndexed { index, (item, product) ->
                            OwnerMenuFlatRow(
                                item = item, product = product,
                                nowEpochMs = nowEpochMs, showStatus = item.soldOut
                            )
                            if (index < group.value.lastIndex)
                                HorizontalDivider(color = V4Color.line, thickness = 1.dp)
                        }
                        if (groupIndex < byBrand.size - 1) {
                            Spacer(Modifier.height(8.dp))
                            HorizontalDivider(color = V4Color.line, thickness = 2.dp)
                        }
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
    }
}

/** The customer screen's menu by type: back-bar shelves for bottles, boards for cocktails and food. */
@Composable
private fun OwnerPreviewShelves(items: List<BarMenuItemUiModel>, nowEpochMs: Long) {
    val at = ZonedDateTime.ofInstant(Instant.ofEpochMilli(nowEpochMs), ZoneId.of("Asia/Seoul"))
    var tab by rememberSaveable { mutableStateOf(p18InitialMenuTab(items, null).name) }
    var opened by remember { mutableStateOf<BarMenuItemUiModel?>(null) }
    opened?.let { item -> P18MenuItemSheet(item, at) { opened = null } }
    val selected = P18MenuTab.valueOf(tab)
    val tabItems = items.filter { p18MenuTab(it) == selected }
    Column(Modifier.fillMaxWidth().testTag("owner-preview-shelves"),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        P18MenuTypeChips(p18TabCounts(items), selected, tagPrefix = "owner-preview-menu-type") {
            tab = it.name
        }
        when {
            tabItems.isEmpty() -> Text("${selected.title} 메뉴가 없어요",
                color = V4Color.sub, fontSize = BottleMapTextSize.caption)
            selected == P18MenuTab.COCKTAIL -> P18CocktailBlocks(tabItems, at)
            selected == P18MenuTab.FOOD -> P18FoodBoard(tabItems, at)
            else -> P18BackBar(p18Shelves(selected, tabItems)) { opened = it }
        }
    }
}
