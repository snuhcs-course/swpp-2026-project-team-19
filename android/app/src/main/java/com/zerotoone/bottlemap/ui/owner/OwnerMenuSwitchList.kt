package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.ui.common.KoreanWordWrap
import com.zerotoone.bottlemap.ui.common.servingDisplayLabel
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import com.zerotoone.bottlemap.ui.theme.BottleMapTypeScale

/**
 * 시안 9 (판매 스위치): the owner menu list. Every row carries its sale switch, a row tap opens
 * the editor, and 전체 / 판매 중 / 품절 chips filter the list.
 */
internal enum class OwnerMenuStockFilter(val label: String, val tag: String) {
    ALL("전체", "all"), ON_SALE("판매 중", "on-sale"), SOLD_OUT("품절", "sold-out");

    fun accepts(item: MockBarMenuItem): Boolean = when (this) {
        ALL -> true
        ON_SALE -> !item.soldOut
        SOLD_OUT -> item.soldOut
    }

    /** The line shown when the filter leaves nothing to list. */
    val emptyText: String get() = when (this) {
        ALL -> "등록된 메뉴가 없어요."
        ON_SALE -> "판매 중인 메뉴가 없어요."
        SOLD_OUT -> "품절인 메뉴가 없어요."
    }

    companion object {
        fun fromTag(tag: String): OwnerMenuStockFilter = entries.firstOrNull { it.tag == tag } ?: ALL
    }
}

/** How many of [items] each chip would show; the counts follow the search, not the chip. */
internal fun ownerMenuStockCounts(items: List<MockBarMenuItem>): Map<OwnerMenuStockFilter, Int> =
    OwnerMenuStockFilter.entries.associateWith { filter -> items.count(filter::accepts) }

/** The price line under a menu name: "30ml 13,000원 · Bottle 230,000원". */
internal fun ownerMenuSwitchPriceLine(item: MockBarMenuItem, atEpochMs: Long): String =
    if (item.options.isEmpty()) "가격 없음" else item.options.joinToString(" · ") { option ->
        listOf(servingDisplayLabel(option.pourMl, option.label), "%,d원".format(option.displayPrice(atEpochMs)))
            .filter { it.isNotBlank() }.joinToString(" ")
    }

@Composable
internal fun OwnerMenuStockChips(
    selected: OwnerMenuStockFilter,
    counts: Map<OwnerMenuStockFilter, Int>,
    onSelect: (OwnerMenuStockFilter) -> Unit,
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OwnerMenuStockFilter.entries.forEach { filter ->
            val on = filter == selected
            val shape = RoundedCornerShape(100.dp)
            Box(Modifier.heightIn(min = BottleMapSizes.minTouchTarget)
                .background(if (on) V4Color.primary else V4Color.background, shape)
                .border(1.dp, if (on) V4Color.primary else V4Color.line, shape)
                .selectable(selected = on, role = Role.Tab, onClick = { onSelect(filter) })
                .padding(horizontal = 16.dp)
                .testTag("manual-menu-filter-" + filter.tag),
                contentAlignment = Alignment.Center) {
                Text("${filter.label} ${counts[filter] ?: 0}",
                    color = if (on) BottleMapColors.onPrimary else V4Color.text,
                    fontSize = BottleMapTextSize.label,
                    fontWeight = if (on) FontWeight.Bold else FontWeight.Normal, maxLines = 1)
            }
        }
    }
}

/** "위스키 42 · 행을 누르면 수정" on the left, "판매" over the switches on the right. */
@Composable
internal fun OwnerMenuSwitchSectionHeader(
    category: String, count: Int, guidance: String?, guidanceIsWarning: Boolean,
) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(buildAnnotatedString {
                append("$category $count")
                if (guidance != null) withStyle(SpanStyle(
                    color = if (guidanceIsWarning) V4Color.primary else V4Color.sub)) {
                    append(" · $guidance")
                }
            },
            modifier = Modifier.weight(1f)
                .then(if (guidance != null) Modifier.testTag("manual-menu-edit-guidance") else Modifier),
            color = V4Color.sub, fontSize = BottleMapTextSize.caption,
            lineHeight = BottleMapTypeScale.captionLineHeight)
        Text("판매", color = V4Color.sub, fontSize = BottleMapTextSize.caption)
    }
}

@Composable
internal fun OwnerMenuSwitchRow(
    item: MockBarMenuItem,
    product: MockCatalogProduct?,
    nowEpochMs: Long,
    onEdit: () -> Unit,
    onStock: () -> Unit,
) {
    val soldOut = item.soldOut
    val name = item.displayNameOverride ?: product?.displayName ?: "상품 정보 없음"
    val discounted = item.options.any { ownerOptionDiscountActive(it, nowEpochMs) }
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
        .background(V4Color.background)
        .ownerQuietClick(onClickLabel = "메뉴 수정", onClick = onEdit)
        .padding(vertical = 10.dp)
        .testTag("manual-menu-row-" + item.barMenuItemId),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name, style = KoreanWordWrap,
                modifier = Modifier.testTag("owner-menu-row-name"),
                color = if (soldOut) BottleMapColors.legacySoldOutTextPrimary else V4Color.text,
                fontSize = BottleMapTextSize.cardTitle, fontWeight = FontWeight.Bold,
                lineHeight = BottleMapTypeScale.cardTitleLineHeight,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            Text(buildAnnotatedString {
                    if (discounted) withStyle(SpanStyle(color = V4Color.primary,
                        fontWeight = FontWeight.SemiBold)) { append("할인 ") }
                    append(ownerMenuSwitchPriceLine(item, nowEpochMs))
                },
                color = if (soldOut) BottleMapColors.legacySoldOutTextSecondary else V4Color.sub,
                fontSize = BottleMapTextSize.body,
                lineHeight = BottleMapTypeScale.bodyLineHeight)
        }
        // Sold-out is undone from the snackbar the screen shows after each change.
        Switch(checked = !soldOut, onCheckedChange = { onStock() },
            modifier = Modifier.semantics {
                contentDescription = "$name 판매"
                stateDescription = if (soldOut) "품절" else "판매 중"
            }.testTag("manual-menu-row-stock"),
            colors = SwitchDefaults.colors(
                checkedTrackColor = V4Color.primary,
                checkedThumbColor = BottleMapColors.onPrimary,
                checkedBorderColor = V4Color.primary,
                uncheckedTrackColor = V4Color.elevated,
                uncheckedThumbColor = V4Color.sub,
                uncheckedBorderColor = V4Color.line,
            ))
    }
}

/** The "+ 메뉴 추가" button fixed at the bottom right of the list. */
@Composable
internal fun OwnerMenuAddFab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(16.dp)
    Row(modifier.heightIn(min = 56.dp)
        .shadow(6.dp, shape)
        .background(V4Color.primary, shape)
        .ownerQuietClick(onClickLabel = "메뉴 추가", onClick = onClick)
        .padding(horizontal = 20.dp)
        .testTag("manual-menu-add"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("+", color = BottleMapColors.onPrimary, fontSize = BottleMapTextSize.sectionTitle,
            fontWeight = FontWeight.Bold)
        Text("메뉴 추가", color = BottleMapColors.onPrimary, fontSize = BottleMapTextSize.label,
            fontWeight = FontWeight.Bold)
    }
}
