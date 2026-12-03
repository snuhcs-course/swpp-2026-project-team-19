package com.zerotoone.bottlemap.telemetry

import com.zerotoone.bottlemap.data.CustomerDiscoverySource
import com.zerotoone.bottlemap.data.MapPlaceSearchSource
import com.zerotoone.bottlemap.data.MapPlace
import com.zerotoone.bottlemap.data.NearbyCoordinate
import com.zerotoone.bottlemap.network.*
import com.zerotoone.bottlemap.ui.customer.*
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class TelemetryViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { Dispatchers.resetMain() }
    @Test fun brandSelectionLocationRefreshAndRecompositionDoNotInflateSearchCount() = runTest(dispatcher) {
        val fake = FakeTelemetry()
        val source = object: CustomerDiscoverySource {
            override suspend fun popularProducts(limit:Int):PopularProductsResponseDto = error("unused")
            override suspend fun searchProduct(query:String?,productId:String?,source:String) =
                SearchBarsResponseDto(query, if(productId == null) "brand" else "product",
                    matchedProducts=listOf(MatchedProductDto("product","name","brand",resultCount=1)), truncated=false)
        }
        val vm = P18SearchViewModel(source, fake, DiscoveryJourney())
        vm.load("private query",null,"input"); advanceUntilIdle()
        vm.load("private query",null,"input"); advanceUntilIdle()
        vm.load(null,"product","input"); advanceUntilIdle()
        vm.setLocation(NearbyCoordinate(37.5,127.0))
        vm.load(null,"product","input",force=true); advanceUntilIdle()
        assertEquals(listOf(TelemetryEvent.SearchCompleted(SearchKind.BRAND,SearchResult.FOUND,true)),fake.events)
    }
    @Test fun emptySearchHasFalseResultsButErrorAndCancelledResponsesAreNotCompleted() = runTest(dispatcher) {
        val fake = FakeTelemetry()
        val pending = CompletableDeferred<SearchBarsResponseDto>()
        val source = object: CustomerDiscoverySource {
            override suspend fun popularProducts(limit:Int):PopularProductsResponseDto = error("unused")
            override suspend fun searchProduct(query:String?,productId:String?,source:String):SearchBarsResponseDto {
                if(query == "old") return withContext(NonCancellable) { pending.await() }
                if(query == "failure") throw BottleMapApiException(code="NETWORK_ERROR",message="private")
                return SearchBarsResponseDto(query,"none",truncated=false)
            }
        }
        val vm = P18SearchViewModel(source,fake,DiscoveryJourney())
        vm.load("old",null,"input"); runCurrent()
        vm.load("new",null,"input"); runCurrent()
        pending.complete(SearchBarsResponseDto("old","none",truncated=false)); advanceUntilIdle()
        vm.load("failure",null,"input"); advanceUntilIdle()
        assertEquals(listOf(TelemetryEvent.SearchCompleted(SearchKind.PRODUCT,SearchResult.NO_PRODUCT,true)),fake.events)
    }
    @Test fun mainSearchMatchingOnlyABarNameIsAFoundBarNameSearchOutsideTheEpisode() = runTest(dispatcher) {
        val fake = FakeTelemetry()
        val journey = DiscoveryJourney()
        val source = object: CustomerDiscoverySource {
            override suspend fun popularProducts(limit:Int):PopularProductsResponseDto = error("unused")
            override suspend fun searchProduct(query:String?,productId:String?,source:String) = when(query) {
                "known" -> SearchBarsResponseDto(query,"alias_exact",
                    matchedProducts=listOf(MatchedProductDto("product","name","brand",resultCount=0)),truncated=false)
                else -> SearchBarsResponseDto(query,"none",truncated=false)
            }
            override suspend fun searchBarNames(query:String) =
                BarNamesResponseDto(if(query=="bar") listOf(BarNameItemDto("bar-id","bar","address",37.5,127.0,hasOwner=false)) else emptyList(),truncated=false)
        }
        P18SearchViewModel(source,fake,journey).load("bar",null,"input"); advanceUntilIdle()
        P18SearchViewModel(source,fake,journey).load("known",null,"input"); advanceUntilIdle()
        P18SearchViewModel(source,fake,journey).load("unknown",null,"input"); advanceUntilIdle()
        P18SearchViewModel(source,fake,journey).load("popular",null,"popular"); advanceUntilIdle()
        assertEquals(listOf(
            TelemetryEvent.SearchCompleted(SearchKind.BAR_NAME,SearchResult.FOUND,false),
            TelemetryEvent.SearchCompleted(SearchKind.PRODUCT,SearchResult.NO_BAR,true),
            TelemetryEvent.SearchCompleted(SearchKind.PRODUCT,SearchResult.NO_PRODUCT,false)),fake.events)
    }
    @Test fun barNameSearchDoesNotCountGenericGeocoderMatchesAsBars() = runTest(dispatcher) {
        val fake=FakeTelemetry()
        val source=object:MapPlaceSearchSource {
            override suspend fun search(query:String)=listOf(MapPlace("private","private",NearbyCoordinate(37.5,127.0),
                if(query=="registered") "private-id" else null))
        }
        val vm=MapPlaceSearchViewModel(source,fake)
        vm.search("generic");advanceUntilIdle()
        vm.search("registered");advanceUntilIdle()
        assertEquals(listOf(TelemetryEvent.SearchCompleted(SearchKind.BAR_NAME,SearchResult.NO_BAR,false),
            TelemetryEvent.SearchCompleted(SearchKind.BAR_NAME,SearchResult.FOUND,false)),fake.events)
    }
    @Test fun resultsScreenOpensBarNameBarsWithoutEndingTheWhiskyEpisode() {
        var now = 0L
        val journey = DiscoveryJourney { now }
        val vm = P18SearchViewModel(object: CustomerDiscoverySource {
            override suspend fun popularProducts(limit:Int):PopularProductsResponseDto = error("unused")
            override suspend fun searchProduct(query:String?,productId:String?,source:String):SearchBarsResponseDto = error("unused")
        }, FakeTelemetry(), journey)
        journey.searched(startedAt = 0); now = 40_000
        vm.openingBar("input", barName = true)
        assertEquals(TelemetryEvent.BarDetailOpened(DetailSource.SEARCH, null), journey.detailOpened())
        vm.openingBar("popular")
        assertEquals(TelemetryEvent.BarDetailOpened(DetailSource.POPULAR, null), journey.detailOpened())
        now = 45_000; vm.openingBar("input")
        assertEquals(TelemetryEvent.BarDetailOpened(DetailSource.SEARCH, SearchTime.FROM_30_TO_60), journey.detailOpened())
    }
    @Test fun locationlessCarouselUsesMapAndLocatedCarouselUsesNearby() {
        val journey = DiscoveryJourney()
        val vm = P18ExploreViewModel(journey = journey)
        vm.openingBar()
        assertEquals(DetailSource.MAP, journey.detailOpened().source)
        vm.setLocation(NearbyCoordinate(37.5, 127.0))
        vm.openingBar()
        assertEquals(DetailSource.NEARBY, journey.detailOpened().source)
        vm.openingBar(nearby = false)
        assertEquals(DetailSource.MAP, journey.detailOpened().source)
        vm.clearLocation()
        vm.openingBar()
        assertEquals(DetailSource.MAP, journey.detailOpened().source)
    }
    @Test fun nearbyPermissionChangesEmitOncePerActualState() {
        val fake=FakeTelemetry()
        val vm=P18ExploreViewModel(telemetry=fake)
        vm.opened(false);vm.opened(false);vm.opened(true);vm.opened(true);vm.opened(false)
        assertEquals(listOf(TelemetryEvent.NearbyOpened(Permission.DENIED),
            TelemetryEvent.NearbyOpened(Permission.GRANTED), TelemetryEvent.NearbyOpened(Permission.DENIED)),fake.events)
    }
}
