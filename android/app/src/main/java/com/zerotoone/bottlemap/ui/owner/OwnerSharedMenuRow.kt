package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.data.owner.manualMenuShortName
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.common.servingDisplayLabel
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import com.zerotoone.bottlemap.ui.theme.MenuThumbnailIllustrationColors

/** All three surfaces use the same fixed slots, so adding a discount cannot shift ml or price. */
internal fun ownerOptionDiscountActive(option: MockMenuOption, atEpochMs: Long): Boolean =
    option.discount?.let { atEpochMs >= it.startAtEpochMs && atEpochMs < it.endAtEpochMs } == true

// Fixed price area: reserved discount badge slot, 30dp right-aligned volume
// slot and right-aligned price. Even without an active discount, columns do not shift.
internal val ownerMenuPriceSlotWidth = 129.dp

@Composable
internal fun OwnerMenuFlatRow(
    item: MockBarMenuItem,
    product: MockCatalogProduct?,
    brandName: String,
    nowEpochMs: Long,
    showStatus: Boolean,
    selected: Boolean = false,
    onSelect: (() -> Unit)? = null,
    onEdit: (() -> Unit)? = null,
    onStock: (() -> Unit)? = null,
) {
    val soldOut = item.soldOut
    val primary = if (soldOut) BottleMapColors.legacySoldOutTextPrimary else V4Color.text
    val secondary = if (soldOut) BottleMapColors.legacySoldOutTextSecondary else V4Color.sub
    val imageBackground = if (soldOut) MenuThumbnailIllustrationColors.soldOutBackground else MenuThumbnailIllustrationColors.background
    val imageBottle = if (soldOut) MenuThumbnailIllustrationColors.soldOutBottle else MenuThumbnailIllustrationColors.bottle
    val imageLabel = if (soldOut) MenuThumbnailIllustrationColors.soldOutLabel else MenuThumbnailIllustrationColors.label
    // Imported menus may carry four or more existing portions. They remain visible
    // even though the direct editor limits new entries to three portions.
    // Selection never changes the height for a given menu item.
    // The v4 slot remains 129dp for ordinary prices. Longer existing prices
    // and larger text scales get the real measured space they need. Stage 7
    // prevents NEW extracted prices above eight digits; legacy rows remain legible.
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    // Keep the original compact visual at 1x but provide vertical room for scaled fonts.
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val rowHeight = (maxOf(66f, (item.options.size * 16 + 10).toFloat()) * fontScale).dp
    val pourWidth = with(density) {
        maxOf(30.dp, (item.options.maxOfOrNull { option ->
            measurer.measure(servingDisplayLabel(option.pourMl, option.label),
                style = TextStyle(fontSize = BottleMapTextSize.legacyMenuRowOption10), maxLines = 1).size.width
        } ?: 0).toDp())
    }
    val measuredPricePx = item.options.maxOfOrNull {
        measurer.measure("%,d원".format(it.displayPrice(nowEpochMs)),
            style = TextStyle(fontSize = BottleMapTextSize.legacyMenuRowOption10), maxLines = 1).size.width
    } ?: 0
    val priceSlotWidth = with(density) {
        maxOf(ownerMenuPriceSlotWidth, measuredPricePx.toDp() + 27.dp + pourWidth + 10.dp)
    }
    Box(Modifier.fillMaxWidth().height(rowHeight)
        .background(V4Color.background)
        .then(if (onSelect != null) Modifier.ownerQuietClick(onClick = onSelect) else Modifier)
        .testTag("manual-menu-row-" + item.barMenuItemId)) {
        Row(Modifier.fillMaxSize().padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(width = 37.dp, height = 49.dp)
                .background(imageBackground, RoundedCornerShape(6.dp))
                .border(1.dp, if (soldOut) BottleMapColors.legacySoldOutThumbnailBorder else V4Color.line,
                    RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(width = 27.dp, height = 40.dp)) {
                    val u = size.width / 27f
                    drawRect(if (soldOut) MenuThumbnailIllustrationColors.soldOutCap else MenuThumbnailIllustrationColors.cap,
                        Offset(10 * u, 0f), Size(7 * u, 7 * u))
                    drawRoundRect(imageBottle, Offset(4 * u, 7 * u), Size(19 * u, 31 * u),
                        cornerRadius = CornerRadius(3 * u))
                    drawRect(imageLabel, Offset(6 * u, 18 * u), Size(15 * u, 12 * u))
                }
            }
            Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                val display = product?.let {
                    manualMenuShortName(it.copy(
                        displayName = item.displayNameOverride ?: it.displayName), brandName)
                } ?: "상품 정보 없음"
                Text(display, modifier = Modifier.weight(1f, fill = false),
                    color = primary, fontSize = BottleMapTextSize.legacyCardTitle12, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (showStatus) {
                    Box(Modifier.border(1.dp, if (soldOut) BottleMapColors.legacySoldOutStatusBorder
                        else V4Color.line, RoundedCornerShape(4.dp))
                        .padding(all = 4.dp)) {
                        Text(if (soldOut) "품절" else "판매 중",
                            color = secondary, fontSize = BottleMapTextSize.legacyBadge9, lineHeight = 9.sp,
                            maxLines = 1)
                    }
                }
            }
            Column(Modifier.width(priceSlotWidth),
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(0.dp)) {
                item.options.forEach { option ->
                    OwnerMenuPriceLine(option, nowEpochMs, soldOut, pourWidth)
                }
                if (item.options.isEmpty()) Text("가격 없음", color = secondary, fontSize = BottleMapTextSize.legacyMenuRowOption10)
            }
        }
        if (selected && onEdit != null && onStock != null) {
            // Deliberately wider than the total price column: even the discount badge
            // at its leading edge is covered, without changing the product row height.
            Row(Modifier.align(Alignment.CenterEnd).width(priceSlotWidth + 6.dp)
                .fillMaxHeight().background(V4Color.background)
                .padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically) {
                OwnerMenuRowAction("수정", BmIconId.REVIEW, onEdit,
                    Modifier.weight(1f).testTag("manual-menu-row-edit"))
                OwnerMenuRowAction(if (soldOut) "재개" else "품절",
                    BmIconId.ERROR, onStock,
                    Modifier.weight(1f).testTag("manual-menu-row-stock"))
            }
        }
    }
}

/** Discount badge is in a reserved leading slot: ml and right-edge prices never move. */
@Composable
internal fun OwnerMenuPriceLine(option: MockMenuOption, atEpochMs: Long, soldOut: Boolean = false, pourWidth: androidx.compose.ui.unit.Dp = 30.dp) {
    val active = ownerOptionDiscountActive(option, atEpochMs)
    val textColor = if (soldOut) BottleMapColors.legacySoldOutOptionText else V4Color.text
    val priceColor = if (soldOut) BottleMapColors.legacySoldOutOptionText else V4Color.sub
    Row(Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.width(27.dp), contentAlignment = Alignment.CenterEnd) {
            if (active) Box(Modifier.background(
                if (soldOut) BottleMapColors.legacySoldOutDiscountBg else BottleMapColors.legacyDiscountBadgeBg,
                RoundedCornerShape(3.dp))
                .border(1.dp, if (soldOut) BottleMapColors.legacySoldOutDiscountBorder else BottleMapColors.legacyDiscountBadgeBorder,
                    RoundedCornerShape(3.dp))
                .padding(all = 3.dp)) {
                Text("할인", color = if (soldOut) BottleMapColors.legacySoldOutDiscountText
                    else BottleMapColors.onPrimaryContainer, fontSize = BottleMapTextSize.legacyBadge8, lineHeight = 8.sp,
                    maxLines = 1)
            }
        }
        Text(servingDisplayLabel(option.pourMl, option.label),
            modifier = Modifier.width(pourWidth), color = textColor,
            fontSize = BottleMapTextSize.legacyMenuRowOption10, lineHeight = 11.sp, maxLines = 1, textAlign = TextAlign.End)
        Text("%,d원".format(option.displayPrice(atEpochMs)),
            modifier = Modifier.weight(1f),
            color = priceColor, fontSize = BottleMapTextSize.legacyMenuRowOption10, lineHeight = 11.sp,
            maxLines = 1, textAlign = TextAlign.End)
    }
}

@Composable
private fun OwnerMenuRowAction(
    label: String, icon: BmIconId, onClick: () -> Unit, modifier: Modifier
) {
    Column(modifier.height(49.dp)
        .background(V4Color.elevated, RoundedCornerShape(7.dp))
        .border(1.dp, V4Color.line, RoundedCornerShape(7.dp))
        .ownerQuietClick(onClick = onClick), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center) {
        BmIcon(icon, null, Modifier.size(16.dp), tint = V4Color.sub)
        Spacer(Modifier.height(2.dp))
        Text(label, color = V4Color.text, fontSize = BottleMapTextSize.legacyButton10)
    }
}
