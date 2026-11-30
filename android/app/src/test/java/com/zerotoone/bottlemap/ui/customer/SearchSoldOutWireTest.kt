package com.zerotoone.bottlemap.ui.customer

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.zerotoone.bottlemap.network.BottleMapApi
import kotlinx.coroutines.test.runTest
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class SearchSoldOutWireTest {
    @Test fun customerMenuAlwaysOptsIntoSoldOutForGuestAndAuthenticatedRequests()=runTest {
        val requests=mutableListOf<Request>()
        val client=OkHttpClient.Builder().addInterceptor { chain ->
            requests+=chain.request()
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body("""{"barId":"bar","name":"Bar","address":"Seoul","latitude":37.48,"longitude":126.95,
                    "phone":null,"menuBoardId":null,"publishedAt":null,"items":[]}""".toResponseBody("application/json".toMediaType())).build()
        }.build()
        val api=Retrofit.Builder().baseUrl("https://example.invalid/").client(client)
            .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()))
            .build().create(BottleMapApi::class.java)
        api.getPublishedBarMenu("bar")
        api.getPublishedBarMenu("bar","Bearer fixture")
        assertEquals(2,requests.size)
        requests.forEach { assertEquals("true",it.url.queryParameter("includeSoldOut")) }
        assertNull(requests[0].header("Authorization"))
        assertEquals("Bearer fixture",requests[1].header("Authorization"))
    }
    @Test fun realRetrofitQueryOptsIntoSoldOutAndDecodesItsFlagWithoutCoordinatesOrAuth()=runTest {
        val requests=mutableListOf<Request>()
        // An application interceptor terminates every call in memory; no DNS or server access.
        val client=OkHttpClient.Builder().addInterceptor { chain ->
            requests+=chain.request()
            val json="""{"query":null,"matchType":"product","matchedProducts":[],"truncated":false,
                "items":[{"barId":"bar","barName":"Bar","address":"Seoul","latitude":37.48,
                "longitude":126.95,"productId":"p","productDisplayName":"Glenfiddich 12",
                "menuDisplayName":"Glenfiddich 12","menuUpdatedAt":"2026-11-29T00:00:00Z",
                "options":[],"soldOut":true}]}"""
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
                .code(200).message("OK").body(json.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val moshi=Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
        val api=Retrofit.Builder().baseUrl("https://example.invalid/").client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi)).build().create(BottleMapApi::class.java)
        assertTrue(api.searchProductP18(query="글렌").items.single().soldOut)
        api.searchProductP18(productId="p")
        for(request in requests) {
            assertEquals("true",request.url.queryParameter("includeSoldOut"))
            assertNull(request.url.queryParameter("lat"))
            assertNull(request.url.queryParameter("lng"))
            assertNull(request.header("Authorization"))
        }
        assertEquals("글렌",requests[0].url.queryParameter("query"))
        assertEquals("p",requests[1].url.queryParameter("productId"))
    }
}
