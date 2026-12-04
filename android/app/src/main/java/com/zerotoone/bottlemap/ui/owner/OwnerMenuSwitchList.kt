package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.common.KoreanWordWrap
import com.zerotoone.bottlemap.ui.common.servingDisplayLabel
import com.zerotoone.bottlemap.ui.customer.P18DetailCategoryChevron
import com.zerotoone.bottlemap.ui.customer.P18MenuTab
import com.zerotoone.bottlemap.ui.customer.p18MenuTab
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import com.zerotoone.bottlemap.ui.theme.BottleMapTypeScale

/** The stock dropdown filters menus within the selected category. */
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

internal fun ownerMenuTab(item: MockBarMenuItem, product: MockCatalogProduct?): P18MenuTab =
    item.menuCategory?.let(::p18MenuTab)
        ?: when (ownerV4Category(product)) {
            "위스키" -> P18MenuTab.WHISKY
            "칵테일" -> P18MenuTab.COCKTAIL
            "안주" -> P18MenuTab.FOOD
            else -> P18MenuTab.OTHER_DRINKS
        }

internal data class OwnerMenuPriceOption(val serving: String, val price: String, val discounted: Boolean)

internal fun ownerMenuPriceOptions(item: MockBarMenuItem, nowEpochMs: Long): List<OwnerMenuPriceOption> =
    item.options.map { option ->
        OwnerMenuPriceOption(
            servingDisplayLabel(option.pourMl, option.label),
            "%,d원".format(option.displayPrice(nowEpochMs)),
            ownerOptionDiscountActive(option, nowEpochMs),
        )
    }

@Composable
internal fun OwnerMenuStockDropdown(
    selected: OwnerMenuStockFilter,
    onSelect: (OwnerMenuStockFilter) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        Row(Modifier.widthIn(min = 66.dp).heightIn(min = BottleMapSizes.minTouchTarget)
            .ownerQuietClick(onClickLabel = "판매 상태 선택") { expanded = true }
            .testTag("manual-menu-stock-dropdown"),
            horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.End),
            verticalAlignment = Alignment.CenterVertically) {
            // Reserve the widest label at the current font scale, independent of selection.
            Box(contentAlignment = Alignment.CenterEnd) {
                OwnerMenuStockFilter.entries.forEach { filter ->
                    Text(filter.label, fontSize = BottleMapTextSize.caption, maxLines = 1,
                        modifier = if (filter == selected) Modifier
                        else Modifier.alpha(0f).clearAndSetSemantics {})
                }
            }
            P18DetailCategoryChevron(open = expanded, modifier = Modifier.size(16.dp))
        }
        DropdownMenu(expanded, { expanded = false }, modifier = Modifier.background(V4Color.elevated)) {
            OwnerMenuStockFilter.entries.forEach { filter ->
                val isSelected = filter == selected
                DropdownMenuItem(
                    text = { Text(filter.label, color = if (isSelected) V4Color.primary else V4Color.text) },
                    onClick = { expanded = false; onSelect(filter) },
                    modifier = Modifier.testTag("manual-menu-filter-" + filter.tag)
                        .semantics { this.selected = isSelected },
                )
            }
        }
    }
}

@Composable
internal fun OwnerMenuSwitchSectionHeader(editingLocked: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (editingLocked) "사진 등록 중 · 편집 불가" else "메뉴를 눌러 수정",
            modifier = Modifier.weight(1f).testTag("manual-menu-edit-guidance"),
            color = if (editingLocked) V4Color.primary else V4Color.sub,
            fontSize = BottleMapTextSize.caption,
            lineHeight = BottleMapTypeScale.captionLineHeight)
        Text("판매/품절", color = V4Color.sub, fontSize = BottleMapTextSize.caption)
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
    Row(Modifier.fillMaxWidth().heightIn(min = 64.dp)
        .background(V4Color.background)
        .ownerQuietClick(onClickLabel = "메뉴 수정", onClick = onEdit)
        .padding(vertical = 8.dp)
        .testTag("manual-menu-row-" + item.barMenuItemId),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = KoreanWordWrap,
                modifier = Modifier.testTag("owner-menu-row-name"),
                color = if (soldOut) BottleMapColors.legacySoldOutTextPrimary else V4Color.text,
                fontSize = BottleMapTextSize.cardTitle, fontWeight = FontWeight.Bold,
                lineHeight = BottleMapTypeScale.cardTitleLineHeight,
                maxLines = 3, overflow = TextOverflow.Ellipsis)
            OwnerMenuOptionPrices(ownerMenuPriceOptions(item, nowEpochMs), soldOut)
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

@Composable
private fun OwnerMenuOptionPrices(options: List<OwnerMenuPriceOption>, soldOut: Boolean) {
    val secondary = if (soldOut) BottleMapColors.legacySoldOutTextSecondary else V4Color.sub
    if (options.isEmpty()) {
        Text("가격 없음", color = secondary, fontSize = BottleMapTextSize.caption)
        return
    }
    val priceColor = if (soldOut) BottleMapColors.legacySoldOutTextPrimary else V4Color.text
    val labelStyle = TextStyle(fontSize = BottleMapTextSize.caption, lineHeight = 18.sp)
    val priceStyle = TextStyle(
        fontSize = BottleMapTextSize.label, lineHeight = 18.sp, fontWeight = FontWeight.Medium,
    )
    val badgeStyle = labelStyle.copy(lineHeight = 16.sp, fontWeight = FontWeight.SemiBold)
    val density = LocalDensity.current
    val measure = rememberTextMeasurer()
    val servingWidth = with(density) { options.maxOf { measure.measure(it.serving, labelStyle).size.width }.toDp() }
    val priceWidth = with(density) { options.maxOf { measure.measure(it.price, priceStyle).size.width }.toDp() }
    val badgeWidth = if (options.any { it.discounted }) {
        with(density) { measure.measure("할인", badgeStyle).size.width.toDp() } + 16.dp
    } else 0.dp
    val gap = 8.dp
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val available = (maxWidth - priceWidth - badgeWidth - gap).coerceAtLeast(0.dp)
        val labelWidth = minOf(servingWidth, available)
        val stackLabel = servingWidth > 0.dp && labelWidth < minOf(servingWidth, 28.dp)
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            options.forEach { option ->
                if (stackLabel && option.serving.isNotBlank()) {
                    Text(option.serving, color = secondary, style = labelStyle)
                }
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(gap)) {
                    if (!stackLabel && labelWidth > 0.dp) {
                        Text(option.serving, Modifier.width(labelWidth), color = secondary, style = labelStyle)
                    }
                    Text(option.price, Modifier.width(priceWidth), color = priceColor,
                        style = priceStyle, textAlign = TextAlign.End)
                    if (option.discounted) {
                        val shape = RoundedCornerShape(4.dp)
                        val badgeBackground = if (soldOut) BottleMapColors.legacySoldOutDiscountBg
                            else BottleMapColors.legacyDiscountBadgeBg
                        val badgeBorder = if (soldOut) BottleMapColors.legacySoldOutDiscountBorder
                            else BottleMapColors.legacyDiscountBadgeBorder
                        Text("할인", Modifier.background(badgeBackground, shape)
                            .border(1.dp, badgeBorder, shape).padding(horizontal = 4.dp),
                            color = if (soldOut) BottleMapColors.legacySoldOutDiscountText
                            else BottleMapColors.onPrimaryContainer, style = badgeStyle, maxLines = 1)
                    }
                }
            }
        }
    }
}

/** The "+ 메뉴 추가" button fixed at the bottom right of the list. */
@Composable
internal fun OwnerMenuAddFab(onDirectAdd: () -> Unit, onPhotoAdd: () -> Unit, modifier: Modifier = Modifier) {
    var expanded by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    Box(modifier) {
      Row(Modifier.heightIn(min = 56.dp)
        .shadow(6.dp, shape)
        .background(V4Color.primary, shape)
        .ownerQuietClick(onClickLabel = "메뉴 추가") { expanded = true }
        .padding(horizontal = 20.dp)
        .testTag("manual-menu-add"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("+", color = BottleMapColors.onPrimary, fontSize = BottleMapTextSize.sectionTitle,
            fontWeight = FontWeight.Bold)
        Text("메뉴 추가", color = BottleMapColors.onPrimary, fontSize = BottleMapTextSize.label,
            fontWeight = FontWeight.Bold)
      }
      DropdownMenu(expanded, { expanded = false }, modifier = Modifier.background(V4Color.elevated)) {
        DropdownMenuItem(
            text = { Text("직접 추가") },
            onClick = { expanded = false; onDirectAdd() },
            leadingIcon = { V4PencilIcon() },
            modifier = Modifier.testTag("manual-menu-add-direct"),
        )
        DropdownMenuItem(
            text = { Text("메뉴판 사진으로 추가") },
            onClick = { expanded = false; onPhotoAdd() },
            leadingIcon = { BmIcon(BmIconId.REVIEW, null, Modifier.size(22.dp), tint = V4Color.primary) },
            modifier = Modifier.testTag("manual-menu-add-photo"),
        )
      }
    }
}
