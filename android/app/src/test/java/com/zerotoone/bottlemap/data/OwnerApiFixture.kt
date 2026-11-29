package com.zerotoone.bottlemap.data

import com.zerotoone.bottlemap.network.*
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation

/** Executes the production repository against a strict in-memory API; unexpected calls fail. */
class OwnerApiFixture {
    data class Call(val method: String, val args: List<Any?>)
    val calls = mutableListOf<Call>()
    val handlers = mutableMapOf<String, (List<Any?>) -> Any?>()
    var token: String? = "test-token"
    var refreshedToken: String? = "refreshed-token"
    var refreshes = 0
    var logouts = 0
    var bars = listOf(OwnedBarDto("bar", "Test bar", "Seoul", 37.0, 127.0,
        status = "active", defaultPourMl = 30))
    var applications = emptyList<OwnerApplicationDto>()
    var menu = BarMenuResponseDto("bar", "Test bar", "Seoul", 37.0, 127.0,
        phone = null, menuBoardId = "board", publishedAt = null, menuVersion = 7,
        items = listOf(BarMenuItemDto("entry", "row", "product", "Whisky", 0,
            brandId = "brand", brandName = "Brand", category = "whisky",
            options = listOf(BarMenuOptionDto("option", null, 30, 12000, 0)))))
    var history = emptyList<MenuImportListItemDto>()
    var job = reviewJob()
    init {
        handlers["getMyBars"] = { MyOwnedBarsDto(bars) }
        handlers["getMyOwnerApplications"] = { MyOwnerApplicationsDto(applications) }
        handlers["getOwnedMenu"] = { menu }
        handlers["getMenuImports"] = { MenuImportListResponseDto(history) }
        handlers["getMenuImport"] = { job }
    }
    val api = Proxy.newProxyInstance(OwnerApi::class.java.classLoader, arrayOf(OwnerApi::class.java)) { _, method, args ->
        val parameters = args.orEmpty().filterNot { it is Continuation<*> }
        calls += Call(method.name, parameters)
        try {
            (handlers[method.name] ?: error("Unexpected owner API call: ${method.name}"))(parameters)
        } catch (error: Throwable) {
            @Suppress("UNCHECKED_CAST")
            val continuation = args!!.last() as Continuation<Any?>
            continuation.resumeWith(Result.failure(error))
            kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
        }
    } as OwnerApi
    val repository = OwnerRepository(api = { api }, accessToken = { token },
        refreshToken = { refreshes++; refreshedToken }, logout = { logouts++ })
    fun callsTo(name: String) = calls.filter { it.method == name }

    companion object {
        fun reviewJob(status: String = "ready_for_review", version: Int? = 2) = MenuImportStatusDto(
            "import", barId = "bar", mode = "partial_update", status = status,
            reviewVersion = version, images = listOf(ReviewImageDto("image", 0,
                "https://example.invalid/menu.jpg", items = listOf(ReviewItemDto(
                    "line", 0, "Whisky 12000", extractedLineType = "product",
                    effectiveLineType = "product", initialResolutionStatus = "exact_match",
                    proposedProductId = "product", extractedProductName = "Whisky",
                    options = listOf(ReviewOptionDto("extracted-option", 0, extractedPourMl = 30,
                        extractedPriceKrw = 12000)), candidates = listOf(ReviewCandidateDto(
                        "product", 0, "Whisky", "brand", "Brand", "whisky", matchMethod = "exact"))
                )))))
    }
}
