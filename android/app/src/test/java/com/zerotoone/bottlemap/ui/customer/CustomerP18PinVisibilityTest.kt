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
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CustomerP18PinVisibilityTest {
    private val dispatcher = StandardTestDispatcher()
    private val gwanak = MapBar("gwanak", "Gwanak bar", "Address", NearbyCoordinate(37.478, 126.951))
    private val gangnam = MapBar("gangnam", "Gangnam bar", "Address", NearbyCoordinate(37.498, 127.027))
    private val bars = listOf(gangnam, gwanak)
    private val close = MapViewport(MapBounds(37.470, 126.940, 37.480, 126.960))
    private val wide = MapViewport(MapBounds(37.0, 126.0, 38.0, 128.0))
    private val elsewhere = MapViewport(MapBounds(36.0, 126.0, 37.0, 127.0))

    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { Dispatchers.resetMain() }

    @Test fun loadStartsBeforeViewportAndPansOnlyFilterTheList() = runTest(dispatcher) {
        var requests = 0
        val response = CompletableDeferred<List<MapBar>>()
        val model = P18ExploreViewModel(listBars = { requests++; response.await() })
        model.load()
        runCurrent()
        assertEquals(1, requests)
        assertEquals(P18ExploreState.Loading, model.state.value)

        model.updateViewport(close)
        model.load()
        response.complete(bars)
        advanceUntilIdle()
        assertEquals(P18ExploreState.Ready(bars), model.state.value)
        assertEquals(listOf(gwanak), p18BarsInViewport(bars, model.bounds.value))

        model.updateViewport(wide)
        assertEquals(bars, p18BarsInViewport(bars, model.bounds.value))
        model.updateViewport(elsewhere)
        assertEquals(emptyList<MapBar>(), p18BarsInViewport(bars, model.bounds.value))
        model.updateViewport(close)
        model.load()
        advanceUntilIdle()
        assertEquals(listOf(gwanak), p18BarsInViewport(bars, model.bounds.value))
        assertEquals(P18ExploreState.Ready(bars), model.state.value)
        assertEquals(1, requests)
    }

    @Test fun retriesAnInitialFailureWithoutDependingOnTheCamera() = runTest(dispatcher) {
        var requests = 0
        val model = P18ExploreViewModel(listBars = {
            requests++
            if (requests == 1) error("offline")
            bars
        })
        model.load()
        advanceUntilIdle()
        assertEquals(P18ExploreState.Error, model.state.value)
        model.load()
        advanceUntilIdle()
        assertEquals(P18ExploreState.Ready(bars), model.state.value)
        assertEquals(2, requests)
    }
}
