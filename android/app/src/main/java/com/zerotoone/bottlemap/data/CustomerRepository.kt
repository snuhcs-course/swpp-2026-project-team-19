package com.zerotoone.bottlemap.data

import com.zerotoone.bottlemap.network.ApiClient
import com.zerotoone.bottlemap.network.BottleMapApi
import com.zerotoone.bottlemap.network.BarMenuResponseDto
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.network.SearchBarsResponseDto
import com.zerotoone.bottlemap.network.PopularProductsResponseDto

/** Existing network implementation behind a minimal test seam; not a new architecture. */
interface CustomerSearchSource {
    suspend fun searchBars(query: String): SearchBarsResponseDto
}

interface CustomerBarDetailSource {
    suspend fun getPublishedBarMenu(barId: String): BarMenuResponseDto
}

/**
 * P18 discovery network seam: preserves the public API contract while keeping
 * Retrofit out of UI ViewModels. Small fakes can implement this in local tests.
 */
interface CustomerDiscoverySource {
    // Empty default keeps existing isolated product fakes source-compatible. Live overrides it.
    suspend fun searchBarNames(query:String):com.zerotoone.bottlemap.network.BarNamesResponseDto =
        com.zerotoone.bottlemap.network.BarNamesResponseDto(emptyList(),false)

    suspend fun popularProducts(limit:Int = 10):PopularProductsResponseDto
    suspend fun searchProduct(
        query:String?,productId:String?,source:String,
    ):SearchBarsResponseDto
}

class CustomerRepository(
    private val api: BottleMapApi = ApiClient.api,
) : CustomerSearchSource, CustomerBarDetailSource, CustomerDiscoverySource {
    override suspend fun searchBarNames(query:String) = ApiClient.call {
        api.searchBarNames(query=query,limit=50)
    }

    override suspend fun popularProducts(limit:Int):PopularProductsResponseDto =
        ApiClient.call { api.popularProducts(limit=limit) }

    override suspend fun searchProduct(
        query:String?,productId:String?,source:String,
    ):SearchBarsResponseDto = ApiClient.call {
        api.searchProductP18(
            query=query?.takeIf(String::isNotBlank),
            productId=productId?.takeIf(String::isNotBlank),
            source=source,
            // Contract §3.10 allows up to 100. Cover 51+ rows while MVP has ~20.
            limit=100,
        )
    }

    override suspend fun getPublishedBarMenu(barId: String): BarMenuResponseDto {
        val auth = AppAuth.gateway
        val token = auth.currentAccessTokenOrNull()
        // Public guest request: no credentials. Signed-in request: optional JWT.
        if (token == null) return ApiClient.call {
            api.getPublishedBarMenu(barId)
        }
        return try {
            ApiClient.call { api.getPublishedBarMenu(barId, "Bearer $token") }
        } catch (error: BottleMapApiException) {
            if (error.code != "UNAUTHENTICATED") throw error
            val newToken = auth.refreshAccessTokenAfter401(token)
            // If refresh fails, fall back to guest WITHOUT the stale token.
            try {
                ApiClient.call {
                    api.getPublishedBarMenu(
                        barId,
                        newToken?.let { "Bearer $it" },
                    )
                }
            } catch (retryError: BottleMapApiException) {
                if (retryError.code != "UNAUTHENTICATED" || newToken == null) throw retryError
                // A second 401 is not retryable. Drop the stale signed-in
                // session and show the same public bar as a Guest.
                auth.logout()
                ApiClient.call { api.getPublishedBarMenu(barId) }
            }
        }
    }

    override suspend fun searchBars(query: String): SearchBarsResponseDto =
        ApiClient.call {
            // Public guest endpoint: do not attach owner/session credentials.
            api.searchBars(query = query)
        }
}
