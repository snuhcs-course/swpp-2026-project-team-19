package com.zerotoone.bottlemap.ui.owner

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
import com.zerotoone.bottlemap.data.MapPlace
import com.zerotoone.bottlemap.data.NearbyCoordinate
import com.zerotoone.bottlemap.data.owner.*
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.common.OwnerBottomConfirmSheet
import com.zerotoone.bottlemap.ui.common.OwnerLoading
import com.zerotoone.bottlemap.ui.common.UxToast
import com.zerotoone.bottlemap.ui.common.UxMainButton
import com.zerotoone.bottlemap.ui.common.UxSecondaryButton
import com.zerotoone.bottlemap.ui.common.actionErrorMessage
import com.zerotoone.bottlemap.ui.customer.DiscoveryCamera
import com.zerotoone.bottlemap.ui.customer.NearbyKakaoMap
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
            if (rejected) Color(0xFF8E3736) else Color(0xFF503C29), RoundedCornerShape(50),
        ).padding(horizontal = 8.dp, vertical = 2.dp).testTag("owner-bar-change-badge"),
        color = if (rejected) Color(0xFFFFD8CC) else Color(0xFFF7DFBF),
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
                Modifier.weight(1f).verticalScroll(rememberScrollState()).imePadding().padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(13.dp),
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
                        bar, request?.requested.takeIf { retry }, live, busy,
                        onPhonePublic = { value -> runAction {
                            viewModel.setBarPhonePublic(bar.barId, value)
                            toast = if (value) "전화번호를 공개했어요." else "전화번호를 숨겼어요."
                        } },
                        onSubmit = { changes -> runAction {
                            viewModel.requestBarChange(bar.barId, changes)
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
                        fields.name?.let { OwnerChangeRow("매장명", bar.name, it) }
                        fields.address?.let { OwnerChangeRow("주소", bar.address, it) }
                        fields.latitude?.let { latitude ->
                            OwnerChangeRow("지도 위치", coordinateLabel(bar.latitude, bar.longitude),
                                coordinateLabel(latitude, fields.longitude))
                        }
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
                                OwnerChangeValues(bar.phone ?: "등록된 번호 없음", fields.phone ?: "등록된 번호 없음")
                            } else {
                                Text(bar.phone ?: "등록된 번호 없음", color = V4Color.sub, fontSize = 13.sp,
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
        val hideOnly = live && request.status == OwnerBarChangeStatus.REJECTED
        OwnerBottomConfirmSheet(
            title = if (hideOnly) "반려된 요청을 숨길까요?" else "변경 요청을 취소할까요?",
            message = if (hideOnly) "이 기기의 화면에서 반려된 요청을 숨겨요." else "현재 등록된 매장 정보는 그대로 유지돼요.",
            confirmLabel = if (hideOnly) "숨기기" else "요청 취소", cancelLabel = "닫기", enabled = !busy,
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

private fun coordinateLabel(latitude: Double?, longitude: Double?): String =
    if (latitude == null || longitude == null) "등록된 위치 없음"
    else "%.6f, %.6f".format(java.util.Locale.ROOT, latitude, longitude)

@Composable
private fun OwnerChangeRow(label: String, before: String, after: String) {
    Column(Modifier.fillMaxWidth().background(V4Color.surface, RoundedCornerShape(12.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, fontWeight = FontWeight.SemiBold)
        OwnerChangeValues(before, after)
    }
}

@Composable
private fun OwnerChangeValues(before: String, after: String) {
    Text("현재 등록된 정보", color = V4Color.sub, fontSize = 12.sp)
    Text(before, fontSize = 14.sp)
    Text("요청한 정보", color = V4Color.sub, fontSize = 12.sp)
    Text(after, fontSize = 14.sp)
}

@Composable
private fun OwnerBasicInfoForm(
    bar: MockBar, prior: OwnerBarChangeFields?, live: Boolean, busy: Boolean,
    onPhonePublic: (Boolean) -> Unit, onSubmit: (OwnerBarChangeFields) -> Unit,
) {
    val context = LocalContext.current
    val places = remember(context) { AndroidMapPlaceSearchSource(context) }
    val scope = rememberCoroutineScope()
    var name by rememberSaveable(bar.barId) { mutableStateOf(prior?.name ?: bar.name) }
    var address by rememberSaveable(bar.barId) { mutableStateOf(prior?.address ?: bar.address) }
    var phone by rememberSaveable(bar.barId) { mutableStateOf(if (prior?.phoneChanged == true) prior.phone.orEmpty() else bar.phone.orEmpty()) }
    var lat by rememberSaveable(bar.barId) { mutableStateOf(prior?.latitude ?: bar.latitude) }
    var lng by rememberSaveable(bar.barId) { mutableStateOf(prior?.longitude ?: bar.longitude) }
    var addressSearch by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    var matches by remember { mutableStateOf<List<MapPlace>?>(null) }
    var searching by remember { mutableStateOf(false) }
    var searchError by remember { mutableStateOf<String?>(null) }
    var showingMap by rememberSaveable { mutableStateOf(false) }
    var originLat by rememberSaveable(bar.barId) { mutableStateOf(lat) }
    var originLng by rememberSaveable(bar.barId) { mutableStateOf(lng) }
    val origin = originLat?.let { a -> originLng?.let { b -> NearbyCoordinate(a, b) } }
    val changes = barChangeFields(bar, name, address, lat, lng, phone, !live)

    OwnerBasicTitle("매장 기본 정보")
    Text("변경 사항은 운영팀 승인 후 반영돼요.", color = V4Color.sub, fontSize = 13.sp)
    V4FormField("매장명", name, { name = it.take(150) }, testTag = "owner-info-name")
    Text("주소", fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    OutlinedButton(onClick = { addressSearch = !addressSearch }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
        Text(if (addressSearch) "주소 검색 닫기" else address, Modifier.weight(1f))
        Text(" ›")
    }
    if (addressSearch) {
        V4FormField("주소 검색", query, { query = it; matches = null; searchError = null })
        OutlinedButton(onClick = {
            searching = true
            searchError = null
            val submittedQuery = query.trim()
            scope.launch {
                try {
                    val results = places.search(submittedQuery)
                    if (query.trim() == submittedQuery) matches = results
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    searchError = failure.actionErrorMessage("주소를 검색하지 못했어요.")
                } finally {
                    searching = false
                }
            }
        }, enabled = query.isNotBlank() && !searching) { Text(if (searching) "검색 중" else "검색") }
        searchError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        if (matches?.isEmpty() == true) Text("검색 결과가 없어요.")
        matches.orEmpty().forEach { place ->
            TextButton(onClick = {
                address = place.address.ifBlank { place.name }
                originLat = place.coordinate.latitude
                originLng = place.coordinate.longitude
                lat = null
                lng = null
                addressSearch = false
                showingMap = true
            }) { Text(place.address.ifBlank { place.name }) }
        }
    }
    if (origin != null) {
        OutlinedButton(onClick = { showingMap = !showingMap }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
            Text(if (showingMap) "지도 접기" else "지도 위치 확인")
        }
        if (showingMap) key(origin) {
            OwnerBarLocationPicker(origin) { point ->
                lat = point.latitude
                lng = point.longitude
                showingMap = false
            }
        }
    }
    if (changes.address != null && (lat == null || lng == null)) {
        Text("새 주소의 지도 위치를 확인해 주세요.", color = V4Color.sub, fontSize = 13.sp)
    }
    if (live) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("매장 전화번호", Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            OwnerPhonePublicSwitch(bar.phonePublic, !busy, onPhonePublic)
        }
        Text(bar.phone ?: "등록된 번호 없음", fontSize = 14.sp)
        // TODO(Backend contract): §3.20 rejects phone; never publish a requested phone via PATCH.
        Text("전화번호 변경 요청은 아직 지원하지 않아요.", color = V4Color.sub, fontSize = 12.sp)
    } else {
        V4FormField("매장 전화번호", phone, { phone = it.take(30) },
            keyboardType = KeyboardType.Phone,
            labelTrailing = { OwnerPhonePublicSwitch(bar.phonePublic, !busy, onPhonePublic) })
    }
    val validation = barInfoError(name, "", address, if (live) "" else phone, "")
    validation?.let { Text(it, color = MaterialTheme.colorScheme.error, fontSize = 13.sp) }
    Button(onClick = { onSubmit(changes) },
        enabled = !busy && validation == null && changes.hasChanges() && (changes.address == null || lat != null && lng != null),
        modifier = Modifier.fillMaxWidth().heightIn(min = 56.dp).testTag("owner-bar-change-submit")) {
        Text("변경 요청 보내기")
    }
}

@Composable
private fun OwnerBarLocationPicker(origin: NearbyCoordinate, onConfirm: (NearbyCoordinate) -> Unit) {
    var center by remember { mutableStateOf<NearbyCoordinate?>(null) }
    Box(Modifier.fillMaxWidth().height(215.dp)) {
        NearbyKakaoMap(
            origin = origin, bars = emptyList(), selectedBarId = null, focusTarget = null,
            focusBarId = null, initialCamera = DiscoveryCamera(origin, 16),
            listCovered = false, searchedPlace = null, focusSearchedPlace = null,
            onSearchedPlaceFocusApplied = {}, onFocusApplied = {},
            onCameraChanged = { point, _ -> center = point }, onMapCameraMoving = { center = null },
            onMapViewportUnavailable = { center = null }, viewportRetryToken = 0,
            onSelectBar = {}, onViewportChanged = {}, recenterToken = 0, onMapViewChanged = {},
            modifier = Modifier.fillMaxSize(), showOriginMarker = false,
        )
        if (center != null) BmIcon(BmIconId.LOCATION, null, Modifier.align(Alignment.Center).size(28.dp),
            tint = V4Color.primary)
    }
    OutlinedButton(onClick = { center?.let(onConfirm) }, enabled = center != null, modifier = Modifier.fillMaxWidth()) {
        Text("이 위치 확인")
    }
}
