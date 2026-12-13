package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.Canvas
import com.zerotoone.bottlemap.ui.common.KoreanWordWrap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.remember
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.common.servingDisplayLabel
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import com.zerotoone.bottlemap.ui.theme.BottleMapTypeScale
import com.zerotoone.bottlemap.ui.theme.MenuThumbnailIllustrationColors

/** All three surfaces use the same fixed slots, so adding a discount cannot shift ml or price. */
internal fun ownerOptionDiscountActive(option: MockMenuOption, atEpochMs: Long): Boolean =
    option.discount?.let { atEpochMs >= it.startAtEpochMs && atEpochMs < it.endAtEpochMs } == true

// Fixed price area: reserved discount badge slot, 30dp right-aligned volume
// slot and right-aligned price. Even without an active discount, columns do not shift.
internal val ownerMenuPriceSlotWidth = 129.dp
// Option lines and the small status/discount badges are 12sp text now; give them
// a line height that does not clip (caption role for lines, ~1.3x for badges).
private val ownerMenuOptionLineHeight = BottleMapTypeScale.captionLineHeight
private val ownerMenuBadgeLineHeight = 16.sp
private val ownerMenuDiscountSlotMinWidth = 27.dp
/** Horizontal padding (4+4), thumbnail (37) and the two 7dp gaps of a side-by-side row. */
private val ownerMenuRowFixedWidth = 59.dp
/** The name never gets less than this beside the prices; below it the prices stack. */
internal val ownerMenuNameMinWidth = 96.dp

/** Large font scales: stack prices under the name rather than squeeze the name away. */
internal fun ownerMenuStackPrices(nameWidthBesidePrices: Dp): Boolean =
    nameWidthBesidePrices < ownerMenuNameMinWidth

@Composable
internal fun OwnerMenuFlatRow(
    item: MockBarMenuItem,
    product: MockCatalogProduct?,
    nowEpochMs: Long,
    showStatus: Boolean,
    // Stage 5: a row tap opens the editor; the status chip itself toggles sold-out.
    onOpen: (() -> Unit)? = null,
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
    // This is a minimum, not a fixed height: a two-line full name (#247) may need more.
    val fontScale = density.fontScale.coerceAtLeast(1f)
    val rowMinHeight = (maxOf(66f, (item.options.size * 18 + 10).toFloat()) * fontScale).dp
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
    // The "할인" badge text is 12sp now; its slot follows the measured text so it never wraps.
    val discountSlotWidth = with(density) {
        maxOf(ownerMenuDiscountSlotMinWidth, measurer.measure("할인",
            style = TextStyle(fontSize = BottleMapTextSize.legacyBadge8), maxLines = 1)
            .size.width.toDp() + 8.dp)
    }
    val priceSlotWidth = with(density) {
        maxOf(ownerMenuPriceSlotWidth,
            measuredPricePx.toDp() + discountSlotWidth + pourWidth + 10.dp)
    }
    // Width the status badge takes from the name (badge + border + padding + gap).
    // As a toggle it keeps a 48dp touch target, so it never takes less than that.
    val statusBadgeWidth = if (!showStatus) 0.dp else with(density) {
        val badge = measurer.measure(if (soldOut) "품절" else "판매 중",
            style = TextStyle(fontSize = BottleMapTextSize.legacyBadge9), maxLines = 1)
            .size.width.toDp() + 8.dp + 2.dp + (if (onStock != null) 10.dp else 0.dp)
        (if (onStock != null) maxOf(badge, BottleMapSizes.minTouchTarget) else badge) + 4.dp
    }
    BoxWithConstraints(Modifier.fillMaxWidth().heightIn(min = rowMinHeight)
        .background(V4Color.background)
        .then(if (onOpen != null) Modifier.ownerQuietClick(onClickLabel = "메뉴 수정", onClick = onOpen)
            else Modifier)
        .testTag("manual-menu-row-" + item.barMenuItemId),
        contentAlignment = Alignment.CenterStart) {
        // The price column grows with the font scale. When it would leave the name
        // less than a usable width, prices move under the name instead (large fonts).
        val nameWidthBesidePrices = maxWidth - ownerMenuRowFixedWidth - priceSlotWidth - statusBadgeWidth
        val stacked = ownerMenuStackPrices(nameWidthBesidePrices)
        val nameRow: @Composable (Modifier) -> Unit = { nameModifier ->
            Row(nameModifier, verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                // #247: the full name, the same as the customer menu (brand kept).
                val display = item.displayNameOverride ?: product?.displayName ?: "상품 정보 없음"
                Text(display, style = KoreanWordWrap, modifier = Modifier.weight(1f, fill = false)
                    .testTag("owner-menu-row-name"),
                    color = primary, fontSize = BottleMapTextSize.legacyCardTitle12, fontWeight = FontWeight.Bold,
                    lineHeight = BottleMapTypeScale.cardTitleLineHeight,
                    // Stage 5: three lines, so a vintage or cask at the end of a long name stays visible.
                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                if (showStatus && onStock != null) OwnerMenuStockToggle(soldOut, onStock)
                else if (showStatus) {
                    Box(Modifier.border(1.dp, if (soldOut) BottleMapColors.legacySoldOutStatusBorder
                        else V4Color.line, RoundedCornerShape(4.dp))
                        .padding(horizontal = 4.dp, vertical = 2.dp)) {
                        Text(if (soldOut) "품절" else "판매 중",
                            color = secondary, fontSize = BottleMapTextSize.legacyBadge9,
                            lineHeight = ownerMenuBadgeLineHeight,
                            maxLines = 1, softWrap = false)
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(7.dp)) {
            Box(Modifier.size(width = 37.dp, height = 49.dp)
                .background(imageBackground, RoundedCornerShape(6.dp))
                .border(1.dp, if (soldOut) BottleMapColors.legacySoldOutThumbnailBorder else V4Color.line,
                    RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                // A whisky shows its brand's bottle, as on the customer screens.
                if (product != null && product.category.equals("whisky", ignoreCase = true))
                    com.zerotoone.bottlemap.ui.customer.P18BottleArt(
                        Modifier.size(width = 25.dp, height = 40.dp), whisky = true,
                        brandId = product.brandId, soldOut = soldOut)
                else Canvas(Modifier.size(width = 27.dp, height = 40.dp)) {
                    val u = size.width / 27f
                    drawRect(if (soldOut) MenuThumbnailIllustrationColors.soldOutCap else MenuThumbnailIllustrationColors.cap,
                        Offset(10 * u, 0f), Size(7 * u, 7 * u))
                    drawRoundRect(imageBottle, Offset(4 * u, 7 * u), Size(19 * u, 31 * u),
                        cornerRadius = CornerRadius(3 * u))
                    drawRect(imageLabel, Offset(6 * u, 18 * u), Size(15 * u, 12 * u))
                }
            }
            if (!stacked) {
                nameRow(Modifier.weight(1f))
                Column(Modifier.width(priceSlotWidth),
                    horizontalAlignment = Alignment.End,
                    verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    item.options.forEach { option ->
                        OwnerMenuPriceLine(option, nowEpochMs, soldOut, pourWidth, discountSlotWidth)
                    }
                    if (item.options.isEmpty()) Text("가격 없음", color = secondary,
                        fontSize = BottleMapTextSize.legacyMenuRowOption10, lineHeight = ownerMenuOptionLineHeight)
                }
            } else {
                // Large fonts: name on top, then one wrapping line per option, price first.
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    nameRow(Modifier.fillMaxWidth())
                    item.options.forEach { option ->
                        OwnerMenuStackedPriceLine(option, nowEpochMs, soldOut)
                    }
                    if (item.options.isEmpty()) Text("가격 없음", color = secondary,
                        fontSize = BottleMapTextSize.legacyMenuRowOption10, lineHeight = ownerMenuOptionLineHeight)
                }
            }
        }
    }
}

/** Discount badge is in a reserved leading slot: ml and right-edge prices never move. */
@Composable
internal fun OwnerMenuPriceLine(
    option: MockMenuOption, atEpochMs: Long, soldOut: Boolean = false,
    pourWidth: Dp = 30.dp, discountSlotWidth: Dp = ownerMenuDiscountSlotMinWidth,
) {
    val active = ownerOptionDiscountActive(option, atEpochMs)
    // Price in the body colour, pour amount in the secondary colour (DESIGN 6.6).
    // Sold-out rows keep their grey for both.
    val pourColor = if (soldOut) BottleMapColors.legacySoldOutOptionText else BottleMapColors.textSecondary
    val priceColor = if (soldOut) BottleMapColors.legacySoldOutOptionText else BottleMapColors.textPrimary
    Row(Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        Box(Modifier.width(discountSlotWidth), contentAlignment = Alignment.CenterEnd) {
            if (active) Box(Modifier.background(
                if (soldOut) BottleMapColors.legacySoldOutDiscountBg else BottleMapColors.legacyDiscountBadgeBg,
                RoundedCornerShape(3.dp))
                .border(1.dp, if (soldOut) BottleMapColors.legacySoldOutDiscountBorder else BottleMapColors.legacyDiscountBadgeBorder,
                    RoundedCornerShape(3.dp))
                .padding(horizontal = 3.dp, vertical = 1.dp)) {
                Text("할인", color = if (soldOut) BottleMapColors.legacySoldOutDiscountText
                    else BottleMapColors.onPrimaryContainer, fontSize = BottleMapTextSize.legacyBadge8,
                    lineHeight = ownerMenuBadgeLineHeight, maxLines = 1, softWrap = false)
            }
        }
        Text(servingDisplayLabel(option.pourMl, option.label),
            modifier = Modifier.width(pourWidth), color = pourColor,
            fontSize = BottleMapTextSize.legacyMenuRowOption10, lineHeight = ownerMenuOptionLineHeight,
            maxLines = 1, textAlign = TextAlign.End)
        Text("%,d원".format(option.displayPrice(atEpochMs)),
            modifier = Modifier.weight(1f),
            color = priceColor, fontSize = BottleMapTextSize.legacyMenuRowOption10,
            lineHeight = ownerMenuOptionLineHeight,
            maxLines = 1, textAlign = TextAlign.End)
    }
}

/**
 * Stacked option line for large font scales: discount badge, then the price in the
 * body colour and the pour amount in the secondary colour. It wraps instead of truncating.
 */
@Composable
private fun OwnerMenuStackedPriceLine(option: MockMenuOption, atEpochMs: Long, soldOut: Boolean) {
    val active = ownerOptionDiscountActive(option, atEpochMs)
    val pourColor = if (soldOut) BottleMapColors.legacySoldOutOptionText else BottleMapColors.textSecondary
    val priceColor = if (soldOut) BottleMapColors.legacySoldOutOptionText else BottleMapColors.textPrimary
    Row(verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (active) Box(Modifier.background(
            if (soldOut) BottleMapColors.legacySoldOutDiscountBg else BottleMapColors.legacyDiscountBadgeBg,
            RoundedCornerShape(3.dp))
            .border(1.dp, if (soldOut) BottleMapColors.legacySoldOutDiscountBorder else BottleMapColors.legacyDiscountBadgeBorder,
                RoundedCornerShape(3.dp))
            .padding(horizontal = 3.dp, vertical = 1.dp)) {
            Text("할인", color = if (soldOut) BottleMapColors.legacySoldOutDiscountText
                else BottleMapColors.onPrimaryContainer, fontSize = BottleMapTextSize.legacyBadge8,
                lineHeight = ownerMenuBadgeLineHeight, maxLines = 1, softWrap = false)
        }
        Text(buildAnnotatedString {
                withStyle(SpanStyle(color = priceColor)) { append("%,d원".format(option.displayPrice(atEpochMs))) }
                append("  ")
                withStyle(SpanStyle(color = pourColor)) { append(servingDisplayLabel(option.pourMl, option.label)) }
            },
            modifier = Modifier.weight(1f, fill = false),
            fontSize = BottleMapTextSize.legacyMenuRowOption10, lineHeight = ownerMenuOptionLineHeight)
    }
}

/**
 * Stage 5: the status chip is the sold-out switch, so an owner marks a bottle sold out in one tap
 * (the screen offers undo). On sale it is a quiet outlined chip with a small dot; sold out it is a
 * filled grey chip. The visual stays chip-sized; the touch target is 48dp.
 */
@Composable
private fun OwnerMenuStockToggle(soldOut: Boolean, onToggle: () -> Unit) {
    Box(Modifier.minimumInteractiveComponentSize()
        .toggleable(value = !soldOut, role = Role.Switch, onValueChange = { onToggle() },
            interactionSource = remember { MutableInteractionSource() }, indication = null)
        .semantics { stateDescription = if (soldOut) "품절" else "판매 중" }
        .testTag("manual-menu-row-stock"),
        contentAlignment = Alignment.Center) {
        Row(Modifier
            .background(if (soldOut) BottleMapColors.legacySoldOutDiscountBg else V4Color.background,
                RoundedCornerShape(4.dp))
            .border(1.dp, if (soldOut) BottleMapColors.legacySoldOutStatusBorder else V4Color.line,
                RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            if (!soldOut) Box(Modifier.size(6.dp).background(V4Color.positive, CircleShape))
            Text(if (soldOut) "품절" else "판매 중",
                color = if (soldOut) BottleMapColors.legacySoldOutTextPrimary else V4Color.sub,
                fontSize = BottleMapTextSize.legacyBadge9,
                fontWeight = if (soldOut) FontWeight.SemiBold else FontWeight.Normal,
                lineHeight = ownerMenuBadgeLineHeight, maxLines = 1, softWrap = false)
        }
    }
}
