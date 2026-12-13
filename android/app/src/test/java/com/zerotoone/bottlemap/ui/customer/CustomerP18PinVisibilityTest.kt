package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.data.MapBar
import com.zerotoone.bottlemap.data.MapBounds
import com.zerotoone.bottlemap.data.NearbyCoordinate
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** The map pins every active bar once; moving the camera only filters the list. */
@OptIn(ExperimentalCoroutinesApi::class)
class CustomerP18PinVisibilityTest {
    private val dispatcher=StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { Dispatchers.resetMain() }

    private val gwanak=MapBar("bar1","관악 위스키 바","서울특별시 관악구 관악로 1",
        NearbyCoordinate(37.478321,126.951234))
    private val gangnam=MapBar("bar2","강남 몰트 바","서울특별시 강남구 테헤란로 1",
        NearbyCoordinate(37.498,127.027))
    private val gwanakArea=MapViewport(MapBounds(37.47,126.94,37.49,126.96))
    // Wider than the old 0.2-degree map-bars limit: still filtered, never "zoom in".
    private val seoulArea=MapViewport(MapBounds(37.3,126.7,37.7,127.2))

    @Test fun areaFilterKeepsEdgesAndShowsEveryBarWhileTheAreaIsUnknown() {
        assertEquals(listOf(gwanak,gangnam),p18BarsInArea(listOf(gwanak,gangnam),null))
        assertEquals(listOf(gwanak),p18BarsInArea(listOf(gwanak,gangnam),gwanakArea.bounds))
        val edge=MapBounds(37.478321,126.951234,37.49,126.96)
        assertEquals(listOf(gwanak),p18BarsInArea(listOf(gwanak),edge))
    }

    @Test fun recentMenusKeepTheirNamesFirstAndSelectionAlwaysWins() {
        val recent=p18PinRank("2026-12-10T03:00:00Z")
        val older=p18PinRank("2026-11-01T03:00:00Z")
        assert(recent>older)
        assertEquals(0L,p18PinRank(null))
        assertEquals(0L,p18PinRank("not a time"))
        assert(older>p18PinRank(null))
        assertEquals(Long.MAX_VALUE,p18NameRank(selected=true,rank=older))
        assertEquals(older,p18NameRank(selected=false,rank=older))
    }

    @Test fun discoveryShowsDotsThenPinsThenUnselectedNamesAsTheMapZoomsIn() {
        assertEquals(16, P18_PIN_ZOOM)
        // The map opens at zoom 16 with pins. Street-level zoom adds names.
        assertEquals(18, P18_NAME_ZOOM)
    }

    @Test fun regionalZoomKeepsSelectionAndFadesOtherBarsBeforeHidingThem() {
        assertEquals(0, p18FirstPinZoom(selected = true))
        val firstDot = p18FirstPinZoom(selected = false)
        assertEquals(12, firstDot)
        assertTrue(firstDot < P18_PIN_ZOOM)
        assertTrue(p18DotOpacity(firstDot) < p18DotOpacity(firstDot + 1))
        assertTrue(p18DotOpacity(firstDot + 1) < p18DotOpacity(firstDot + 2))
        assertEquals(1f, p18DotOpacity(P18_PIN_ZOOM - 1))
    }

    @Test fun constructingTheModelDoesNotLoad() = runTest(dispatcher) {
        var calls=0
        val vm=P18ExploreViewModel({ calls++; listOf(gwanak) })
        advanceUntilIdle()
        assertEquals(0,calls)
        assertEquals(P18ExploreState.Initial,vm.state.value)
    }

    @Test fun markerScaleIncreasesAcrossDotAndPinZooms() {
        val scales = (0..21).map(::p18MarkerScale)
        assertTrue(scales.zipWithNext().all { (smaller, larger) -> smaller < larger })
        assertEquals(1f, scales[16])
        assertTrue(scales[15] < .85f)
        assertTrue(scales[14] < .77f)
        assertTrue(scales[2] < .4f)
        assertEquals(scales.first(), p18MarkerScale(-1))
        assertEquals(scales.last(), p18MarkerScale(22))
    }

    @Test fun startLoadsEveryBarOnceAndCameraMovesNeitherHideNorReload() = runTest(dispatcher) {
        var calls=0
        val vm=P18ExploreViewModel({ calls++; listOf(gwanak,gangnam,gwanak) })
        vm.start()
        assertEquals(P18ExploreState.Loading,vm.state.value)
        advanceUntilIdle()
        val ready=P18ExploreState.Ready(listOf(gwanak,gangnam))
        assertEquals(ready,vm.state.value)
        vm.onViewport(gwanakArea)
        // Synchronous: no Loading in between, all pins stay, only the area changes.
        assertEquals(ready,vm.state.value)
        assertEquals(gwanakArea.bounds,vm.viewport.value)
        advanceUntilIdle()
        vm.onViewport(seoulArea)
        advanceUntilIdle()
        assertEquals(ready,vm.state.value)
        assertEquals(seoulArea.bounds,vm.viewport.value)
        // Each settled area asks the (cached) source again, so a TTL refresh can happen.
        assertEquals(3,calls)
        // Areas settling while a refresh is in flight share it.
        vm.onViewport(gwanakArea);vm.onViewport(seoulArea)
        advanceUntilIdle()
        assertEquals(4,calls)
    }

    @Test fun firstLoadFailureShowsErrorAndRetryRecovers() = runTest(dispatcher) {
        var fail=true
        val vm=P18ExploreViewModel({ if(fail) error("offline") else listOf(gwanak) })
        vm.start()
        advanceUntilIdle()
        assertEquals(P18ExploreState.Error,vm.state.value)
        fail=false
        vm.retry()
        assertEquals(P18ExploreState.Loading,vm.state.value)
        advanceUntilIdle()
        assertEquals(P18ExploreState.Ready(listOf(gwanak)),vm.state.value)
    }

    @Test fun failedOrPendingRefreshKeepsThePins() = runTest(dispatcher) {
        var reply:suspend ()->List<MapBar> = { listOf(gwanak) }
        val vm=P18ExploreViewModel({ reply() })
        vm.start()
        advanceUntilIdle()
        val pending=CompletableDeferred<List<MapBar>>()
        reply={ pending.await() }
        vm.onViewport(gwanakArea)
        advanceUntilIdle()
        assertEquals(P18ExploreState.Ready(listOf(gwanak)),vm.state.value)
        pending.completeExceptionally(IllegalStateException("offline"))
        advanceUntilIdle()
        assertEquals(P18ExploreState.Ready(listOf(gwanak)),vm.state.value)
        reply={ listOf(gwanak,gangnam) }
        vm.onViewport(seoulArea)
        advanceUntilIdle()
        assertEquals(P18ExploreState.Ready(listOf(gwanak,gangnam)),vm.state.value)
    }
}
