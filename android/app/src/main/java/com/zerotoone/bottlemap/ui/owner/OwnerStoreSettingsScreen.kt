package com.zerotoone.bottlemap.ui.owner

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerotoone.bottlemap.data.owner.MockOwnerLoadState
import com.zerotoone.bottlemap.ui.common.OwnerBottomConfirmSheet
import com.zerotoone.bottlemap.ui.common.UxToast
import com.zerotoone.bottlemap.ui.common.actionErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun OwnerStoreSettingsScreen(
    state: MockOwnerLoadState, viewModel: OwnerMockViewModel, onBack: () -> Unit, onClosed: () -> Unit,
) {
    val bar = ownerInfoBar(state)?.second
    val live = viewModel.usesProductionOwnerApi()
    var confirmation by rememberSaveable { mutableStateOf<StoreAction?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2600)
            toast = null
        }
    }
    BackHandler(busy) {}
    Box(Modifier.fillMaxSize().background(V4Color.background)) {
        Column(Modifier.fillMaxSize()) {
            V4Toolbar(null, { if (!busy) onBack() })
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("매장 설정", fontSize = 24.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
                if (bar == null) {
                    Text("관리할 매장이 없어요.")
                } else {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("운영 및 공개 상태", fontWeight = FontWeight.SemiBold)
                        Text(if (bar.isPublic) "공개 중" else "일시 비공개", color = V4Color.sub, fontSize = 13.sp)
                    }
                    Column(Modifier.fillMaxWidth().background(V4Color.surface, RoundedCornerShape(12.dp)).padding(horizontal = 12.dp)) {
                        val visibility = if (bar.isPublic) StoreAction.PAUSE else StoreAction.RESUME
                        StoreSettingsRow(visibility.label, visibility.description, enabled = !busy) { confirmation = visibility }
                        Spacer(Modifier.fillMaxWidth().height(1.dp).background(V4Color.line))
                        StoreSettingsRow(StoreAction.CLOSE.label,
                            // TODO(Backend contract): §3.7 has no permanent closure semantics.
                            if (live) "폐업 처리는 아직 지원하지 않아요." else StoreAction.CLOSE.description,
                            enabled = !live && !busy, danger = true) { confirmation = StoreAction.CLOSE }
                    }
                }
            }
        }
        toast?.let { UxToast(it, Modifier.align(Alignment.TopCenter)) }
    }
    val action = confirmation
    if (action != null && bar != null) {
        OwnerBottomConfirmSheet(
            title = action.title, message = action.message, confirmLabel = action.confirmLabel,
            cancelLabel = "닫기", enabled = !busy, error = error,
            onDismiss = { if (!busy) { confirmation = null; error = null } },
            onConfirm = {
                if (!busy) {
                    busy = true
                    error = null
                    scope.launch {
                        try {
                            when (action) {
                                StoreAction.PAUSE -> {
                                    viewModel.setBarPublic(bar.barId, false)
                                    toast = "매장을 일시 비공개했어요."
                                }
                                StoreAction.RESUME -> {
                                    viewModel.setBarPublic(bar.barId, true)
                                    toast = "매장을 다시 공개했어요."
                                }
                                StoreAction.CLOSE -> viewModel.closeBarForFixture(bar.barId, System.currentTimeMillis())
                            }
                            confirmation = null
                            if (action == StoreAction.CLOSE) onClosed()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.actionErrorMessage("매장 상태를 바꾸지 못했어요.")
                        } finally {
                            busy = false
                        }
                    }
                }
            },
        )
    }
}

@Composable
private fun StoreSettingsRow(title: String, description: String, enabled: Boolean, danger: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp).ownerQuietClick(enabled = enabled, onClick = onClick)
        .padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = if (danger) MaterialTheme.colorScheme.error else V4Color.text, fontWeight = FontWeight.SemiBold)
            Text(description, color = V4Color.sub, fontSize = 12.sp)
        }
        if (enabled) Text("›", color = V4Color.sub, fontSize = 23.sp)
    }
}

private enum class StoreAction(val label: String, val description: String, val title: String, val message: String, val confirmLabel: String) {
    PAUSE("일시 비공개", "다시 공개할 때까지 고객 검색과 지도에서 숨겨요.", "매장을 일시 비공개할까요?",
        "고객 검색과 지도에서 숨겨져요. 다시 공개하기 전까지 새 메뉴를 등록할 수 없어요.", "일시 비공개"),
    RESUME("다시 공개하기", "매장을 고객 검색과 지도에 다시 표시해요.", "매장을 다시 공개할까요?",
        "고객이 검색과 지도에서 매장을 다시 볼 수 있어요.", "다시 공개하기"),
    CLOSE("폐업 처리", "영업을 종료한 매장을 고객 검색과 지도에서 내려요.", "폐업 처리할까요?",
        "해당 매장이 고객 검색과 지도에서 내려가요. 매장과 메뉴 기록은 보관돼요.", "폐업 처리하기"),
}
