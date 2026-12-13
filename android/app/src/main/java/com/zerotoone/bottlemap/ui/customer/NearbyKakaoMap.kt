// Map-first discovery: one native map instance per Retry, markers diffed by barId.
package com.zerotoone.bottlemap.ui.customer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.kakao.vectormap.GestureType
import com.kakao.vectormap.KakaoMap
import com.kakao.vectormap.KakaoMapReadyCallback
import com.kakao.vectormap.LatLng
import com.kakao.vectormap.MapLifeCycleCallback
import com.kakao.vectormap.MapView
import com.kakao.vectormap.camera.CameraPosition
import com.kakao.vectormap.camera.CameraUpdateFactory
import com.kakao.vectormap.label.CompetitionType
import com.kakao.vectormap.label.CompetitionUnit
import com.kakao.vectormap.label.Label
import com.kakao.vectormap.label.LabelLayer
import com.kakao.vectormap.label.LabelLayerOptions
import com.kakao.vectormap.label.LabelOptions
import com.kakao.vectormap.label.LabelStyle
import com.kakao.vectormap.label.LabelStyles
import com.kakao.vectormap.label.OrderingType
import com.kakao.vectormap.label.LabelTextBuilder
import com.zerotoone.bottlemap.BuildConfig
import com.zerotoone.bottlemap.data.BarPin
import com.zerotoone.bottlemap.data.mapBoundsFromCorners
import com.zerotoone.bottlemap.data.viewportCornerPixels
import com.zerotoone.bottlemap.data.MapPlace
import com.zerotoone.bottlemap.data.NearbyCoordinate
import com.zerotoone.bottlemap.ui.common.DelayedLoading
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.delay

private sealed interface NearbyMapStatus {
    data object Loading : NearbyMapStatus
    data object Ready : NearbyMapStatus
    data object Error : NearbyMapStatus
}

/**
 * Observes native map down events even if an SDK child view consumes the gesture.
 * Does not intercept or consume touches: native panning, pin clicks and zoom remain intact.
 */
internal class MapTouchImeDismissLayout(
    context: android.content.Context, private val onDown: () -> Unit,
) : FrameLayout(context) {
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) onDown()
        return super.dispatchTouchEvent(event)
    }
}

@Composable
fun NearbyKakaoMap(
    origin: NearbyCoordinate,
    bars: List<BarPin>,
    selectedBarId: String?,
    focusTarget: BarPin?,
    focusBarId: String?,
    initialCamera: DiscoveryCamera?,
    listCovered: Boolean,
    searchedPlace: MapPlace?,
    focusSearchedPlace: MapPlace?,
    onSearchedPlaceFocusApplied: () -> Unit,
    onFocusApplied: () -> Unit,
    onCameraChanged: (NearbyCoordinate, Int) -> Unit,
    onMapCameraMoving: () -> Unit,
    onMapViewportUnavailable: () -> Unit,
    viewportRetryToken: Int,
    onSelectBar: (String) -> Unit,
    onViewportChanged: (MapViewport) -> Unit,
    recenterToken: Int,
    onMapViewChanged: (MapView?) -> Unit,
    onMapTouch: () -> Unit = {},
    modifier: Modifier = Modifier,
    /** P18 discovery and product maps use the compact HTML card marker. */
    p18Markers: Boolean = false,
    /** No blue "current location" for a default map center or bar coordinate. */
    showOriginMarker: Boolean = true,
    p18MarkerSubtitle: (String) -> String? = { null },
    /** Data-only marker refresh: discount boundary updates without moving camera. */
    markerDataRevision:Long=0L,
    /**
     * Browse-only: every bar keeps a pin (a small dot when zoomed out), and its name badge
     * shows only when zoomed in, the lower-ranked name hiding where two overlap.
     */
    p18SimplePins: Boolean = false,
    /** Which name wins an overlap under [p18SimplePins]; higher wins. Selection always wins. */
    p18PinRank: (String) -> Long = { 0L },
    /** Exact prior Customer/Owner inline pin; unlike 05 Explore pins. */
    p18InlinePins: Boolean = false,
    /** Explicit user's GPS coordinate, independent of the initial map camera. */
    userLocation: NearbyCoordinate? = null,
    /** A deliberate selected-card tap may zoom; normal pin selection never moves the camera. */
    focusZoomLevel: Int? = null,
) {
    if (BuildConfig.KAKAO_NATIVE_APP_KEY.isBlank()) {
        Text("Kakao Native App Key 설정이 필요합니다.", modifier = modifier.padding(16.dp))
        return
    }
    var attempt by remember { mutableIntStateOf(0) }
    // Changes to bars/selection DO NOT recreate or restart the Native MapView.
    key(attempt) {
        var status by remember { mutableStateOf<NearbyMapStatus>(NearbyMapStatus.Loading) }
        var nativeMap by remember { mutableStateOf<KakaoMap?>(null) }
        val markers = remember { linkedMapOf<String, Pair<NearbyCoordinate, Label>>() }
        // p18SimplePins only: each bar's name badge, a separate label in a competing layer.
        val names = remember { linkedMapOf<String, Label>() }
        var placeLabel by remember { mutableStateOf<Label?>(null) }
        var userLabel by remember { mutableStateOf<Label?>(null) }
        var requestViewportSnapshot by remember { mutableStateOf<(() -> Unit)?>(null) }
        val currentSelect = rememberUpdatedState(onSelectBar)
        val currentMoving = rememberUpdatedState(onMapCameraMoving)
        val currentUnavailable = rememberUpdatedState(onMapViewportUnavailable)
        val currentViewport = rememberUpdatedState(onViewportChanged)
        val currentCameraChanged = rememberUpdatedState(onCameraChanged)
        val currentNativeMap = rememberUpdatedState(nativeMap)
        val currentMapTouch = rememberUpdatedState(onMapTouch)
        val currentCovered = rememberUpdatedState(listCovered)
        val ctx = LocalContext.current
        val markerDensity = ctx.resources.displayMetrics.density
        val pinStyles = remember(markerDensity) { mutableMapOf<Boolean, LabelStyles>() }
        val nameStyles = remember(markerDensity, bars) { mutableMapOf<String, LabelStyles>() }
        val selectedNameStyles = remember(markerDensity, selectedBarId, bars) { mutableMapOf<String, LabelStyles>() }
        fun explorePinStyles(selected: Boolean) =
            pinStyles.getOrPut(selected) { p18PinStyles(selected, markerDensity) }
        fun exploreNameStyles(selected: Boolean, name: String) =
            (if (selected) selectedNameStyles else nameStyles)
                .getOrPut(name) { p18NameStyles(selected, name, markerDensity) }
        val owner = LocalLifecycleOwner.current
        val view = remember {
            try { MapView(ctx).apply { disableMapScrollBars() } } catch (_: Exception) { null }
        }

        LaunchedEffect(status) {
            if (status == NearbyMapStatus.Loading) {
                delay(25_000)
                if (status == NearbyMapStatus.Loading) status = NearbyMapStatus.Error
            }
        }

        // p18SimplePins: pin and name follow the selection; the selected name outranks all.
        fun p18RestyleBar(id: String, name: String) {
            val selected = id == selectedBarId
            markers[id]?.second?.let {
                it.setStyles(explorePinStyles(selected))
                it.invalidate()
            }
            names[id]?.let {
                it.setStyles(exploreNameStyles(selected, name))
                it.changeRank(p18NameRank(selected, p18PinRank(id)))
                it.invalidate()
            }
        }

        // In-place, idempotent diff; no duplicate labels across map pans or API replies.
        LaunchedEffect(nativeMap, bars,markerDataRevision) {
            val map = nativeMap ?: return@LaunchedEffect
            val manager = map.labelManager ?: return@LaunchedEffect
            val layer = (if (p18SimplePins) p18PinLayer(manager) else manager.layer)
                ?: return@LaunchedEffect
            val nameLayer = if (p18SimplePins) p18NameLayer(manager) else null
            val current = bars.filter { it.barId.isNotBlank() && it.location.isValid() &&
                !(it.location.latitude == 0.0 && it.location.longitude == 0.0) }
                .distinctBy { it.barId }.associateBy { it.barId }
            markers.toMap().forEach { (id, stored) ->
                if (current[id]?.location != stored.first) {
                    stored.second.remove()
                    markers.remove(id)
                    names.remove(id)?.remove()
                }
            }
            current.forEach { (id, bar) ->
                if (p18SimplePins) {
                    if (!markers.containsKey(id)) {
                        val position = LatLng.from(bar.location.latitude, bar.location.longitude)
                        val selected = id == selectedBarId
                        val pin = layer.addLabel(LabelOptions.from(id, position)
                            .setStyles(explorePinStyles(selected))
                            .setClickable(true).setTag(id))
                        if (pin != null) {
                            markers[id] = bar.location to pin
                            nameLayer?.addLabel(LabelOptions.from(id, position)
                                .setStyles(exploreNameStyles(selected, bar.name))
                                .setRank(p18NameRank(selected, p18PinRank(id)))
                                .setClickable(true).setTag(id))
                                ?.let { names[id] = it }
                        }
                    }
                    return@forEach
                }
                if (!markers.containsKey(id)) {
                    val label = layer.addLabel(
                        LabelOptions.from(id,
                            LatLng.from(bar.location.latitude, bar.location.longitude))
                            .setStyles(when {
                                p18InlinePins -> p18InlineMarkerStyle(id == selectedBarId,
                                    bar.name,markerDensity)
                                p18Markers -> p18CardMarkerStyle(id == selectedBarId,bar.name,
                                    p18MarkerSubtitle(id),markerDensity)
                                else -> nearbyMarkerStyle(id == selectedBarId,markerDensity)
                            })
                            .setClickable(true)
                            .setTag(id)
                            .apply {
                                if(!p18Markers && !p18InlinePins)
                                    setTexts(LabelTextBuilder().setTexts(bar.name))
                            },
                    )
                    if (label != null) markers[id] = bar.location to label
                }
            }
            if (p18SimplePins) {
                markers.keys.forEach { id ->
                    p18RestyleBar(id, current[id]?.name ?: id)
                }
                return@LaunchedEffect
            }
            markers.forEach { (id, stored) ->
                stored.second.setStyles(when {
                    p18InlinePins -> p18InlineMarkerStyle(id == selectedBarId,
                        current[id]?.name ?: id,markerDensity)
                    p18Markers -> p18CardMarkerStyle(id == selectedBarId,
                        current[id]?.name ?: id,p18MarkerSubtitle(id),markerDensity)
                    else -> nearbyMarkerStyle(id == selectedBarId,markerDensity)
                })
                stored.second.invalidate()
            }
        }

        // GPS permission may be granted after native map initialization.
        // Keep blue dot in sync with GPS and remove it promptly if permission is revoked.
        LaunchedEffect(nativeMap, showOriginMarker, userLocation, origin) {
            userLabel?.remove()
            userLabel = null
            val map = nativeMap ?: return@LaunchedEffect
            val point = if(showOriginMarker) (userLocation ?: origin) else null
            if(point != null && point.isValid()) {
                userLabel = map.labelManager?.layer?.addLabel(
                    LabelOptions.from("__user_location__",
                        LatLng.from(point.latitude,point.longitude))
                        .setStyles(userLocationStyle())
                        .setClickable(false),
                )
            }
        }

        // Generic geocoder places are never treated as Backend bars. Their pin
        // has no BottleMap barId and cannot navigate to Bar Detail.
        LaunchedEffect(nativeMap, searchedPlace, bars) {
            placeLabel?.remove()
            placeLabel = null
            val map = nativeMap ?: return@LaunchedEffect
            val place = searchedPlace ?: return@LaunchedEffect
            // Avoid drawing a second pin over an existing Backend bar marker.
            if (place.coordinate.isValid() && (place.barId == null ||
                    bars.none { it.barId == place.barId })) {
                placeLabel = map.labelManager?.layer?.addLabel(
                    LabelOptions.from("__searched_location__",
                        LatLng.from(place.coordinate.latitude, place.coordinate.longitude))
                        .setStyles(searchPlaceMarkerStyle())
                        .setClickable(false),
                )
            }
        }
        LaunchedEffect(nativeMap, focusSearchedPlace) {
            val map = nativeMap ?: return@LaunchedEffect
            val place = focusSearchedPlace ?: return@LaunchedEffect
            if (!place.coordinate.isValid()) return@LaunchedEffect
            currentMoving.value()
            map.moveCamera(CameraUpdateFactory.newCenterPosition(
                LatLng.from(place.coordinate.latitude, place.coordinate.longitude)))
            requestViewportSnapshot?.invoke()
            onSearchedPlaceFocusApplied()
        }

        // Selection styling updates without restarting the map or requiring a
        // new nearby HTTP result.
        LaunchedEffect(nativeMap, selectedBarId) {
            if (nativeMap != null && p18SimplePins) {
                markers.keys.forEach { id ->
                    p18RestyleBar(id, bars.firstOrNull { it.barId == id }?.name ?: id)
                }
                return@LaunchedEffect
            }
            if (nativeMap != null) markers.forEach { (id, pair) ->
                pair.second.setStyles(when {
                    p18InlinePins -> p18InlineMarkerStyle(id == selectedBarId,
                        bars.firstOrNull{it.barId==id}?.name ?: id,markerDensity)
                    p18Markers -> p18CardMarkerStyle(id == selectedBarId,
                        bars.firstOrNull{it.barId==id}?.name ?: id,
                        p18MarkerSubtitle(id),markerDensity)
                    else -> nearbyMarkerStyle(id == selectedBarId,markerDensity)
                })
                pair.second.invalidate()
            }
        }

        // Only deliberate selection requests can focus a bar. Returning from
        // Bar Detail must NOT re-focus the selected pin over the saved viewport.
        LaunchedEffect(focusBarId, focusTarget, nativeMap) {
            val map = nativeMap ?: return@LaunchedEffect
            val target = focusTarget?.takeIf { it.barId == focusBarId }
                ?: return@LaunchedEffect
            currentMoving.value()
            map.moveCamera(CameraUpdateFactory.newCenterPosition(
                LatLng.from(target.location.latitude, target.location.longitude),
                focusZoomLevel?.coerceIn(6,21) ?: map.zoomLevel,
            ))
            requestViewportSnapshot?.invoke()
            onFocusApplied()
        }
        LaunchedEffect(recenterToken, nativeMap) {
            val map = nativeMap
            if (recenterToken > 0 && map != null) {
                currentMoving.value()
                map.moveCamera(CameraUpdateFactory.newCenterPosition(
                    LatLng.from(origin.latitude, origin.longitude)))
                requestViewportSnapshot?.invoke()
            }
        }
        LaunchedEffect(viewportRetryToken, nativeMap, listCovered) {
            if (nativeMap != null && !listCovered) {
                requestViewportSnapshot?.invoke()
            }
        }

        Box(modifier = modifier) {
            if (view != null) {
                // Native Kakao MapView handles touch events outside Compose's gesture
                // hierarchy. Observe ACTION_DOWN in the Android View parent without
                // intercepting or consuming the gesture, preserving pan/zoom/markers.
                AndroidView(factory = { context ->
                    MapTouchImeDismissLayout(context) {
                        currentMapTouch.value.invoke()
                    }.apply {
                        addView(view, FrameLayout.LayoutParams(
                            FrameLayout.LayoutParams.MATCH_PARENT,
                            FrameLayout.LayoutParams.MATCH_PARENT))
                    }
                }, modifier = Modifier.fillMaxSize())
                DisposableEffect(view, owner) {
                    onMapViewChanged(view)
                    val disposed = AtomicBoolean(false)
                    val handler = Handler(Looper.getMainLooper())
                    fun post(action: () -> Unit) {
                        handler.post { if (!disposed.get()) action() }
                    }
                    // Every native camera event gets a new generation. A
                    // delayed projection from an older position cannot publish
                    // stale bounds after the user pans/searches/zooms again.
                    var viewportGeneration = 0L
                    fun scheduleViewportSample(map: KakaoMap, firstDelayMs: Long = 140L) {
                        val generation = ++viewportGeneration
                        var previousProjection: Pair<com.zerotoone.bottlemap.data.MapBounds, Int>? = null
                        fun sample(attempt: Int) {
                            if (disposed.get() || generation != viewportGeneration) return
                            // Kakao MapView dimensions and its actual map viewport
                            // can differ (padding/resize/SurfaceView startup).
                            val position = runCatching { map.cameraPosition }.getOrNull()
                            val rect = runCatching { map.viewport }.getOrNull()
                            val pixels = rect?.let {
                                viewportCornerPixels(it.left, it.top, it.right, it.bottom)
                            }
                            val corners = pixels?.mapNotNull { (x, y) ->
                                runCatching { map.fromScreenPoint(x, y) }.getOrNull()?.let {
                                    NearbyCoordinate(it.latitude, it.longitude)
                                }
                            }.orEmpty()
                            val center = position?.position?.let {
                                NearbyCoordinate(it.latitude, it.longitude)
                            }
                            val bounds = mapBoundsFromCorners(corners, center)
                            if (bounds != null && center != null && position != null) {
                                val previous = previousProjection
                                val stable = previous != null &&
                                    previous.second == position.zoomLevel &&
                                    kotlin.math.abs(previous.first.south - bounds.south) < 0.000002 &&
                                    kotlin.math.abs(previous.first.west - bounds.west) < 0.000002 &&
                                    kotlin.math.abs(previous.first.north - bounds.north) < 0.000002 &&
                                    kotlin.math.abs(previous.first.east - bounds.east) < 0.000002
                                if (stable) {
                                    post {
                                        if (generation == viewportGeneration) {
                                            currentCameraChanged.value(center, position.zoomLevel)
                                            currentViewport.value(MapViewport(bounds))
                                        }
                                    }
                                    return
                                }
                                previousProjection = bounds to position.zoomLevel
                            } else {
                                previousProjection = null
                            }
                            if (attempt < 6) {
                                // The camera and its screen projection can briefly
                                // reflect different frames during animation/resize.
                                // Require two consecutive, stable valid samples.
                                val delayMs = if (previousProjection != null) 140L
                                    else 180L + 70L * attempt
                                handler.postDelayed({ sample(attempt + 1) }, delayMs)
                            } else {
                                post {
                                    if (generation == viewportGeneration) {
                                        // A wide map can have no valid projected bounds.
                                        // Keep its camera available for zoom-dependent UI.
                                        if (position != null && center?.isValid() == true) {
                                            currentCameraChanged.value(center, position.zoomLevel)
                                        }
                                        currentUnavailable.value()
                                    }
                                }
                            }
                        }
                        handler.postDelayed({ sample(0) }, firstDelayMs)
                    }
                    val observer = LifecycleEventObserver { _, event ->
                        when (event) {
                            Lifecycle.Event.ON_RESUME -> {
                                runCatching { view.resume() }
                                if (currentCovered.value) hideNearbyNativeSurface(view)
                                else {
                                    showNearbyNativeSurface(view)
                                    currentNativeMap.value?.let { scheduleViewportSample(it, 220L) }
                                }
                            }
                            Lifecycle.Event.ON_PAUSE -> {
                                ++viewportGeneration
                                hideNearbyNativeSurface(view)
                                runCatching { view.pause() }
                            }
                            else -> Unit
                        }
                    }
                    owner.lifecycle.addObserver(observer)
                    try {
                        view.start(
                            object : MapLifeCycleCallback() {
                                override fun onMapDestroy() { post { status = NearbyMapStatus.Error } }
                                override fun onMapError(error: Exception) {
                                    post { status = NearbyMapStatus.Error }
                                }
                            },
                            object : KakaoMapReadyCallback() {
                                override fun getPosition(): LatLng {
                                    val center = initialCamera?.center ?: origin
                                    return LatLng.from(center.latitude, center.longitude)
                                }
                                override fun getZoomLevel(): Int = initialCamera?.zoomLevel ?: 16
                                override fun onMapReady(map: KakaoMap) {
                                    try {
                                        val layer = map.labelManager?.layer
                                            ?: throw IllegalStateException("No Kakao label layer")
                                        map.setOnLabelClickListener(
                                            object : KakaoMap.OnLabelClickListener {
                                                override fun onLabelClicked(
                                                    kakaoMap: KakaoMap,
                                                    layer: LabelLayer,
                                                    label: Label,
                                                ): Boolean {
                                                    val id = label.tag as? String ?: return false
                                                    post {
                                                        if (markers.containsKey(id)) currentSelect.value(id)
                                                    }
                                                    return true
                                                }
                                            },
                                        )
                                        map.setOnCameraMoveStartListener(
                                            object : KakaoMap.OnCameraMoveStartListener {
                                                override fun onCameraMoveStart(
                                                    kakaoMap: KakaoMap,
                                                    gestureType: GestureType,
                                                ) {
                                                    post {
                                                        ++viewportGeneration
                                                        currentMoving.value()
                                                    }
                                                }
                                            },
                                        )
                                        map.setOnCameraMoveEndListener(
                                            object : KakaoMap.OnCameraMoveEndListener {
                                                override fun onCameraMoveEnd(
                                                    kakaoMap: KakaoMap,
                                                    position: CameraPosition,
                                                    gestureType: GestureType,
                                                ) {
                                                    // Read the SDK camera + projection *after*
                                                    // the move, rather than using the event's
                                                    // potentially early camera snapshot.
                                                    post { scheduleViewportSample(kakaoMap) }
                                                }
                                            },
                                        )
                                        map.setOnViewportChangeListener(
                                            object : KakaoMap.OnViewportChangeListener {
                                                override fun onViewportChanged(
                                                    kakaoMap: KakaoMap,
                                                    rect: android.graphics.Rect,
                                                ) {
                                                    post { scheduleViewportSample(kakaoMap) }
                                                }
                                            },
                                        )
                                        post {
                                            requestViewportSnapshot = {
                                                scheduleViewportSample(map, 200L)
                                            }
                                            nativeMap = map
                                            status = NearbyMapStatus.Ready
                                            scheduleViewportSample(map, 220L)
                                        }
                                    } catch (_: Exception) {
                                        post { status = NearbyMapStatus.Error }
                                    }
                                }
                            },
                        )
                        view.setFinishManually(true)
                        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                            view.resume()
                        }
                    } catch (_: Exception) {
                        post { status = NearbyMapStatus.Error }
                    }
                    onDispose {
                        ++viewportGeneration
                        requestViewportSnapshot = null
                        val lastPosition = currentNativeMap.value?.cameraPosition
                        if (lastPosition != null) {
                            val center = NearbyCoordinate(
                                lastPosition.position.latitude, lastPosition.position.longitude)
                            if (center.isValid()) currentCameraChanged.value(center, lastPosition.zoomLevel)
                        }
                        disposed.set(true)
                        onMapViewChanged(null)
                        hideNearbyNativeSurface(view)
                        owner.lifecycle.removeObserver(observer)
                        runCatching { view.pause() }
                        runCatching { view.finish() }
                        markers.clear()
                        names.clear()
                        placeLabel = null
                    }
                }
            } else {
                LaunchedEffect(Unit) { status = NearbyMapStatus.Error }
            }
            when (status) {
                NearbyMapStatus.Loading -> DelayedLoading(Modifier.fillMaxSize()) {
                    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                        contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                }
                NearbyMapStatus.Ready -> Unit
                NearbyMapStatus.Error -> Box(
                    Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface),
                    contentAlignment = Alignment.Center,
                ) {
                    Button(onClick = { attempt++ }) { Text("지도 다시 시도") }
                }
            }
        }
    }
}

private fun searchPlaceMarkerStyle(): LabelStyle {
    val bitmap = Bitmap.createBitmap(42, 42, Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply {
        drawCircle(21f, 21f, 18f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        })
        drawCircle(21f, 21f, 14f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(121, 78, 201)
        })
        drawCircle(21f, 21f, 5f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        })
    }
    return LabelStyle.from(bitmap).setAnchorPoint(0.5f, 0.5f)
}

private fun userLocationStyle(): LabelStyle {
    val bitmap = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
    Canvas(bitmap).apply {
        drawCircle(16f, 16f, 13f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
        })
        drawCircle(16f, 16f, 10f, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.rgb(39, 126, 225)
        })
    }
    return LabelStyle.from(bitmap).setAnchorPoint(0.5f, 0.5f)
}

/**
 * All non-Explore native map pins use the exact geometry of the Owner
 * customer-preview's location icon. Explore's selected/unselected drop is
 * intentionally the ONLY exception.
 */
private fun nearbyMarkerStyle(selected:Boolean,density:Float):LabelStyle {
    val d=density.coerceAtLeast(.5f)
    val width=(28f*d).toInt().coerceAtLeast(1)
    val height=(28f*d).toInt().coerceAtLeast(1)
    val image=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(image)
    val u=d
    val tint=if(selected) Color.rgb(201,157,107) else Color.rgb(199,187,176)
    val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=tint
        style=Paint.Style.STROKE
        strokeWidth=1.8f*d
        strokeCap=Paint.Cap.ROUND
        strokeJoin=Paint.Join.ROUND
    }
    val path=Path().apply {
        moveTo(14*u,24*u)
        cubicTo(11*u,20*u,6*u,15*u,6*u,11*u)
        cubicTo(6*u,6*u,9*u,4*u,14*u,4*u)
        cubicTo(19*u,4*u,22*u,6*u,22*u,11*u)
        cubicTo(22*u,15*u,17*u,20*u,14*u,24*u)
    }
    canvas.drawPath(path,paint)
    canvas.drawCircle(14*u,11*u,2.5f*u,paint)
    return LabelStyle.from(image).setAnchorPoint(.5f,1f)
        .setTextStyles(18,Color.WHITE,2,Color.rgb(12,22,38))
}

/** Search-result map: content-width speech balloon, compact text, no image.
 * The right inset is always 5dp; grow with the full price/volume text rather
 * than cropping it to a fixed marker size. A tail points at the bar coordinate.
 */
private fun p18CardMarkerStyle(
    selected: Boolean, name: String, secondary: String?, density: Float,
): LabelStyle {
    val d = density.coerceAtLeast(.5f)
    val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(242, 237, 232)
        isFakeBoldText = true
        textSize = BottleMapTextSize.legacyMapMarkerLabel10.value*d
    }
    val valuePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(207, 194, 184)
        textSize = BottleMapTextSize.legacyMapMarkerLabel10.value*d
    }
    val maxTextWidth = 246f*d
    fun fitText(raw: String, paint: Paint): String {
        if(paint.measureText(raw)<=maxTextWidth)return raw
        var shortened=raw
        while(shortened.isNotEmpty() && paint.measureText(shortened+"…")>maxTextWidth)
            shortened=shortened.dropLast(1)
        return shortened+"…"
    }
    val first=fitText(name,titlePaint)
    val second=secondary?.takeIf(String::isNotBlank)?.let{fitText(it,valuePaint)}
    val width=(maxOf(titlePaint.measureText(first),
        valuePaint.measureText(second.orEmpty())) + 10f*d).toInt()
        .coerceAtLeast((32f*d).toInt())
    // 12dp text: about 16dp per line so the name and price lines never touch.
    val bubbleHeight=if(second!=null)39f*d else 25f*d
    val height=(bubbleHeight+9f*d).toInt().coerceAtLeast(1)
    val bitmap=Bitmap.createBitmap(width.coerceAtLeast(1),height,
        Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val fill=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.rgb(48,42,37)}
    val border=Paint(Paint.ANTI_ALIAS_FLAG).apply{
        color=if(selected)Color.rgb(201,157,107) else Color.rgb(164,125,82)
        style=Paint.Style.STROKE
        strokeWidth=(if(selected)1.6f else 1.2f)*d
        strokeJoin=Paint.Join.ROUND
    }
    val bounds=android.graphics.RectF(1.2f*d,1.2f*d,
        width-1.2f*d,bubbleHeight)
    canvas.drawRoundRect(bounds,9f*d,9f*d,fill)
    canvas.drawRoundRect(bounds,9f*d,9f*d,border)
    val cx=width/2f
    val tail=Path().apply {
        moveTo(cx-5f*d,bubbleHeight-1f*d)
        lineTo(cx,(bubbleHeight+8f*d))
        lineTo(cx+5f*d,bubbleHeight-1f*d)
        close()
    }
    canvas.drawPath(tail,fill)
    canvas.drawPath(tail,border)
    // Cover the tail/bubble seam to avoid a horizontal stroke through the pointer.
    canvas.drawRect(cx-4f*d,bubbleHeight-2.5f*d,
        cx+4f*d,bubbleHeight+.6f*d,fill)
    canvas.drawText(first,5f*d,16.5f*d,titlePaint)
    if(second!=null)canvas.drawText(second,5f*d,32.0f*d,valuePaint)
    return LabelStyle.from(bitmap).setAnchorPoint(.5f,1f)
}

// Regional views hide unselected markers. Closer views show dots, then pins,
// then name badges at a street-level zoom.
private const val P18_DOT_ZOOM = 12
internal const val P18_PIN_ZOOM = 16
internal const val P18_NAME_ZOOM = 18
private const val P18_PIN_LAYER = "bottlemap-p18-pins"
private const val P18_NAME_LAYER = "bottlemap-p18-names"

/** Visible pins never compete. Name badges are handled in their own layer. */
private fun p18PinLayer(manager: com.kakao.vectormap.label.LabelManager): LabelLayer? =
    manager.getLayer(P18_PIN_LAYER) ?: manager.addLayer(LabelLayerOptions.from(P18_PIN_LAYER)
        .setCompetitionType(CompetitionType.None).setZOrder(1000))

/** Names compete among themselves: where two overlap, only the higher rank is drawn. */
private fun p18NameLayer(manager: com.kakao.vectormap.label.LabelManager): LabelLayer? =
    manager.getLayer(P18_NAME_LAYER) ?: manager.addLayer(LabelLayerOptions.from(P18_NAME_LAYER)
        .setCompetitionType(CompetitionType.Same)
        .setCompetitionUnit(CompetitionUnit.IconAndText)
        .setOrderingType(OrderingType.Rank).setZOrder(1001))

/** Recently updated menus keep their names first; a bar without a menu ranks last. */
internal fun p18PinRank(menuUpdatedAt: String?): Long =
    menuUpdatedAt?.let { runCatching { java.time.Instant.parse(it).epochSecond }.getOrNull() }
        ?.coerceAtLeast(0L) ?: 0L

internal fun p18NameRank(selected: Boolean, rank: Long): Long =
    if (selected) Long.MAX_VALUE else rank

private const val P18_MAX_MARKER_ZOOM = 21
private const val P18_DEFAULT_MARKER_ZOOM = 16

/** Keep the current design at the opening zoom, with small but visible dots at world scale. */
internal fun p18MarkerScale(zoom: Int): Float {
    val level = zoom.coerceIn(0, P18_MAX_MARKER_ZOOM)
    return if (level <= P18_DEFAULT_MARKER_ZOOM) {
        val zoomOut = (P18_DEFAULT_MARKER_ZOOM - level).toFloat() / P18_DEFAULT_MARKER_ZOOM
        1f - .7f * kotlin.math.sqrt(zoomOut)
    } else {
        1f + .1f * (level - P18_DEFAULT_MARKER_ZOOM)
    }
}

// Kakao hides the label below its first style's zoom. Selection stays visible at any zoom.
internal fun p18FirstPinZoom(selected: Boolean): Int = if (selected) 0 else P18_DOT_ZOOM

internal fun p18DotOpacity(zoom: Int): Float = when (zoom) {
    P18_DOT_ZOOM -> .45f
    P18_DOT_ZOOM + 1 -> .72f
    else -> 1f
}

/** Kakao applies the styles in ascending zoom order and keeps the labels anchored while zooming. */
private fun p18PinStyles(selected: Boolean, density: Float): LabelStyles =
    LabelStyles.from((p18FirstPinZoom(selected)..P18_MAX_MARKER_ZOOM).map { level ->
        val scale = p18MarkerScale(level)
        val style = if (selected || level >= P18_PIN_ZOOM) {
            p18PinStyle(selected, density, scale)
        } else {
            p18DotStyle(density, scale, p18DotOpacity(level))
        }
        style.setZoomLevel(level)
    })

/** The selected name is visible at every zoom. Other names retain their visibility threshold. */
private fun p18NameStyles(selected: Boolean, name: String, density: Float): LabelStyles {
    val firstZoom = if (selected) 0 else P18_NAME_ZOOM
    return LabelStyles.from((firstZoom..P18_MAX_MARKER_ZOOM).map { level ->
        p18NameBadgeStyle(selected, name, density, p18MarkerScale(level)).setZoomLevel(level)
    })
}

/** Zoomed-out bar: an amber dot with a dark edge, centred on the bar. */
private fun p18DotStyle(density: Float, scale: Float, opacity: Float): LabelStyle {
    val d = density.coerceAtLeast(.5f) * scale
    val size = (10f * d).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val c = size / 2f
    val dotAlpha = (opacity * 255).toInt()
    canvas.drawCircle(c, c, 4f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(201,157,107)
        alpha = dotAlpha
    })
    canvas.drawCircle(c, c, 4f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(16,14,13)
        alpha = dotAlpha
        style = Paint.Style.STROKE
        strokeWidth = 1.5f * d
    })
    return LabelStyle.from(bitmap).setAnchorPoint(.5f, .5f)
}

/**
 * The browse pin and the name badge above it share one geometry, as one bitmap did before:
 * badge from 0 to 20dp, pin from [P18_BADGE_BOTTOM] to its tip, both anchored at the tip.
 * Unselected = small dark pin/amber drop, selected = large amber pin/dark drop.
 */
private const val P18_BADGE_BOTTOM = 20f
private fun p18PinBottom(selected: Boolean) = if (selected) 46f else 40f

private fun p18PinStyle(selected: Boolean, density: Float, scale: Float): LabelStyle {
    val d = density.coerceAtLeast(.5f) * scale
    val width = (20f * d).toInt().coerceAtLeast(1)
    val top = P18_BADGE_BOTTOM * d
    val pinBottom = p18PinBottom(selected) * d
    val height = (pinBottom + 1f * d - top).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.translate(0f, -top)
    val cx = width / 2f
    val pinWidth = if (selected) 15f * d else 10.5f * d
    val pinTop = 22f * d
    val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(16,14,13)
        strokeWidth = 1.8f * d
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
    }
    val w = pinWidth / 2f
    val pin = Path().apply {
        moveTo(cx, pinBottom)
        cubicTo(cx - w * .25f, pinBottom - 4f * d, cx - w, pinTop + 10f * d, cx - w, pinTop + 8f * d)
        cubicTo(cx - w, pinTop - 2f * d, cx + w, pinTop - 2f * d, cx + w, pinTop + 8f * d)
        cubicTo(cx + w, pinTop + 10f * d, cx + w * .25f, pinBottom - 4f * d, cx, pinBottom)
        close()
    }
    canvas.drawPath(pin, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (selected) Color.rgb(201,157,107) else Color.rgb(48,42,37)
    })
    canvas.drawPath(pin, edge)
    val drop = Path().apply {
        val cy = pinTop + (if (selected) 7f else 6.5f) * d
        val r = if (selected) 3.1f * d else 2.2f * d
        moveTo(cx, cy - r * 1.2f)
        cubicTo(cx - r * .2f, cy - r * .7f, cx - r, cy, cx - r, cy + r * .3f)
        cubicTo(cx - r, cy + r * 1.5f, cx + r, cy + r * 1.5f, cx + r, cy + r * .3f)
        cubicTo(cx + r, cy, cx + r * .2f, cy - r * .7f, cx, cy - r * 1.2f)
        close()
    }
    canvas.drawPath(drop, Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = if (selected) Color.rgb(21,19,17) else Color.rgb(201,157,107)
    })
    return LabelStyle.from(bitmap).setAnchorPoint(.5f, 1f)
}

/**
 * The amber name badge. Its bitmap keeps the pin's height as transparent space below the
 * badge, so anchored at the bar's tip it sits right above the pin, as before.
 */
private fun p18NameBadgeStyle(
    selected: Boolean,
    name: String,
    density: Float,
    pinScale: Float,
): LabelStyle {
    val d = density.coerceAtLeast(.5f)
    val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.rgb(33,26,18)
        textAlign = Paint.Align.CENTER
        textSize = BottleMapTextSize.legacyMapMarkerLabel10.value * d
        isFakeBoldText = true
    }
    val displayName = name.take(20) + (if (name.length > 20) "…" else "")
    val width = (maxOf(38f, textPaint.measureText(displayName) / d + 14f) * d)
        .toInt().coerceAtLeast(1)
    val pinHeight = (p18PinBottom(selected) + 1f - P18_BADGE_BOTTOM) * pinScale
    val height = ((P18_BADGE_BOTTOM + pinHeight) * d).toInt().coerceAtLeast(1)
    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawRoundRect(android.graphics.RectF(d, d, width - d, P18_BADGE_BOTTOM * d),
        6f * d, 6f * d, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(201,157,107) })
    canvas.drawText(displayName, width / 2f, 14f * d, textPaint)
    return LabelStyle.from(bitmap).setAnchorPoint(.5f, 1f)
}

/** Previous inline detail and Owner preview marker, restored independently of Explore. */
private fun p18InlineMarkerStyle(selected: Boolean,name: String,density: Float): LabelStyle {
    val d=density.coerceAtLeast(.5f)
    val title=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=Color.rgb(33,26,18)
        textAlign=Paint.Align.CENTER
        textSize=BottleMapTextSize.legacyMapMarkerLabel10.value*d
        isFakeBoldText=true
    }
    val displayName=name.take(16)+(if(name.length>16)"…" else "")
    val width=(maxOf(32f,title.measureText(displayName)/d+14f)*d)
        .toInt().coerceAtLeast(1)
    val height=(36f*d).toInt().coerceAtLeast(1)
    val bitmap=Bitmap.createBitmap(width,height,Bitmap.Config.ARGB_8888)
    val canvas=Canvas(bitmap)
    val cx=width/2f
    val amber=Paint(Paint.ANTI_ALIAS_FLAG).apply {color=Color.rgb(201,157,107)}
    val chip=android.graphics.RectF(1f*d,1f*d,width-1f*d,19f*d)
    canvas.drawRoundRect(chip,6f*d,6f*d,amber)
    canvas.drawText(displayName,cx,13.6f*d,title)
    // Quarter-scale teardrop relative to the original 30dp-wide map pin.
    val pinFill=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=if(selected)Color.rgb(201,157,107) else Color.rgb(55,46,40)
    }
    val pinOutline=Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color=Color.rgb(201,157,107)
        style=Paint.Style.STROKE
        strokeWidth=1f*d
    }
    val pin=Path().apply {
        moveTo(cx,35f*d)
        cubicTo(cx-1.2f*d,32f*d,cx-4.5f*d,29f*d,cx-4.5f*d,26f*d)
        cubicTo(cx-4.5f*d,19f*d,cx+4.5f*d,19f*d,cx+4.5f*d,26f*d)
        cubicTo(cx+4.5f*d,29f*d,cx+1.2f*d,32f*d,cx,35f*d)
        close()
    }
    canvas.drawPath(pin,pinFill)
    canvas.drawPath(pin,pinOutline)
    canvas.drawCircle(cx,25.8f*d,1.4f*d,
        Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Color.WHITE})
    return LabelStyle.from(bitmap).setAnchorPoint(.5f,1f)
}

internal fun android.view.View.disableMapScrollBars() {
    isVerticalScrollBarEnabled = false
    isHorizontalScrollBarEnabled = false
    overScrollMode = android.view.View.OVER_SCROLL_NEVER
}
