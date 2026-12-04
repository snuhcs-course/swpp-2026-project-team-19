package com.zerotoone.bottlemap.telemetry

interface Telemetry {
    fun log(event: TelemetryEvent)
    fun setEnabled(enabled: Boolean)
    fun setScreen(route: ScreenRoute)
}

object NoOpTelemetry : Telemetry {
    override fun log(event: TelemetryEvent) = Unit
    override fun setEnabled(enabled: Boolean) = Unit
    override fun setScreen(route: ScreenRoute) = Unit
}

object AppTelemetry {
    @Volatile var current: Telemetry = NoOpTelemetry
}

/** Only enum/Boolean/bucket values can cross the collection boundary. */
sealed interface TelemetryEvent {
    data class SearchCompleted(val kind: SearchKind, val result: SearchResult, val startsEpisode: Boolean) : TelemetryEvent
    data class BarDetailOpened(val source: DetailSource, val secondsSinceSearch: SearchTime? = null) : TelemetryEvent
    data class MenuImportStarted(val source: ImportSource, val photos: PhotoCount) : TelemetryEvent
    data class MenuImportFailed(val stage: ImportStage, val errorCode: ErrorCode) : TelemetryEvent
    data object MenuReviewOpened : TelemetryEvent
    data class MenuPublished(val neededCheck: CheckCount, val minutes: ReviewTime) : TelemetryEvent
    data class MenuPublishFailed(val errorCode: ErrorCode) : TelemetryEvent
    data class OwnerApplicationStarted(val type: ApplicationType) : TelemetryEvent
    data class OwnerApplicationSubmitted(val type: ApplicationType) : TelemetryEvent
    data class OwnerApplicationFailed(val errorCode: ErrorCode) : TelemetryEvent
    data class NearbyOpened(val permission: Permission) : TelemetryEvent
    data class SignInResult(val entry: SignInEntry, val result: SignInStatus) : TelemetryEvent
    data object ReportProblemOpened : TelemetryEvent
    data class ApiError(val endpoint: ApiEndpoint, val httpStatus: HttpStatus, val code: ErrorCode) : TelemetryEvent
}

enum class SearchKind { PRODUCT, BRAND, BAR_NAME }

/** Beta plan 4.2: why a product or brand search did or did not find a bar. */
enum class SearchResult { FOUND, SOLD_OUT_ONLY, NO_BAR, NO_PRODUCT;
    companion object {
        /**
         * Spec 3.10: `resultCount` counts only bars selling the product, and sold-out rows come only
         * with `includeSoldOut = true`. A brand is found when any of its products has a selling bar.
         * No matched product (`matchType = none`) means the whisky is not in the catalogue.
         */
        fun of(response: com.zerotoone.bottlemap.network.SearchBarsResponseDto) = when {
            response.matchedProducts.any { it.resultCount > 0 } || response.items.any { !it.soldOut } -> FOUND
            response.items.any { it.soldOut } -> SOLD_OUT_ONLY
            response.matchedProducts.isEmpty() -> NO_PRODUCT
            else -> NO_BAR
        }
    }
}
enum class DetailSource { SEARCH, NEARBY, MAP, POPULAR }
enum class ImportSource { CAMERA, GALLERY, PDF }
enum class ImportStage { UPLOAD, EXTRACTION }
enum class ApplicationType { CLAIM, NEW }
enum class Permission { GRANTED, DENIED }
enum class SignInEntry { WELCOME, ACCOUNT }
enum class SignInStatus { SUCCESS, CANCEL, ERROR }
enum class SearchTime { UNDER_30, FROM_30_TO_60, FROM_60_TO_180, FROM_180;
    companion object { fun fromMillis(ms: Long) = when {
        ms < 30_000 -> UNDER_30; ms < 60_000 -> FROM_30_TO_60
        ms < 180_000 -> FROM_60_TO_180; else -> FROM_180
    } }
}
enum class ReviewTime { UNDER_3, FROM_3_TO_10, FROM_10_TO_30, FROM_30;
    companion object { fun fromMillis(ms: Long) = when {
        ms < 180_000 -> UNDER_3; ms < 600_000 -> FROM_3_TO_10
        ms < 1_800_000 -> FROM_10_TO_30; else -> FROM_30
    } }
}
enum class PhotoCount { ONE, TWO_TO_FIVE, SIX_PLUS;
    companion object { fun from(count: Int) = when { count <= 1 -> ONE; count <= 5 -> TWO_TO_FIVE; else -> SIX_PLUS } }
}
enum class CheckCount { ZERO, ONE_TO_FIVE, SIX_PLUS;
    companion object { fun from(count: Int) = when { count <= 0 -> ZERO; count <= 5 -> ONE_TO_FIVE; else -> SIX_PLUS } }
}

/** Unknown server prose or codes are never copied into telemetry. */
enum class ErrorCode {
    NETWORK_ERROR, UNAUTHENTICATED, FORBIDDEN, VALIDATION_FAILED, NOT_FOUND,
    SERVICE_UNAVAILABLE, MENU_OUTDATED, REVIEW_OUTDATED, BAR_NOT_FOUND,
    PRODUCT_NOT_FOUND, IMPORT_NOT_READY, IMPORT_ALREADY_APPLIED, IMPORT_FAILED,
    EXTRACTION_FAILED, IMAGE_EXTRACTION_FAILED, PROCESSING_FAILED, UPLOAD_FAILED, RATE_LIMITED, FILE_TOO_LARGE,
    UNSUPPORTED_MEDIA_TYPE, BUSINESS_VERIFICATION_FAILED, APPLICATION_ALREADY_PENDING,
    ACTIVE_IMPORT_EXISTS,
    BAR_OWNER_EXISTS,
    BAR_OWNER_NOT_FOUND,
    BUSINESS_NUMBER_UNREADABLE,
    BUSINESS_VERIFICATION_UNAVAILABLE,
    DUPLICATE_BRAND_FOUND,
    DUPLICATE_PRODUCT_FOUND,
    IDEMPOTENCY_KEY_REUSED,
    INVALID_APPLICATION_STATE,
    INVALID_APPLICATION_TYPE,
    INVALID_CHECK_STATE,
    INVALID_IMPORT_STATE,
    INVALID_REQUEST,
    MENU_IMPORT_NOT_FOUND,
    MENU_ITEM_CHECK_NOT_FOUND,
    MENU_ITEM_EXISTS,
    MENU_ITEM_NOT_FOUND,
    METHOD_NOT_ALLOWED,
    NO_PUBLISHED_MENU,
    OCR_UNAVAILABLE,
    OWNER_APPLICATION_EXISTS,
    OWNER_APPLICATION_NOT_FOUND,
    PHOTOS_OUTDATED,
    PHOTO_EXISTS,
    PHOTO_LIMIT_REACHED,
    PHOTO_NOT_FOUND,
    REVIEW_DRAFT_OUTDATED,
    REVIEW_DRAFT_TOO_LARGE,
    TEMPORARY_WRITE_CONFLICT,
    UNSUPPORTED_IMAGE_TYPE,
    UPLOAD_TOO_LARGE,
    USER_NOT_FOUND,
    INTERNAL_ERROR, UNKNOWN;
    companion object {
        fun from(raw: String?) = entries.firstOrNull { it.name == raw } ?: UNKNOWN
        fun from(error: Throwable) = when (error) {
            is com.zerotoone.bottlemap.network.BottleMapApiException -> from(error.code)
            is java.io.IOException -> NETWORK_ERROR
            else -> UNKNOWN
        }
    }
}

enum class HttpStatus(val value: Long) {
    NO_RESPONSE(0), BAD_REQUEST(400), UNAUTHORIZED(401), FORBIDDEN(403), NOT_FOUND(404), METHOD_NOT_ALLOWED(405),
    TIMEOUT(408), CONFLICT(409), TOO_LARGE(413), MEDIA_TYPE(415), VALIDATION(422),
    RATE_LIMIT(429), SERVER_ERROR(500), BAD_GATEWAY(502), UNAVAILABLE(503), GATEWAY_TIMEOUT(504), OTHER(-1);
    companion object { fun from(status: Int?) = entries.firstOrNull { it.value == status?.toLong() } ?: OTHER }
}

/** All values are route templates; neither an argument nor a query can be logged. */
enum class ScreenRoute(val template: String) {
    WELCOME("welcome"), ACCOUNT("account"), SIGN_IN("sign_in"), SEARCH("search"),
    RESULTS("search/results"), DETAIL("bar/{barId}"), MAP("map"),
    OWNER("owner"), REGISTRATION("owner/registration"), IMPORT("owner/import"), REVIEW("owner/review"), UNKNOWN("unknown");
    companion object {
        fun fromTemplate(route: String?): ScreenRoute {
            if (route == null) return UNKNOWN
            val path = route.substringBefore('?')
            return when {
                path.startsWith("owner/ux/registration") -> REGISTRATION
                path.contains("review") -> REVIEW
                path.contains("registration") || path.contains("onboarding") -> REGISTRATION
                path.contains("import") || path.contains("photo") || path.endsWith("/job") -> IMPORT
                path.contains("owner") -> OWNER
                path.contains("welcome") -> WELCOME
                path.contains("login") -> SIGN_IN
                path.contains("account") -> ACCOUNT
                path.contains("bar-detail") || path.contains("bar/{") -> DETAIL
                path.contains("nearby") || path.contains("map") -> MAP
                path.contains("results") -> RESULTS
                path.contains("search") -> SEARCH
                else -> UNKNOWN
            }
        }
    }
}

/**
 * Beta plan 4.2 search episode. A product or brand search opens an episode when none is open; later
 * searches join it. The first bar page opened from a search gets the time since the episode's first
 * search and ends the episode; bar pages opened from popular, map, nearby or a bar-name result leave
 * it open (a bar-name search does not start an episode, so it does not end one either). 30 minutes
 * in the background also ends it. Ephemeral timings only; no query, ID or coordinates, never
 * persisted across process death.
 */
class DiscoveryJourney(private val clock: () -> Long = { System.nanoTime() / 1_000_000 }) {
    private var source = DetailSource.SEARCH
    private var endsEpisode = true
    private var episodeStartedAt: Long? = null
    private var backgroundedAt: Pair<Long, Long>? = null

    /** A completed product or brand search. Returns whether it starts a search episode. */
    fun searched(startedAt: Long = clock()): Boolean {
        openingSearchResult()
        if (episodeStartedAt != null) return false
        episodeStartedAt = startedAt
        return true
    }
    fun openingSearchResult() { source = DetailSource.SEARCH; endsEpisode = true }
    /** A bar from the bar-name results of the main search: still `source = search`, but untimed. */
    fun openingBarNameResult() { source = DetailSource.SEARCH; endsEpisode = false }
    fun openingPopular() { source = DetailSource.POPULAR }
    fun fromMap(nearby: Boolean = false) {
        source = if (nearby) DetailSource.NEARBY else DetailSource.MAP
    }
    fun detailOpened(): TelemetryEvent.BarDetailOpened {
        val startedAt = episodeStartedAt.takeIf { source == DetailSource.SEARCH && endsEpisode }
        if (startedAt != null) episodeStartedAt = null
        return TelemetryEvent.BarDetailOpened(source,
            startedAt?.let { SearchTime.fromMillis((clock() - it).coerceAtLeast(0)) })
    }

    /**
     * [realtime] must include deep sleep (SystemClock.elapsedRealtime), because [clock] may stop
     * while the phone sleeps. Time asleep in a short background is added to the open episode.
     */
    fun backgrounded(realtime: Long) { backgroundedAt = realtime to clock() }
    fun foregrounded(realtime: Long) {
        val (realAt, clockAt) = backgroundedAt ?: return
        backgroundedAt = null
        val away = realtime - realAt
        val started = episodeStartedAt ?: return
        episodeStartedAt = if (away >= EPISODE_BACKGROUND_LIMIT_MS) null
            else started - (away - (clock() - clockAt)).coerceAtLeast(0)
    }
    companion object { const val EPISODE_BACKGROUND_LIMIT_MS = 30 * 60_000L }
}
object AppDiscoveryJourney { val current = DiscoveryJourney() }
