package com.zerotoone.bottlemap.ui.owner.review

import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.ui.common.UxColor
import com.zerotoone.bottlemap.ui.common.UxMainButton
import com.zerotoone.bottlemap.ui.common.quietClick
import com.zerotoone.bottlemap.ui.common.uxText
import com.zerotoone.bottlemap.ui.owner.MenuPhotoSteps
import com.zerotoone.bottlemap.ui.owner.V4Toolbar
import java.text.NumberFormat
import java.util.Locale

/*
 * 최종 확인 (final design 시안 12): before publishing, the owner sees the reviewed menu as the
 * items it will become, one menu board per photo. It replaces the "이대로 게시할까요?" sheet.
 *
 * The board is read from the review state as it is; it holds no state of its own. A name or a
 * price that is wrong is fixed on that menu's review card: tapping the line goes back to the card.
 * The prices are the list prices the owner reviewed. A period discount is not part of a review
 * (API spec 8.7 decides on the server whether one carries over), so the board does not show any.
 */

/** How a line got onto the board, shown as a small mark under its name. */
enum class FinalCheckMark { AUTO, EDITED }

/** The parts of a board, the tabs the customer's menu is divided into (API spec 2.3). */
enum class FinalCheckSection(val title: String) {
    WHISKY("위스키"), OTHER_DRINKS("기타 주류"), COCKTAIL("칵테일"), FOOD("안주"),
}

data class FinalCheckLine(
    /** The first line of the menu in menu order: where it stands and what it is called. */
    val itemId: String,
    /** Every review line published as this item, in menu order: a tap opens all of their cards. */
    val itemIds: List<String>,
    val name: String,
    val mark: FinalCheckMark?,
    /** Price by column for a whisky; for another menu, (option name or "", price) in order. */
    val prices: List<Pair<String, Double>>,
    /** The server looks for this whisky's product again when it publishes ([FinalCheckRules.rematched]). */
    val rematched: Boolean = false,
)

data class FinalCheckPage(
    val photoIndex: Int,
    /** Serving columns of the whisky table, glass sizes ascending and Bottle last. */
    val columns: List<String>,
    val whisky: List<FinalCheckLine>,
    /** The non-whisky sections that have a menu, in the order of [FinalCheckSection]. */
    val others: List<Pair<FinalCheckSection, List<FinalCheckLine>>>,
) {
    val lines: List<FinalCheckLine> get() = whisky + others.flatMap { it.second }
}

object FinalCheckRules {
    const val BOTTLE = "Bottle"

    /** With more whisky columns than this, a row lists its own servings instead of a table. */
    const val MAX_TABLE_COLUMNS = 2

    /** The column a whisky serving is listed under: "30ml" or "Bottle". */
    fun servingColumn(option: ReviewOption): String =
        if (option.bottle) BOTTLE else numberText(option.volume) + "ml"

    /**
     * What a non-whisky option is called once published, as the customer screens write a serving
     * (`servingDisplayLabel`): Bottle, else its size, else its own label, else nothing. A size
     * wins over a label because a sized serving is published without one (ownerFinalReviewOptions).
     * That includes a "잔" the review filled with the bar's default pour: it is published with that size.
     */
    fun optionName(option: ReviewOption): String = when {
        option.bottle -> BOTTLE
        validVolume(option.volume) -> numberText(option.volume) + "ml"
        else -> option.label?.trim().orEmpty()
    }

    /** The servings the bar's menu has now for this line's item: of its product, or of its name. */
    private fun existingServings(x: ReviewItem): List<ReviewPriceCandidate> =
        x.linkedProductId?.let { x.existingServingPricesByProductId[it].orEmpty() }
            ?: x.priceCandidates.filter { it.existing }

    /** A serving the menu keeps, named as the customer screens write it: also a whisky's "잔" without a size. */
    private fun existingName(candidate: ReviewPriceCandidate): String = when {
        candidate.bottle -> BOTTLE
        candidate.volumeMl != null -> "${candidate.volumeMl}ml"
        else -> candidate.label?.trim().orEmpty()
    }

    /**
     * API spec 8.11: when the owner corrected a whisky's name, or made a non-whisky line a whisky,
     * the server matches the line again by its name while publishing. The product it ends up with,
     * and so which lines become one item (8.12), is not known on the device.
     */
    fun rematched(x: ReviewItem): Boolean = x.type == ReviewItemType.WHISKY && (
        x.classificationSnapshot?.type == ReviewItemType.OTHER ||
            PhotoReviewRules.normalizedUnlinkedMenuName(x.name) !=
            PhotoReviewRules.normalizedUnlinkedMenuName(x.recognizedName))

    private fun offerKey(bottle: Boolean, price: Int, volume: Int?) = Triple(bottle, price, if (bottle) null else volume)

    /**
     * Whether the owner changed what the system read or decided for the line: its name, its kind,
     * the product it is linked to, or a serving (size or price). The review's `required` flag is
     * not this: on a review from the server every product line is `required`.
     */
    fun edited(x: ReviewItem): Boolean {
        if (x.name.trim() != x.recognizedName.trim() || x.classificationSnapshot != null) return true
        if (x.linkedProductId != x.recognizedProductId) return true
        val read = PhotoReviewRules.recognizedOffers(x).mapNotNull { offer ->
            offer.priceKrw?.let { offerKey(offer.bottle, it, offer.volumeMl) }
        }.toSet()
        val now = PhotoReviewRules.optionSummary(x).filter { validPrice(it.price) }.map { option ->
            offerKey(option.bottle, option.price.toInt(),
                option.volume.takeIf { validVolume(it) && !option.volumeFromDefault }?.toInt())
        }.toSet()
        return read != now
    }

    /**
     * "내가 고침" for a line the owner changed ([edited]); "자동 매칭" for a whisky that still has
     * the product the system linked, with nothing changed. Other lines carry no mark.
     */
    fun mark(x: ReviewItem): FinalCheckMark? = when {
        edited(x) -> FinalCheckMark.EDITED
        x.type == ReviewItemType.WHISKY && x.linkedProductId != null -> FinalCheckMark.AUTO
        else -> null
    }

    /** The part of the customer's menu a non-whisky category is shown in. */
    fun section(menuCategory: String?): FinalCheckSection = when (menuCategory) {
        "cocktail" -> FinalCheckSection.COCKTAIL
        "food" -> FinalCheckSection.FOOD
        else -> FinalCheckSection.OTHER_DRINKS
    }

    private fun columnOrder(column: String): Double =
        if (column == BOTTLE) Double.MAX_VALUE else column.removeSuffix("ml").toDoubleOrNull() ?: Double.MAX_VALUE

    /**
     * Lines that become one published item (API spec 8.12): the same product, or the same name key.
     * A line the server matches again ([rematched]) stands alone, because its product can change.
     */
    private fun itemKey(x: ReviewItem): String = if (rematched(x)) "line:${x.id}" else x.linkedProductId?.let { "product:$it" }
        ?: PhotoReviewRules.normalizedUnlinkedMenuName(x.name).ifEmpty { null }?.let { "name:$it" }
        ?: "line:${x.id}"

    /**
     * One page per photo, in photo order, with the items that will be published. Excluded lines,
     * lines merged into another card and cards that still need the owner are left out (the last
     * cannot exist when publishing is allowed).
     *
     * Lines the server publishes as one item are one line here, as API spec 8.12 joins them: on
     * the page and at the place of the first line in menu order, a whisky when any of them is one,
     * with the category of the first line that has one, and the options of every line in order
     * with equal ones kept once.
     */
    fun pages(state: PhotoReviewState): List<FinalCheckPage> {
        val stats = PhotoReviewRules.stats(state)
        val inMenuOrder = (stats.ready + stats.other)
            .sortedWith(compareBy({ it.photoIndex }, { PhotoReviewRules.photoLine(state, it) }))
        val items = LinkedHashMap<String, MutableList<ReviewItem>>()
        inMenuOrder.forEach { x -> items.getOrPut(itemKey(x)) { mutableListOf() } += x }

        return items.values.groupBy { it.first().photoIndex }.toSortedMap().map { (photo, groups) ->
            val whisky = mutableListOf<FinalCheckLine>()
            val others = mutableMapOf<FinalCheckSection, MutableList<FinalCheckLine>>()
            groups.forEach { lines ->
                val first = lines.first()
                val isWhisky = lines.any { it.type == ReviewItemType.WHISKY }
                val marks = lines.map(::mark)
                val options = lines.flatMap { PhotoReviewRules.optionSummary(it).filter { o -> validPrice(o.price) } }
                // Servings the menu has and no line of the photo updates stay on the item
                // (ownerFinalReviewOptions keeps them in the request), so they are on the board.
                val reviewed = options.associate { PhotoReviewRules.servingKey(it) to it.price.toInt() }
                val existing = lines.flatMap(::existingServings).distinctBy { it.servingKey }
                val kept = existing.filter { it.servingKey !in reviewed }
                // API spec 3.14.4: an item whose servings and prices are all as they are on the
                // menu is not changed, so it keeps its current name unless the owner wrote one.
                val unchanged = existing.isNotEmpty() && lines.none { it.name.trim() != it.recognizedName.trim() } &&
                    reviewed.all { (key, price) -> existing.any { it.servingKey == key && it.priceKrw == price } }
                val currentName = first.linkedProductId?.let(first.existingMenuNameByProductId::get)
                val line = FinalCheckLine(
                    itemId = first.id, itemIds = lines.map { it.id },
                    name = currentName?.takeIf { unchanged } ?: first.name,
                    mark = if (FinalCheckMark.EDITED in marks) FinalCheckMark.EDITED else marks.first(),
                    prices = (options.map { (if (isWhisky) servingColumn(it) else optionName(it)) to it.price } +
                        kept.map { existingName(it) to it.priceKrw.toDouble() })
                        // One price per serving: when lines of one item disagree, the server
                        // publishes the earlier line's price (API spec 8.12).
                        .distinctBy { it.first },
                    rematched = lines.any(::rematched),
                )
                if (isWhisky) whisky += line
                else {
                    val category = lines.firstNotNullOfOrNull { x ->
                        x.menuCategory?.takeIf { it != "unknown" && it != "whisky" }
                    }
                    others.getOrPut(section(category)) { mutableListOf() } += line
                }
            }
            FinalCheckPage(
                photoIndex = photo,
                columns = whisky.flatMap { line -> line.prices.map { it.first } }.distinct().sortedBy(::columnOrder),
                whisky = whisky,
                others = FinalCheckSection.entries.mapNotNull { section -> others[section]?.let { section to it.toList() } },
            )
        }
    }

    fun menuCount(pages: List<FinalCheckPage>): Int = pages.sumOf { it.lines.size }

    fun markCount(pages: List<FinalCheckPage>, mark: FinalCheckMark): Int =
        pages.sumOf { page -> page.lines.count { it.mark == mark } }

    fun rematchCount(pages: List<FinalCheckPage>): Int = pages.sumOf { page -> page.lines.count { it.rematched } }

    fun price(value: Double): String = NumberFormat.getNumberInstance(Locale.KOREA).format(value.toLong())
}

// The two marks use the theme's accent and success colours, so they read on both themes.


/**
 * The 최종 확인 layer over the review list. `onEdit` takes the owner to a menu's review card;
 * `onBack` returns to the list without publishing.
 */
@Composable
internal fun FinalCheckLayer(
    state: PhotoReviewState,
    publishing: Boolean,
    canPublish: Boolean,
    onBack: () -> Unit,
    onEdit: (List<String>) -> Unit,
    onPublish: () -> Unit,
) {
    val pages = FinalCheckRules.pages(state)
    val preview = PhotoReviewRules.publicationPreview(state)
    val pager = rememberPagerState { pages.size }
    Column(Modifier.fillMaxSize().background(UxColor.bg)
        // Taps must not reach the review list under the layer.
        .pointerInput(Unit) { detectTapGestures { } }.testTag("review-publish-sheet")) {
        Box(Modifier.testTag("review-publish-sheet-cancel")) { V4Toolbar(null, onBack = { if (!publishing) onBack() }) }
        Column(Modifier.fillMaxWidth().padding(horizontal = 18.dp)) {
            MenuPhotoSteps(step = 3, labels = listOf("사진 올리기", "읽기", "확인", "최종 확인", "더하기"))
        }
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 18.dp)) {
            Text("최종 확인", style = uxText(21f, 700, serif = true), modifier = Modifier.testTag("final-check-title"))
            Text("이 이름과 정가로 메뉴판에 올라가요. 틀린 줄을 누르면 그 메뉴로 돌아가 고칠 수 있어요.",
                style = uxText(13f, 400, UxColor.sub, lineHeight = 1.65f),
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
            if (pages.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                val current = pages[pager.currentPage.coerceIn(0, pages.lastIndex)]
                // The photo's own number, then the place among the boards: a photo with no menu
                // to publish has no board, so the two can differ.
                Text("메뉴판 사진 ${current.photoIndex} · ${pager.currentPage + 1} / ${pages.size}", style = uxText(12f, 700),
                    modifier = Modifier.testTag("final-check-page"))
                if (pages.size > 1) Row(verticalAlignment = Alignment.CenterVertically) {
                    pages.indices.forEach { index ->
                        val on = index == pager.currentPage
                        Box(Modifier.padding(horizontal = 3.dp).size(width = if (on) 14.dp else 5.dp, height = 5.dp)
                            .background(if (on) UxColor.gold else UxColor.muted, CircleShape))
                    }
                }
            }
        }
        HorizontalPager(pager, Modifier.weight(1f).padding(top = 10.dp),
            contentPadding = PaddingValues(start = 20.dp, end = if (pages.size > 1) 34.dp else 20.dp),
            pageSpacing = 10.dp, verticalAlignment = Alignment.Top) { index ->
            FinalCheckBoard(pages[index], enabled = !publishing, onEdit = onEdit)
        }
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, top = 10.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("자동 매칭 ${FinalCheckRules.markCount(pages, FinalCheckMark.AUTO)} · " +
                "내가 고친 것 ${FinalCheckRules.markCount(pages, FinalCheckMark.EDITED)}" +
                (if (pages.size > 1) " · 옆으로 넘겨 다음 장" else ""),
                style = uxText(11f, 400, UxColor.sub), modifier = Modifier.testTag("final-check-legend"))
            // API spec 8.11: the board cannot know the product of these lines, so it says so.
            FinalCheckRules.rematchCount(pages).takeIf { it > 0 }?.let { count ->
                Text("이름을 고친 위스키 ${count}개는 게시할 때 고친 이름으로 제품을 다시 찾아요. " +
                    "같은 제품의 다른 줄과 한 메뉴로 합쳐질 수 있어요.",
                    style = uxText(11f, 400, UxColor.sub), modifier = Modifier.testTag("final-check-rematch-note"))
            }
            // UAT 4.5-12: the factual breakdown the publish sheet showed stays on this step.
            Text("기존 가격 변경 ${preview.changedExistingPrices}건 · " +
                "연결 없이 등록할 메뉴 ${preview.publishWithoutProduct}건",
                style = uxText(11f, 400, UxColor.sub))
            UxMainButton(if (publishing) "게시 중..." else "메뉴 ${FinalCheckRules.menuCount(pages)}개 게시하기",
                onPublish, Modifier.testTag("review-publish-sheet-confirm"), enabled = canPublish && !publishing)
        }
    }
}

@Composable
private fun FinalCheckBoard(page: FinalCheckPage, enabled: Boolean, onEdit: (List<String>) -> Unit) {
    Column(Modifier.fillMaxWidth()
        .background(UxColor.surface, RoundedCornerShape(12.dp))
        .border(1.dp, UxColor.line, RoundedCornerShape(12.dp))
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 14.dp, vertical = 16.dp)
        .testTag("final-check-board-${page.photoIndex}")) {
        // A table needs room for the name beside its price columns: with many columns or large
        // text each whisky lists its own servings instead, so the name never loses its width.
        val table = page.columns.size <= FinalCheckRules.MAX_TABLE_COLUMNS && LocalDensity.current.fontScale <= 1.3f
        if (page.whisky.isNotEmpty()) {
            BoardTitle(FinalCheckSection.WHISKY.title)
            if (table) Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.End) {
                page.columns.forEach { column ->
                    Text(column, style = uxText(10f, 400, UxColor.sub), textAlign = TextAlign.End, maxLines = 1,
                        modifier = Modifier.width(PRICE_COLUMN_WIDTH.dp))
                }
            } else Box(Modifier.height(6.dp))
            page.whisky.forEach { line ->
                BoardRow(line, enabled, onEdit) {
                    if (table) page.columns.forEach { column ->
                        val price = line.prices.firstOrNull { it.first == column }?.second
                        Text(price?.let(FinalCheckRules::price) ?: "–",
                            style = uxText(13f, if (price == null) 400 else 600,
                                if (price == null) UxColor.muted else UxColor.text),
                            textAlign = TextAlign.End, maxLines = 1,
                            modifier = Modifier.width(PRICE_COLUMN_WIDTH.dp))
                    } else NamedPrices(line)
                }
            }
        }
        page.others.forEachIndexed { index, (section, lines) ->
            if (index > 0 || page.whisky.isNotEmpty()) Box(Modifier.height(18.dp))
            Box(Modifier.testTag("final-check-section-${section.name}")) { BoardTitle(section.title) }
            Box(Modifier.height(6.dp))
            lines.forEach { line -> BoardRow(line, enabled, onEdit) { NamedPrices(line) } }
        }
    }
}

/** The prices of a line one under another, each after its option name ("Bottle  180,000"). */
@Composable
private fun NamedPrices(line: FinalCheckLine) {
    // Measured before the name, so its width is bounded and a long option name wraps inside it.
    Column(Modifier.widthIn(max = NAMED_PRICES_MAX_WIDTH.dp).padding(vertical = 6.dp), horizontalAlignment = Alignment.End) {
        line.prices.forEach { (name, price) ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                if (name.isNotEmpty()) Text(name, style = uxText(11f, 400, UxColor.sub), textAlign = TextAlign.End,
                    modifier = Modifier.weight(1f, fill = false))
                Text(FinalCheckRules.price(price), style = uxText(13f, 600), maxLines = 1)
            }
        }
        if (line.prices.isEmpty()) Text("–", style = uxText(13f, 400, UxColor.muted))
    }
}

private const val PRICE_COLUMN_WIDTH = 74
private const val NAMED_PRICES_MAX_WIDTH = 168

@Composable
private fun BoardTitle(title: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(Modifier.weight(1f).height(1.dp).background(UxColor.muted))
        Text(title, style = uxText(17f, 400, serif = true))
        Box(Modifier.weight(1f).height(1.dp).background(UxColor.muted))
    }
}

/** One menu: its name and mark at the left, its prices at the right. The whole line goes to its card. */
@Composable
private fun BoardRow(
    line: FinalCheckLine, enabled: Boolean, onEdit: (List<String>) -> Unit, prices: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .quietClick(enabled = enabled) { onEdit(line.itemIds) }
            .semantics { contentDescription = "${line.name} 고치기" }
            .testTag("final-check-line-${line.itemId}"),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(line.name, style = uxText(13f, 700), maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.testTag("final-check-name-${line.itemId}"))
                line.mark?.let { mark ->
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val color = if (mark == FinalCheckMark.AUTO) BottleMapColors.primary else BottleMapColors.success
                        Box(Modifier.size(5.dp).background(color, CircleShape))
                        Text(if (mark == FinalCheckMark.AUTO) "자동 매칭" else "내가 고침", style = uxText(10f, 400, color))
                    }
                }
            }
            prices()
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(UxColor.line))
    }
}
