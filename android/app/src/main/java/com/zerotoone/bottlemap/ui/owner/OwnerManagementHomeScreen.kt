package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.ui.common.requireUserInput

import com.zerotoone.bottlemap.ui.common.actionErrorMessage
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import java.time.LocalDate
import java.time.YearMonth
import java.time.DayOfWeek
import java.time.format.DateTimeFormatter
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.graphics.Color
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.data.owner.*
import com.zerotoone.bottlemap.ui.common.*
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapSpacing
import java.time.Instant
import java.time.ZoneOffset
import java.util.UUID

// Same typography for both management-card headings and every operating-status variant.
private val ownerHomeCardTitleSize = BottleMapTextSize.cardTitle

private fun activeBar(state: MockOwnerLoadState): Pair<MockOwnerSnapshot, MockBar>? {
    val snapshot = when (state) {
        is MockOwnerLoadState.Ready -> state.snapshot
        is MockOwnerLoadState.Empty -> state.snapshot
        else -> return null
    }
    val bar = snapshot.bars.firstOrNull { it.barId == snapshot.selectedBarId }
        ?: snapshot.bars.firstOrNull() ?: return null
    return snapshot to bar
}

@Composable
private fun OwnerManagerIcon(icon: BmIconId) {
    Box(
        modifier = Modifier.size(32.dp).background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(8.dp)),
        contentAlignment = Alignment.Center
    ) { BmIcon(icon, null, Modifier.size(21.dp), tint = MaterialTheme.colorScheme.primary) }
}

@Composable
private fun OwnerQuickCard(
    modifier: Modifier, icon: BmIconId, title: String, footer: String, onClick: () -> Unit,
    review: com.zerotoone.bottlemap.data.owner.OwnerBarChange? = null,
) {
    Surface(
        modifier = modifier.ownerQuietClick(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surface
    ) {
        Column(
            Modifier.fillMaxWidth().heightIn(min = 130.dp)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    OwnerManagerIcon(icon)
                    Text(title, modifier = Modifier.weight(1f).testTag("owner-home-info-title"),
                        style = MaterialTheme.typography.titleSmall,
                        fontSize = ownerHomeCardTitleSize,
                        fontWeight = FontWeight.Bold, softWrap = true)
                }
                if (review.visibleReview() != null) Box(Modifier.padding(start = 37.dp, top = 4.dp, bottom = 5.dp)) {
                    OwnerBarChangeBadge(review)
                }
            }
            OwnerManagerFooter(footer, onClick)
        }
    }
}

@Composable
private fun OwnerManagerFooter(label: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = BottleMapSizes.minTouchTarget).ownerQuietClick(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant, softWrap = true)
        Text("›", style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun OwnerManagementHomeScreen(
    state: MockOwnerLoadState,
    viewModel: OwnerMockViewModel,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onPreview: () -> Unit,
    onInfo: () -> Unit,
    onStatus: () -> Unit,
    onMenu: () -> Unit,
    onAddBar: () -> Unit,
    onJob: (MockImportStatus) -> Unit,
    onSettings: (() -> Unit)? = null,
) {
    val selected = activeBar(state)
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmingMenu by rememberSaveable { mutableStateOf(false) }
    var changingException by rememberSaveable { mutableStateOf(false) }
    val ownerScope=rememberCoroutineScope()
    val now = rememberOwnerNow()
    val selectedBarId = selected?.second?.barId
    androidx.compose.runtime.LaunchedEffect(selectedBarId) {
        if (selectedBarId != null) try {
            viewModel.loadBarChange(selectedBarId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.actionErrorMessage("변경 요청을 불러오지 못했어요.")
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(start = 8.dp, end = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            com.zerotoone.bottlemap.ui.customer.P18Back(onBack)
            if (onSettings != null) androidx.compose.material3.IconButton(onClick = onSettings) {
                BmIcon(BmIconId.SETTINGS, "매장 설정")
            }
        }
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = BottleMapSpacing.screenHorizontal),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            when {
                state == MockOwnerLoadState.Loading -> OwnerLoading("매장 정보 불러오는 중")
                state is MockOwnerLoadState.Error -> {
                    Text(state.message, color = MaterialTheme.colorScheme.error)
                    OwnerActionButton("다시 시도", onRetry)
                }
                selected == null -> {
                    Text("관리할 매장이 없어요.", style = MaterialTheme.typography.titleMedium)
                    OwnerActionButton("돌아가기", onBack)
                }
                else -> {
                    val (snapshot, bar) = selected
                    viewModel.pendingRepresentativePhotoWarning()?.let { warning ->
                        Text(warning, color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall)
                    }
                    val exception = homeOperatingException(bar, now)
                    val job = latestOwnerImport(snapshot.imports, bar.barId)
                    val hasPublishedMenu = snapshot.menuItems.any { it.barId == bar.barId }
                    val (ageDays, freshness) = if (hasPublishedMenu)
                        ownerMenuFreshness(bar, now) else null to 0
                    Row(
                        Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(
                            bar.name, modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold
                        )
                        OutlinedButton(
                            onClick = onPreview,
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp)
                        ) {
                            BmIcon(BmIconId.SEARCH, null, Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("미리보기", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Box(Modifier.fillMaxWidth()) {
                        // Compact cards with a shared height; never force an unnecessary square.
                        val equalHeight = 130.dp // minimum; larger system font scales grow cards naturally
                        Row(
                            Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(9.dp)
                        ) {
                            OwnerQuickCard(
                                Modifier.weight(1f).heightIn(min = equalHeight)
                                    .testTag("owner-home-info-card"),
                                BmIconId.MANAGE_BAR, "매장 정보 관리", "사진 · 소개 · 영업시간", onInfo,
                                review = snapshot.barChangeRequests[bar.barId],
                            )
                            Surface(
                                modifier = Modifier.weight(1f).heightIn(min = equalHeight)
                                    .testTag("owner-home-status-card"),
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.surface
                            ) {
                                Column(
                                    Modifier.fillMaxWidth().heightIn(min = equalHeight)
                                        .padding(horizontal = 10.dp, vertical = 10.dp),
                                    verticalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Row(
                                            Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                                        ) {
                                            OwnerManagerIcon(BmIconId.UPDATED)
                                            // One shared heading size for normal, closed, custom hours,
                                            // and vacation. The cancel control overlays the far right
                                            // instead of shrinking the title to 10sp.
                                            Box(Modifier.weight(1f).heightIn(min = 36.dp)) {
                                                Text(
                                                    if (exception?.kind == MockExceptionKind.VACATION) "임시 휴무"
                                                    else homeExceptionHeading(exception),
                                                    modifier = Modifier.align(Alignment.CenterStart)
                                                        .padding(end = if (exception == null) 0.dp else 36.dp)
                                                        .testTag("owner-home-status-title"),
                                                    style = MaterialTheme.typography.titleSmall,
                                                    fontSize = ownerHomeCardTitleSize,
                                                    fontWeight = FontWeight.Bold,
                                                    softWrap = true
                                                )
                                                if (exception != null) {
                                                    Box(
                                                        // 48dp touch area; the glyph stays where the old 36dp box drew it.
                                                        Modifier.align(Alignment.CenterEnd)
                                                            .offset(x = 14.dp).size(BottleMapSizes.minTouchTarget)
                                                            .ownerQuietClick(enabled = !changingException) {
                                                                changingException=true
                                                                ownerScope.launch {
                                                                    try {
                                                                        viewModel.cancelOperatingExceptionLive(
                                                                            bar.barId, exception.exceptionId)
                                                                        error=null
                                                                    } catch(cancelled: CancellationException) {
                                                                        throw cancelled
                                                                    } catch(e: Exception) {
                                                                        error=e.actionErrorMessage("임시 영업 상태를 해제하지 못했어요.")
                                                                    } finally { changingException=false }
                                                                }
                                                            },
                                                        contentAlignment = Alignment.Center
                                                    ) {
                                                        Text("×", fontSize = BottleMapTextSize.legacyGlyph29,
                                                            color = MaterialTheme.colorScheme.error)
                                                    }
                                                }
                                            }
                                        }
                                        val statusDetail = when (exception?.kind) {
                                            MockExceptionKind.VACATION ->
                                                "${ownerDate(exception.fromEpochDay)} ~ ${ownerDate(exception.toEpochDay)}"
                                            MockExceptionKind.CUSTOM_HOURS ->
                                                "%02d:%02d ~ %s%02d:%02d".format(
                                                    (exception.openMinutes ?: 0) / 60,
                                                    (exception.openMinutes ?: 0) % 60,
                                                    if (exception.closesNextDay) "익일 " else "",
                                                    (exception.closeMinutes ?: 0) / 60,
                                                    (exception.closeMinutes ?: 0) % 60
                                                )
                                            else -> null
                                        }
                                        if (statusDetail != null) {
                                            Text(statusDetail,
                                                modifier = Modifier.padding(start = 36.dp),
                                                fontSize = BottleMapTextSize.legacyBody13, fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                softWrap = true
                                            )
                                        }
                                    }
                                    OwnerManagerFooter("영업 상태 변경", onStatus)
                                }
                            }
                        }
                    }
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                        Column(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Row(
                                Modifier.fillMaxWidth().ownerQuietClick(onClick = onMenu)
                                    .defaultMinSize(minHeight = BottleMapSizes.minTouchTarget),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                OwnerManagerIcon(BmIconId.MANAGE_BAR)
                                Column(Modifier.weight(1f)) {
                                    Text("메뉴 관리", style = MaterialTheme.typography.titleMedium)
                                    Text(
                                        "게시된 메뉴 ${snapshot.menuItems.count { it.barId == bar.barId }}개 · " +
                                            "최근 갱신 ${ownerDisplayDate(listOfNotNull(
                                                bar.lastMenuPublishedAtEpochMs, bar.lastVerifiedAtEpochMs
                                            ).maxOrNull())}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text("›", style = MaterialTheme.typography.titleLarge)
                            }
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(buildAnnotatedString {
                                    append("메뉴 확인 ")
                                    withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) { append(ageDays?.toString() ?: "-") }
                                    append(if (ageDays == null) " 미확인" else "일 경과")
                                }, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                                // A short visual pill inside an independently sized hit area
                                // prevents the border from appearing to touch the gauge.
                                Box(
                                    Modifier.heightIn(min = BottleMapSizes.minTouchTarget)
                                        .ownerQuietClick(enabled = hasPublishedMenu && !confirmingMenu) {
                                            confirmingMenu=true
                                            ownerScope.launch {
                                                try {
                                                    viewModel.confirmMenuInformationLive(bar.barId)
                                                    error=null
                                                } catch(cancelled: CancellationException) {
                                                    throw cancelled
                                                } catch(e: Exception) {
                                                    error=e.actionErrorMessage("메뉴 확인 정보를 저장하지 못했어요.")
                                                } finally { confirmingMenu=false }
                                            }
                                        },
                                    contentAlignment = Alignment.Center
                                ) {
                                    Box(
                                        Modifier.heightIn(min = 26.dp)
                                            .border(
                                                BorderStroke(
                                                    2.dp,
                                                    MaterialTheme.colorScheme.primary
                                                ),
                                                RoundedCornerShape(50)
                                            )
                                            .padding(horizontal = 11.dp),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text("지금도 맞아요",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Normal,
                                            color = MaterialTheme.colorScheme.primary)
                                    }
                                }
                            }
                            Spacer(Modifier.height(4.dp))
                            // Material3's stop indicator can show a dot at the right even for 0%.
                            // Draw from x=0 to guarantee a strictly left-to-right fill.
                            val gaugeFraction = (freshness / 100f).coerceIn(0f, 1f)
                            val gaugeTrack = MaterialTheme.colorScheme.surfaceVariant
                            val gaugeFill = MaterialTheme.colorScheme.primary
                            Canvas(Modifier.fillMaxWidth().height(5.dp)) {
                                drawRoundRect(gaugeTrack, cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f))
                                if (gaugeFraction > 0f) {
                                    drawRoundRect(gaugeFill,
                                        size = androidx.compose.ui.geometry.Size(size.width * gaugeFraction, size.height),
                                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(size.height / 2f))
                                }
                            }
                            Spacer(Modifier.height(5.dp))
                            if (job != null && job.status !in listOf(
                                MockImportStatus.APPLIED,MockImportStatus.CANCELED)) {
                                HorizontalDivider()
                                Row(
                                    Modifier.fillMaxWidth().ownerQuietClick { onJob(job.status) }
                                        .defaultMinSize(minHeight = 52.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    BmIcon(
                                        if (job.status == MockImportStatus.FAILED) BmIconId.ERROR
                                        else if (job.status == MockImportStatus.READY_FOR_REVIEW) BmIconId.REVIEW
                                        else BmIconId.UPDATED,
                                        null, Modifier.size(24.dp),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Column(Modifier.weight(1f)) {
                                        Text(ownerJobTitle(job.status), style = MaterialTheme.typography.labelLarge)
                                        Text(ownerJobDescription(job.status),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Text("확인 ›", style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

@Composable
fun OwnerOperatingQuickScreen(
    state: MockOwnerLoadState,
    viewModel: OwnerMockViewModel,
    onBack: () -> Unit
) {
    val selected = activeBar(state)
    var choice by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var startHour by rememberSaveable { mutableIntStateOf(18) }
    var startMinute by rememberSaveable { mutableIntStateOf(0) }
    var endHour by rememberSaveable { mutableIntStateOf(21) }
    var endMinute by rememberSaveable { mutableIntStateOf(30) }
    var openWheel by rememberSaveable { mutableStateOf("") }
    var startDay by rememberSaveable { mutableLongStateOf(Long.MIN_VALUE) }
    var endDay by rememberSaveable { mutableLongStateOf(Long.MIN_VALUE) }
    var dateTarget by rememberSaveable { mutableStateOf("start") }
    var error by rememberSaveable { mutableStateOf<String?>(null) }
    var applying by rememberSaveable { mutableStateOf(false) }
    val exceptionScope=rememberCoroutineScope()
    val today = ownerToday(System.currentTimeMillis()).toEpochDay()

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        V4Toolbar(null, onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = BottleMapSpacing.screenHorizontal, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text("영업 상태 변경", fontSize = BottleMapTextSize.screenTitle,
                fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold,
                color = V4Color.text, modifier = Modifier.padding(bottom = 6.dp))
            if (state == MockOwnerLoadState.Loading) {
                OwnerLoading("영업 상태 불러오는 중")
            } else if (state is MockOwnerLoadState.Error) {
                Text(state.message, color = MaterialTheme.colorScheme.error)
                OwnerActionButton("다시 시도", viewModel::retry)
            } else if (selected == null) {
                Text("관리할 매장이 없어요.")
            } else {
                val bar = selected.second
                listOf(
                    Triple("off", "오늘 휴무", BmIconId.ERROR),
                    Triple("hours", "오늘만 영업시간 변경", BmIconId.UPDATED),
                    Triple("range", "기간 임시 휴업", BmIconId.UPDATED)
                ).forEach { (option, label, icon) ->
                    Surface(
                        modifier = Modifier.fillMaxWidth().ownerQuietClick {
                            choice = option
                            openWheel = ""
                            error = null
                            if (option == "range") {
                                dateTarget = if (startDay == Long.MIN_VALUE) "start" else "end"
                            }
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = if (choice == option)
                            MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                        else MaterialTheme.colorScheme.surface,
                        border = if (choice == option)
                            BorderStroke(1.dp, MaterialTheme.colorScheme.primary)
                        else null
                    ) {
                        Row(
                            Modifier.fillMaxWidth().defaultMinSize(minHeight = 60.dp)
                                .padding(horizontal = 13.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            BmIcon(icon, null, Modifier.size(23.dp), tint = MaterialTheme.colorScheme.primary)
                            Text(label, modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold)
                            Text("›", style = MaterialTheme.typography.titleMedium)
                        }
                    }
                }
                if (choice == "hours") {
                    Text("오늘 영업시간", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
                    listOf("open" to "영업 시작", "close" to "영업 종료").forEach { (target, label) ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 64.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(label, style = MaterialTheme.typography.bodyMedium)
                            // 48dp touch area around the unchanged time field frame.
                            Box(Modifier.heightIn(min = BottleMapSizes.minTouchTarget).ownerQuietClick {
                                openWheel = if (openWheel == target) "" else target
                            }, contentAlignment = Alignment.Center) {
                            Surface(
                                shape = RoundedCornerShape(9.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant,
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                            ) {
                                Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                                    Text(
                                        if (target == "open")
                                            "%02d:%02d".format(startHour, startMinute)
                                        else "%02d:%02d".format(endHour, endMinute),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    OwnerClockIcon()
                                }
                            }
                            }
                        }
                        if (openWheel == target) {
                            key(target) {
                                OwnerQuickTimeWheel(
                                    hour = if (target == "open") startHour else endHour,
                                    minute = if (target == "open") startMinute else endMinute,
                                    onConfirm = { hour, minute ->
                                        if (target == "open") {
                                            startHour = hour
                                            startMinute = minute
                                        } else {
                                            endHour = hour
                                            endMinute = minute
                                        }
                                        openWheel = ""
                                    }
                                )
                            }
                        }
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
                if (choice == "range") {
                    Text("임시 휴업 기간", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 5.dp))
                    OwnerVacationCalendar(
                        today = today, startDay = startDay, endDay = endDay,
                        selectedTarget = dateTarget,
                        onSelectTarget = { dateTarget = it },
                        onPick = { picked ->
                            val updated = updateQuickVacationDates(
                                startDay, endDay, picked, dateTarget
                            )
                            if (updated == null) {
                                error = "종료일은 시작일 이후여야 해요."
                            } else {
                                startDay = updated.first
                                endDay = updated.second
                                // Unlike a modal, the month stays visible after both selections.
                                dateTarget = if (dateTarget == "start") "end" else "start"
                                error = null
                            }
                        }
                    )

                }
                if (choice.isNotEmpty()) {
                    Text("고객 안내 (선택)", style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold)
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it.take(100) },
                        placeholder = { Text("예: 내부 사정으로 조기 마감합니다") },
                        modifier = Modifier.fillMaxWidth().testTag("owner-operating-note"),
                        shape = RoundedCornerShape(9.dp),
                        singleLine = true
                    )
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    OwnerActionButton(
                        label = when (choice) {
                            "off" -> "휴무 적용"
                            "hours" -> "변경 적용"
                            else -> "휴업 적용"
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = choice != "range" || validQuickVacationAtApply(startDay, endDay, today),
                        onClick = {
                            try {
                                val applyDay = ownerQuickApplyDay(System.currentTimeMillis())
                                val kind = when (choice) {
                                    "off" -> MockExceptionKind.CLOSED_TODAY
                                    "hours" -> MockExceptionKind.CUSTOM_HOURS
                                    else -> MockExceptionKind.VACATION
                                }
                                requireUserInput(choice != "range" || validQuickVacationAtApply(startDay, endDay, applyDay)) {
                                    "시작일과 종료일을 다시 확인해 주세요."
                                }
                                val openMinutes = startHour * 60 + startMinute
                                val closeMinutes = endHour * 60 + endMinute
                                requireUserInput(choice != "hours" || openMinutes != closeMinutes) {
                                    "영업 시작과 종료 시각이 같을 수 없어요."
                                }
                                val exception=MockOperatingException(
                                    exceptionId = "quick-" + UUID.randomUUID().toString(),
                                    kind = kind,
                                    fromEpochDay = if (choice == "range") startDay else applyDay,
                                    toEpochDay = if (choice == "range") endDay else applyDay,
                                    note = note.trim().ifBlank { null },
                                    openMinutes = if (choice == "hours") openMinutes else null,
                                    closeMinutes = if (choice == "hours") closeMinutes else null,
                                    closesNextDay = choice == "hours" && closeMinutes < openMinutes
                                )
                                if(!applying) {
                                    applying=true
                                    exceptionScope.launch {
                                        try {
                                            viewModel.applyOperatingExceptionLive(bar.barId, exception)
                                            error=null
                                            onBack()
                                        } catch(cancelled: CancellationException) {
                                            throw cancelled
                                        } catch(e: Exception) {
                                            error=e.actionErrorMessage("일정을 저장하지 못했어요.")
                                        } finally { applying=false }
                                    }
                                }
                            } catch (e: Exception) {
                                error = e.actionErrorMessage("일정을 저장하지 못했어요.")
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
fun OwnerMenuQuickEntryScreen(
    state: MockOwnerLoadState,
    viewModel: OwnerMockViewModel,
    onRetry: () -> Unit,
    onBack: () -> Unit,
    onNewPhoto: () -> Unit,
    onExistingJob: (MockImportStatus) -> Unit,
    onNotice: (String) -> Unit = {},
) = OwnerManualMenuScreen(state, viewModel, onBack, onNewPhoto, onExistingJob,
    onNotice = onNotice)

