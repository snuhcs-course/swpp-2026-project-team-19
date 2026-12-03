package com.zerotoone.bottlemap.telemetry

import org.junit.Assert.*
import org.junit.Test

class TelemetryTest {
    @Test fun consentAndBuildPermissionBothGateEventsAndScreen() {
        val fake = FakeTelemetry()
        val gate = ConsentTelemetry(fake, true)
        gate.setScreen(ScreenRoute.DETAIL)
        gate.log(TelemetryEvent.ReportProblemOpened)
        assertTrue(fake.events.isEmpty()); assertTrue(fake.screens.isEmpty())
        gate.setEnabled(true)
        gate.log(TelemetryEvent.ReportProblemOpened)
        assertEquals(listOf(TelemetryEvent.ReportProblemOpened), fake.events)
        assertEquals(listOf(ScreenRoute.DETAIL), fake.screens)
        gate.setEnabled(false)
        gate.log(TelemetryEvent.ReportProblemOpened)
        assertEquals(1, fake.events.size)
        val disabledBuild = ConsentTelemetry(fake, false)
        disabledBuild.setEnabled(true)
        disabledBuild.log(TelemetryEvent.ReportProblemOpened)
        assertEquals(1, fake.events.size)
        assertEquals(listOf(true, false, false), fake.enabledChanges)
    }
    @Test fun endpointAllowlistDropsEveryArgumentAndQueryEvenForNonUuidInput() {
        assertEquals(ApiEndpoint.API_BARS_ID_MENU,
            ApiEndpoint.fromPath("/api/bars/private@example.invalid/menu?lat=37&query=secret"))
        assertEquals("/api/bars/{id}/menu", ApiEndpoint.API_BARS_ID_MENU.template)
        assertEquals(ApiEndpoint.API_MENU_IMPORTS_ID_REVIEW_DRAFT,
            ApiEndpoint.fromPath("/api/menu-imports/123/review-draft"))
        assertEquals(ApiEndpoint.API_BARS_ID_PHOTOS_ORDER, ApiEndpoint.fromPath("/api/bars/123/photos/order"))
        assertEquals(ApiEndpoint.UNKNOWN, ApiEndpoint.fromPath("/private@example.invalid"))
        assertEquals(ApiEndpoint.UNKNOWN, ApiEndpoint.fromPath("/api/bars//menu"))
        assertEquals(ErrorCode.UNKNOWN, ErrorCode.from("private@example.invalid"))
        assertEquals(HttpStatus.NO_RESPONSE, HttpStatus.from(0))
        assertEquals(HttpStatus.OTHER, HttpStatus.from(418))
        assertEquals(ScreenRoute.DETAIL, ScreenRoute.fromTemplate("customer/bar/{barId}"))
        assertFalse(ScreenRoute.fromTemplate("untrusted/private@example.invalid").template.contains("@"))
    }
    @Test fun searchTimingBoundariesAndOtherSourcesHaveNoSearchDuration() {
        assertEquals(SearchTime.UNDER_30, SearchTime.fromMillis(29_999))
        assertEquals(SearchTime.FROM_30_TO_60, SearchTime.fromMillis(30_000))
        assertEquals(SearchTime.FROM_60_TO_180, SearchTime.fromMillis(60_000))
        assertEquals(SearchTime.FROM_180, SearchTime.fromMillis(180_000))
        var now = 100L
        val journey = DiscoveryJourney { now }
        journey.searched(); now += 60_000
        assertEquals(TelemetryEvent.BarDetailOpened(DetailSource.SEARCH, SearchTime.FROM_60_TO_180), journey.detailOpened())
        journey.searched()
        journey.fromMap(); assertNull(journey.detailOpened().secondsSinceSearch)
        journey.openingPopular(); assertNull(journey.detailOpened().secondsSinceSearch)
        assertNull(DiscoveryJourney { now }.detailOpened().secondsSinceSearch)
    }
    @Test fun searchEpisodeKeepsItsFirstSearchTimeAndEndsAtTheFirstBarFromASearch() {
        var now = 0L
        val journey = DiscoveryJourney { now }
        assertTrue(journey.searched(startedAt = 0))
        now = 50_000; assertFalse(journey.searched(startedAt = 50_000))
        // Bars from the map, nearby or popular leave the episode open.
        journey.fromMap(nearby = true); assertNull(journey.detailOpened().secondsSinceSearch)
        journey.openingPopular(); assertNull(journey.detailOpened().secondsSinceSearch)
        now = 70_000; journey.openingSearchResult()
        assertEquals(SearchTime.FROM_60_TO_180, journey.detailOpened().secondsSinceSearch)
        // Comparing more bars from the same results is not timed again.
        journey.openingSearchResult()
        assertEquals(TelemetryEvent.BarDetailOpened(DetailSource.SEARCH, null), journey.detailOpened())
        assertTrue(journey.searched(startedAt = 80_000))
        now = 85_000; assertEquals(SearchTime.UNDER_30, journey.detailOpened().secondsSinceSearch)
    }
    @Test fun barFromABarNameResultNeitherEndsTheEpisodeNorCarriesItsTime() {
        var now = 0L
        val journey = DiscoveryJourney { now }
        assertTrue(journey.searched(startedAt = 0))
        now = 40_000; journey.openingBarNameResult()
        assertEquals(TelemetryEvent.BarDetailOpened(DetailSource.SEARCH, null), journey.detailOpened())
        // The whisky search's episode is still open, so its first bar is timed from the first search.
        now = 70_000; journey.openingSearchResult()
        assertEquals(SearchTime.FROM_60_TO_180, journey.detailOpened().secondsSinceSearch)
        // A later whisky search after a bar-name bar is timed again.
        assertTrue(journey.searched(startedAt = 80_000)); journey.openingBarNameResult(); journey.detailOpened()
        assertFalse(journey.searched(startedAt = 90_000))
        now = 100_000; assertEquals(SearchTime.UNDER_30, journey.detailOpened().secondsSinceSearch)
    }
    @Test fun thirtyMinutesInTheBackgroundEndTheEpisodeAndSleepCountsTowardItsTime() {
        var now = 0L
        val journey = DiscoveryJourney { now }
        journey.foregrounded(realtime = 5)
        journey.searched(startedAt = 0)
        journey.backgrounded(realtime = 1_000_000)
        now = 10_000; journey.foregrounded(realtime = 1_000_000 + DiscoveryJourney.EPISODE_BACKGROUND_LIMIT_MS)
        assertNull(journey.detailOpened().secondsSinceSearch)
        assertTrue(journey.searched(startedAt = 10_000))

        // 29 minutes away, of which the monotonic clock saw only 10 s because the phone slept.
        journey.backgrounded(realtime = 0)
        now = 20_000; journey.foregrounded(realtime = 29 * 60_000L)
        assertFalse(journey.searched(startedAt = 20_000))
        assertEquals(SearchTime.FROM_180, journey.detailOpened().secondsSinceSearch)

        // A short background with no sleep does not change the time.
        assertTrue(journey.searched(startedAt = 20_000))
        journey.backgrounded(realtime = 0); now = 30_000; journey.foregrounded(realtime = 10_000)
        assertEquals(SearchTime.UNDER_30, journey.detailOpened().secondsSinceSearch)
    }
    @Test fun searchResultSeparatesSoldOutOnlyNoBarAndUnknownProducts() {
        fun product(count: Int) = com.zerotoone.bottlemap.network.MatchedProductDto("p", "name", "brand", resultCount = count)
        fun row(soldOut: Boolean) = com.zerotoone.bottlemap.network.SearchResultDto("bar", "bar", "address", 37.5, 127.0,
            productId = "p", productDisplayName = "name", menuDisplayName = "name", menuUpdatedAt = "2026-12-01T00:00:00Z", soldOut = soldOut)
        fun response(type: String, products: List<com.zerotoone.bottlemap.network.MatchedProductDto>,
                     rows: List<com.zerotoone.bottlemap.network.SearchResultDto> = emptyList()) =
            com.zerotoone.bottlemap.network.SearchBarsResponseDto("q", type, products, rows, truncated = false)
        assertEquals(SearchResult.FOUND, SearchResult.of(response("alias_exact", listOf(product(1)), listOf(row(false), row(true)))))
        // A brand is found when any product has a selling bar, even if the rows were cut by the limit.
        assertEquals(SearchResult.FOUND, SearchResult.of(response("brand", listOf(product(0), product(2)))))
        assertEquals(SearchResult.SOLD_OUT_ONLY, SearchResult.of(response("brand", listOf(product(0), product(0)), listOf(row(true)))))
        assertEquals(SearchResult.NO_BAR, SearchResult.of(response("partial", listOf(product(0)))))
        assertEquals(SearchResult.NO_PRODUCT, SearchResult.of(response("none", emptyList())))
    }
    @Test fun reviewTimeAndCountBucketsHonorBoundaries() {
        assertEquals(listOf(ReviewTime.UNDER_3, ReviewTime.FROM_3_TO_10, ReviewTime.FROM_10_TO_30, ReviewTime.FROM_30),
            listOf(179_999L,180_000L,600_000L,1_800_000L).map(ReviewTime::fromMillis))
        assertEquals(listOf(PhotoCount.ONE,PhotoCount.TWO_TO_FIVE,PhotoCount.TWO_TO_FIVE,PhotoCount.SIX_PLUS),
            listOf(1,2,5,6).map(PhotoCount::from))
        assertEquals(listOf(CheckCount.ZERO,CheckCount.ONE_TO_FIVE,CheckCount.ONE_TO_FIVE,CheckCount.SIX_PLUS),
            listOf(0,1,5,6).map(CheckCount::from))
    }
    @Test fun payloadHasOnlyDocumentedKeysAndNoDurationsForNonSearchDetails() {
        assertEquals(mapOf("kind" to "brand", "result" to "sold_out_only", "starts_episode" to "true"),
            TelemetryEvent.SearchCompleted(SearchKind.BRAND, SearchResult.SOLD_OUT_ONLY, true).payload().parameters)
        assertEquals(mapOf("source" to "map"),
            TelemetryEvent.BarDetailOpened(DetailSource.MAP, SearchTime.UNDER_30).payload().parameters)
        assertEquals(mapOf("needed_check" to "1-5", "minutes" to "3-10"),
            TelemetryEvent.MenuPublished(CheckCount.ONE_TO_FIVE, ReviewTime.FROM_3_TO_10).payload().parameters)
        val error = TelemetryEvent.ApiError(ApiEndpoint.API_BARS_ID_MENU, HttpStatus.CONFLICT, ErrorCode.MENU_OUTDATED).payload()
        assertEquals("api_error", error.name)
        assertEquals(setOf("endpoint","http_status","code"), error.parameters.keys)
        assertEquals(409L, error.parameters["http_status"])
    }
    @Test fun terminalExtractionErrorsRetainTheirContractCode() {
        assertEquals(ErrorCode.IMAGE_EXTRACTION_FAILED, ErrorCode.from("IMAGE_EXTRACTION_FAILED"))
        assertEquals(ErrorCode.PROCESSING_FAILED, ErrorCode.from("PROCESSING_FAILED"))
        assertEquals(ErrorCode.UNKNOWN, ErrorCode.from("private server message"))
    }
    @Test fun noopAcceptsEveryOperationWithoutConfiguration() {
        NoOpTelemetry.setEnabled(true)
        NoOpTelemetry.setScreen(ScreenRoute.ACCOUNT)
        NoOpTelemetry.log(TelemetryEvent.ReportProblemOpened)
        NoOpTelemetry.setEnabled(false)
    }
}
