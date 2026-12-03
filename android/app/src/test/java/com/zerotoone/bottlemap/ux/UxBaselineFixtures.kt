package com.zerotoone.bottlemap.ux

import com.zerotoone.bottlemap.data.CustomerBarDetailSource
import com.zerotoone.bottlemap.data.CustomerDiscoverySource
import com.zerotoone.bottlemap.data.MapBar
import com.zerotoone.bottlemap.data.MapBarsSource
import com.zerotoone.bottlemap.data.MapBounds
import com.zerotoone.bottlemap.data.NearbyBar
import com.zerotoone.bottlemap.data.NearbyBarsSource
import com.zerotoone.bottlemap.data.NearbyCoordinate
import com.zerotoone.bottlemap.data.NearbyLocationSource
import com.zerotoone.bottlemap.data.owner.MockBar
import com.zerotoone.bottlemap.data.owner.MockBarMenuItem
import com.zerotoone.bottlemap.data.owner.MockBrand
import com.zerotoone.bottlemap.data.owner.MockCatalogProduct
import com.zerotoone.bottlemap.data.owner.MockDiscount
import com.zerotoone.bottlemap.data.owner.MockImportStatus
import com.zerotoone.bottlemap.data.owner.MockMenuImport
import com.zerotoone.bottlemap.data.owner.MockMenuOption
import com.zerotoone.bottlemap.data.owner.MockOwnerSnapshot
import com.zerotoone.bottlemap.network.BarMenuItemDto
import com.zerotoone.bottlemap.network.BarMenuOptionDto
import com.zerotoone.bottlemap.network.BarMenuResponseDto
import com.zerotoone.bottlemap.network.BarNamesResponseDto
import com.zerotoone.bottlemap.network.BarWeeklyHoursDto
import com.zerotoone.bottlemap.network.MatchedProductDto
import com.zerotoone.bottlemap.network.PopularProductDto
import com.zerotoone.bottlemap.network.PopularProductsResponseDto
import com.zerotoone.bottlemap.network.SearchBarsResponseDto
import com.zerotoone.bottlemap.network.SearchOptionDto
import com.zerotoone.bottlemap.network.SearchResultDto
import com.zerotoone.bottlemap.ui.owner.RegistrationReviewValues
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Fixed sample data for the opt-in `base-*` baseline screenshots in [UxV18ScreenshotTest].
 * Not a test class: no network, no random IDs, no wall-clock reads. Every timestamp is a
 * constant so captures are byte-identical from run to run.
 */
internal object UxBaseline {
    /** Pinned "now" for screens that accept a clock: Tuesday 2026-12-01 20:00 Asia/Seoul. */
    val NOW_EPOCH_MS: Long = Instant.parse("2026-12-01T11:00:00Z").toEpochMilli()
    private val MENU_PUBLISHED_EPOCH_MS = Instant.parse("2026-11-28T03:00:00Z").toEpochMilli()

    // Search results / detail
    const val GLENFIDDICH_12 = "p-glenfiddich-12"
    const val LAPHROAIG_10 = "p-laphroaig-10"
    const val DETAIL_BAR_ID = "bar-glen-lounge"

    val popular = listOf(
        PopularProductDto("p-glenfiddich-12", "글렌피딕 12년", "글렌피딕", 12, barCount = 14),
        PopularProductDto("p-macallan-12", "맥캘란 12년 셰리 오크", "맥캘란", 12, barCount = 9),
        PopularProductDto("p-laphroaig-10", "라프로익 10년", "라프로익", 10, barCount = 7),
        PopularProductDto("p-balvenie-12", "발베니 12년 더블우드", "발베니", 12, barCount = 6),
        PopularProductDto("p-hibiki", "히비키 재패니즈 하모니", "히비키", barCount = 3),
    )

    private fun result(
        barId: String, barName: String, address: String, price: Int?, pour: Int? = 30,
        updated: String, soldOut: Boolean = false, label: String? = null,
    ) = SearchResultDto(
        barId = barId, barName = barName, address = address,
        latitude = 37.4812, longitude = 126.9527,
        productId = GLENFIDDICH_12, productDisplayName = "글렌피딕 12년",
        menuDisplayName = "글렌피딕 12년",
        options = price?.let { listOf(SearchOptionDto(label, pour, it, 0)) }.orEmpty(),
        menuUpdatedAt = updated, soldOut = soldOut,
    )

    val glenfiddichResults = SearchBarsResponseDto(
        query = null, matchType = "product",
        matchedProducts = listOf(MatchedProductDto(GLENFIDDICH_12, "글렌피딕 12년", "글렌피딕", 12, resultCount = 6)),
        items = listOf(
            result(DETAIL_BAR_ID, "더 글렌 위스키 라운지 신림본점", "서울 관악구 신림로 330 2층", 17_000,
                updated = "2026-11-28T03:00:00Z"),
            result("bar-sup", "몰트바 숲", "서울 관악구 관악로 158", 15_000, updated = "2026-11-20T03:00:00Z"),
            result("bar-highland", "바 하이랜드", "서울 관악구 봉천로 471", 18_000, updated = "2026-11-25T03:00:00Z"),
            result("bar-bluenote", "위스키 앤 재즈 바 블루노트 서울대입구역점", "서울 관악구 남부순환로 1820 지하 1층",
                22_000, updated = "2026-11-10T03:00:00Z"),
            result("bar-oak", "오크 앤 스모크", "서울 관악구 신림동 1422-5", null, updated = "2026-11-02T03:00:00Z"),
            result("bar-cask", "캐스크 하우스", "서울 관악구 봉천동 862-1", 16_000, updated = "2026-11-27T03:00:00Z",
                soldOut = true),
        ),
        truncated = false,
    )

    val glenfiddichBrand = SearchBarsResponseDto(
        query = "글렌피딕", matchType = "brand",
        matchedProducts = listOf(
            MatchedProductDto(GLENFIDDICH_12, "글렌피딕 12년", "글렌피딕", 12, resultCount = 6),
            MatchedProductDto("p-glenfiddich-15", "글렌피딕 15년 솔레라", "글렌피딕", 15, resultCount = 3),
            MatchedProductDto("p-glenfiddich-18", "글렌피딕 18년", "글렌피딕", 18, resultCount = 2),
            MatchedProductDto("p-glenfiddich-21", "글렌피딕 21년 그란 레세르바 럼 캐스크 피니시", "글렌피딕", 21,
                resultCount = 0),
        ),
        truncated = false,
    )

    private var nextEntry = 0
    private fun item(
        name: String, brand: String?, productId: String?, vararg options: Pair<Int?, Int>,
        category: String = "whisky", kind: String = "whisky", soldOut: Boolean = false,
    ): BarMenuItemDto {
        val n = ++nextEntry
        return BarMenuItemDto(
            menuBoardEntryId = "entry-$n", barMenuItemId = "item-$n", productId = productId,
            displayName = name, sortOrder = n,
            options = options.mapIndexed { i, (pour, price) ->
                BarMenuOptionDto("opt-$n-$i", if (pour == null) "Bottle" else null, pour, price, i)
            },
            productName = name, brandName = brand, category = category, kind = kind, soldOut = soldOut,
        )
    }

    val barDetail: BarMenuResponseDto by lazy {
        nextEntry = 0
        BarMenuResponseDto(
            barId = DETAIL_BAR_ID,
            name = "더 글렌 위스키 라운지 신림본점",
            address = "서울 관악구 신림로 330 2층",
            latitude = 37.4812, longitude = 126.9527,
            phone = "02-871-1234",
            menuBoardId = "board-1",
            publishedAt = "2026-11-28T03:00:00Z",
            description = "싱글몰트 위주로 200여 종을 갖춘 조용한 바입니다. 처음 오신 분께는 취향에 맞춰 추천해 드려요.",
            tags = listOf("싱글몰트", "조용한", "재즈", "혼술"),
            // Empty weekly hours: the detail screen reads ZonedDateTime.now() with no
            // injection point, so only the clock-independent "영업시간 정보 없음" is stable.
            weeklyHours = emptyList(),
            items = listOf(
                item("글렌피딕 12년", "글렌피딕", GLENFIDDICH_12, 30 to 17_000, null to 160_000),
                item("글렌피딕 15년 솔레라", "글렌피딕", "p-glenfiddich-15", 30 to 21_000),
                item("글렌피딕 18년", "글렌피딕", "p-glenfiddich-18", 30 to 32_000, 45 to 46_000),
                item("맥캘란 12년 셰리 오크", "맥캘란", "p-macallan-12", 30 to 24_000, null to 230_000),
                item("맥캘란 18년 셰리 오크 캐스크 2024 릴리즈 한정판", "맥캘란", "p-macallan-18", 30 to 68_000,
                    soldOut = true),
                item("발베니 12년 더블우드", "발베니", "p-balvenie-12", 30 to 22_000),
                item("발베니 14년 캐리비안 캐스크", "발베니", "p-balvenie-14", 30 to 26_000),
                item("아드벡 10년", "아드벡", "p-ardbeg-10", 30 to 19_000),
                item("아드벡 우거다일", "아드벡", "p-ardbeg-uigeadail", 30 to 27_000),
                item("라가불린 16년", "라가불린", "p-lagavulin-16", 30 to 29_000),
                item("라프로익 10년", "라프로익", LAPHROAIG_10, 30 to 18_000, 50 to 28_000),
                item("탈리스커 10년", "탈리스커", "p-talisker-10", 30 to 18_000),
                item("히비키 재패니즈 하모니", "히비키", "p-hibiki", 30 to 35_000),
                item("야마자키 12년", "야마자키", "p-yamazaki-12", 30 to 48_000),
                item("하이볼", null, null, null to 12_000, category = "cocktail", kind = "other"),
                item("갓파더", null, null, null to 16_000, category = "cocktail", kind = "other"),
                item("치즈 플래터", null, null, null to 22_000, category = "snack", kind = "other"),
            ),
        )
    }

    // ---- Extra captures (`extra-*.png`, stage 2). The base fixtures above stay unchanged. ----

    private val SEOUL: ZoneId = ZoneId.of("Asia/Seoul")
    /** Pinned clocks for the bar-detail opening status, all on Tuesday 2026-12-01 in Seoul. */
    val TUE_2000: ZonedDateTime = ZonedDateTime.ofInstant(Instant.ofEpochMilli(NOW_EPOCH_MS), SEOUL)
    val TUE_1500: ZonedDateTime = ZonedDateTime.of(2026, 12, 1, 15, 0, 0, 0, SEOUL)
    val TUE_0300: ZonedDateTime = ZonedDateTime.of(2026, 12, 1, 3, 0, 0, 0, SEOUL)

    /** Mon-Sat 18:00 to 02:00 (overnight), Sunday closed. */
    private val nightlyHours = (1..6).map { BarWeeklyHoursDto(it, false, "18:00", "02:00") } +
        BarWeeklyHoursDto(7, true)
    /** Tuesday and Sunday closed, other days 19:00 to 02:00. */
    private val tuesdayOffHours = (1..7).map { day ->
        if (day == 2 || day == 7) BarWeeklyHoursDto(day, true)
        else BarWeeklyHoursDto(day, false, "19:00", "02:00")
    }
    /** At [TUE_2000] open ("익일 02:00 종료"), at [TUE_1500] "오늘 18:00 오픈". */
    val barDetailNightly: BarMenuResponseDto by lazy { barDetail.copy(weeklyHours = nightlyHours) }
    /** At [TUE_0300] Monday's overnight session has ended and Tuesday is off: "내일 19:00 오픈". */
    val barDetailTuesdayOff: BarMenuResponseDto by lazy { barDetail.copy(weeklyHours = tuesdayOffHours) }

    /** #246: a popular whisky with a very long name in first place. */
    val popularLongName = listOf(
        PopularProductDto("p-glendronach-21", "글렌드로낙 21년 팔리아먼트 올로로소 앤 페드로 히메네스 셰리 캐스크",
            "글렌드로낙", 21, barCount = 11),
    ) + popular

    // Map / nearby lists
    val gwanakBounds = MapBounds(37.470, 126.940, 37.490, 126.960)
    val origin = NearbyCoordinate(37.4812, 126.9527)
    val mapBars = listOf(
        MapBar(DETAIL_BAR_ID, "더 글렌 위스키 라운지 신림본점", "서울 관악구 신림로 330 2층",
            NearbyCoordinate(37.4842, 126.9297), "2026-11-28T03:00:00Z"),
        MapBar("bar-sup", "몰트바 숲", "서울 관악구 관악로 158",
            NearbyCoordinate(37.4790, 126.9520), "2026-11-20T03:00:00Z"),
        MapBar("bar-highland", "바 하이랜드", "서울 관악구 봉천로 471",
            NearbyCoordinate(37.4826, 126.9415), "2026-11-25T03:00:00Z"),
        MapBar("bar-bluenote", "위스키 앤 재즈 바 블루노트 서울대입구역점", "서울 관악구 남부순환로 1820 지하 1층",
            NearbyCoordinate(37.4810, 126.9528), "2026-11-10T03:00:00Z"),
        MapBar("bar-cask", "캐스크 하우스", "서울 관악구 봉천동 862-1",
            NearbyCoordinate(37.4775, 126.9580), "2026-11-27T03:00:00Z"),
    )
    val mapTags = mapOf(
        DETAIL_BAR_ID to listOf("싱글몰트", "조용한"),
        "bar-sup" to listOf("칵테일"),
        "bar-bluenote" to listOf("재즈", "라이브"),
    )

    // Owner
    private val ownerBrands = listOf(
        MockBrand("b-glenfiddich", "글렌피딕"), MockBrand("b-macallan", "맥캘란"),
        MockBrand("b-laphroaig", "라프로익"), MockBrand("b-balvenie", "발베니"),
    )
    private val ownerProducts = listOf(
        MockCatalogProduct("p-glenfiddich-12", "b-glenfiddich", "글렌피딕 12년", ageYears = 12),
        MockCatalogProduct("p-glenfiddich-18", "b-glenfiddich", "글렌피딕 18년", ageYears = 18),
        MockCatalogProduct("p-macallan-12", "b-macallan", "맥캘란 12년 셰리 오크", ageYears = 12),
        MockCatalogProduct("p-macallan-18", "b-macallan", "맥캘란 18년 셰리 오크 캐스크 2024 릴리즈 한정판",
            ageYears = 18),
        MockCatalogProduct("p-laphroaig-10", "b-laphroaig", "라프로익 10년", ageYears = 10),
        MockCatalogProduct("p-balvenie-14", "b-balvenie", "발베니 14년 캐리비안 캐스크", ageYears = 14),
        MockCatalogProduct("local-highball", "b-local", "하이볼", category = "cocktail", catalogMatched = false),
        MockCatalogProduct("local-cheese", "b-local", "치즈 플래터", category = "snack", catalogMatched = false),
    )
    private fun menu(id: String, product: String, vararg options: MockMenuOption, soldOut: Boolean = false) =
        MockBarMenuItem(id, DETAIL_BAR_ID, product, options.toList(), soldOut = soldOut)
    private val ownerMenu = listOf(
        menu("m-1", "p-glenfiddich-12", MockMenuOption("o-1a", pourMl = 30, priceKrw = 17_000),
            MockMenuOption("o-1b", label = "Bottle", priceKrw = 160_000)),
        menu("m-2", "p-glenfiddich-18", MockMenuOption("o-2a", pourMl = 30, priceKrw = 32_000)),
        menu("m-3", "p-macallan-12", MockMenuOption("o-3a", pourMl = 30, priceKrw = 24_000,
            // Active at the pinned NOW_EPOCH_MS only.
            discount = MockDiscount(20_000, Instant.parse("2026-11-24T15:00:00Z").toEpochMilli(),
                Instant.parse("2026-12-31T15:00:00Z").toEpochMilli()))),
        menu("m-4", "p-macallan-18", MockMenuOption("o-4a", pourMl = 30, priceKrw = 68_000), soldOut = true),
        menu("m-5", "p-laphroaig-10", MockMenuOption("o-5a", pourMl = 30, priceKrw = 18_000),
            MockMenuOption("o-5b", pourMl = 50, priceKrw = 28_000)),
        menu("m-6", "p-balvenie-14", MockMenuOption("o-6a", pourMl = 30, priceKrw = 26_000)),
        menu("m-7", "local-highball", MockMenuOption("o-7a", priceKrw = 12_000)),
        menu("m-8", "local-cheese", MockMenuOption("o-8a", priceKrw = 22_000)),
    )
    private val ownerBar = MockBar(
        barId = DETAIL_BAR_ID, name = "더 글렌 위스키 라운지 신림본점",
        address = "서울 관악구 신림로 330 2층", phone = "02-871-1234",
        description = "싱글몰트 위주로 200여 종을 갖춘 조용한 바입니다.",
        tags = listOf("싱글몰트", "조용한"),
    )

    /**
     * Owner home reads the wall clock (rememberOwnerNow, no injection point): menu
     * "N일 경과" and the freshness gauge depend on it. Leave both menu timestamps null
     * and add no operating exception so only clock-independent text is shown.
     */
    val ownerHomeSnapshot = MockOwnerSnapshot(
        bars = listOf(ownerBar), selectedBarId = DETAIL_BAR_ID,
        brands = ownerBrands, products = ownerProducts, menuItems = ownerMenu,
        imports = listOf(MockMenuImport("import-1", DETAIL_BAR_ID, MockImportStatus.READY_FOR_REVIEW, 1,
            emptyList(), imageCount = 2, completedImages = 2)),
    )

    /** Menu management takes nowEpochMs, so a fixed publish date and discount are safe. */
    val ownerMenuSnapshot = MockOwnerSnapshot(
        bars = listOf(ownerBar.copy(lastMenuPublishedAtEpochMs = MENU_PUBLISHED_EPOCH_MS)),
        selectedBarId = DETAIL_BAR_ID,
        brands = ownerBrands, products = ownerProducts, menuItems = ownerMenu,
    )

    val registrationReview = RegistrationReviewValues(
        number = "123-45-67890", representative = "김바텐", openingDate = "2024.03.15",
        name = "더 글렌 위스키 라운지 신림본점", representativePhotoCount = 3,
        address = "서울 관악구 신림로 330 2층", phone = "02-871-1234",
        menuPhotoCount = 2, contact = "010-1234-5678",
    )
}

internal class BaselineDiscoverySource : CustomerDiscoverySource {
    override suspend fun searchBarNames(query: String) = BarNamesResponseDto(emptyList(), false)
    override suspend fun popularProducts(limit: Int) = PopularProductsResponseDto(UxBaseline.popular.take(limit))
    override suspend fun searchProduct(query: String?, productId: String?, source: String): SearchBarsResponseDto =
        when {
            productId == UxBaseline.GLENFIDDICH_12 -> UxBaseline.glenfiddichResults
            query == "글렌피딕" -> UxBaseline.glenfiddichBrand
            else -> SearchBarsResponseDto(query, "none", truncated = false)
        }
}

internal class BaselineBarDetailSource(
    private val detail: () -> BarMenuResponseDto = { UxBaseline.barDetail },
) : CustomerBarDetailSource {
    override suspend fun getPublishedBarMenu(barId: String) = detail()
}

/** Same as [BaselineDiscoverySource] with [UxBaseline.popularLongName] as the popular list. */
internal class LongPopularDiscoverySource : CustomerDiscoverySource by BaselineDiscoverySource() {
    override suspend fun popularProducts(limit: Int) = PopularProductsResponseDto(UxBaseline.popularLongName.take(limit))
}

internal class BaselineMapBarsSource : MapBarsSource {
    override suspend fun listMapBars(bounds: MapBounds) = UxBaseline.mapBars
}

internal class BaselineLocationSource : NearbyLocationSource {
    override suspend fun currentLocation() = UxBaseline.origin
}

internal class BaselineNearbyBarsSource : NearbyBarsSource {
    override suspend fun listNearbyBars(origin: NearbyCoordinate): List<NearbyBar> =
        UxBaseline.mapBars.take(3).mapIndexed { i, bar ->
            NearbyBar(bar.barId, bar.name, bar.address, bar.location, 120.0 + i * 230, bar.menuUpdatedAt)
        }
}
