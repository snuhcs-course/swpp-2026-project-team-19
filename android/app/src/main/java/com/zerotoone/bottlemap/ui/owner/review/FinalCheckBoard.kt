package com.zerotoone.bottlemap.ui.owner.review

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
 * 최종 확인 (final design 시안 12): before publishing, the owner sees the reviewed menu the way
 * a customer will read it, one menu board per photo. It replaces the "이대로 게시할까요?" sheet.
 *
 * The board is read from the review state as it is; it holds no state of its own. A name or a
 * price that is wrong is fixed on that menu's review card: tapping the line goes back to the card.
 */

/** How a line got onto the board, shown as a small mark under its name. */
enum class FinalCheckMark { AUTO, EDITED }

data class FinalCheckLine(
    val itemId: String,
    val name: String,
    val mark: FinalCheckMark?,
    /** Price by column for a whisky; for another menu, (option name or "", price) in order. */
    val prices: List<Pair<String, Double>>,
)

data class FinalCheckPage(
    val photoIndex: Int,
    /** Serving columns of the whisky table, glass sizes ascending and Bottle last. */
    val columns: List<String>,
    val whisky: List<FinalCheckLine>,
    val other: List<FinalCheckLine>,
)

object FinalCheckRules {
    const val BOTTLE = "Bottle"

    /** The column a whisky serving is listed under: "30ml" or "Bottle". */
    fun servingColumn(option: ReviewOption): String =
        if (option.bottle) BOTTLE else numberText(option.volume) + "ml"

    /** What a non-whisky option is called: its own label, else its size, else nothing. */
    fun optionName(option: ReviewOption): String = when {
        option.bottle -> BOTTLE
        !option.label.isNullOrBlank() -> option.label.trim()
        validVolume(option.volume) && !option.volumeFromDefault -> numberText(option.volume) + "ml"
        else -> ""
    }

    /**
     * A whisky the catalog matched by itself and the owner never had to decide on is "자동 매칭";
     * a line the owner had to check or correct is "내가 고침". Other lines carry no mark.
     */
    fun mark(x: ReviewItem): FinalCheckMark? = when {
        x.required -> FinalCheckMark.EDITED
        x.type == ReviewItemType.WHISKY && x.match == ReviewMatch.EXACT && x.linkedProductId != null ->
            FinalCheckMark.AUTO
        else -> null
    }

    private fun columnOrder(column: String): Double =
        if (column == BOTTLE) Double.MAX_VALUE else column.removeSuffix("ml").toDoubleOrNull() ?: Double.MAX_VALUE

    /**
     * One page per photo, in photo order, lines in the order they stand on the photo. Only what
     * will be published is on the board: excluded lines, lines merged into another card and cards
     * that still need the owner are left out (the last cannot exist when publishing is allowed).
     */
    fun pages(state: PhotoReviewState): List<FinalCheckPage> {
        val stats = PhotoReviewRules.stats(state)
        return (stats.ready + stats.other).groupBy { it.photoIndex }.toSortedMap().map { (photo, items) ->
            val ordered = items.sortedBy { PhotoReviewRules.photoLine(state, it) }
            val (whisky, other) = ordered.partition { it.type == ReviewItemType.WHISKY }
            val whiskyLines = whisky.map { x ->
                FinalCheckLine(x.id, x.name, mark(x), PhotoReviewRules.optionSummary(x)
                    .filter { validPrice(it.price) }.map { servingColumn(it) to it.price })
            }
            FinalCheckPage(
                photoIndex = photo,
                columns = whiskyLines.flatMap { line -> line.prices.map { it.first } }.distinct()
                    .sortedBy(::columnOrder),
                whisky = whiskyLines,
                other = other.map { x ->
                    FinalCheckLine(x.id, x.name, mark(x), PhotoReviewRules.optionSummary(x)
                        .filter { validPrice(it.price) }.map { optionName(it) to it.price })
                },
            )
        }
    }

    fun menuCount(pages: List<FinalCheckPage>): Int = pages.sumOf { it.whisky.size + it.other.size }

    fun markCount(pages: List<FinalCheckPage>, mark: FinalCheckMark): Int =
        pages.sumOf { page -> (page.whisky + page.other).count { it.mark == mark } }

    fun price(value: Double): String = NumberFormat.getNumberInstance(Locale.KOREA).format(value.toLong())
}

private val MarkAuto = Color(0xFFE9A135)
private val MarkEdited = Color(0xFF7FB79A)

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
    onEdit: (String) -> Unit,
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
            Text("손님에게 이렇게 보여요. 틀린 이름이나 가격을 누르면 그 메뉴로 돌아가 고칠 수 있어요.",
                style = uxText(13f, 400, UxColor.sub, lineHeight = 1.65f),
                modifier = Modifier.padding(top = 6.dp, bottom = 10.dp))
            if (pages.isNotEmpty()) Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween) {
                val current = pages[pager.currentPage.coerceIn(0, pages.lastIndex)]
                Text("메뉴판 ${current.photoIndex}번째 장 / ${pages.size}장", style = uxText(12f, 700),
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
private fun FinalCheckBoard(page: FinalCheckPage, enabled: Boolean, onEdit: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()
        .background(UxColor.surface, RoundedCornerShape(12.dp))
        .border(1.dp, UxColor.line, RoundedCornerShape(12.dp))
        .verticalScroll(rememberScrollState())
        .padding(horizontal = 14.dp, vertical = 16.dp)
        .testTag("final-check-board-${page.photoIndex}")) {
        if (page.whisky.isNotEmpty()) {
            BoardTitle("위스키")
            Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp), horizontalArrangement = Arrangement.End) {
                page.columns.forEach { column ->
                    Text(column, style = uxText(10f, 400, UxColor.sub), textAlign = TextAlign.End, maxLines = 1,
                        modifier = Modifier.width(PRICE_COLUMN_WIDTH.dp))
                }
            }
            page.whisky.forEach { line ->
                BoardRow(line, enabled, onEdit) {
                    page.columns.forEach { column ->
                        val price = line.prices.firstOrNull { it.first == column }?.second
                        Text(price?.let(FinalCheckRules::price) ?: "–",
                            style = uxText(13f, if (price == null) 400 else 600,
                                if (price == null) UxColor.muted else UxColor.text),
                            textAlign = TextAlign.End, maxLines = 1,
                            modifier = Modifier.width(PRICE_COLUMN_WIDTH.dp))
                    }
                }
            }
        }
        if (page.other.isNotEmpty()) {
            if (page.whisky.isNotEmpty()) Box(Modifier.height(18.dp))
            BoardTitle("그 외 메뉴")
            Box(Modifier.height(6.dp))
            page.other.forEach { line ->
                BoardRow(line, enabled, onEdit) {
                    Column(horizontalAlignment = Alignment.End) {
                        line.prices.forEach { (name, price) ->
                            Text((if (name.isEmpty()) "" else "$name  ") + FinalCheckRules.price(price),
                                style = uxText(13f, 600), maxLines = 1)
                        }
                        if (line.prices.isEmpty()) Text("–", style = uxText(13f, 400, UxColor.muted))
                    }
                }
            }
        }
    }
}

private const val PRICE_COLUMN_WIDTH = 74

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
    line: FinalCheckLine, enabled: Boolean, onEdit: (String) -> Unit, prices: @Composable () -> Unit,
) {
    Column(Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp)
            .quietClick(enabled = enabled) { onEdit(line.itemId) }
            .semantics { contentDescription = "${line.name} 고치기" }
            .testTag("final-check-line-${line.itemId}"),
            verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(line.name, style = uxText(13f, 700), maxLines = 1, overflow = TextOverflow.Ellipsis)
                line.mark?.let { mark ->
                    Row(verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        val color = if (mark == FinalCheckMark.AUTO) MarkAuto else MarkEdited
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
