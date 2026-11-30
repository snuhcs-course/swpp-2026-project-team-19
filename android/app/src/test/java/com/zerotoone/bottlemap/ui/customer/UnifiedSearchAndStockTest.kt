package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.data.CustomerDiscoverySource
import com.zerotoone.bottlemap.network.*
import com.zerotoone.bottlemap.telemetry.FakeTelemetry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.*
import org.junit.After
import org.junit.Before
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class UnifiedSearchAndStockTest {
    private val dispatcher=StandardTestDispatcher()
    @Before fun setup() { Dispatchers.setMain(dispatcher) }
    @After fun cleanup() { Dispatchers.resetMain() }
    private val bar=BarNameItemDto("bar","잔월","서울",37.48,126.95,true)
    private val product=MatchedProductDto("p","Glenfiddich 12","Glenfiddich",resultCount=1)
    private fun response(query:String?="글렌",withProduct:Boolean=true)=
        SearchBarsResponseDto(query,if(query==null)"product" else "brand",
            if(withProduct)listOf(product) else emptyList(),truncated=false)
    private class Source:CustomerDiscoverySource {
        var barCalls=0
        var products:suspend (String?,String?)->SearchBarsResponseDto={q,_->
            SearchBarsResponseDto(q,"none",truncated=false)}
        var bars:suspend (String)->List<BarNameItemDto> = {emptyList()}
        override suspend fun popularProducts(limit:Int):PopularProductsResponseDto=error("unused")
        override suspend fun searchProduct(query:String?,productId:String?,source:String)=products(query,productId)
        override suspend fun searchBarNames(query:String):BarNamesResponseDto {
            barCalls++
            return BarNamesResponseDto(bars(query),false)
        }
    }
    @Test fun combinedSearchPublishesOnlyWhenBothIndependentRequestsSucceed()=runTest(dispatcher) {
        val wait=CompletableDeferred<List<BarNameItemDto>>()
        val source=Source().apply { products={q,_->response(q)};bars={wait.await()} }
        val vm=P18SearchViewModel(source,FakeTelemetry())
        vm.load("글렌",null,"input")
        runCurrent()
        assertEquals(P18SearchState.Loading,vm.state.value)
        assertNull(vm.suggestions.value)
        wait.complete(listOf(bar));advanceUntilIdle()
        assertEquals(listOf(bar),vm.barMatches.value)
        assertEquals(response(),vm.suggestions.value)
        assertTrue(vm.state.value is P18SearchState.Ready)
    }
    @Test fun oneRequestFailureUsesWholeSearchErrorAndRetryReissuesBoth()=runTest(dispatcher) {
        val source=Source().apply {products={q,_->response(q)};bars={error("offline")}}
        val vm=P18SearchViewModel(source,FakeTelemetry())
        vm.load("글렌",null,"input");advanceUntilIdle()
        assertTrue(vm.state.value is P18SearchState.Error)
        assertNull(vm.suggestions.value)
        assertTrue(vm.barMatches.value.isEmpty())
        source.bars={listOf(bar)}
        vm.load("글렌",null,"input",force=true);advanceUntilIdle()
        assertTrue(vm.state.value is P18SearchState.Ready)
        assertEquals(2,source.barCalls)
    }
    @Test fun whiskyFailureIsNotPresentedAsAnEmptyWhiskySection()=runTest(dispatcher) {
        val source=Source().apply { products={_,_->error("whisky offline")};bars={listOf(bar)} }
        val vm=P18SearchViewModel(source,FakeTelemetry())
        vm.load("잔월",null,"input");advanceUntilIdle()
        assertTrue(vm.state.value is P18SearchState.Error)
        assertTrue(vm.barMatches.value.isEmpty())
    }
    @Test fun productFollowUpPreservesQueryBarCandidatesAndDoesNotSearchNullBarName()=runTest(dispatcher) {
        val source=Source().apply { products={q,_->response(q)};bars={listOf(bar)} }
        val vm=P18SearchViewModel(source,FakeTelemetry())
        vm.load("글렌",null,"input");advanceUntilIdle()
        vm.load(null,"p","input");advanceUntilIdle()
        assertEquals(1,source.barCalls)
        assertEquals(listOf(bar),vm.barMatches.value)
        assertEquals("글렌",vm.suggestions.value?.query)
    }
    @Test fun newQueryCannotReuseOldBarCandidates()=runTest(dispatcher) {
        val source=Source().apply {products={q,_->response(q,false)};bars={listOf(bar)}}
        val vm=P18SearchViewModel(source,FakeTelemetry())
        vm.load("잔월",null,"input");advanceUntilIdle()
        source.bars={emptyList()}
        vm.load("없는매장",null,"input")
        assertTrue(vm.barMatches.value.isEmpty())
        advanceUntilIdle()
        assertTrue(vm.barMatches.value.isEmpty())
    }
    @Test fun exactBarSkipRequiresUniqueFullNameAndNoWhiskyCandidates() {
        assertEquals(bar,p18ExactBar(" 잔월 ",listOf(bar),true))
        assertNull(p18ExactBar("잔",listOf(bar),true))
        assertNull(p18ExactBar("잔월",listOf(bar,bar.copy(barId="b2")),true))
        assertNull(p18ExactBar("잔월",listOf(bar),false))
        assertNull(p18ExactBar(null,listOf(bar),true))
    }
    private fun row(id:String,price:Int,soldOut:Boolean)=SearchResultDto(
        id,id,"서울",37.48,126.95,if(soldOut)1 else 100,"p","Glenfiddich 12","Glenfiddich 12",
        listOf(SearchOptionDto("잔",30,price,0)),"2026-11-29T00:00:00Z",soldOut=soldOut)
    @Test fun availableRowsAlwaysPrecedeCheaperCloserAndNewerSoldOutRows() {
        val available=row("available",20000,false)
        val sold=row("sold",10000,true).copy(menuUpdatedAt="2026-11-30T00:00:00Z")
        for(sort in P18Sort.entries)assertEquals(listOf(available,sold),p18Sorted(listOf(sold,available),sort,true))
        assertEquals(listOf(sold),p18Sorted(listOf(sold),P18Sort.PRICE,false))
        assertTrue(p18Sorted(emptyList(),P18Sort.PRICE,false).isEmpty())
    }
    @Test fun customerMenuRetainsSoldOutRowsPricesOptionsAndOriginalOrder() {
        val options=listOf(BarMenuOptionDto("o",null,30,17000,0))
        val item=BarMenuItemDto("entry","item","p","Glenfiddich 12",0,options,soldOut=true)
        val dto=BarMenuResponseDto("bar","Bar","서울",37.48,126.95,null,"board",null,
            listOf(item,item.copy(menuBoardEntryId="e2",soldOut=false)))
        val result=(dto.toBarDetailUiState() as BarDetailUiState.Success).bar
        assertEquals(listOf(true,false),result.items.map{it.soldOut})
        assertEquals(17000,result.items.first().options.single().priceKrw)
        assertEquals(30,result.items.first().options.single().pourMl)
        assertTrue(dto.copy(items=listOf(item)).toBarDetailUiState() is BarDetailUiState.Success)
        assertTrue(dto.copy(items=emptyList()).toBarDetailUiState() is BarDetailUiState.Empty)
    }
    @Test fun replacingQueryCancelsOutstandingBarLookupAndOnlyPublishesNewestPair()=runTest(dispatcher) {
        val old=CompletableDeferred<List<BarNameItemDto>>()
        val newest=bar.copy(barId="newest")
        val source=Source().apply {
            products={q,_->response(q)}
            bars={q->if(q=="old")old.await() else listOf(newest)}
        }
        val vm=P18SearchViewModel(source,FakeTelemetry())
        vm.load("old",null,"input");runCurrent()
        vm.load("new",null,"input");advanceUntilIdle()
        assertEquals("new",vm.suggestions.value?.query)
        assertEquals(listOf(newest),vm.barMatches.value)
        assertTrue(vm.state.value is P18SearchState.Ready)
    }
}
