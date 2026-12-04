
package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.telemetry.*
import com.zerotoone.bottlemap.ui.common.BmLineIcon
import com.zerotoone.bottlemap.ui.common.BmLineIconId
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.TextStyle
import android.Manifest
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import com.zerotoone.bottlemap.data.AndroidNearbyLocationSource
import com.zerotoone.bottlemap.data.roundedDistanceMeters
import com.zerotoone.bottlemap.data.Repositories
import com.zerotoone.bottlemap.data.MapBar
import com.zerotoone.bottlemap.data.NearbyCoordinate
import com.zerotoone.bottlemap.data.CustomerDiscoverySource
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.network.MatchedProductDto
import com.zerotoone.bottlemap.network.SearchBarsResponseDto
import com.zerotoone.bottlemap.network.SearchResultDto
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.common.servingDisplayLabel
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.common.GlassFillLoading
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Reject only backend-confirmed query input failures; do not relabel network faults. */
internal fun p18QueryValidationCode(error:Exception):String? =
    (error as? BottleMapApiException)
        ?.takeIf{it.code=="VALIDATION_FAILED"}
        ?.fieldErrors?.firstOrNull{
            it.path=="query" && it.code in setOf(
                "MISSING","BLANK","STRING_TOO_LONG","NOT_SEARCHABLE")
        }?.code

internal sealed interface P18SearchState {
    data object Loading : P18SearchState
    data class Ready(val response: SearchBarsResponseDto) : P18SearchState
    data class InvalidQuery(val fieldCode:String) : P18SearchState
    data class Error(val message: String) : P18SearchState
}

internal class P18SearchViewModel(
    private val repository:CustomerDiscoverySource=Repositories.customer,
    private val telemetry: Telemetry = AppTelemetry.current,
    private val journey: DiscoveryJourney = AppDiscoveryJourney.current,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : ViewModel() {
    private val mutable = MutableStateFlow<P18SearchState>(P18SearchState.Loading)
    val state = mutable.asStateFlow()
    private var job: Job? = null
    private var version = 0L
    private var measuredSearch: Pair<String?, String?>? = null
    private var searchStartedAt = 0L
    private var lastKey: String? = null
    private var activeQuery:String? = null
    // Keep the full brand candidate list independently of selected-product responses.
    private val _suggestions = MutableStateFlow<SearchBarsResponseDto?>(null)
    val suggestions = _suggestions.asStateFlow()
    private val mutableBarMatches=MutableStateFlow<List<com.zerotoone.bottlemap.network.BarNameItemDto>>(emptyList())
    val barMatches=mutableBarMatches.asStateFlow()
    private val mutableBarTags=MutableStateFlow<Map<String,List<String>>>(emptyMap())
    val barTags=mutableBarTags.asStateFlow()
    private val tagRequests=mutableSetOf<String>()
    fun loadBarTags(id:String) {
        if(id.isBlank() || !tagRequests.add(id))return
        viewModelScope.launch {
            try {
                val detail=Repositories.customer.getPublishedBarMenu(id)
                if(detail.barId==id)mutableBarTags.value=
                    mutableBarTags.value+(id to detail.tags.take(2))
            } catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){ /* Tag metadata is optional; don't block results. */ }
        }
    }
    // The result destination's ViewModel survives a detail push/pop.
    private val _location = MutableStateFlow<NearbyCoordinate?>(null)
    val location = _location.asStateFlow()
    fun setLocation(value: NearbyCoordinate) { if (value.isValid()) _location.value = value }
    fun clearLocation() { _location.value = null }
    fun load(query: String?, productId: String?, source: String,
             force: Boolean = false) {
        // Never reuse candidates from a different search term. A product-id
        // follow-up intentionally preserves the original brand candidates.
        if(productId==null && !query.isNullOrBlank() && activeQuery!=query) {
            activeQuery=query
            _suggestions.value=null
            mutableBarMatches.value=emptyList()
        }
        val key = listOf(query, productId, source).joinToString("|")
        if (!force && key == lastKey) return
        val measurementKey = query to productId
        if (measuredSearch != measurementKey &&
            !(query == null && productId != null && _suggestions.value != null)) searchStartedAt = clock()
        lastKey=key
        job?.cancel()
        val request = ++version
        mutable.value = P18SearchState.Loading
        job=viewModelScope.launch {
            try {
                val (result,bars)=coroutineScope {
                    val whisky=async { repository.searchProduct(query,productId,source) }
                    val places=async {
                        if(productId==null && !query.isNullOrBlank()) repository.searchBarNames(query).items
                        else null
                    }
                    whisky.await() to places.await()
                }
                if (request==version) {
                    if(bars!=null)mutableBarMatches.value=bars
                    if (query != null && productId == null) {
                        // Retain even a legitimate empty match; never fall back
                        // to an unrelated product-id response as "unknown whisky".
                        _suggestions.value = result
                    }
                    if (measuredSearch != measurementKey) {
                        // Brand selection is a continuation, not a second search denominator.
                        val brandFollowUp = query == null && productId != null && _suggestions.value != null
                        if (!brandFollowUp && source != "popular") telemetry.log(searchCompleted(result, bars))
                        measuredSearch = measurementKey
                    }
                    mutable.value=P18SearchState.Ready(result)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if(request==version) {
                    val invalid=p18QueryValidationCode(error)
                    mutable.value=if(invalid!=null)
                        P18SearchState.InvalidQuery(invalid)
                    else P18SearchState.Error(
                        "연결을 확인하고 다시 시도해 주세요.")
                }
            }
        }
    }
    /**
     * A whisky the catalogue does not know but a registered bar name matches is a bar-name search
     * that found a bar. Bar-name searches do not start a search episode (beta plan 4.2).
     */
    private fun searchCompleted(result: SearchBarsResponseDto,
                                bars: List<com.zerotoone.bottlemap.network.BarNameItemDto>?): TelemetryEvent.SearchCompleted {
        val found = SearchResult.of(result)
        if (found == SearchResult.NO_PRODUCT && !bars.isNullOrEmpty())
            return TelemetryEvent.SearchCompleted(SearchKind.BAR_NAME, SearchResult.FOUND, startsEpisode = false)
        return TelemetryEvent.SearchCompleted(
            if (result.matchType == "brand") SearchKind.BRAND else SearchKind.PRODUCT,
            found, journey.searched(searchStartedAt))
    }
    fun openingBar(source: String, barName: Boolean = false) {
        when {
            barName -> journey.openingBarNameResult()
            source == "popular" -> journey.openingPopular()
            else -> journey.openingSearchResult()
        }
    }
    fun retry() { lastKey=null }
}

/**
 * The query that opened this destination owns its candidate response.
 * Stale ViewModel data from a previous route or a productId lookup may never
 * be interpreted as the current query's "unrecognized whisky" response.
 */
internal fun p18OriginalResponse(
    query:String?,productId:String?,
    candidates:SearchBarsResponseDto?,latest:SearchBarsResponseDto?,
):SearchBarsResponseDto? = when {
    query!=null -> candidates?.takeIf{it.query==query}
        ?:latest?.takeIf{it.query==query}
    productId!=null -> latest?.takeIf{
        it.matchType=="product" || it.matchType=="none"
    }
    else -> null
}

/** Product-specific results may never take the place of brand candidates. */
internal fun p18ResolvedResult(
    chosenId:String?,initialProductId:String?,canSkip:Boolean,
    original:SearchBarsResponseDto?,latest:SearchBarsResponseDto?,
):SearchBarsResponseDto? = when {
    chosenId!=null -> latest?.takeIf {
        it.matchType=="product" &&
            it.matchedProducts.any{product->product.productId==chosenId}
    }
    initialProductId!=null -> latest?.takeIf {
        it.matchType=="product" &&
            it.matchedProducts.any{product->product.productId==initialProductId}
    }
    canSkip -> original
    else -> null
}

internal enum class P18Sort(val label: String) {
    PRICE("가격순"), DISTANCE("가까운 순"), UPDATED("최근 갱신 순")
}

/** The user's approved default/picker order, filtered by available metadata. */
internal fun p18AvailableSorts(hasLocation:Boolean,allowPrice:Boolean):List<P18Sort> =
    P18Sort.entries.filter {
        (it!=P18Sort.PRICE || allowPrice) &&
        (it!=P18Sort.DISTANCE || hasLocation)
    }

internal fun p18DisplayDistance(row:SearchResultDto,location:NearbyCoordinate?):Int? {
    if(location==null || !location.isValid())return null
    val target=NearbyCoordinate(row.latitude,row.longitude)
    return if(target.isValid()) roundedDistanceMeters(location,target) else null
}

internal fun p18Sorted(
    rows: List<SearchResultDto>, sort: P18Sort, hasLocation: Boolean,
    at:Instant=Instant.now(),
): List<SearchResultDto> = (when(sort) {
    P18Sort.DISTANCE -> if(hasLocation)
        rows.sortedWith(compareBy<SearchResultDto> {it.distanceMeters ?: Int.MAX_VALUE}
            .thenBy {it.barName}.thenBy {it.productDisplayName}
            .thenBy {it.barId}.thenBy {it.productId}) else rows
    P18Sort.PRICE -> rows.sortedWith(compareBy<SearchResultDto> {
        p18Representative(it.options)?.let { option ->
            p18EffectivePrice(option.priceKrw,option.discount,at)
        } ?: Int.MAX_VALUE
    }.thenBy{it.barName})
    P18Sort.UPDATED -> rows.sortedWith(compareByDescending<SearchResultDto> {
        runCatching {Instant.parse(it.menuUpdatedAt)}.getOrNull() ?: Instant.EPOCH
    }.thenBy {it.barName})
}).sortedBy { it.soldOut }

private val p18Date = DateTimeFormatter.ofPattern("M월 d일")
    .withZone(ZoneId.of("Asia/Seoul"))
internal fun p18MenuUpdated(date: String): String =
    runCatching { p18Date.format(Instant.parse(date)) }.getOrDefault("갱신일 확인 불가")

@Composable
internal fun P18BarRow(
    row: SearchResultDto, showDistance: Boolean, onClick: () -> Unit,
    modifier: Modifier = Modifier,at:Instant=Instant.now(),
) {
    val serving=p18Representative(row.options)
    Row(modifier.fillMaxWidth().heightIn(min=104.dp)
        .clickable(onClick=onClick).padding(vertical=12.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalAlignment=Alignment.CenterVertically) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                Text(row.barName,color=if(row.soldOut) BottleMapColors.legacySoldOutTextPrimary else P18Text,fontSize=BottleMapTextSize.cardTitle,lineHeight=23.sp,
                    fontWeight=FontWeight.SemiBold,
                    modifier=Modifier.weight(1f,false),maxLines=1,
                    overflow=TextOverflow.Ellipsis)
                if(row.soldOut) P18SoldOutBadge()
                if(showDistance && row.distanceMeters!=null) {
                    Text(p18Distance(row.distanceMeters),color=P18Muted,fontSize=BottleMapTextSize.caption)
                }
            }
            Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                if(serving!=null) {
                    Text(p18Price(p18EffectivePrice(serving.priceKrw,serving.discount,at)),
                        color=if(row.soldOut) BottleMapColors.legacySoldOutTextPrimary else P18Text,
                        fontWeight=FontWeight.SemiBold,fontSize=BottleMapTextSize.price)
                    Text(servingDisplayLabel(serving.pourMl,serving.optionLabel),
                        color=P18Muted,fontSize=BottleMapTextSize.pourAmount)
                } else Text("가격·용량 정보 없음",color=P18Muted,fontSize=BottleMapTextSize.legacyMeta13)
            }
            Text("메뉴 ${p18MenuUpdated(row.menuUpdatedAt)} 기준",
                color=P18Muted,fontSize=BottleMapTextSize.caption,lineHeight=18.sp)
        }
        if(!row.coverThumbnailUrl.isNullOrBlank())
            P18RemoteBarPhoto(row.coverThumbnailUrl,Modifier.size(64.dp)
                .background(P18Soft,RoundedCornerShape(12.dp)))
        else P18Photo()
    }
}

internal fun p18Distance(distance: Int): String =
    if (distance < 1000) "${distance}m"
    else String.format(java.util.Locale.KOREA,"%.1fkm",distance/1000.0)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun P18SortPicker(
    sort:P18Sort, hasLocation:Boolean, allowPrice:Boolean,
    onChoose:(P18Sort)->Unit, onClose:()->Unit,
) {
    ModalBottomSheet(onDismissRequest=onClose,
        containerColor=P18Surface,contentColor=P18Text) {
        Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(2.dp)) {
            Text("정렬",color=P18Text,fontSize=BottleMapTextSize.sectionTitle,fontWeight=FontWeight.SemiBold,
                modifier=Modifier.padding(bottom=12.dp))
            p18AvailableSorts(hasLocation,allowPrice).forEach { item ->
                Row(Modifier.fillMaxWidth().height(56.dp)
                    .clickable{onChoose(item)},verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.SpaceBetween) {
                    Text(item.label,color=if(sort==item)P18Gold else P18Text,fontSize=BottleMapTextSize.body)
                    if(item==sort) P18SortTick()
                }
            }
            Spacer(Modifier.height(12.dp))
            P18Action("닫기",onClose,modifier=Modifier.fillMaxWidth().height(52.dp))
        }
    }
}

@Composable
internal fun CustomerP18Results(
    initialQuery:String?, initialProductId:String?, source:String,
    onBack:()->Unit, onOpenBar:(String,String?)->Unit,
    onSearchAgain:(String)->Unit = {},
    refreshAfterMissingBar:Boolean=false,
    onMissingBarRefreshConsumed:()->Unit={},
    onMissingProduct:()->Unit={},
    viewModel:P18SearchViewModel=viewModel(),
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val userLocation by viewModel.location.collectAsStateWithLifecycle()
    val suggestions by viewModel.suggestions.collectAsStateWithLifecycle()
    val barMatches by viewModel.barMatches.collectAsStateWithLifecycle()
    val knownTags by viewModel.barTags.collectAsStateWithLifecycle()
    val state by viewModel.state.collectAsStateWithLifecycle()
    // Keep visible discounts and price sorting current at contract boundaries,
    // mirroring the existing 30-second clock in the detail screen.
    var priceClock by remember {mutableStateOf(Instant.now())}
    LaunchedEffect(Unit) {
        while(true) {delay(30_000L);priceClock=Instant.now()}
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val locationPermissionGranted = ContextCompat.checkSelfPermission(context,
        Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
        ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
    var chooseQuery by rememberSaveable(initialQuery,initialProductId) { mutableStateOf(initialQuery.orEmpty()) }
    var queryEdited by rememberSaveable(initialQuery,initialProductId) { mutableStateOf(false) }
    var focusRequest by remember { mutableIntStateOf(0) }
    var locationFailed by rememberSaveable { mutableStateOf(false) }
    var exiting by remember { mutableStateOf(false) }
    var locationJob by remember { mutableStateOf<Job?>(null) }
    // An initial ON_RESUME + a permission callback must not run two competing
    // GPS requests whose success/failure arrives in the opposite order.
    fun acquireLocation() {
        if(locationJob?.isActive==true)return
        locationFailed=false
        locationJob=scope.launch {
            try {
                val coordinate=AndroidNearbyLocationSource(context).currentLocation()
                viewModel.setLocation(coordinate)
                locationFailed=false
            } catch(cancelled:CancellationException) {
                throw cancelled
            } catch(_:Exception) {
                locationFailed=true
            }
        }
    }
    // NavHost can enter an already RESUMED lifecycle without an ON_RESUME
    // callback after this composable's observer is registered.
    LaunchedEffect(initialQuery,initialProductId) {
        if(locationPermissionGranted && viewModel.location.value==null)
            acquireLocation()
    }
    DisposableEffect(lifecycleOwner, viewModel, context) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val allowed = ContextCompat.checkSelfPermission(context,
                    Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context,
                    Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
                if (!allowed) viewModel.clearLocation()
                if (allowed && viewModel.location.value == null) acquireLocation()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val candidateListState=androidx.compose.foundation.lazy.rememberLazyListState()
    var chosenId by rememberSaveable(initialQuery,initialProductId) {mutableStateOf<String?>(null)}
    var mapMode by rememberSaveable(initialQuery,initialProductId) {mutableStateOf(false)}
    var selectedBarId by rememberSaveable(initialQuery,initialProductId) {mutableStateOf<String?>(null)}
    var mapCamera by remember { mutableStateOf<DiscoveryCamera?>(null) }
    var showSort by remember {mutableStateOf(false)}
    // An explicit sort is sticky; GPS arriving MUST NOT silently override it.
    var selectedSort by rememberSaveable(initialQuery,initialProductId) {
        mutableStateOf<P18Sort?>(null)
    }
    var firstDefaultSort by rememberSaveable(initialQuery,initialProductId) {
        mutableStateOf<P18Sort?>(null)
    }
    fun reload() {
        viewModel.load(if(chosenId==null)initialQuery else null,
            chosenId ?: initialProductId,source,force=true)
    }
    // BAR_NOT_FOUND on the detail destination explicitly invalidates the
    // retained results, but ordinary Back continues to preserve UI state.
    LaunchedEffect(refreshAfterMissingBar) {
        if(refreshAfterMissingBar) {
            onMissingBarRefreshConsumed()
            reload()
        }
    }
    val locationLauncher=rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        if(grants.values.any{it}) acquireLocation()
    }
    fun requestLocation() {
        val granted=ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context,
                Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        if(granted) acquireLocation()
        else locationLauncher.launch(arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION))
    }
    // Search never receives or waits for GPS. A late foreground fix updates
    // displayed distances locally without a second request/search count.
    LaunchedEffect(initialQuery,initialProductId,chosenId,source) {
        viewModel.load(if(chosenId==null)initialQuery else null,
            chosenId ?: initialProductId,
            source)
    }
    val ready=(state as? P18SearchState.Ready)?.response
    val original=p18OriginalResponse(initialQuery,initialProductId,suggestions,ready)
    val choices=original?.matchedProducts.orEmpty()
    val canSkip=initialProductId!=null || (original!=null &&
        original.matchType=="alias_exact" && choices.size==1 && barMatches.isEmpty())
    val choose=chosenId==null && !canSkip && (choices.isNotEmpty() || barMatches.isNotEmpty())
    var openedExactBar by rememberSaveable(initialQuery) { mutableStateOf(false) }
    val exactBar=p18ExactBar(initialQuery,barMatches,choices.isEmpty())
    LaunchedEffect(exactBar?.barId,state) {
        if(state is P18SearchState.Ready && chosenId==null && !openedExactBar && exactBar!=null) {
            openedExactBar=true
            viewModel.openingBar(source, barName = true)
            onOpenBar(exactBar.barId,null)
        }
    }
    val result=p18ResolvedResult(chosenId,initialProductId,canSkip,original,ready)
    val selectedProductId = chosenId ?: initialProductId
    val selectedProduct = result?.matchedProducts?.firstOrNull { it.productId == selectedProductId }
        ?: choices.firstOrNull { it.productId == selectedProductId }
        ?: result?.matchedProducts?.firstOrNull()
    androidx.compose.runtime.SideEffect {
        if(initialQuery.isNullOrBlank() && !queryEdited && selectedProduct!=null)
            chooseQuery=selectedProduct.displayName
    }
    val allowsPrice=result?.items?.any{it.options.isNotEmpty()}==true
    val availableSorts=p18AvailableSorts(userLocation!=null,allowsPrice)
    val sort=selectedSort?.takeIf{it in availableSorts}
        ?:firstDefaultSort?.takeIf{it in availableSorts}
        ?:availableSorts.first()
    LaunchedEffect(result,availableSorts) {
        if(result!=null && firstDefaultSort==null)firstDefaultSort=availableSorts.first()
    }
    fun navigateBack() {
        if (chosenId != null) {
            chosenId = null
            mapMode = false
            selectedBarId = null
            exiting = false
        } else if (!exiting) {
            exiting = true
            onBack()
        }
    }
    BackHandler(enabled=true) { navigateBack() }
    if(showSort) P18SortPicker(sort,userLocation!=null,allowPrice=allowsPrice,
        onChoose={selectedSort=it;showSort=false},onClose={showSort=false})
    Column(Modifier.fillMaxSize().background(P18Bg).testTag("customer-results")) {
        when {
            state is P18SearchState.Loading &&
                (original==null || chosenId!=null || initialProductId!=null) -> {
                P18LoadingScene("위스키 찾는 중",::navigateBack,Modifier.weight(1f))
            }
            state is P18SearchState.Error -> {
                P18SearchTopBar(::navigateBack,chooseQuery,{queryEdited=true;chooseQuery=it},
                    {if(chooseQuery.isNotBlank())onSearchAgain(chooseQuery.trim())},editable=true,resultStyle=true)
                P18FailureBody("검색하지 못했어요",
                    "연결을 확인하고 다시 시도해 주세요.","다시 시도",
                    BmIconId.ERROR,::reload,primary=true,modifier=Modifier.weight(1f),topInset=120)
            }
            (chosenId!=null || initialProductId!=null) &&
                state is P18SearchState.Ready && ready?.matchType=="none" -> {
                LaunchedEffect(ready) { onMissingProduct() }
                P18SearchTopBar(::navigateBack,chooseQuery,{queryEdited=true;chooseQuery=it},
                    {if(chooseQuery.isNotBlank())onSearchAgain(chooseQuery.trim())},editable=true,resultStyle=true)
                P18FailureBody("상품 정보를 찾을 수 없어요",
                    "현재 등록된 상품이 아닙니다.\\n다른 위스키를 선택해 주세요.",
                    "다른 위스키 보기",icon=BmIconId.EMPTY,
                    onAction=::navigateBack,modifier=Modifier.weight(1f))
            }
            state is P18SearchState.InvalidQuery ||
                (chosenId==null && initialProductId==null &&
                    original!=null && original.matchedProducts.isEmpty() && barMatches.isEmpty()) -> {
                P18SearchTopBar(::navigateBack,chooseQuery,{chooseQuery=it},
                    {if(chooseQuery.isNotBlank())onSearchAgain(chooseQuery)},
                    editable=true,focusRequestToken=focusRequest)
                P18FailureBody("검색 결과가 없어요",
                    "일치하는 매장이나 위스키를 찾지 못했어요.\n다른 이름이나 짧은 검색어로 찾아보세요.",
                    "검색어 바꾸기",icon=BmIconId.SEARCH,
                    onAction={chooseQuery="";focusRequest++},
                    modifier=Modifier.weight(1f))
            }
            choose -> {
                Row(Modifier.fillMaxWidth().heightIn(min=72.dp)
                    .padding(start=8.dp,end=20.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                    P18Back(::navigateBack)
                    Box(Modifier.weight(1f)){
                        P18SearchField(chooseQuery,{chooseQuery=it},
                            {if(chooseQuery.isNotBlank())onSearchAgain(chooseQuery)},
                            modifier=Modifier.fillMaxWidth())
                    }
                }
                if(barMatches.isEmpty() || choices.isEmpty()) Text(
                    if(choices.isEmpty()) "어떤 매장인가요?" else "어떤 ${initialQuery.orEmpty()}인가요?",
                    modifier=Modifier.padding(start=20.dp,end=20.dp,top=8.dp,bottom=12.dp),
                    style=MaterialTheme.typography.headlineSmall,
                    fontSize=BottleMapTextSize.screenTitle,lineHeight=32.sp,color=P18Text)
                LazyColumn(Modifier.fillMaxSize().padding(horizontal=20.dp),state=candidateListState) {
                    if(barMatches.isNotEmpty()) {
                        if(choices.isNotEmpty()) item { P18SearchSectionTitle("매장",barMatches.size) }
                        items(barMatches,key={"bar:"+it.barId}) { bar ->
                            P18BarChoiceRow(bar) { viewModel.openingBar(source, barName = true);onOpenBar(bar.barId,null) }
                        }
                        if(choices.isNotEmpty()) item { P18SearchSectionTitle("위스키",choices.size) }
                    }
                    items(choices,key={"whisky:"+it.productId}) { product ->
                        Row(Modifier.fillMaxWidth().heightIn(min=72.dp)
                            .clickable { chosenId=product.productId;mapMode=false }
                            .testTag("customer-choice-${product.productId}"),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                            P18Bottle(product.brandName,24.dp,38.dp)
                            Text(product.displayName,Modifier.weight(1f),fontSize=BottleMapTextSize.cardTitle,
                                fontWeight=FontWeight.SemiBold,color=P18Text)
                            Text(if(product.resultCount==0)"파는 매장 없음"
                                else "매장 ${product.resultCount}곳",
                                color=P18Muted,fontSize=BottleMapTextSize.legacyMeta13)
                            Text("›",color=P18Muted,fontSize=BottleMapTextSize.legacyGlyph20)
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
                    }
                }
            }
            chosenId!=null && state is P18SearchState.Loading -> {
                P18LoadingScene("위스키 찾는 중",::navigateBack,Modifier.weight(1f))
            }
            result!=null && result.items.isEmpty() -> {
                P18SearchTopBar(::navigateBack,chooseQuery,{queryEdited=true;chooseQuery=it},
                    {if(chooseQuery.isNotBlank())onSearchAgain(chooseQuery.trim())},editable=true,resultStyle=true)
                val product = result.matchedProducts.firstOrNull()
                    ?: choices.firstOrNull{it.productId==chosenId}
                P18FailureBody("아직 파는 매장이 없어요",
                    "등록된 매장 메뉴판에서\n이 위스키를 찾지 못했어요.",
                    if(initialQuery!=null)"다른 ${initialQuery} 보기" else "다른 위스키 보기",
                    icon=BmIconId.EMPTY,onAction=::navigateBack,
                    modifier=Modifier.weight(1f),productName=product?.displayName.orEmpty(),
                    topInset=96,productBrandName=product?.brandName)
            }
            result!=null -> {
                val selectedProductId = chosenId ?: initialProductId
                val product=result.matchedProducts.firstOrNull { it.productId == selectedProductId }
                    ?: choices.firstOrNull { it.productId == selectedProductId }
                    ?: result.matchedProducts.firstOrNull() ?: choices.firstOrNull()
                // Spec 3.19.4: compute distances from published bar coordinates.
                // A truncated response is sorted only within its returned rows.
                val distanceRows=result.items.map{row->
                    row.copy(distanceMeters=p18DisplayDistance(row,userLocation))
                }
                val items=p18Sorted(distanceRows,sort,userLocation!=null,priceClock)
                val barListState = androidx.compose.foundation.lazy.rememberLazyListState()
                if(mapMode) {
                    val focusedBarId=selectedBarId ?: items.firstOrNull()?.barId
                    LaunchedEffect(focusedBarId) {
                        if(focusedBarId!=null)viewModel.loadBarTags(focusedBarId)
                    }
                    P18ResultsMap(result,items,product?.displayName.orEmpty(),product?.brandName,
                        ::navigateBack, {mapMode=false},selectedBarId,userLocation,
                        knownTags[focusedBarId].orEmpty(),mapCamera,{mapCamera=it},
                        onSelect={id->if(selectedBarId==id) { viewModel.openingBar(source); onOpenBar(id,product?.productId) }
                            else selectedBarId=id},
                        onOpenBar={viewModel.openingBar(source); onOpenBar(it,product?.productId)},at=priceClock)
                } else {
                    P18SearchTopBar(::navigateBack, chooseQuery, {queryEdited=true;chooseQuery=it},
                        { if(chooseQuery.isNotBlank()) onSearchAgain(chooseQuery.trim()) }, editable=true, resultStyle=true)
                    Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=4.dp),
                        horizontalArrangement=Arrangement.spacedBy(12.dp),
                        verticalAlignment=Alignment.CenterVertically) {
                        P18Bottle(product?.brandName)
                        Column {
                            Text(product?.displayName.orEmpty(),color=P18Gold,
                                fontWeight=FontWeight.SemiBold,fontSize=BottleMapTextSize.legacyCardTitle14)
                            Text("판매 중 ${items.count { !it.soldOut }}곳 · 품절 ${items.count { it.soldOut }}곳",color=P18Text,
                                style=MaterialTheme.typography.headlineSmall,fontSize=BottleMapTextSize.screenTitle)
                        }
                    }
                    if(userLocation==null &&
                        (!locationPermissionGranted || locationFailed)) {
                        P18LocationBanner(::requestLocation,
                            Modifier.padding(horizontal=20.dp,vertical=10.dp),
                            locationFailed=locationFailed)
                    }
                    Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=12.dp,bottom=4.dp),
                        verticalAlignment=Alignment.CenterVertically,
                        horizontalArrangement=Arrangement.SpaceBetween) {
                        P18SortTrigger(sort.label,{showSort=true})
                        P18ModeButton("지도",{mapMode=true})
                    }
                    LazyColumn(Modifier.fillMaxSize().padding(horizontal=20.dp).testTag("customer-result-list"), state=barListState) {
                        items(items,key={it.barId+it.productId}) {row->
                            P18BarRow(row,userLocation!=null,
                                onClick={viewModel.openingBar(source); onOpenBar(row.barId,product?.productId)},
                                at=priceClock)
                            Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
                        }
                    }
                }
            }
            else -> {
                P18LoadingScene("위스키 찾는 중",::navigateBack,Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun P18ResultsMap(
    response:SearchBarsResponseDto, items:List<SearchResultDto>,name:String,brandName:String?,
    onBack:()->Unit,onList:()->Unit,selected:String?,userLocation:NearbyCoordinate?,
    selectedTags:List<String>,initialCamera:DiscoveryCamera?,onCamera:(DiscoveryCamera)->Unit,
    onSelect:(String)->Unit,onOpenBar:(String)->Unit,at:Instant,
) {
    val selectedItem=items.firstOrNull{it.barId==selected} ?: items.firstOrNull()
    val pins=items.mapNotNull { item ->
        val center=NearbyCoordinate(item.latitude,item.longitude)
        if(!center.isValid()) null else MapBar(item.barId,item.barName,item.address,
            center,item.menuUpdatedAt)
    }
    val center=pins.firstOrNull()?.location
    var mapView by remember {mutableStateOf<com.kakao.vectormap.MapView?>(null)}
    Box(Modifier.fillMaxSize().testTag("customer-results-map")) {
        if(center!=null) NearbyKakaoMap(
            origin=center, bars=pins,selectedBarId=selectedItem?.barId,
            focusTarget=pins.firstOrNull{it.barId==selectedItem?.barId},
            focusBarId=null,initialCamera=initialCamera,listCovered=false,
            searchedPlace=null,focusSearchedPlace=null,
            onSearchedPlaceFocusApplied={},onFocusApplied={},
            onCameraChanged={center,zoom->onCamera(DiscoveryCamera(center,zoom))},
            onMapCameraMoving={},
            onMapViewportUnavailable={},viewportRetryToken=0,
            onSelectBar=onSelect,onViewportChanged={},recenterToken=0,
            onMapViewChanged={mapView=it},modifier=Modifier.fillMaxSize(),
            p18Markers=true,showOriginMarker=userLocation!=null,
            markerDataRevision=at.epochSecond/30L,
            userLocation=userLocation,
            p18MarkerSubtitle={id->
                items.firstOrNull{it.barId==id}?.let{row->
                    p18Representative(row.options)?.let{ option->
                        (if(row.soldOut) "품절 · " else "")+p18Price(p18EffectivePrice(option.priceKrw,option.discount,at))+" · "+
                            (servingDisplayLabel(option.pourMl,option.optionLabel))
                    }
                }
            })
        else Box(Modifier.fillMaxSize().background(P18Surface),
            contentAlignment=Alignment.Center) {
            Text("지도의 매장 위치를 불러오지 못했어요",color=P18Text)
        }
        Row(Modifier.fillMaxWidth().padding(start=8.dp,end=12.dp,top=12.dp),
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            P18Back(onBack,dark=true)
            Row(Modifier.weight(1f).height(48.dp)
                .background(P18Bg,RoundedCornerShape(12.dp))
                .padding(horizontal=12.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                P18Bottle(brandName,16.dp,26.dp)
                Text(name,Modifier.weight(1f),color=P18Text,
                    fontSize=BottleMapTextSize.legacyCardTitle15,maxLines=1,overflow=TextOverflow.Ellipsis)
                Text("${items.size}곳",color=P18Muted,fontSize=BottleMapTextSize.legacyMeta13)
            }
            P18ModeButton("목록",onList,dark=true)
        }
        if(selectedItem!=null) {
            Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(P18Bg,RoundedCornerShape(topStart=24.dp,topEnd=24.dp))
                .clickable { onOpenBar(selectedItem.barId) }
                .padding(start=20.dp,end=20.dp,top=10.dp,bottom=10.dp),
                horizontalAlignment=Alignment.CenterHorizontally) {
                Box(Modifier.width(36.dp).height(4.dp)
                    .background(BottleMapColors.outline,RoundedCornerShape(4.dp)))
                Row(Modifier.fillMaxWidth().padding(top=8.dp,bottom=2.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f),
                        verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            Text(selectedItem.barName,Modifier.weight(1f,false),
                                color=P18Text,fontSize=BottleMapTextSize.cardTitle,fontWeight=FontWeight.SemiBold,
                                maxLines=1,overflow=TextOverflow.Ellipsis)
                            if(selectedItem.soldOut) P18SoldOutBadge()
                            if(userLocation!=null && selectedItem.distanceMeters!=null)
                                Text(p18Distance(selectedItem.distanceMeters),
                                    color=P18Muted,fontSize=BottleMapTextSize.caption)
                        }
                        if(selectedTags.isNotEmpty()) Row(
                            horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                            selectedTags.take(2).forEach { tag ->
                                Box(Modifier.background(P18Elevated,RoundedCornerShape(50))
                                    .border(1.dp,P18Line,RoundedCornerShape(50))
                                    .padding(horizontal=8.dp,vertical=2.dp)) {
                                    Text(tag,color=P18Text,fontSize=BottleMapTextSize.legacyTag11)
                                }
                            }
                        }
                        val serving=p18Representative(selectedItem.options)
                        if(serving!=null) Row(
                            horizontalArrangement=Arrangement.spacedBy(6.dp),
                            verticalAlignment=Alignment.CenterVertically) {
                            Text(p18Price(p18EffectivePrice(serving.priceKrw,serving.discount,at)),
                                color=P18Text,fontSize=BottleMapTextSize.price,fontWeight=FontWeight.SemiBold)
                            Text(servingDisplayLabel(serving.pourMl,serving.optionLabel),
                                color=P18Muted,fontSize=BottleMapTextSize.pourAmount)
                        }
                        Text("메뉴 ${p18MenuUpdated(selectedItem.menuUpdatedAt)} 기준",
                            color=P18Muted,fontSize=BottleMapTextSize.caption)
                    }
                    if(!selectedItem.coverThumbnailUrl.isNullOrBlank())
                        P18RemoteBarPhoto(selectedItem.coverThumbnailUrl,
                            Modifier.size(72.dp))
                    else P18Photo(size=72.dp)
                }
            }
        }
    }
}

@Composable
private fun P18SearchTopBar(
    onBack:()->Unit, query:String="", onQuery:(String)->Unit={}, onSubmit:()->Unit={},
    editable:Boolean=false, focusRequestToken:Int=0, resultStyle:Boolean=false,
) {
    Row(Modifier.fillMaxWidth().heightIn(min=72.dp)
        .padding(start=8.dp,end=20.dp,top=8.dp,bottom=8.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        P18Back(onBack)
        if(query.isNotEmpty() || editable) {
            if(resultStyle) P18ResultSearchField(query,onQuery,onSubmit,Modifier.weight(1f))
            else P18SearchField(query,onQuery,onSubmit,
                modifier=Modifier.weight(1f),focusRequestToken=focusRequestToken)
        }
    }
}

/** Result-only HTML field: 48dp, 14sp, clear and submit on the right. Home/chooser stay unchanged. */
@Composable
private fun P18ResultSearchField(query: String, onQuery: (String) -> Unit, onSubmit: () -> Unit, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val focusManager = LocalFocusManager.current
    var focused by remember { mutableStateOf(false) }
    fun submit() { keyboard?.hide(); focusManager.clearFocus(); onSubmit() }
    Row(modifier.heightIn(min=48.dp).background(P18Surface,RoundedCornerShape(12.dp))
        .border(1.dp,if(focused)P18Gold else P18Line,RoundedCornerShape(12.dp))
        .padding(start=12.dp,end=4.dp),verticalAlignment=Alignment.CenterVertically) {
        Box(Modifier.weight(1f),contentAlignment=Alignment.CenterStart) {
            if(query.isEmpty()) Text("위스키 이름을 입력해 보세요",fontSize=BottleMapTextSize.legacyHint14,color=P18Muted)
            BasicTextField(query,{onQuery(it.take(100))},singleLine=true,
                textStyle=MaterialTheme.typography.bodyMedium.copy(color=P18Text,fontSize=BottleMapTextSize.legacyInput14),
                cursorBrush=androidx.compose.ui.graphics.SolidColor(P18Gold),
                modifier=Modifier.fillMaxWidth().padding(vertical=8.dp).focusRequester(focus)
                    .onFocusChanged {focused=it.isFocused}.testTag("customer-search-field"),
                keyboardOptions=KeyboardOptions(imeAction=ImeAction.Search),
                keyboardActions=KeyboardActions(onSearch={submit()}))
        }
        Box(Modifier.size(BottleMapSizes.minTouchTarget).clickable {
                onQuery(""); focus.requestFocus(); keyboard?.show()
            }.semantics {contentDescription="검색어 지우기"},contentAlignment=Alignment.Center) {
            BmLineIcon(BmLineIconId.CLOSE,17.dp,P18Muted)
        }
        Box(Modifier.size(BottleMapSizes.minTouchTarget).clickable {submit()}
            .semantics {contentDescription="검색"},contentAlignment=Alignment.Center) {
            BmIcon(BmIconId.SEARCH,null,Modifier.size(21.dp),tint=P18Muted)
        }
    }
}
