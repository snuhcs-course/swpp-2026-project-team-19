package com.zerotoone.bottlemap.ui.customer

import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * How the bar detail menu is divided (final design 시안 14): four type tabs, and inside a tab the
 * back-bar shelves. Pure functions over the menu type fields of API spec 2.3; no Compose here.
 */
internal enum class P18MenuTab(val title: String) {
    WHISKY("위스키"), OTHER_DRINKS("기타 주류"), COCKTAIL("칵테일"), FOOD("안주"),
}

/** One page of the back bar. `title` is null for whisky shelves, which are not named. */
internal data class P18Shelf(val key: String, val title: String?, val items: List<BarMenuItemUiModel>)

internal const val P18_SHELF_COLUMNS = 4
internal const val P18_WHISKY_SHELF_SIZE = 12
internal const val P18_SHELF_UNKNOWN = "unknown"

/**
 * The category the screen works with. A server that does not send `menuCategory` yet still sends
 * `kind`: a whisky is whisky, anything else is not classified.
 */
internal fun p18MenuCategory(kind: String, menuCategory: String?): String {
    val sent = menuCategory?.trim()?.lowercase(Locale.ROOT).orEmpty()
    return when {
        sent.isNotEmpty() -> sent
        kind == "whisky" -> "whisky"
        else -> "unknown"
    }
}

internal fun p18MenuTab(item: BarMenuItemUiModel): P18MenuTab = p18MenuTab(item.menuCategory)

internal fun p18MenuTab(menuCategory: String): P18MenuTab = when (menuCategory) {
    "whisky" -> P18MenuTab.WHISKY
    "cocktail" -> P18MenuTab.COCKTAIL
    "food" -> P18MenuTab.FOOD
    // spirit, beer, wine, sake, unknown and any value a newer server adds.
    else -> P18MenuTab.OTHER_DRINKS
}

internal fun p18TabCounts(items: List<BarMenuItemUiModel>): Map<P18MenuTab, Int> {
    val counts = items.groupingBy(::p18MenuTab).eachCount()
    return P18MenuTab.entries.associateWith { counts[it] ?: 0 }
}

/** The tab a visit starts on: the searched product's tab, else the first tab that has a menu. */
internal fun p18InitialMenuTab(items: List<BarMenuItemUiModel>, highlightProductId: String?): P18MenuTab {
    val highlighted = highlightProductId?.takeIf { it.isNotEmpty() }
        ?.let { id -> items.firstOrNull { it.productId == id } }
    if (highlighted != null) return p18MenuTab(highlighted)
    val counts = p18TabCounts(items)
    return P18MenuTab.entries.firstOrNull { (counts[it] ?: 0) > 0 } ?: P18MenuTab.WHISKY
}

/** Shelf titles of the 기타 주류 tab, in the order the shelves stand. Unclassified is last. */
private val otherShelfTitles = linkedMapOf(
    "gin" to "진", "rum" to "럼", "tequila" to "데킬라", "vodka" to "보드카", "brandy" to "브랜디",
    "wine" to "와인", "beer" to "맥주", "sake" to "사케·전통주", P18_SHELF_UNKNOWN to "종류 미확인",
)

/**
 * The shelf an item of the 기타 주류 tab stands on. A spirit goes by its subtype; a spirit whose
 * type the menu does not say (`other`) and an unclassified item share the 종류 미확인 shelf.
 */
internal fun p18OtherShelfKey(item: BarMenuItemUiModel): String {
    val key = when (item.menuCategory) {
        "spirit" -> item.menuSubtype?.trim()?.lowercase(Locale.ROOT).orEmpty()
        else -> item.menuCategory
    }
    return if (key in otherShelfTitles) key else P18_SHELF_UNKNOWN
}

internal fun p18OtherShelfTitle(key: String): String = otherShelfTitles[key] ?: otherShelfTitles.getValue(P18_SHELF_UNKNOWN)

/** One shelf per type, in a fixed order, menu order inside a shelf. Empty types have no shelf. */
internal fun p18OtherShelves(items: List<BarMenuItemUiModel>): List<P18Shelf> {
    val byKey = items.groupBy(::p18OtherShelfKey)
    return otherShelfTitles.keys.mapNotNull { key ->
        byKey[key]?.let { P18Shelf(key, p18OtherShelfTitle(key), it) }
    }
}

/**
 * Whisky shelves: bottles of one brand stand together (brands in menu order, a bottle without a
 * brand after them), twelve to a shelf.
 */
internal fun p18WhiskyShelves(
    items: List<BarMenuItemUiModel>, shelfSize: Int = P18_WHISKY_SHELF_SIZE,
): List<P18Shelf> {
    val (branded, plain) = items.partition { !it.brandName.isNullOrBlank() }
    val ordered = branded.groupBy { it.brandName }.values.flatten() + plain
    return ordered.chunked(shelfSize.coerceAtLeast(1))
        .mapIndexed { index, shelf -> P18Shelf("whisky-$index", null, shelf) }
}

internal fun p18Shelves(tab: P18MenuTab, items: List<BarMenuItemUiModel>): List<P18Shelf> = when (tab) {
    P18MenuTab.WHISKY -> p18WhiskyShelves(items)
    P18MenuTab.OTHER_DRINKS -> p18OtherShelves(items)
    else -> emptyList()
}

/** Only the two bottle tabs have a back bar; cocktails are blocks and food is a menu board. */
internal fun p18TabHasShelves(tab: P18MenuTab): Boolean = tab == P18MenuTab.WHISKY || tab == P18MenuTab.OTHER_DRINKS

internal fun p18ShelfPosition(index: Int, count: Int): String = "선반 ${index + 1} / $count"

/** The eight glass icons of the cocktail blocks (API spec 2.3 `Glass`). */
internal enum class P18Glass { ROCK, HIGHBALL, MARTINI, COUPE, MARGARITA, MULE, WINE, TIKI }

/** Null for a cocktail whose glass the menu does not say; the block then shows the default glass. */
internal fun p18Glass(glass: String?): P18Glass? = when (glass?.trim()?.lowercase(Locale.ROOT)) {
    "rock" -> P18Glass.ROCK
    "highball" -> P18Glass.HIGHBALL
    "martini" -> P18Glass.MARTINI
    "coupe" -> P18Glass.COUPE
    "margarita" -> P18Glass.MARGARITA
    "mule" -> P18Glass.MULE
    "wine" -> P18Glass.WINE
    "tiki" -> P18Glass.TIKI
    else -> null
}

/** A food option's name on the menu board: its label, else its amount, else nothing (price only). */
internal fun p18BoardOptionLabel(option: BarMenuOptionUiModel): String =
    option.label?.trim()?.takeIf { it.isNotEmpty() } ?: option.pourMl?.let { "${it}ml" }.orEmpty()

/** A menu board entry is one line (name ... price) when its only option has no name of its own. */
internal fun p18BoardSingleLine(item: BarMenuItemUiModel): Boolean =
    item.options.size == 1 && p18BoardOptionLabel(item.options.single()).isEmpty()

private val menuUpdatedFormatter = DateTimeFormatter.ofPattern("yyyy.MM.dd").withZone(ZoneId.of("Asia/Seoul"))

/** "메뉴 갱신 2026.11.28" in Seoul time; null for a time the app cannot read. */
internal fun p18MenuUpdatedText(publishedAt: String): String? =
    runCatching { "메뉴 갱신 " + menuUpdatedFormatter.format(Instant.parse(publishedAt)) }.getOrNull()

/** Whether the option's period discount is on at `now`: from its start up to, not at, its end. */
internal fun p18DiscountActive(option: BarMenuOptionUiModel, now: Instant): Boolean {
    val discount = option.discount ?: return false
    if (option.priceKrw == null) return false
    return runCatching { now >= Instant.parse(discount.startsAt) && now < Instant.parse(discount.endsAt) }
        .getOrDefault(false)
}
