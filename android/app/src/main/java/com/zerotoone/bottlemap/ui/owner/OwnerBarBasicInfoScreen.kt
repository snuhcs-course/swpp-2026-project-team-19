package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.zerotoone.bottlemap.data.AndroidMapPlaceSearchSource
import com.zerotoone.bottlemap.data.owner.*
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.ui.common.OwnerBottomConfirmSheet
import com.zerotoone.bottlemap.ui.common.OwnerLoading
import com.zerotoone.bottlemap.ui.common.UxToast
import com.zerotoone.bottlemap.ui.common.UxMainButton
import com.zerotoone.bottlemap.ui.common.UxSecondaryButton
import com.zerotoone.bottlemap.ui.common.actionErrorMessage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
internal fun OwnerBarChangeBadge(request: OwnerBarChange?) {
    val status = request.visibleReview()?.status ?: return
    val rejected = status == OwnerBarChangeStatus.REJECTED
    Text(
        if (rejected) "반려됨" else "검토 중",
        modifier = Modifier.background(
            if (rejected) BottleMapColors.errorContainer else BottleMapColors.primaryContainer, RoundedCornerShape(50),
        ).padding(horizontal = 8.dp, vertical = 2.dp).testTag("owner-bar-change-badge"),
        color = if (rejected) BottleMapColors.onErrorContainer else BottleMapColors.onPrimaryContainer,
        fontSize = 12.sp,
        fontWeight = FontWeight.SemiBold,
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun OwnerBarBasicInfoScreen(
    state: MockOwnerLoadState, viewModel: OwnerMockViewModel, onBack: () -> Unit,
    onSubmitted: () -> Unit = onBack,
) {
    val selected = ownerInfoBar(state)
    val bar = selected?.second
    val request = selected?.let { (snapshot, current) -> snapshot.barChangeRequests[current.barId].visibleReview() }
    val live = viewModel.usesProductionOwnerApi()
    val context = LocalContext.current
    val addressLookup = remember(context) { AndroidMapPlaceSearchSource(context) }
    var retry by rememberSaveable(bar?.barId, request?.id) { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var cancel by rememberSaveable { mutableStateOf(false) }
    var reason by rememberSaveable { mutableStateOf(false) }
    var refresh by remember { mutableIntStateOf(0) }
    var loading by remember(bar?.barId) { mutableStateOf(live) }
    var loadError by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var toast by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(bar?.barId, refresh) {
        if (bar == null || !live) return@LaunchedEffect
        loading = true
        loadError = null
        try {
            viewModel.loadBarChange(bar.barId)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            loadError = failure.actionErrorMessage("변경 요청을 불러오지 못했어요.")
        } finally {
            loading = false
        }
    }
    LaunchedEffect(toast) {
        if (toast != null) {
            delay(2600)
            toast = null
        }
    }
    BackHandler(busy) {}
    fun runAction(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        error = null
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val api = failure as? BottleMapApiException
                error = when {
                    api?.fieldErrors?.any { it.code == "NO_CHANGES" } == true -> "지금 정보와 같아요."
                    api?.code == "BAR_CHANGE_REQUEST_EXISTS" -> "이미 검토 중인 요청이 있어요."
                    else -> failure.actionErrorMessage("처리하지 못했어요. 다시 시도해 주세요.")
                }
            } finally {
                busy = false
            }
        }
    }

    Box(Modifier.fillMaxSize().background(V4Color.background)) {
        Column(Modifier.fillMaxSize()) {
            V4Toolbar(null, { if (!busy) onBack() })
            Column(
                Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when {
                    state == MockOwnerLoadState.Loading -> OwnerLoading("매장 정보를 불러오는 중")
                    state is MockOwnerLoadState.Error -> {
                        Text(state.message, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = viewModel::retry) { Text("다시 시도") }
                    }
                    bar == null -> Text("관리할 매장이 없어요.")
                    loading && request == null -> OwnerLoading("변경 요청 불러오는 중")
                    loadError != null -> {
                        Text(requireNotNull(loadError), color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { refresh++ }) { Text("다시 시도") }
                    }
                    request == null || retry -> OwnerBasicInfoForm(
                        bar, request?.requested.takeIf { retry }, busy,
                        onPhonePublic = { value -> runAction {
                            viewModel.setBarPhonePublic(bar.barId, value)
                            toast = if (value) "전화번호를 공개했어요." else "전화번호를 숨겼어요."
                        } },
                        onSubmit = { changes -> runAction {
                            viewModel.requestBarChange(bar.barId, changes.resolveAddress(addressLookup))
                            retry = false
                            onSubmitted()
                        } },
                    )
                    else -> {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
                                OwnerBasicTitle("변경 요청 내용", Modifier.align(Alignment.CenterVertically))
                                Box(Modifier.align(Alignment.CenterVertically)) { OwnerBarChangeBadge(request) }
                            }
                            if (request.status == OwnerBarChangeStatus.PENDING) {
                                Text("승인 전까지 고객에게 기존 정보가 표시돼요.", color = V4Color.sub, fontSize = 13.sp)
                            }
                        }
                        val fields = request.requested
                        fields.name?.let { OwnerChangeRow("매장명", it) }
                        fields.address?.let { OwnerChangeRow("주소", it) }
                        if (fields.address == null && fields.latitude != null) OwnerChangeRow("지도 위치", "위치 변경 요청")
                        Column(
                            Modifier.fillMaxWidth().background(V4Color.surface, RoundedCornerShape(12.dp))
                                .padding(horizontal = 14.dp, vertical = 5.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp),
                        ) {
                            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                Text("매장 전화번호", Modifier.weight(1f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                OwnerPhonePublicSwitch(bar.phonePublic, !busy) { value ->
                                    runAction {
                                        viewModel.setBarPhonePublic(bar.barId, value)
                                        toast = if (value) "전화번호를 공개했어요." else "전화번호를 숨겼어요."
                                    }
                                }
                            }
                            if (fields.phoneChanged) {
                                Text(fields.phone ?: "번호 삭제 요청", fontSize = 14.sp,
                                    modifier = Modifier.padding(bottom = 5.dp))
                            }
                        }
                        if (request.status == OwnerBarChangeStatus.REJECTED) {
                            OutlinedButton(onClick = { reason = true }, modifier = Modifier.fillMaxWidth()) { Text("반려 사유 보기") }
                        }
                        OutlinedButton(onClick = { cancel = true }, enabled = !busy,
                            modifier = Modifier.fillMaxWidth().testTag("owner-bar-change-cancel")) {
                            Text("변경 요청 취소", color = MaterialTheme.colorScheme.error)
                        }
                    }
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
            }
        }
        toast?.let { UxToast(it, Modifier.align(Alignment.TopCenter)) }
    }

    if (cancel && request != null) {
        OwnerBottomConfirmSheet(
            title = "변경 요청을 취소할까요?",
            message = "매장 정보는 그대로예요. 취소한 요청은 목록에서 사라져요.",
            confirmLabel = "요청 취소", cancelLabel = "닫기", enabled = !busy,
            error = error, onDismiss = { if (!busy) { cancel = false; error = null } },
            onConfirm = { runAction {
                viewModel.cancelBarChange(request)
                cancel = false
                onBack()
            } },
        )
    }
    if (reason && request?.status == OwnerBarChangeStatus.REJECTED) {
        Dialog(onDismissRequest = { reason = false }) {
            Surface(shape = RoundedCornerShape(16.dp), color = V4Color.surface) {
                Column(Modifier.padding(20.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("반려 사유", fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                    Text(request.rejectionReason ?: "등록된 반려 사유가 없어요.", color = V4Color.sub)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        UxSecondaryButton("닫기", { reason = false }, Modifier.weight(1f))
                        UxMainButton("다시 요청하기", { reason = false; retry = true }, Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun OwnerBasicTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier, fontSize = 24.sp, fontFamily = FontFamily.Serif, fontWeight = FontWeight.Bold)
}

@Composable
private fun OwnerPhonePublicSwitch(checked: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("공개", fontSize = 12.sp, color = V4Color.sub)
        Switch(checked, onChange, enabled = enabled, modifier = Modifier.testTag("owner-info-phone-public")
            .semantics { contentDescription = "매장 전화번호 공개" })
    }
}

@Composable
private fun OwnerChangeRow(label: String, value: String) {
    Column(Modifier.fillMaxWidth().background(V4Color.surface, RoundedCornerShape(12.dp))
        .padding(horizontal = 14.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, fontSize = 13.sp, color = V4Color.sub)
        Text(value, fontSize = 14.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun OwnerBasicInfoForm(
    bar: MockBar, prior: OwnerBarChangeFields?, busy: Boolean,
    onPhonePublic: (Boolean) -> Unit, onSubmit: (OwnerBarChangeFields) -> Unit,
) {
    var name by rememberSaveable(bar.barId) { mutableStateOf(prior?.name ?: bar.name) }
    var address by rememberSaveable(bar.barId) { mutableStateOf(prior?.address ?: bar.address) }
    var phone by rememberSaveable(bar.barId) { mutableStateOf(if (prior?.phoneChanged == true) prior.phone.orEmpty() else bar.phone.orEmpty()) }
    val changes = barChangeFields(bar, name, address, phone, prior)

    OwnerBasicTitle("매장 기본 정보")
    Text("변경 사항은 운영팀 승인 후 반영돼요.", color = V4Color.sub, fontSize = 13.sp)
    V4FormField("매장명", name, { name = it.take(150) }, testTag = "owner-info-name")
    V4FormField("주소", address, { address = it.take(500) }, testTag = "owner-info-address")
    V4FormField("매장 전화번호", phone, { phone = it.take(30) }, testTag = "owner-info-phone",
        keyboardType = KeyboardType.Phone,
        labelTrailing = { OwnerPhonePublicSwitch(bar.phonePublic, !busy, onPhonePublic) })
    val validation = barInfoError(name, "", address, changes.phone.orEmpty(), "")
    validation?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
    Button(onClick = { onSubmit(changes) },
        enabled = !busy && validation == null && changes.hasChanges(),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("owner-bar-change-submit")) {
        Text("변경 요청 보내기")
    }
}
