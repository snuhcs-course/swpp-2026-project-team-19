package com.zerotoone.bottlemap.ui.owner.review

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.ui.common.BmLineIcon
import com.zerotoone.bottlemap.ui.common.BmLineIconId
import com.zerotoone.bottlemap.ui.common.UxColor
import com.zerotoone.bottlemap.ui.common.quietClick
import com.zerotoone.bottlemap.ui.common.uxText
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewRules.OptionField
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize

/** Focus targets of one card's name editors, created by the screen. */
internal class ReviewFocus(val reviewName: (String) -> FocusRequester, val detailName: (String) -> FocusRequester)

/** One `.review-item` card. [group] is the group the card is drawn in. */
@Composable
internal fun ReviewCard(
    state: PhotoReviewState,
    live: ReviewItem,
    group: ReviewGroup,
    vm: PhotoReviewViewModel,
    focus: ReviewFocus,
) {
    // While a detail field is typed in, the header and issues stay as they were (v18 renders on change).
    val x = state.typingSnapshots[live.id]?.copy(expanded = live.expanded) ?: live
    val issues = PhotoReviewRules.problems(x, state)
    val needsWhiskyOptionInput = x.type == ReviewItemType.WHISKY &&
        (ReviewIssue.PRICE in issues || ReviewIssue.VOLUME in issues)
    val otherIssues = if (needsWhiskyOptionInput) {
        issues.filterNot { it == ReviewIssue.PRICE || it == ReviewIssue.VOLUME }
    } else issues
    val showSource = group == ReviewGroup.PENDING && issues.isNotEmpty() && !x.excluded
    val shape = RoundedCornerShape(13.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(UxColor.surface, shape)
            .border(1.dp, if (issues.isNotEmpty()) ReviewColor.pendingBorder else UxColor.line, shape)
            .testTag("review-item-${x.id}"),
    ) {
        if (showSource) {
            Column(Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 9.dp, bottom = 12.dp)) {
                SourceCrop(state, x, vm)
            }
        } else {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 58.dp).padding(start = 5.dp, end = 15.dp, top = 10.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp),
            ) {
                Box(
                    Modifier.size(48.dp).quietClick { vm.toggleExpanded(x.id) }
                        .semantics { contentDescription = "${x.name} 상세 ${if (x.expanded) "접기" else "펼치기"}" }
                        .testTag("review-expand-${x.id}"),
                    contentAlignment = Alignment.Center,
                ) {
                    BmLineIcon(if (x.expanded) BmLineIconId.DOWN else BmLineIconId.ARROW, 17.dp, UxColor.sub)
                }
                Column(Modifier.weight(1f)) {
                    Text(x.name.ifBlank { "이름 입력 필요" }, style = uxText(BottleMapTextSize.legacyCardTitle13Half.value, 720))
                    PhotoReviewRules.mergedNotice(x)?.let {
                        Text(it, style = uxText(BottleMapTextSize.legacyNotice10Half.value, 580, ReviewColor.mergeNotice, lineHeight = 1.45f),
                            modifier = Modifier.padding(top = 5.dp))
                    }
                }
                Text(
                    if (x.conflictPrices.isNotEmpty() && x.conflictChoice == null) "-"
                    else won(PhotoReviewRules.itemDisplayPrice(x)),
                    style = uxText(BottleMapTextSize.legacyPrice13.value, 740, UxColor.gold), maxLines = 1, textAlign = TextAlign.End,
                )
            }
        }
        if (otherIssues.isNotEmpty() || needsWhiskyOptionInput && !live.expanded) {
            IssueList {
                if (needsWhiskyOptionInput && !live.expanded) {
                    IssueRow("용량·가격을 확인해 주세요") {
                        ReviewChoice("옵션 수정", { vm.toggleExpanded(live.id) },
                            testTag = "review-serving-edit-${live.id}")
                    }
                }
                otherIssues.forEach { IssueRowFor(live, it, vm, focus) }
            }
        }
        if (live.expanded) ReviewDetails(live, vm, focus)
    }
}

@Composable
internal fun ResolvedReviewCard(item: ReviewItem, group: ReviewGroup, onEdit: () -> Unit) {
    val excluded = group == ReviewGroup.EXCLUDED
    val name = item.name.ifBlank { "이름 입력 필요" }
    val status = when (group) {
        ReviewGroup.EXCLUDED -> "게시 제외"
        ReviewGroup.OTHER -> "그 외 메뉴 · 게시 예정"
        else -> {
            val candidate = item.linkedProductName?.takeIf {
                item.selectedCandidateId != null && it != item.name
            }
            if (candidate == null) "확인 완료" else "확인 완료 · $candidate"
        }
    }
    val shape = RoundedCornerShape(13.dp)
    val line = UxColor.line
    val border = if (excluded) Modifier.drawBehind {
        val stroke = 1.dp.toPx()
        drawRoundRect(
            color = line,
            topLeft = Offset(stroke / 2, stroke / 2),
            size = Size(size.width - stroke, size.height - stroke),
            cornerRadius = CornerRadius(13.dp.toPx() - stroke / 2),
            style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(
                floatArrayOf(4.dp.toPx(), 3.dp.toPx()),
            )),
        )
    } else Modifier.border(1.dp, line, shape)
    val background = if (excluded) UxColor.bg else lerp(UxColor.bg, UxColor.surface, 0.57f)
    Row(
        Modifier.fillMaxWidth().background(background, shape).then(border)
            .padding(horizontal = 15.dp, vertical = 11.dp).testTag("review-item-${item.id}"),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(name, style = uxText(BottleMapTextSize.legacyCardTitle13Half.value, 720, UxColor.sub))
            Text(status, style = uxText(BottleMapTextSize.legacyMeta11.value, 400,
                if (excluded) UxColor.sub else UxColor.gold),
                modifier = Modifier.testTag("review-status-${item.id}"))
        }
        val editShape = RoundedCornerShape(8.dp)
        Box(
            Modifier.sizeIn(minWidth = BottleMapSizes.minTouchTarget, minHeight = BottleMapSizes.minTouchTarget)
                .clip(editShape)
                .background(UxColor.surface).border(1.dp, line, editShape)
                .quietClick(onClick = onEdit).padding(horizontal = 13.dp, vertical = 6.dp)
                .semantics { contentDescription = "$name 수정" }.testTag("review-edit-${item.id}"),
            contentAlignment = Alignment.Center,
        ) {
            Text("수정", style = uxText(BottleMapTextSize.legacyButton12.value, 400, UxColor.gold))
        }
    }
}

@Composable
private fun SourceCrop(state: PhotoReviewState, x: ReviewItem, vm: PhotoReviewViewModel) {
    val location = PhotoReviewRules.sourceLocation(state, x)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 35.dp).padding(horizontal = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(location, style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.muted, lineHeight = 1.4f), modifier = Modifier.weight(1f))
            Box(
                Modifier.sizeIn(minWidth = BottleMapSizes.minTouchTarget, minHeight = BottleMapSizes.minTouchTarget)
                    .quietClick { vm.toggleExpanded(x.id) }
                    .padding(horizontal = 2.dp, vertical = 8.dp)
                    .testTag("review-toggle-${x.id}"),
                contentAlignment = Alignment.CenterEnd,
            ) {
                Text(if (x.expanded) "접기" else "펼치기", style = uxText(BottleMapTextSize.legacyButton12.value, 750, UxColor.gold))
            }
        }
        SourceVisual(
            raw = x.raw.ifBlank { x.name },
            hasBox = x.hasSourceBox,
            height = if (x.hasSourceBox) 70.dp else 90.dp,
            sourcePhotoUrl = x.sourcePhotoUrl,
            sourceBox = x.sourceBox,
            refreshSourceUrl = { vm.refreshSourcePhotoUrl(x.id) },
            modifier = Modifier.quietClick { vm.openSourcePhoto(x.id) }
                .semantics { contentDescription = "$location 원본 사진 크게 보기" }
                .testTag("review-source-${x.id}"),
        )
        x.mergeSources.forEachIndexed { i, source ->
            val sourceLocation = if (source.hasSourceBox)
                "${source.photoIndex}번째 장 ${source.sourceLine}번째 줄"
                else "${source.photoIndex}번째 장 · 위치 정보 없음"
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(sourceLocation, style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.muted, lineHeight = 1.4f))
                SourceVisual(
                    raw = source.raw,
                    hasBox = source.hasSourceBox,
                    height = if (source.hasSourceBox) 70.dp else 90.dp,
                    sourcePhotoUrl = source.sourcePhotoUrl,
                    sourceBox = source.sourceBox,
                    refreshSourceUrl = { vm.refreshSourcePhotoUrl(source.sourceItemId ?: x.id) },
                    modifier = Modifier.quietClick { vm.openSourcePhoto(x.id, i) }
                        .semantics { contentDescription = "$sourceLocation 원본 사진 크게 보기" }
                        .testTag("review-source-${x.id}-merged-$i"),
                )
            }
        }
        if (x.mergeSources.isNotEmpty()) {
            Column(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 9.dp, bottom = 2.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(x.recognizedName.ifBlank { x.name.ifBlank { "이름 미인식" } },
                    style = uxText(BottleMapTextSize.legacyCardTitle12.value, 730))
                PhotoReviewRules.mergedNotice(x)?.let { notice ->
                    Text(notice, style = uxText(BottleMapTextSize.legacyNotice10Half.value, 630, ReviewColor.mergeNotice, lineHeight = 1.45f))
                }
            }
        } else OcrSummary(x)
    }
}

@Composable
private fun OcrSummary(x: ReviewItem) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(start = 2.dp, end = 2.dp, top = 9.dp, bottom = 2.dp)) {
        val offersMax = maxWidth * 0.56f
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(x.recognizedName.ifBlank { x.name.ifBlank { "이름 미인식" } }, style = uxText(BottleMapTextSize.legacyCardTitle12.value, 730))
                PhotoReviewRules.mergedNotice(x)?.let {
                    Text(it, style = uxText(BottleMapTextSize.legacyNotice10Half.value, 630, ReviewColor.mergeNotice, lineHeight = 1.45f))
                }
            }
            Column(Modifier.widthIn(max = offersMax), horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                PhotoReviewRules.recognizedOffers(x).forEach { o ->
                    // Price first in the body colour, then the pour in the secondary colour (DESIGN.md 6.6).
                    Row(horizontalArrangement = Arrangement.spacedBy(9.dp), verticalAlignment = Alignment.Bottom) {
                        val volume = PhotoReviewRules.offerVolumeLabel(
                            o, if (x.volumeSource == VolumeSource.DEFAULT) x.volume else null)
                        PhotoReviewRules.offerPriceLabel(x, o)?.let {
                            Text(it, style = uxText(BottleMapTextSize.legacyPrice11Half.value, 750, BottleMapColors.textPrimary,
                                lineHeight = 1.5f), maxLines = 1)
                        }
                        if (volume.isNotEmpty()) Text(volume, style = uxText(BottleMapTextSize.legacyMeta11.value, 400,
                            BottleMapColors.textSecondary, lineHeight = 1.5f))
                    }
                }
            }
        }
    }
}

@Composable
private fun IssueList(content: @Composable () -> Unit) {
    val reviewIssueDivider = ReviewColor.issueDivider
    Column(
        Modifier.fillMaxWidth()
            .drawBehind { drawLine(reviewIssueDivider, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(start = 12.dp, end = 12.dp, top = 5.dp, bottom = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) { content() }
}

/** `.issue-row` with the label on the left and the controls on the right. */
@Composable
private fun IssueRow(label: String, content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 37.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(label, style = uxText(BottleMapTextSize.legacyFieldLabel11.value, 680, UxColor.sub), modifier = Modifier.weight(1f).widthIn(min = 70.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            content()
        }
    }
}

/** Label above a name and two compact buttons (`.menu-confirm-issue`). */
@Composable
private fun MenuConfirmRow(
    label: String,
    name: String,
    first: Pair<String, () -> Unit>,
    second: Pair<String, () -> Unit>,
    tag: String,
) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Text(label, style = uxText(BottleMapTextSize.legacyFieldLabel12.value, 680, UxColor.sub, lineHeight = 1.45f))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(name, style = uxText(BottleMapTextSize.legacyCardTitle12Half.value, 700, lineHeight = 1.5f), modifier = Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ReviewChoice(first.first, first.second, verticalPadding = 9.dp,
                    testTag = "$tag-first")
                ReviewChoice(second.first, second.second, verticalPadding = 9.dp,
                    testTag = "$tag-second")
            }
        }
    }
}

@Composable
private fun NameEditorRow(label: String, x: ReviewItem, vm: PhotoReviewViewModel, focus: ReviewFocus) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, style = uxText(BottleMapTextSize.legacyFieldLabel12.value, 680, UxColor.sub, lineHeight = 1.45f))
        val value = x.reviewNameDraft ?: x.name
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            ReviewField(
                value = value,
                onValueChange = { vm.typeReviewName(x.id, it) },
                modifier = Modifier.weight(1f).testTag("review-name-input-${x.id}"),
                minHeight = 49.dp,
                paddingStart = 13.dp,
                paddingEnd = 42.dp,
                onImeAction = { vm.saveReviewName(x.id) },
                focusRequester = focus.reviewName(x.id),
                trailing = { focused ->
                    // 48dp touch area; the icon keeps its centre 24dp from the field's end.
                    Box(
                        Modifier.size(BottleMapSizes.minTouchTarget)
                            .alpha(if (focused) 1f else 0f)
                            .then(if (focused) Modifier.quietClick { vm.clearReviewName(x.id) } else Modifier)
                            .semantics { contentDescription = "메뉴 이름 모두 지우기" },
                        contentAlignment = Alignment.Center,
                    ) { BmLineIcon(BmLineIconId.CLOSE, 15.dp, UxColor.sub) }
                },
            )
            Box(
                Modifier.widthIn(min = 60.dp).heightIn(min = 48.dp)
                    .background(UxColor.gold, RoundedCornerShape(9.dp))
                    .quietClick { vm.saveReviewName(x.id) }
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .testTag("review-name-save-${x.id}"),
                contentAlignment = Alignment.Center,
            ) { Text("저장", style = uxText(BottleMapTextSize.legacyButton11.value, 750, UxColor.goldOn)) }
        }
    }
}

/** `.selection-head`: label with a separate "확인" that is enabled only after a choice. */
@Composable
private fun SelectionHead(title: String, enabled: Boolean, onConfirm: () -> Unit, tag: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = BottleMapSizes.minTouchTarget), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(title, style = uxText(BottleMapTextSize.legacyFieldLabel12.value, 680, UxColor.sub), modifier = Modifier.weight(1f))
        val shape = RoundedCornerShape(9.dp)
        Box(
            Modifier.widthIn(min = 75.dp).heightIn(min = BottleMapSizes.minTouchTarget)
                .alpha(if (enabled) 1f else 0.68f)
                .background(if (enabled) UxColor.gold else UxColor.elevated, shape)
                .border(1.dp, if (enabled) UxColor.gold else UxColor.line, shape)
                .quietClick(enabled = enabled, onClick = onConfirm)
                .padding(horizontal = 14.dp, vertical = 8.dp)
                .testTag(tag),
            contentAlignment = Alignment.Center,
        ) { Text("확인", style = uxText(BottleMapTextSize.legacyButton12.value, 760, if (enabled) UxColor.goldOn else UxColor.muted)) }
    }
}

/** `.candidate-secondary-actions`: full-width text rows with a chevron. */
@Composable
private fun SecondaryActions(actions: List<Pair<String, () -> Unit>>) {
    val uxLine = UxColor.line
    Column(
        Modifier.fillMaxWidth().padding(top = 4.dp)
            .drawBehind { drawLine(uxLine, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) },
    ) {
        actions.forEach { (label, action) ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = BottleMapSizes.minTouchTarget)
                    .drawBehind {
                        drawLine(uxLine, Offset(0f, size.height - 0.5.dp.toPx()),
                            Offset(size.width, size.height - 0.5.dp.toPx()), 1.dp.toPx())
                    }
                    .quietClick(onClick = action)
                    .padding(horizontal = 5.dp, vertical = 9.dp)
                    .testTag("review-secondary-$label"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(label, style = uxText(BottleMapTextSize.legacyButton12.value, 730, UxColor.gold))
                BmLineIcon(BmLineIconId.ARROW, 14.dp, UxColor.gold)
            }
        }
    }
}

@Composable
private fun SelectableRow(text: String, selected: Boolean, onClick: () -> Unit, minHeight: Int, fontSize: Float,
    radius: Int, padV: Int, tag: String, weight: Int = 700, enabled: Boolean = true, secondary: String? = null) {
    val shape = RoundedCornerShape(radius.dp)
    Box(
        Modifier.fillMaxWidth().heightIn(min = maxOf(minHeight.dp, BottleMapSizes.minTouchTarget))
            .background(if (selected) ReviewColor.selectedBg else UxColor.elevated, shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) UxColor.gold else
                if (fontSize >= BottleMapTextSize.legacyOption13.value) UxColor.outline else UxColor.line, shape)
            .quietClick(enabled = enabled, onClick = onClick)
            .padding(horizontal = if (fontSize >= BottleMapTextSize.legacyOption13.value) 15.dp else 13.dp, vertical = padV.dp)
            .semantics {
                contentDescription = text + (secondary?.let { " $it" } ?: "") +
                    if (!enabled) ", 비활성 상품, 운영자에게 문의하세요"
                    else if (selected) ", 선택됨" else ""
            }
            .testTag(tag),
        contentAlignment = Alignment.CenterStart,
    ) {
        val main = if (!enabled) UxColor.muted else if (selected) ReviewColor.selectedText else UxColor.text
        if (secondary == null) Text(text, style = uxText(fontSize, weight, main))
        else Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.Bottom) {
            // A price option: the price in the body colour, its pour after it in the secondary colour.
            Text(text, style = uxText(fontSize, weight, main))
            Text(secondary, style = uxText(fontSize, 400, if (!enabled) UxColor.muted else BottleMapColors.textSecondary))
        }
    }
}

/** One inline price choice for each conflicting ml in the SAME whisky card.
 * Existing bar price and each recognized 잔/샷 price share the available width.
 */
@Composable
private fun GroupedServingPriceChoices(x: ReviewItem, vm: PhotoReviewViewModel) {
    val unresolved = PhotoReviewRules.pendingPriceServings(x)
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        unresolved.forEach { serving ->
            val candidates = PhotoReviewRules.priceCandidatesForServing(x, serving)
                .sortedByDescending { it.existing }
            val size = if (candidates.any { it.bottle }) "Bottle"
                else candidates.firstOrNull()?.volumeMl?.let { "${it}ml" } ?: "용량 미인식"
            Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("가격을 선택해 주세요", style = uxText(BottleMapTextSize.legacyFieldLabel11.value, 680, UxColor.sub))
                    Box(Modifier.background(ReviewColor.selectedBg, RoundedCornerShape(6.dp))
                        .padding(horizontal = 8.dp, vertical = 2.dp)) {
                        Text(size, style = uxText(BottleMapTextSize.legacyBadge10.value, 760, ReviewColor.selectedText))
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    candidates.forEachIndexed { index, candidate ->
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(Modifier.heightIn(min = 19.dp), contentAlignment = Alignment.Center) {
                                Box(
                                    Modifier.background(if (candidate.existing) UxColor.elevated else UxColor.gold,
                                        RoundedCornerShape(6.dp))
                                        .border(if (candidate.existing) 1.dp else 0.dp,
                                            if (candidate.existing) UxColor.outline else UxColor.gold,
                                            RoundedCornerShape(6.dp))
                                        .padding(horizontal = 7.dp, vertical = 2.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text(if (candidate.existing) "기존" else "New",
                                        style = uxText(BottleMapTextSize.legacyBadge9Half.value, 800,
                                            if (candidate.existing) UxColor.sub else UxColor.goldOn))
                                }
                            }
                            ReviewChoice(
                                won(candidate.priceKrw.toDouble()),
                                { vm.chooseServingPrice(x.id, serving, candidate.priceKrw) },
                                modifier = Modifier.fillMaxWidth(),
                                selected = x.chosenServingPrices[serving] == candidate.priceKrw,
                                minHeight = 46.dp, fontSize = BottleMapTextSize.legacyButton10.value, horizontalPadding = 2.dp,
                                verticalPadding = 7.dp,
                                testTag = "review-serving-price-${x.id}-$index",
                            )
                        }
                    }
                }
            }
        }
    }
}

/** When OCR found >3 different sizes, show up to three selection buttons
 * vertically, then confirm exactly as catalog candidate selection does.
 */
@Composable
private fun ReviewVolumeSelection(x: ReviewItem, vm: PhotoReviewViewModel) {
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        SelectionHead("용량은 최대 3가지까지 설정 가능해요.",
            x.chosenVolumeKeys.isNotEmpty(),
            { vm.confirmVolumeChoices(x.id) },
            "review-volume-confirm-${x.id}")
        x.volumeChoices.forEachIndexed { i, option ->
            val key = PhotoReviewRules.servingKey(option)
            val label = when {
                option.bottle -> "Bottle"
                validVolume(option.volume) -> "${option.volume.toInt()}ml"
                else -> "기본 잔 용량"
            }
            SelectableRow(
                won(option.price),
                key in x.chosenVolumeKeys,
                { vm.toggleVolumeChoice(x.id, key) },
                49, BottleMapTextSize.legacyOption12.value, 9, 10, "review-volume-pick-${x.id}-$i",
                secondary = label,
            )
        }
    }
}

@Composable
private fun IssueRowFor(x: ReviewItem, issue: ReviewIssue, vm: PhotoReviewViewModel, focus: ReviewFocus) {
    val id = x.id
    when (issue) {
        ReviewIssue.DETAIL_NAME -> IssueRow("메뉴 이름 수정 중") {
            Text("세부사항에서 저장을 눌러 주세요.", style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.gold, lineHeight = 1.6f))
        }
        ReviewIssue.MATCH -> MenuConfirmRow(
            "메뉴를 확인해 주세요", x.candidates.firstOrNull()?.name ?: "추천 상품 없음",
            "맞아요" to { vm.confirmMatch(id) }, "아니에요" to { vm.startCatalogSearch(id) }, "review-match-$id",
        )
        ReviewIssue.NAME -> if (x.nameEditMode || x.name.trim().length !in 1..200)
            NameEditorRow("메뉴 이름을 1~200자로 입력해 주세요", x, vm, focus)
        else MenuConfirmRow("메뉴를 확인해 주세요", x.name.ifBlank { "이름 입력 필요" },
            "맞아요" to { vm.confirmName(id) }, "아니에요" to { vm.editReviewName(id) }, "review-name-$id")
        ReviewIssue.NEW -> if (x.nameEditMode) NameEditorRow("새로운 메뉴예요", x, vm, focus)
        else MenuConfirmRow("새로운 메뉴예요", x.name.ifBlank { "이름 입력 필요" },
            "확인" to { vm.confirmNew(id) }, "수정" to { vm.editReviewName(id) }, "review-new-$id")
        ReviewIssue.CANDIDATE -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            SelectionHead("위스키를 선택해 주세요", x.selectedCandidateId != null,
                { vm.confirmSelectedCandidate(id) }, "review-candidate-confirm-$id")
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    x.candidates.forEach { c ->
                        SelectableRow(c.name, x.selectedCandidateId == c.productId, { vm.chooseCandidate(id, c.productId) },
                            48, BottleMapTextSize.legacyOption13.value, 9, 12, "review-candidate-$id-${c.productId}")
                    }
                }
                SecondaryActions(listOf("다른 위스키 검색" to { vm.startCatalogSearch(id) },
                    "찾는 위스키가 없어요" to { vm.registerAsNew(id) }))
            }
        }
        ReviewIssue.CATALOG_SEARCH -> Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(9.dp)) {
            val canConfirm = x.selectedSearchId != null && x.searchResults?.any { it.productId == x.selectedSearchId } == true
            SelectionHead("위스키를 검색해 주세요", canConfirm, { vm.confirmSelectedSearch(id) }, "review-search-confirm-$id")
            CatalogSearch(x, vm)
        }
        ReviewIssue.PRICE_CHOICE -> if (x.priceCandidates.isNotEmpty())
            GroupedServingPriceChoices(x, vm)
        else Row(Modifier.fillMaxWidth().heightIn(min = 37.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // 12sp text fills the old 106dp; let it widen a little and wrap at large font scales.
            Text("가격을 선택해 주세요", style = uxText(BottleMapTextSize.legacyFieldLabel10Half.value, 680, UxColor.sub),
                modifier = Modifier.widthIn(min = 106.dp, max = 120.dp).padding(top = 23.dp))
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(PriceChoice.OLD to x.oldPrice, PriceChoice.PHOTO to x.photoPrice).forEach { (choice, price) ->
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (choice == PriceChoice.PHOTO) {
                            Box(Modifier.align(Alignment.CenterHorizontally).heightIn(min = 20.dp)
                                .background(UxColor.gold, RoundedCornerShape(7.dp)).padding(horizontal = 9.dp),
                                contentAlignment = Alignment.Center) {
                                Text("New", style = uxText(BottleMapTextSize.legacyBadge10.value, 800, UxColor.goldOn, lineHeight = 1.3f))
                            }
                        } else Spacer(Modifier.height(20.dp))
                        ReviewChoice(won(price), { vm.choosePrice(id, choice) }, Modifier.fillMaxWidth(),
                            selected = x.priceChoice == choice, minHeight = 50.dp, horizontalPadding = 5.dp,
                            verticalPadding = 8.dp, testTag = "review-price-${choice.name.lowercase()}-$id")
                    }
                }
            }
        }
        ReviewIssue.PHOTO_CONFLICT -> IssueRow("가격을 선택해 주세요.") {
            x.conflictPrices.forEach { p ->
                ReviewChoice(won(p), { vm.chooseConflictPrice(id, p) }, selected = x.conflictChoice == p,
                    testTag = "review-conflict-$id-${p.toLong()}")
            }
        }
        ReviewIssue.PRICE -> if (x.type == ReviewItemType.OTHER &&
            x.options.any { !validPrice(it.price) }
        ) IssueRow("모든 가격 옵션을 확인해 주세요") {
            ReviewChoice("옵션 수정", { vm.toggleExpanded(id) },
                testTag = "review-other-option-edit-$id")
        } else IssueRow("가격을 입력해 주세요") {
            ReviewField(x.draftPriceText, { vm.typeInlinePrice(id, it) },
                Modifier.widthIn(min = 80.dp, max = 126.dp).testTag("review-price-input-$id"),
                placeholder = "예: 15,000", fontSize = BottleMapTextSize.legacyInput12.value, radius = 9.dp,
                paddingStart = 9.dp, paddingEnd = 9.dp, keyboardType = KeyboardType.Number,
                onImeAction = { vm.commitInlinePrice(id) })
            SaveButton({ vm.commitInlinePrice(id) }, "review-price-save-$id")
        }
        ReviewIssue.VOLUME -> Unit // Whisky volume is edited only in the expanded option cards.
        ReviewIssue.OPTION -> if (!x.volumeChoicesConfirmed && x.volumeChoices.isNotEmpty())
            ReviewVolumeSelection(x, vm)
        else IssueRow(
            if (PhotoReviewRules.countOptions(x) > PhotoReviewRules.MAX_OPTIONS)
                "검수 옵션은 최대 3개까지 게시할 수 있어요."
            else if (x.type == ReviewItemType.WHISKY &&
                PhotoReviewRules.countOptions(x) > PhotoReviewRules.MAX_PICKED_VOLUMES)
                "용량은 최대 3가지까지 설정 가능해요."
            else "같은 용량의 옵션은 하나만 남겨 주세요."
        ) {
            ReviewChoice("옵션 수정", { vm.toggleExpanded(id) }, testTag = "review-option-edit-$id")
        }
        ReviewIssue.DUPLICATE_PRICE -> IssueRow(
            if (x.type == ReviewItemType.OTHER) "같은 메뉴·옵션의 사진별 가격이 달라요"
            else "같은 위스키의 동일 용량에 가격이 두 개 있어요"
        ) {
            ReviewChoice("가격 수정", { vm.toggleExpanded(id) },
                testTag = "review-duplicate-price-edit-$id")
        }

    }
}

@Composable
private fun SaveButton(onClick: () -> Unit, tag: String) {
    Box(
        Modifier.sizeIn(minWidth = BottleMapSizes.minTouchTarget, minHeight = BottleMapSizes.minTouchTarget)
            .background(UxColor.gold, RoundedCornerShape(9.dp))
            .quietClick(onClick = onClick).padding(horizontal = 11.dp, vertical = 8.dp).testTag(tag),
        contentAlignment = Alignment.Center,
    ) { Text("저장", style = uxText(BottleMapTextSize.legacyButton11.value, 750, UxColor.goldOn)) }
}

@Composable
private fun CatalogSearch(x: ReviewItem, vm: PhotoReviewViewModel) {
    val id = x.id
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                ReviewField(x.searchDraft, { vm.typeCatalogQuery(id, it) },
                    Modifier.weight(1f).testTag("review-search-input-$id"), placeholder = "위스키 이름 검색",
                    onImeAction = { vm.searchCatalog(id) },
                    imeAction = androidx.compose.ui.text.input.ImeAction.Search)
                Box(
                    Modifier.size(width = 49.dp, height = 48.dp).background(UxColor.gold, RoundedCornerShape(10.dp))
                        .quietClick { vm.searchCatalog(id) }
                        .semantics { contentDescription = "위스키 검색" }
                        .testTag("review-search-button-$id"),
                    contentAlignment = Alignment.Center,
                ) { BmLineIcon(BmLineIconId.SEARCH, 19.dp, UxColor.goldOn) }
            }
            val results = x.searchResults
            if (results != null) {
                Column(Modifier.fillMaxWidth().padding(top = 7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    if (results.isNotEmpty()) {
                        results.forEach { p ->
                            SelectableRow(
                                if (p.isActive) p.name else p.name + " · 비활성 (운영자 문의)",
                                p.isActive && x.selectedSearchId == p.productId,
                                { vm.selectSearchResult(id, p.productId) }, 50, BottleMapTextSize.legacyOption12.value, 9, 10,
                                "review-search-result-$id-${p.productId}",
                                weight = 400, enabled = p.isActive,
                            )
                        }
                    } else {
                        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(horizontal = 2.dp, vertical = 3.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Text("검색된 위스키가 없어요.", style = uxText(BottleMapTextSize.caption.value, 400, UxColor.muted),
                                modifier = Modifier.weight(1f))
                            Box(Modifier.heightIn(min = BottleMapSizes.minTouchTarget).quietClick { vm.registerAsNew(id) }
                                .padding(start = 7.dp, end = 1.dp, top = 5.dp, bottom = 5.dp)
                                .testTag("review-register-new-$id"),
                                contentAlignment = Alignment.Center) {
                                Text("새로 등록하기", style = uxText(BottleMapTextSize.legacyButton12.value, 750, UxColor.gold))
                            }
                        }
                    }
                }
            }
        }
        if (x.searchResults?.isNotEmpty() == true) {
            SecondaryActions(listOf("찾는 위스키가 없어요" to { vm.registerAsNew(id) }))
        }
    }
}

// ---- Details (`.details`) ----

@Composable
private fun ReviewDetails(x: ReviewItem, vm: PhotoReviewViewModel, focus: ReviewFocus) {
    val uxLine = UxColor.line
    val other = x.type == ReviewItemType.OTHER
    var scrollRequest by remember(x.id) { mutableStateOf<OptionScrollRequest?>(null) }
    fun addOption() {
        val index = if (x.primaryHasOption) x.options.size else null
        if (vm.addOption(x.id)) scrollRequest = OptionScrollRequest(index)
    }
    val onOptionShown: (OptionScrollRequest) -> Unit = { request ->
        if (scrollRequest === request) scrollRequest = null
    }
    Column(
        Modifier.fillMaxWidth().background(ReviewColor.detailsBg)
            .drawBehind { drawLine(uxLine, Offset(0f, 0f), Offset(size.width, 0f), 1.dp.toPx()) }
            .padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 14.dp)
            .testTag("review-details-${x.id}"),
        verticalArrangement = Arrangement.spacedBy(13.dp),
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("메뉴 이름", style = uxText(BottleMapTextSize.legacyFieldLabel11.value, 400, UxColor.muted))
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (x.detailNameEditing) {
                    ReviewField(x.detailNameDraft ?: x.name, { vm.typeDetailName(x.id, it) },
                        Modifier.weight(1f).testTag("review-detail-name-input-${x.id}"), minHeight = 48.dp,
                        radius = 9.dp, border = UxColor.line, paddingStart = 10.dp, paddingEnd = 10.dp,
                        onImeAction = { vm.saveDetailName(x.id) }, focusRequester = focus.detailName(x.id))
                } else {
                    Box(Modifier.weight(1f).heightIn(min = 48.dp)
                        .background(ReviewColor.detailNameBg, RoundedCornerShape(9.dp))
                        .border(1.dp, UxColor.line, RoundedCornerShape(9.dp))
                        .padding(horizontal = 12.dp, vertical = 11.dp), contentAlignment = Alignment.CenterStart) {
                        Text(x.name.ifBlank { "이름 없음" }, style = uxText(BottleMapTextSize.legacyBody13.value, 400))
                    }
                }
                val saving = x.detailNameEditing
                Box(
                    Modifier.width(62.dp).heightIn(min = 48.dp)
                        .background(if (saving) UxColor.gold else UxColor.elevated, RoundedCornerShape(9.dp))
                        .border(1.dp, if (saving) UxColor.gold else UxColor.outline, RoundedCornerShape(9.dp))
                        .quietClick { if (saving) vm.saveDetailName(x.id) else vm.editDetailName(x.id) }
                        .testTag("review-detail-name-action-${x.id}"),
                    contentAlignment = Alignment.Center,
                ) { Text(if (saving) "저장" else "수정", style = uxText(BottleMapTextSize.legacyButton12.value, 750, if (saving) UxColor.goldOn else UxColor.gold)) }
            }
            if (x.detailNameEditing) Text("수정한 이름은 저장해야 적용돼요.", style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.gold))
        }
        if (other) {
            val entries = PhotoReviewRules.optionSummary(x)
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("가격 옵션", style = uxText(BottleMapTextSize.legacyFieldLabel12.value, 750))
                    Text("${entries.size}/${PhotoReviewRules.MAX_OPTIONS}",
                        style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.sub))
                }
                // Show a primary price input even for a zero-option OCR line.
                if (x.primaryHasOption || entries.isEmpty()) {
                    Row(Modifier.fillMaxWidth().scrollToAddedOption(scrollRequest, null, onOptionShown),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ReviewField(PhotoReviewRules.optionFieldText(x, OptionField.PRICE, null),
                            { vm.typeOptionField(x.id, OptionField.PRICE, null, it) },
                            Modifier.weight(1f).testTag("review-other-price-${x.id}"),
                            placeholder = "가격 (원)", radius = 9.dp,
                            border = UxColor.line, paddingStart = 10.dp, paddingEnd = 10.dp,
                            keyboardType = KeyboardType.Number, onFocusLost = vm::commitOptionField,
                            onImeAction = vm::commitOptionField)
                        if (x.primaryHasOption) ReviewChoice("제거",
                            { vm.removeOption(x.id, null) }, testTag = "review-other-remove-${x.id}-main")
                    }
                }
                x.options.forEachIndexed { index, _ ->
                    Row(Modifier.fillMaxWidth().scrollToAddedOption(scrollRequest, index, onOptionShown),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        ReviewField(PhotoReviewRules.optionFieldText(x, OptionField.PRICE, index),
                            { vm.typeOptionField(x.id, OptionField.PRICE, index, it) },
                            Modifier.weight(1f).testTag("review-other-price-${x.id}-${index}"),
                            placeholder = "가격 ${index + 2} (원)", radius = 9.dp,
                            border = UxColor.line, paddingStart = 10.dp, paddingEnd = 10.dp,
                            keyboardType = KeyboardType.Number, onFocusLost = vm::commitOptionField,
                            onImeAction = vm::commitOptionField)
                        ReviewChoice("제거", { vm.removeOption(x.id, index) },
                            testTag = "review-other-remove-${x.id}-${index}")
                    }
                }
                if (entries.size < PhotoReviewRules.MAX_OPTIONS) ReviewChoice(
                    "＋ 가격 옵션 추가", ::addOption,
                    modifier = Modifier.fillMaxWidth(),
                    testTag = "review-other-add-option-${x.id}")
            }
        } else {
            OptionEditor(x, vm, ::addOption, scrollRequest, onOptionShown)
        }
        if (x.mergeSources.isNotEmpty()) {
            ReviewChoice("서로 다른 위스키예요 · 원본 줄 분리",
                { vm.splitMerged(x.id) }, modifier = Modifier.fillMaxWidth(),
                testTag = "review-unmerge-${x.id}")
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DetailAction(if (other) "위스키로 분류" else "그 외 메뉴로 분류", BmLineIconId.RETRY,
                Modifier.weight(1f), UxColor.elevated, ReviewColor.categoryBorder, UxColor.text,
                "review-reclassify-${x.id}") { vm.reclassify(x.id) }
            DetailAction("이번 게시에서 제외", BmLineIconId.CLOSE, Modifier.weight(1f), ReviewColor.excludeBg,
                ReviewColor.excludeBorder, ReviewColor.excludeText, "review-exclude-${x.id}") { vm.requestExclude(x.id) }
        }
    }
}

@Composable
private fun DetailAction(label: String, icon: BmLineIconId, modifier: Modifier, bg: androidx.compose.ui.graphics.Color,
    border: androidx.compose.ui.graphics.Color, color: androidx.compose.ui.graphics.Color, tag: String, onClick: () -> Unit) {
    Row(
        modifier.heightIn(min = 50.dp).background(bg, RoundedCornerShape(10.dp))
            .border(1.dp, border, RoundedCornerShape(10.dp)).quietClick(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 11.dp).testTag(tag),
        horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        BmLineIcon(icon, 16.dp, color)
        Text(label, style = uxText(BottleMapTextSize.legacyButton11.value, 700, color), textAlign = TextAlign.Center)
    }
}

@Composable
private fun OptionEditor(
    x: ReviewItem, vm: PhotoReviewViewModel, onAdd: () -> Unit,
    scrollRequest: OptionScrollRequest?, onOptionShown: (OptionScrollRequest) -> Unit,
) {
    val options = PhotoReviewRules.optionSummary(x)
    Column(Modifier.fillMaxWidth().padding(top = 2.dp, bottom = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().padding(bottom = 4.dp), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text("용량별 가격", style = uxText(BottleMapTextSize.legacyFieldLabel13.value, 750))
            Text("${options.size}/${PhotoReviewRules.MAX_PICKED_VOLUMES}", style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.sub))
        }
        if (x.primaryHasOption) OptionCard(x, null, 1, vm, scrollRequest, onOptionShown)
        x.options.forEachIndexed { i, _ ->
            OptionCard(x, i, if (x.primaryHasOption) i + 2 else i + 1, vm, scrollRequest, onOptionShown)
        }
        if (options.isEmpty()) {
            Text("인식된 옵션이 없어요. 아래에서 용량과 가격을 추가해 주세요.",
                style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.muted), modifier = Modifier.padding(vertical = 9.dp))
        }
        if (options.size < PhotoReviewRules.MAX_PICKED_VOLUMES) {
            Box(
                Modifier.fillMaxWidth().heightIn(min = 49.dp)
                    .background(UxColor.elevated, RoundedCornerShape(10.dp))
                    .border(1.dp, UxColor.line, RoundedCornerShape(10.dp))
                    .quietClick(onClick = onAdd).padding(10.dp).testTag("review-add-option-${x.id}"),
                contentAlignment = Alignment.Center,
            ) { Text("＋ 용량 옵션 추가", style = uxText(BottleMapTextSize.legacyButton11.value, 680)) }
        }
        if (x.primaryHasOption && x.volumeSource == VolumeSource.DEFAULT && !x.bottle && validVolume(x.volume)) {
            Text("매장 기본 용량 ${numberText(x.volume)}ml 적용",
                style = uxText(BottleMapTextSize.legacyMeta11.value, 400, UxColor.muted))
        }
    }
}

@Composable
private fun OptionCard(
    x: ReviewItem, index: Int?, seq: Int, vm: PhotoReviewViewModel,
    scrollRequest: OptionScrollRequest?, onOptionShown: (OptionScrollRequest) -> Unit,
) {
    val bottle = if (index == null) x.bottle else x.options[index].bottle
    val volumeText = if (bottle) "" else PhotoReviewRules.optionFieldText(x, OptionField.VOLUME, index)
    val priceText = PhotoReviewRules.optionFieldText(x, OptionField.PRICE, index)
    val volumeInvalid = !bottle && volumeText.isNotEmpty() && !validVolume(readNumeric(volumeText))
    val priceInvalid = priceText.isNotEmpty() && !validPrice(priceValue(priceText))
    Column(
        Modifier.fillMaxWidth().background(UxColor.surface, RoundedCornerShape(10.dp))
            .border(1.dp, UxColor.line, RoundedCornerShape(10.dp))
            // The 48dp header and Bottle rows carry their own space, so the top padding and
            // the gap between them shrink to keep the old text positions.
            .padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 12.dp)
            .testTag("review-option-${x.id}-${index ?: "main"}"),
        verticalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Column(Modifier.fillMaxWidth()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("${seq}번 옵션", style = uxText(BottleMapTextSize.legacyFieldLabel11.value, 400, UxColor.sub))
                Box(Modifier.sizeIn(minWidth = BottleMapSizes.minTouchTarget, minHeight = BottleMapSizes.minTouchTarget)
                    .quietClick { vm.removeOption(x.id, index) }
                    .testTag("review-option-remove-${x.id}-${index ?: "main"}"),
                    contentAlignment = Alignment.CenterEnd) {
                    Text("제거", style = uxText(BottleMapTextSize.legacyButton12.value, 400, UxColor.gold))
                }
            }
            Row(
                Modifier.heightIn(min = BottleMapSizes.minTouchTarget).quietClick(role = androidx.compose.ui.semantics.Role.Checkbox) {
                    vm.toggleBottle(x.id, index)
                }.testTag("review-bottle-${x.id}-${index ?: "main"}"),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ReviewCheckbox(bottle)
                Text("Bottle 판매", style = uxText(BottleMapTextSize.legacyCheckLabel12.value, 400))
            }
        }
        Row(Modifier.fillMaxWidth().scrollToAddedOption(scrollRequest, index, onOptionShown),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (!bottle) {
                OptionInput("용량 (ml)", volumeText, "예: 30", volumeInvalid, "1 ~ 32767 사이의 숫자를 입력해주세요.",
                    Modifier.weight(1f), "review-volume-${x.id}-${index ?: "main"}", vm::commitOptionField) {
                    vm.typeOptionField(x.id, OptionField.VOLUME, index, it)
                }
            }
            OptionInput("가격 (원)", priceText, "17000", priceInvalid, "가격을 확인해 주세요.",
                Modifier.weight(if (bottle) 1f else 1.15f), "review-price-${x.id}-${index ?: "main"}",
                vm::commitOptionField) {
                vm.typeOptionField(x.id, OptionField.PRICE, index, it)
            }
        }
    }
}

private class OptionScrollRequest(val index: Int?) {
    val requester = BringIntoViewRequester()
}

@Composable
private fun Modifier.scrollToAddedOption(
    request: OptionScrollRequest?, index: Int?, onShown: (OptionScrollRequest) -> Unit,
): Modifier {
    if (request == null || request.index != index) return this
    var placed by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request, placed) {
        if (placed) {
            request.requester.bringIntoView()
            onShown(request)
        }
    }
    return bringIntoViewRequester(request.requester).onGloballyPositioned { placed = true }
}

@Composable
private fun OptionInput(label: String, value: String, placeholder: String, invalid: Boolean, message: String,
    modifier: Modifier, tag: String, onCommit: () -> Unit, onChange: (String) -> Unit) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = uxText(BottleMapTextSize.legacyFieldLabel12.value, 650, UxColor.sub))
        ReviewField(value, onChange, Modifier.fillMaxWidth().testTag(tag), placeholder = placeholder,
            fontWeight = 650, radius = 9.dp, border = UxColor.line, invalid = invalid, paddingStart = 11.dp,
            paddingEnd = 11.dp, keyboardType = KeyboardType.Number,
            onFocusLost = onCommit, onImeAction = onCommit)
        if (invalid) Text(message, style = uxText(BottleMapTextSize.legacyFieldMessage10.value, 400, UxColor.muted, lineHeight = 1.45f))
    }
}
