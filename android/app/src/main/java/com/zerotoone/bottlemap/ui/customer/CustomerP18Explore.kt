
package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.telemetry.*
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.zerotoone.bottlemap.data.Repositories
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewModelScope
import com.zerotoone.bottlemap.data.AndroidNearbyLocationSource
import com.zerotoone.bottlemap.data.AllBarsSource
import com.zerotoone.bottlemap.data.MapBar
import com.zerotoone.bottlemap.data.MapBounds
import com.zerotoone.bottlemap.data.MapPlace
import com.zerotoone.bottlemap.data.NearbyCoordinate
import com.zerotoone.bottlemap.data.roundedDistanceMeters
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch

/** The Kakao map's initial center is a public area, never an invented user location. */
internal val P18DefaultMapCenter=NearbyCoordinate(37.478321,126.951234)

/** Every active bar is loaded once (spec 3.19) and stays pinned; only the area list follows the camera. */
internal sealed interface P18ExploreState {
    data object Initial:P18ExploreState
    data object Loading:P18ExploreState
    data class Ready(val bars:List<MapBar>):P18ExploreState
    data object Error:P18ExploreState
}

internal class P18ExploreViewModel(
    // Lambda, not Repositories.allBars itself: constructing the model must not touch the network.
    private val source: AllBarsSource=AllBarsSource { Repositories.allBars.listBars() },
    private val telemetry: Telemetry = AppTelemetry.current,
    private val journey: DiscoveryJourney = AppDiscoveryJourney.current,
):ViewModel() {
    private val mutable=MutableStateFlow<P18ExploreState>(P18ExploreState.Initial)
    val state=mutable.asStateFlow()
    // The last settled camera area. Null until the map reports one; the list then shows every bar.
    private val area=MutableStateFlow<MapBounds?>(null)
    val viewport=area.asStateFlow()
    private var job:Job?=null
    private var measuredPermission: Boolean? = null
    fun opened(allowed: Boolean) {
        if (measuredPermission != allowed) {
            measuredPermission = allowed
            telemetry.log(TelemetryEvent.NearbyOpened(if (allowed) Permission.GRANTED else Permission.DENIED))
        }
    }
    fun openingBar(nearby: Boolean = location.value != null) { journey.fromMap(nearby) }
    /**
     * Load every active bar. The first load shows Loading and, on failure, Error with retry.
     * Later calls return the repository's cache, or refresh it after its TTL in the background:
     * the pins on screen stay, and a failed refresh keeps them.
     */
    fun start() {
        if(job?.isActive==true)return
        if(mutable.value !is P18ExploreState.Ready)mutable.value=P18ExploreState.Loading
        job=viewModelScope.launch {
            try {
                val bars=source.listBars().distinctBy{it.barId}
                val current=mutable.value
                if(current !is P18ExploreState.Ready || current.bars!=bars)
                    mutable.value=P18ExploreState.Ready(bars)
            }catch(cancelled:CancellationException){throw cancelled}
            catch(_:Exception){
                if(mutable.value !is P18ExploreState.Ready)mutable.value=P18ExploreState.Error
            }
        }
    }
    /** A settled camera area: filters the list on the device at once, no request or delay. */
    fun onViewport(viewport:MapViewport) {
        area.value=viewport.bounds
        start()
    }
    fun retry()=start()
    // Both location and camera survive a Bar Detail push/pop.
    private val _location=MutableStateFlow<NearbyCoordinate?>(null)
    val location=_location.asStateFlow()
    fun setLocation(point:NearbyCoordinate) { if(point.isValid()) _location.value=point }
    fun clearLocation(){_location.value=null}
    // GET map-bars does not include tags. Use the EXISTING published bar detail API.
    private val tagData=MutableStateFlow<Map<String,List<String>>>(emptyMap())
    val tags=tagData.asStateFlow()
    private val requestedTagIds=mutableSetOf<String>()
    fun loadTags(ids:List<String>) {
        ids.take(12).filter{it.isNotBlank() && requestedTagIds.add(it)}.forEach{id->
            viewModelScope.launch {
                try {
                    val response=Repositories.customer.getPublishedBarMenu(id)
                    if(response.barId==id) tagData.value=tagData.value+(id to response.tags.take(2))
                } catch(cancelled:CancellationException){throw cancelled}
                catch(_:Exception){/* Optional tags never block map usage. */}
            }
        }
    }
    private val _camera=MutableStateFlow<DiscoveryCamera?>(null)
    val camera=_camera.asStateFlow()
    fun rememberCamera(center:NearbyCoordinate,zoom:Int) {
        if(center.isValid()&&zoom in 0..21)_camera.value=DiscoveryCamera(center,zoom)
    }
}

/** The bars inside the camera area, edges included; every bar while the area is unknown. */
internal fun p18BarsInArea(bars:List<MapBar>,area:MapBounds?):List<MapBar> =
    if(area==null)bars else bars.filter {
        it.location.latitude in area.south..area.north &&
            it.location.longitude in area.west..area.east
    }

private fun p18BrowseOrdered(bars:List<MapBar>,sort:P18Sort,origin:NearbyCoordinate?)
    :List<MapBar> = when {
    sort==P18Sort.DISTANCE && origin!=null ->
        bars.sortedWith(compareBy<MapBar>{roundedDistanceMeters(origin,it.location)}.thenBy{it.barId})
    else -> bars.sortedWith(compareByDescending<MapBar>{
        runCatching{java.time.Instant.parse(it.menuUpdatedAt)}.getOrNull()
            ?:java.time.Instant.EPOCH
    }.thenBy{it.name})
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
internal fun CustomerP18Explore(
    onBack:()->Unit,onOpenBar:(String)->Unit,
    viewModel:P18ExploreViewModel=viewModel(),
    searchViewModel:MapPlaceSearchViewModel=mapPlaceSearchViewModel(),
) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    val lifecycleOwner=LocalLifecycleOwner.current
    val keyboard=LocalSoftwareKeyboardController.current
    val state by viewModel.state.collectAsStateWithLifecycle()
    val camera by viewModel.camera.collectAsStateWithLifecycle()
    val placeState by searchViewModel.state.collectAsStateWithLifecycle()
    val selectedPlace by searchViewModel.selected.collectAsStateWithLifecycle()
    val focusPlace by searchViewModel.focus.collectAsStateWithLifecycle()
    var listVisible by rememberSaveable {mutableStateOf(false)}
    var searchVisible by rememberSaveable {mutableStateOf(false)}
    var searchText by rememberSaveable {mutableStateOf("") }
    var searchFocusRequest by remember { mutableIntStateOf(0) }
    var selectedId by rememberSaveable {mutableStateOf<String?>(null)}
    var showSort by remember {mutableStateOf(false)}
    var userSelectedSort by rememberSaveable {mutableStateOf<P18Sort?>(null)}
    var pendingDistanceSort by rememberSaveable {mutableStateOf(false)}
    val location by viewModel.location.collectAsStateWithLifecycle()
    // Never claim "가까운 순" unless the distance can actually be computed.
    val sort=userSelectedSort?.takeUnless {
        it==P18Sort.DISTANCE && location==null
    } ?: if(location!=null)P18Sort.DISTANCE else P18Sort.UPDATED
    LaunchedEffect(location) {
        if(location!=null && pendingDistanceSort) {
            userSelectedSort=P18Sort.DISTANCE
            pendingDistanceSort=false
        }
    }
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    var zoomTarget by remember {mutableStateOf<String?>(null)}
    var locationDenied by remember {mutableStateOf(false)}
    var recenterToken by remember {mutableIntStateOf(0)}
    var goToGwanak by remember {mutableStateOf(false)}
    var errorLocation by remember {mutableStateOf(false)}
    var mapView by remember {mutableStateOf<com.kakao.vectormap.MapView?>(null)}
    // Pins: every active bar, placed once and kept while the camera moves.
    // Cards and the list: the bars inside the settled camera area, filtered here.
    val allBars=(state as? P18ExploreState.Ready)?.bars.orEmpty()
    val area by viewModel.viewport.collectAsStateWithLifecycle()
    val bars=remember(allBars,area){p18BarsInArea(allBars,area)}
    // Where names overlap when zoomed in, the more recently updated menu keeps its name.
    val pinRanks=remember(allBars){allBars.associate{it.barId to p18PinRank(it.menuUpdatedAt)}}
    val ordered=p18BrowseOrdered(bars,sort,location)
    val chosen=bars.firstOrNull{it.barId==selectedId}
    val carouselState=rememberLazyListState()
    LaunchedEffect(selectedId,ordered.map{it.barId}) {
        val index=ordered.indexOfFirst{it.barId==selectedId}
        if(index>=0 && index!=carouselState.firstVisibleItemIndex)
            carouselState.animateScrollToItem(index)
    }
    LaunchedEffect(carouselState,ordered.map{it.barId}) {
        snapshotFlow { carouselState.isScrollInProgress to carouselState.firstVisibleItemIndex }
            .collect { (scrolling,index) ->
                if(!scrolling && selectedId!=null) {
                    ordered.getOrNull(index)?.barId?.let { id ->
                        if(id!=selectedId) {
                            selectedId=id
                            viewModel.loadTags(listOf(id))
                        }
                    }
                }
            }
    }
    LaunchedEffect(listVisible,selectedId,ordered.map{it.barId}) {
        if(listVisible) viewModel.loadTags(ordered.map{it.barId}.take(12))
        else selectedId?.let{viewModel.loadTags(listOf(it))}
    }
    // A newly entered NavHost destination may already be RESUMED; an
    // ON_RESUME-only observer would then miss the first granted location.
    LaunchedEffect(viewModel) {
        viewModel.start()
        val allowed=ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
        viewModel.opened(allowed)
        if(allowed && viewModel.location.value==null) {
            try {
                viewModel.setLocation(AndroidNearbyLocationSource(context).currentLocation())
            } catch(cancelled:CancellationException) {throw cancelled}
            catch(_:Exception) { /* No prompt or map recenter on first entry. */ }
        }
    }
    DisposableEffect(lifecycleOwner,viewModel,context) {
        val observer=LifecycleEventObserver { _,event->
            if(event==Lifecycle.Event.ON_RESUME) {
                val allowed=ContextCompat.checkSelfPermission(context,
                    Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED ||
                    ContextCompat.checkSelfPermission(context,
                    Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
                viewModel.opened(allowed)
                if(!allowed)viewModel.clearLocation()
                else if(viewModel.location.value==null)scope.launch {
                    runCatching{AndroidNearbyLocationSource(context).currentLocation()}
                        .onSuccess(viewModel::setLocation)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose{lifecycleOwner.lifecycle.removeObserver(observer)}
    }
    val launcher=rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()) { permissions ->
        viewModel.opened(permissions.values.any{it})
        if(permissions.values.any{it})scope.launch {
            runCatching{AndroidNearbyLocationSource(context).currentLocation()}
                .onSuccess{viewModel.setLocation(it);goToGwanak=false;recenterToken++}
                .onFailure{errorLocation=true;pendingDistanceSort=false}
        } else {pendingDistanceSort=false;locationDenied=true}
    }
    fun requestCurrentLocation() {
        val fine=ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
        val coarse=ContextCompat.checkSelfPermission(context,
            Manifest.permission.ACCESS_COARSE_LOCATION)==PackageManager.PERMISSION_GRANTED
        if(fine||coarse)scope.launch {
            runCatching{AndroidNearbyLocationSource(context).currentLocation()}
                .onSuccess{viewModel.setLocation(it);goToGwanak=false;recenterToken++}
                .onFailure{errorLocation=true;pendingDistanceSort=false}
        } else launcher.launch(arrayOf(
            Manifest.permission.ACCESS_COARSE_LOCATION,
            Manifest.permission.ACCESS_FINE_LOCATION))
    }
    if(showSort) P18SortPicker(sort,hasLocation=true,allowPrice=false,
        onChoose={choice->
            if(choice==P18Sort.DISTANCE && location==null) {
                pendingDistanceSort=true
                requestCurrentLocation()
            } else {userSelectedSort=choice;pendingDistanceSort=false}
            showSort=false
        },onClose={showSort=false})
    if(locationDenied || errorLocation) ModalBottomSheet(
        onDismissRequest={locationDenied=false;errorLocation=false},
        containerColor=P18Surface,contentColor=P18Text) {
        Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=24.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Text(if(errorLocation)"위치 서비스가 꺼져 있어요" else "위치 권한이 꺼져 있어요",
                fontSize=BottleMapTextSize.sectionTitle,lineHeight=28.sp,fontWeight=FontWeight.SemiBold,color=P18Text)
            Text(if(errorLocation)
                "위치 설정을 확인하면 가까운 매장과 거리를 볼 수 있어요. 위치 없이도 지도를 움직여 찾을 수 있어요."
                else "설정에서 위치를 허용하면 가까운 매장과 거리를 볼 수 있어요. 위치 없이도 지도를 움직여 찾을 수 있어요.",
                fontSize=BottleMapTextSize.legacyBody14,lineHeight=21.sp,color=P18Muted)
            P18Action(if(errorLocation)"위치 설정 열기" else "설정 열기",{
                context.startActivity(if(errorLocation)
                    Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS) else
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                        if(!errorLocation)data=Uri.parse("package:"+context.packageName)
                    })
                locationDenied=false;errorLocation=false
            },primary=true,modifier=Modifier.fillMaxWidth().height(56.dp))
            Box(Modifier.fillMaxWidth().height(48.dp).clickable {
                locationDenied=false;errorLocation=false
            },contentAlignment=Alignment.Center) {
                Text("위치 없이 둘러보기",color=P18Muted,fontSize=BottleMapTextSize.label,
                    fontWeight=FontWeight.Medium)
            }
        }
    }
    fun back() {
        when {
            searchVisible -> {searchVisible=false;searchViewModel.dismissResults()}
            else->onBack()
        }
    }
    BackHandler {back()}
    LaunchedEffect(listVisible,mapView) {
        mapView?.let{if(listVisible)hideNearbyNativeSurface(it)
            else showNearbyNativeSurface(it)}
    }
    // Live dropdown suggestions stay on top of the existing map; no new route.
    LaunchedEffect(searchVisible,searchText) {
        if(searchVisible && searchText.trim().length>=2) {
            kotlinx.coroutines.delay(450)
            searchViewModel.search(searchText.trim())
        }
    }
    Box(Modifier.fillMaxSize().background(P18Bg).testTag("customer-map-explore")) {
        NearbyKakaoMap(origin=if(goToGwanak)P18DefaultMapCenter else
            location?:P18DefaultMapCenter,
            bars=allBars,selectedBarId=selectedId,
            focusTarget=chosen,focusBarId=zoomTarget,initialCamera=camera,
            listCovered=listVisible,
            searchedPlace=selectedPlace,focusSearchedPlace=focusPlace,
            onSearchedPlaceFocusApplied=searchViewModel::consumeFocus,
            onFocusApplied={zoomTarget=null},onCameraChanged=viewModel::rememberCamera,
            // Moving the camera never hides pins or shows loading; a failed area reading
            // keeps the last area for the list.
            onMapCameraMoving={},
            onMapViewportUnavailable={},viewportRetryToken=0,
            onSelectBar={id->
                selectedId=p18ToggleSelectedBar(selectedId,id)
                selectedId?.let{viewModel.loadTags(listOf(it))}
            },
            onViewportChanged=viewModel::onViewport,
            recenterToken=recenterToken,onMapViewChanged={mapView=it},
            modifier=Modifier.fillMaxSize(),p18SimplePins=true,
            p18PinRank={id->pinRanks[id]?:0L},
            showOriginMarker=location!=null,userLocation=location,focusZoomLevel=17,
            onMapTouch={
                if(searchVisible){searchVisible=false;keyboard?.hide()
                    searchViewModel.dismissResults()}
            })
        if(listVisible && !searchVisible) {
            Column(Modifier.fillMaxSize().background(P18Bg)
                .padding(top=72.dp).testTag("customer-map-list")) {
                Row(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,top=16.dp,bottom=4.dp),
                    horizontalArrangement=Arrangement.SpaceBetween,
                    verticalAlignment=Alignment.CenterVertically) {
                    Text("이 지도 영역의 매장 ${ordered.size}곳",fontSize=BottleMapTextSize.legacySectionTitle18,
                        fontWeight=FontWeight.SemiBold,color=P18Text)
                    P18SortTrigger(sort.label,
                        {showSort=true})
                }
                when(state) {
                    P18ExploreState.Error->P18FailureBody("매장을 불러오지 못했어요",
                        "연결을 확인하고 다시 시도해 주세요.","다시 시도",
                        BmIconId.ERROR,viewModel::retry,Modifier.weight(1f),primary=true)
                    is P18ExploreState.Ready -> {
                        if(ordered.isEmpty()) P18FailureBody("이 지역에는 아직 등록된 매장이 없어요",
                            "지금은 관악구 매장부터 모으고 있어요.",
                            "관악구로 이동",BmIconId.BAR_PIN,
                            {listVisible=false;goToGwanak=true;recenterToken++},
                            modifier=Modifier.weight(1f))
                        else LazyColumn(Modifier.fillMaxSize().padding(horizontal=20.dp)) {
                            items(ordered,key={it.barId}){bar->
                                P18BrowseRow(bar,location,tags[bar.barId].orEmpty(),
                                    onClick={viewModel.openingBar(nearby = false); onOpenBar(bar.barId)})
                                Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
                            }
                        }
                    }
                    else->Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center) {
                        CircularProgressIndicator(color=P18Gold)
                    }
                }
            }
        }
        if(!listVisible && !searchVisible) {
            when(state) {
                P18ExploreState.Error -> {
                    P18MapErrorCard("매장을 불러오지 못했어요",
                        "연결을 확인하고 다시 시도해 주세요.",
                        "다시 시도",viewModel::retry,
                        Modifier.align(Alignment.BottomCenter).padding(16.dp))
                }
                is P18ExploreState.Ready -> when {
                    bars.isEmpty() -> P18MapErrorCard("이 지역에는 아직 등록된 매장이 없어요",
                        "지금은 관악구 매장부터 모으고 있어요.",
                        "관악구로 이동",{goToGwanak=true;recenterToken++},
                        Modifier.align(Alignment.BottomCenter).padding(16.dp),
                        error=false)
                    camera?.zoomLevel?.let { it < p18FirstPinZoom(selected = false) } == true -> {
                        Row(Modifier.align(Alignment.TopCenter).padding(horizontal=12.dp).padding(top=84.dp)
                            .background(P18Bg,RoundedCornerShape(24.dp))
                            .padding(horizontal=16.dp,vertical=10.dp),
                            verticalAlignment=Alignment.CenterVertically,
                            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            BmIcon(BmIconId.SEARCH,null,Modifier.size(18.dp),tint=P18Gold)
                            Text("지도를 확대하면 매장이 보여요",color=P18Text,
                                fontSize=BottleMapTextSize.legacyBody14)
                        }
                    }
                    else -> Unit
                }
                else -> Unit
            }
            // A selected pin reveals a horizontally swipeable strip of 3/4-width
            // photo/name/tag cards, centered near the bottom, otherwise fully hidden.
            if(chosen!=null) {
                BoxWithConstraints(Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                    .padding(bottom=8.dp)) {
                    val cardWidth=maxWidth*.75f
                    LazyRow(Modifier.fillMaxWidth(),state=carouselState,
                        contentPadding=PaddingValues(horizontal=(maxWidth-cardWidth)/2),
                        horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        items(ordered,key={it.barId}) { bar ->
                            Row(Modifier.width(cardWidth).heightIn(min=80.dp)
                                .background(P18Bg,RoundedCornerShape(14.dp))
                                .border(1.dp,P18Line,RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedId=bar.barId
                                    zoomTarget=bar.barId
                                }
                                .padding(horizontal=9.dp,vertical=7.dp),
                                verticalAlignment=Alignment.CenterVertically,
                                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                if(!bar.coverThumbnailUrl.isNullOrBlank())
                                    P18RemoteBarPhoto(bar.coverThumbnailUrl,Modifier.size(54.dp))
                                else P18Photo(size=54.dp)
                                Column(Modifier.weight(1f),
                                    verticalArrangement=Arrangement.spacedBy(4.dp)) {
                                    Text(bar.name,color=P18Text,fontSize=BottleMapTextSize.legacyCardTitle14,
                                        fontWeight=FontWeight.SemiBold,maxLines=1,
                                        overflow=TextOverflow.Ellipsis)
                                    Row(horizontalArrangement=Arrangement.spacedBy(4.dp)) {
                                        tags[bar.barId].orEmpty().take(2).forEach{tag->
                                            P18BrowseTag(tag)
                                        }
                                    }
                                }
                                Box(Modifier.size(BottleMapSizes.minTouchTarget)
                                    .clickable { viewModel.openingBar(); onOpenBar(bar.barId) },
                                    contentAlignment=Alignment.Center) {
                                    // White right-pointing arrow, replacing "보기".
                                    P18DetailCategoryChevron(open=false,color=BottleMapColors.legacyBarCardChevron,
                                        modifier=Modifier.graphicsLayer { rotationZ=-90f })
                                }
                            }
                        }
                    }
                }
            }
            val noticeVisible=state is P18ExploreState.Error ||
                state is P18ExploreState.Ready && bars.isEmpty()
            Box(Modifier.align(Alignment.BottomEnd)
                .padding(bottom=when {
                    noticeVisible -> 164.dp
                    chosen!=null -> 102.dp
                    else -> 12.dp
                },end=12.dp)
                // 42dp white disk, 48dp touch area reserved around it.
                .minimumInteractiveComponentSize()
                .size(42.dp)
                .background(BottleMapColors.legacyMapControlBg,CircleShape)
                .border(1.5.dp,BottleMapColors.legacyMapControlContent,CircleShape)
                .clickable(onClick=::requestCurrentLocation)
                .testTag("customer-map-recenter"),contentAlignment=Alignment.Center) {
                BmIcon(BmIconId.LOCATION,"내 위치로",Modifier.size(21.dp),tint=BottleMapColors.legacyMapControlContent)
            }
        }
        if(searchVisible) {
            Column(Modifier.align(Alignment.TopCenter).fillMaxWidth()
                .padding(start=12.dp,end=12.dp,top=76.dp)
                .heightIn(max=430.dp)
                .background(P18Bg,RoundedCornerShape(12.dp))
                .border(1.dp,P18Line,RoundedCornerShape(12.dp))
                .testTag("customer-map-place-search")) {
                when(val result=placeState) {
                    MapPlaceSearchState.Idle -> Text("역, 매장 이름 또는 주소를 입력해 주세요.",
                        Modifier.padding(20.dp),color=P18Muted,fontSize=BottleMapTextSize.legacyBody14)
                    MapPlaceSearchState.Loading -> Box(Modifier.fillMaxWidth().padding(32.dp),
                        contentAlignment=Alignment.Center) {
                        CircularProgressIndicator(color=P18Gold)
                    }
                    is MapPlaceSearchState.Error -> P18PlaceNoMatches()
                    is MapPlaceSearchState.Results -> {
                        if(result.places.isEmpty())P18PlaceNoMatches()
                        else LazyColumn(Modifier.fillMaxWidth().heightIn(max=350.dp)
                            .padding(horizontal=12.dp)) {
                            val registered=result.places.filter{it.barId!=null}
                            val locations=result.places.filter{it.barId==null}
                            listOf("등록된 매장" to registered,"장소" to locations).forEach{ (header,places)->
                                if(places.isNotEmpty()) {
                                    item {Text(header,Modifier.padding(top=20.dp,bottom=4.dp),
                                        color=P18Muted,fontSize=BottleMapTextSize.legacySectionLabel14)}
                                    items(places){place->
                                        Row(Modifier.fillMaxWidth().heightIn(min=64.dp)
                                            .clickable{
                                                if(searchViewModel.select(place)) {
                                                    searchVisible=false;listVisible=false
                                                    keyboard?.hide()
                                                }
                                            }.padding(vertical=8.dp),
                                            verticalAlignment=Alignment.CenterVertically,
                                            horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                                            Box(Modifier.size(40.dp)
                                                .background(P18Surface,RoundedCornerShape(12.dp)),
                                                contentAlignment=Alignment.Center) {
                                                BmIcon(if(place.barId!=null)BmIconId.GLASS
                                                    else BmIconId.BAR_PIN,null,Modifier.size(22.dp),
                                                    tint=P18Muted)
                                            }
                                            Column(Modifier.weight(1f),
                                                verticalArrangement=Arrangement.spacedBy(1.dp)) {
                                                Text(place.name,color=P18Text,fontSize=BottleMapTextSize.cardTitle,
                                                    fontWeight=FontWeight.SemiBold)
                                                Text(place.address,color=P18Muted,fontSize=BottleMapTextSize.legacyMeta13,
                                                    maxLines=1,overflow=TextOverflow.Ellipsis)
                                            }
                                        }
                                        Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(start=8.dp,end=12.dp,top=12.dp),
            verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            P18Back(::back,dark=!listVisible)
            if(searchVisible) {
                P18SearchField(searchText,{searchText=it;searchViewModel.dismissResults()},
                    {searchViewModel.search(searchText)},placeholder="역 · 매장 이름 · 주소",
                    modifier=Modifier.weight(1f),
                    focusRequestToken=searchFocusRequest)
            } else {
                Row(Modifier.weight(1f).height(48.dp)
                    .background(if(listVisible)P18Surface else P18Bg,RoundedCornerShape(12.dp))
                    .clickable{searchVisible=true;searchFocusRequest++;
                        searchViewModel.dismissResults()}
                    .padding(horizontal=12.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    BmIcon(BmIconId.SEARCH,null,Modifier.size(20.dp),tint=P18Muted)
                    Text("역 · 매장 이름 · 주소",color=BottleMapColors.textMuted,
                        fontSize=BottleMapTextSize.legacyHint15,maxLines=1,overflow=TextOverflow.Ellipsis)
                }
                P18ModeButton(if(listVisible)"지도" else "목록",
                    {listVisible=!listVisible},dark=!listVisible)
            }
        }
    }
}

@Composable
private fun P18BrowseRow(bar:MapBar,origin:NearbyCoordinate?,tags:List<String>,
    onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=96.dp)
        .clickable(onClick=onClick).padding(vertical=12.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(12.dp)) {
        Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Text(bar.name,color=P18Text,fontSize=BottleMapTextSize.cardTitle,fontWeight=FontWeight.SemiBold,
                    maxLines=1,overflow=TextOverflow.Ellipsis)
                origin?.let {Text(p18Distance(
                    roundedDistanceMeters(it,bar.location)),
                    fontSize=BottleMapTextSize.caption,color=P18Muted)}
            }
            Row(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                tags.take(2).forEach { tag -> P18BrowseTag(tag) }
            }
        }
        if(!bar.coverThumbnailUrl.isNullOrBlank())
            P18RemoteBarPhoto(bar.coverThumbnailUrl,Modifier.size(64.dp))
        else P18Photo()
    }
}

@Composable
private fun P18MapErrorCard(
    title:String,description:String,action:String,onAction:()->Unit,
    modifier:Modifier=Modifier,error:Boolean=true,
) {
    Column(modifier.fillMaxWidth()
        .background(P18Bg,RoundedCornerShape(16.dp))
        .border(1.dp,P18Line,RoundedCornerShape(16.dp))
        .padding(16.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment=Alignment.Top,
            horizontalArrangement=Arrangement.spacedBy(10.dp)) {
            if(error)BmIcon(BmIconId.ERROR,null,Modifier.size(22.dp),
                tint=BottleMapColors.error)
            Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                Text(title,color=P18Text,fontSize=BottleMapTextSize.cardTitle,
                    lineHeight=24.sp,fontWeight=FontWeight.SemiBold)
                Text(description,color=P18Muted,fontSize=BottleMapTextSize.legacyBody14,lineHeight=20.sp)
            }
        }
        P18Action(action,onAction,primary=true,
            modifier=Modifier.fillMaxWidth().height(48.dp))
    }
}

@Composable
private fun P18BrowseTag(tag:String) {
    Box(Modifier.background(P18Elevated,RoundedCornerShape(50))
        .border(1.dp,P18Line,RoundedCornerShape(50))
        .padding(horizontal=8.dp,vertical=3.dp)) {
        Text(tag,color=P18Text,fontSize=BottleMapTextSize.legacyTag11,maxLines=1,
            overflow=TextOverflow.Ellipsis)
    }
}

@Composable
private fun P18PlaceNoMatches() {
    Column(Modifier.fillMaxWidth().padding(horizontal=12.dp,vertical=14.dp),
        horizontalAlignment=Alignment.CenterHorizontally,
        verticalArrangement=Arrangement.spacedBy(7.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.Center) {
            BmIcon(BmIconId.BAR_PIN,null,Modifier.size(20.dp),tint=P18Muted)
            Spacer(Modifier.width(8.dp))
            Text("장소를 찾지 못했어요.",fontSize=BottleMapTextSize.legacyBody14,color=P18Text,
                fontWeight=FontWeight.SemiBold,textAlign=TextAlign.Center)
        }
        Text("역 이름, 매장 이름, 주소로 다시 찾아보세요.",
            color=P18Muted,fontSize=BottleMapTextSize.caption,lineHeight=18.sp,
            textAlign=TextAlign.Center)
    }
}

/** Second tap on the same map pin clears selection and hides the bottom carousel. */
internal fun p18ToggleSelectedBar(current:String?,tapped:String):String? =
    if(current==tapped)null else tapped
