package com.zerotoone.bottlemap.data.owner

import com.zerotoone.bottlemap.network.BottleMapApiException

import com.zerotoone.bottlemap.ui.common.userMessage
import com.zerotoone.bottlemap.ui.common.isNetworkFailure
import com.zerotoone.bottlemap.ui.common.notifyNetworkError
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.util.Log
import com.zerotoone.bottlemap.BuildConfig
import com.zerotoone.bottlemap.data.ImageUploadPreparer
import com.zerotoone.bottlemap.data.AppAuth
import com.zerotoone.bottlemap.data.OwnerRepository
import com.zerotoone.bottlemap.network.BarMenuResponseDto
import com.zerotoone.bottlemap.network.OwnedBarDto
import com.zerotoone.bottlemap.network.OwnerApplicationDto
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewRules
import com.zerotoone.bottlemap.data.owner.review.ReviewVersionConflictException
import com.zerotoone.bottlemap.data.owner.review.isAppliedReviewImport
import com.zerotoone.bottlemap.network.MenuImportStatusDto
import com.zerotoone.bottlemap.network.ProposedChangeDto
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Thin production adapter: existing Owner Compose screens keep their current models,
 * but owner identity, published menus and mutations come from the live server.
 * Never persist fetched personal or owner data into local Mock preferences.
 */
/** A partial photo update of an unlinked item must retain its saved options.
 * The unlinked:<barMenuItemId> ID exists only on Android, never in the API.
 */
internal fun ownerExistingUnlinkedOptions(
    snapshot: MockOwnerSnapshot, barId: String, name: String,
): List<MockMenuOption> {
    val key = PhotoReviewRules.normalizedUnlinkedMenuName(name)
    if (key.isBlank()) return emptyList()
    val unlinkedIds = snapshot.products.filterNot { it.catalogMatched }
        .associateBy { it.productId }
    val matches = snapshot.menuItems.filter { row ->
        row.barId == barId && row.productId in unlinkedIds &&
            PhotoReviewRules.normalizedUnlinkedMenuName(
                row.displayNameOverride ?: unlinkedIds.getValue(row.productId).displayName,
            ) == key
    }
    require(matches.size <= 1) {
        "기존 메뉴에 같은 이름의 항목이 중복돼 있어요. 메뉴 관리에서 확인해 주세요."
    }
    return matches.singleOrNull()?.options.orEmpty()
}

/** An applied import may arrive between the review repository's first GET
 * and the Owner adapter's second preflight GET. Never treat that as a failed
 * validation or submit it a second time.
 */
/** §8.12 applies a grouped change when ANY of its OCR lines survives.
 * Older responses may supply only extractedItemId; keep that fallback.
 */
internal fun photoImportChangeDecision(
    change: ProposedChangeDto, publishedIds: Set<String>,
): String {
    val ids = change.extractedItemIds.ifEmpty { listOfNotNull(change.extractedItemId) }
    return if (change.changeType != "remove" && ids.any { it in publishedIds })
        "apply" else "ignore"
}

internal fun photoImportNeedsApply(
    response: MenuImportStatusDto, expectedId: String, reviewVersion: Int,
): Boolean {
    require(response.menuImportId == expectedId) { "메뉴판 작업이 일치하지 않아요." }
    if (isAppliedReviewImport(response, expectedId)) return false
    if (response.reviewVersion != reviewVersion) throw ReviewVersionConflictException()
    require(response.status == "ready_for_review") { "검수할 수 없는 서버 작업이에요." }
    return true
}

/** When a photo selects a catalog P to replace a previously unlinked X,
 * §5.4 names X by barMenuItemId. Preserve X's complete option tuple.
 * An already-linked P row takes precedence over the proposed source row.
 */
internal fun ownerPhotoSelectionExistingOptions(
    current: MockOwnerSnapshot,
    response: MenuImportStatusDto,
    barId: String,
    extractedItemId: String,
    productId: String,
): List<MockMenuOption> {
    val linked = current.menuItems.firstOrNull {
        it.barId == barId && it.productId == productId
    }
    if (linked != null) return linked.options
    val proposedRowId = response.proposedChanges.firstOrNull { change ->
        val ids = change.extractedItemIds.ifEmpty { listOfNotNull(change.extractedItemId) }
        extractedItemId in ids
    }?.barMenuItemId
    return current.menuItems.firstOrNull {
        it.barId == barId && it.barMenuItemId == proposedRowId
    }?.options.orEmpty()
}

/** §8.12 merges same-name or same-product lines AFTER reviewing them.
 * A previously saved option belongs only on the OCR lines that update that
 * serving; untouched saved options are carried once by the first line.
 * This prevents a later Bottle-only line from reintroducing an old 30ml price.
 */
internal fun ownerRetainedOptionsForGroupedLine(
    lineId: String,
    groupLineIds: List<String>,
    reviewedKeys: Map<String, Set<String>>,
    saved: List<MockMenuOption>,
): List<MockMenuOption> {
    val lines = groupLineIds.ifEmpty { listOf(lineId) }
    return saved.filter { old ->
        val key = servingIdentityKey(old.pourMl, old.label)
        val updating = lines.filter { key in reviewedKeys[it].orEmpty() }
        if (updating.isEmpty()) lineId == lines.first()
        else lineId in updating
    }
}

/** Keep claimed bars visible but not selectable in the owner application flow.
 * API §3.11.11 hasOwner is authoritative; never infer ownership from a name.
 */
internal fun partitionOwnerApplicationBarCandidates(
    items: List<com.zerotoone.bottlemap.network.BarNameItemDto>,
): Pair<List<MockBar>, List<MockBar>> {
    val convert: (com.zerotoone.bottlemap.network.BarNameItemDto) -> MockBar = { item ->
        MockBar(item.barId, item.name, item.address,
            latitude = item.latitude, longitude = item.longitude)
    }
    return items.filterNot { it.hasOwner }.map(convert) to
        items.filter { it.hasOwner }.map(convert)
}

/** The Owner GET is asynchronous; its snapshot may predate local form edits.
 * Only server-owned fields come from the refresh. The latest locally saved
 * business number/name/opening date and navigation checkpoint always win.
 */
/** A cancellation is visible as soon as the server confirms it, without
 * waiting for unrelated menu/history GETs. Never change published menu rows. */
/** Never expose a previously loaded owner's cached bar data before checking
 * the current authenticated subject. Token absence is NOT proof of same user. */
internal fun canRestoreVisibleOwnerCache(
    loaded: Boolean, cachedSubject: String?, verifiedSubject: String?,
): Boolean = loaded && cachedSubject != null && cachedSubject == verifiedSubject

internal fun ownerSnapshotAfterConfirmedCancel(
    snapshot: MockOwnerSnapshot, importId: String,
): MockOwnerSnapshot = snapshot.copy(imports = snapshot.imports.map { job ->
    if (job.menuImportId == importId) job.copy(status = MockImportStatus.CANCELED) else job
})

internal fun keepLatestOwnerRegistrationDraft(
    refreshed: MockOwnerSnapshot, current: MockOwnerSnapshot,
): MockOwnerSnapshot = refreshed.copy(registrationDraft = current.registrationDraft)

class LiveOwnerScreenRepository(
    context: Context,
    private val remote: OwnerRepository = OwnerRepository(),
    private val accessToken: suspend () -> String? = { AppAuth.gateway.currentAccessTokenOrNull() },
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : OwnerMockRepository {
    private val app = context.applicationContext
    private val local = LocalOwnerMockRepository(InMemoryMockOwnerStateStore())
    private var pendingApplicationId: String? = null
    private val pendingCoverStore = PendingOwnerCoverStore(app.noBackupFilesDir)
    private val hiddenApplications = app.getSharedPreferences("owner_hidden_applications", Context.MODE_PRIVATE)
    private val hiddenRejectedChanges = app.getSharedPreferences("owner_hidden_rejected_changes", Context.MODE_PRIVATE)
    @Volatile var pendingCoverWarning: String? = null
        private set
    @Volatile var lastRefreshWarning: String? = null
        private set
    private val writeMutex = Mutex()
    @Volatile var lastPublishWarning: String? = null
        private set

    /** One-shot notice shown after navigating back from a successful review. */
    fun consumePhotoPublishWarning(): String? = lastPublishWarning.also {
        lastPublishWarning = null
    }
    private val generation = AtomicInteger(0)
    private val versionByBar = mutableMapOf<String, Int?>()
    private var sessionSubject: String? = null
    @Volatile private var hasLoadedOwnerSnapshot = false
    private var pendingPhotoRetry: Pair<List<String>, String>? = null
    private var pendingPhotoRetryBarId: String? = null

    /** This is a cache-partition key only, not an authorization check. */
    private fun sessionKey(accessToken: String): String {
        val subject = runCatching {
            val part = accessToken.split('.').getOrNull(1) ?: return@runCatching null
            val decoded = android.util.Base64.decode(part,
                android.util.Base64.URL_SAFE or android.util.Base64.NO_WRAP or
                    android.util.Base64.NO_PADDING)
            org.json.JSONObject(String(decoded, Charsets.UTF_8)).optString("sub")
                .takeIf { it.isNotBlank() }
        }.getOrNull()
        return subject ?: accessToken.hashCode().toString()
    }

    private fun menuImportStatus(value: String): MockImportStatus = when(value) {
        "uploaded" -> MockImportStatus.UPLOADED
        "processing" -> MockImportStatus.PROCESSING
        "ready_for_review" -> MockImportStatus.READY_FOR_REVIEW
        "failed" -> MockImportStatus.FAILED
        "applied" -> MockImportStatus.APPLIED
        "canceled" -> MockImportStatus.CANCELED
        else -> error("알 수 없는 서버 작업 상태: $value")
    }
    @Volatile private var lastReadySnapshot = MockOwnerSnapshot()
    // Registration is an Android-local form. A GET started earlier must not
    // restore its stale opening date after the owner corrected and checked it.
    private val registrationDraftLock = Any()

    private fun publishSnapshot(
        value: MockOwnerSnapshot, resetSessionDraft: Boolean = false,
        keepBarChanges: Boolean = true,
    ) = synchronized(registrationDraftLock) {
        val current = when (val now = local.state.value) {
            is MockOwnerLoadState.Ready -> now.snapshot
            is MockOwnerLoadState.Empty -> now.snapshot
            else -> lastReadySnapshot
        }
        val effective = if (resetSessionDraft) value else {
            val latest = keepLatestOwnerRegistrationDraft(value, current)
            latest.copy(
                barChangeRequests = (if (keepBarChanges) current.barChangeRequests else value.barChangeRequests)
                    .filterKeys { id -> latest.bars.any { it.barId == id } },
                dismissedApplicationIds = current.dismissedApplicationIds +
                    sessionSubject?.let { hiddenApplications.getStringSet(it, emptySet()).orEmpty() }.orEmpty(),
            )
        }
        lastReadySnapshot = effective
        local.replaceFromBackend(effective)
    }
    override val state = local.state

    init { retryLoad() }

    private fun snapshot(): MockOwnerSnapshot = when (val s = state.value) {
        is MockOwnerLoadState.Ready -> s.snapshot
        is MockOwnerLoadState.Empty -> s.snapshot
        else -> lastReadySnapshot
    }
    private fun timestamp(s: String?): Long? = s?.let {
        runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
    }
    private fun minutes(s: String?): Int? = s?.let {
        runCatching { LocalTime.parse(it).toSecondOfDay() / 60 }.getOrNull()
    }
    private fun time(value: Int?): String? =
        value?.let { "%02d:%02d".format(it / 60, it % 60) }
    private fun epochDay(value: String): Long = LocalDate.parse(value).toEpochDay()
    private fun date(value: Long): String = LocalDate.ofEpochDay(value).toString()

    private fun toBar(bar: OwnedBarDto): MockBar = MockBar(
        barId = bar.barId, name = bar.name, address = bar.address, phone = bar.phone,
        phonePublic = bar.phonePublic,
        isPublic = bar.status == "active",
        latitude = bar.latitude, longitude = bar.longitude,
        description = bar.description, tags = bar.tags,
        defaultPourMl = bar.defaultPourMl ?: 30,
        gallery = bar.photos.map {
            MockPhoto(it.photoId, it.imageUrl, MockPhotoKind.BAR_GALLERY)
        },
        weeklyHours = bar.weeklyHours.map {
            MockWeeklyHours(
                isoDayOfWeek = it.dayOfWeek, closed = it.closed,
                openMinutes = minutes(it.openTime), closeMinutes = minutes(it.closeTime),
                closesNextDay = !it.closed && minutes(it.closeTime) != null &&
                    minutes(it.openTime) != null && minutes(it.closeTime)!! < minutes(it.openTime)!!,
            )
        },
        exceptions = listOfNotNull(bar.operatingException?.let { exception ->
            MockOperatingException(
                exceptionId = "server-exception-${bar.barId}",
                kind = when (exception.kind) {
                    "closed_today" -> MockExceptionKind.CLOSED_TODAY
                    "vacation" -> MockExceptionKind.VACATION
                    else -> MockExceptionKind.CUSTOM_HOURS
                },
                fromEpochDay = epochDay(exception.startDate),
                toEpochDay = epochDay(exception.endDate),
                openMinutes = minutes(exception.openTime), closeMinutes = minutes(exception.closeTime),
                note = exception.note,
            )
        }),
        lastVerifiedAtEpochMs = timestamp(bar.currentMenu?.confirmedAt),
        lastMenuPublishedAtEpochMs = timestamp(bar.currentMenu?.publishedAt),
    )

    private fun toApplication(app: OwnerApplicationDto) = MockOwnerApplication(
        applicationId = app.applicationId,
        kind = if(app.applicationType == "new_bar") MockApplicationKind.NEW_BAR
            else MockApplicationKind.EXISTING_BAR,
        status = when (app.status) {
            "approved" -> MockApplicationStatus.APPROVED
            "rejected" -> MockApplicationStatus.REJECTED
            "canceled" -> MockApplicationStatus.CANCELED
            else -> MockApplicationStatus.PENDING
        },
        proposedBarName = app.proposedBar?.name ?: app.bar?.name.orEmpty(),
        barId = app.bar?.barId,
        proposedBarAddress = app.proposedBar?.address,
        representativeName = app.representativeName,
        businessNumberDigits = app.businessRegistrationNumber,
        openingDateIso = app.openingDate,
        contactPhone = app.contactPhone,
        contactPhonePublic = app.contactPhonePublic == true,
        phonePublic = app.proposedBar?.phonePublic ?:
            (app.applicantNote?.startsWith(com.zerotoone.bottlemap.ui.owner.EXISTING_PRIVATE_PHONE_NOTE) != true),
        storePhone = app.proposedBar?.phone ?: com.zerotoone.bottlemap.ui.owner.existingBarPhoneFromNote(app.applicantNote),
        rejectionReason = app.rejectionReason,
        submittedAtEpochMs = timestamp(app.createdAt) ?: 0L,
        reviewedAtEpochMs = timestamp(app.reviewedAt),
        registrationPhotos = listOfNotNull(app.coverPhoto?.let { photo ->
            MockPhoto("server-pending-cover", photo.imageUrl, MockPhotoKind.BAR_GALLERY)
        }) + app.menuPhotos.sortedBy { it.imageOrder }.map { photo ->
            MockPhoto("server-menu-${photo.imageOrder}", photo.imageUrl,
                MockPhotoKind.MENU_CAPTURE)
        },
    )

    // UI-only identity for product-less menu entries. NEVER send it as productId:
    // the server's productId is nullable and may only reference the real catalog.
    private fun unlinkedUiId(itemId: String) = "unlinked:$itemId"

    private fun menuRows(barId: String, menu: BarMenuResponseDto) = ownerMenuRows(barId, menu)

    private fun acceptBar(bar: OwnedBarDto) {
        versionByBar[bar.barId] = bar.currentMenu?.menuVersion
        publishSnapshot(ownerSnapshotAfterBarCommit(snapshot(), toBar(bar)))
    }

    private fun acceptMenu(barId: String, menu: BarMenuResponseDto) {
        versionByBar[barId] = menu.menuVersion
        publishSnapshot(ownerSnapshotAfterMenuCommit(snapshot(), barId, menu))
    }

    private fun acceptPhotos(barId: String, photos: com.zerotoone.bottlemap.network.OwnedPhotoListDto) {
        val current = snapshot()
        publishSnapshot(current.copy(bars = current.bars.map { bar ->
            if (bar.barId == barId) bar.copy(gallery = photos.photos.map {
                MockPhoto(it.photoId, it.imageUrl, MockPhotoKind.BAR_GALLERY)
            }) else bar
        }))
    }

    private fun acceptApplication(application: OwnerApplicationDto) {
        val current = snapshot()
        publishSnapshot(current.copy(applications = current.applications.filterNot {
            it.applicationId == application.applicationId
        } + toApplication(application)))
    }

    private suspend fun refresh(expectedGeneration: Int? = null) {
        val refreshStarted = SystemClock.elapsedRealtime()
        val refreshGeneration = expectedGeneration ?: generation.get()
        val token = accessToken()
        if(token == null) {
            pendingCoverWarning = null
            sessionSubject = null
            hasLoadedOwnerSnapshot = false
            pendingPhotoRetry = null
            pendingPhotoRetryBarId = null
            pendingApplicationId = null
            versionByBar.clear()
            publishSnapshot(MockOwnerSnapshot(), resetSessionDraft = true)
            return
        }
        val subject = sessionKey(token)
        if(subject != sessionSubject) {
            pendingCoverWarning = null
            // The singleton is shared across sign-in sessions. Never retain another
            // Owner's bars, imports, registration photos or unsent decisions.
            sessionSubject = subject
            hasLoadedOwnerSnapshot = false
            pendingPhotoRetry = null
            pendingPhotoRetryBarId = null
            pendingApplicationId = null
            versionByBar.clear()
            publishSnapshot(MockOwnerSnapshot(), resetSessionDraft = true)
        }
        val old = snapshot()
        // Independent account reads must overlap on a high-latency network.
        val (ownedBars, applications) = coroutineScope {
            val barsRequest = async { remote.getMyBars() }
            val applicationRequest = async { remote.getMyApplications() }
            barsRequest.await() to applicationRequest.await()
        }
        val accountReadsDone = SystemClock.elapsedRealtime()
        val bars = ownedBars.items.map { bar ->
            // Existing unconfigured bars follow the Android decision: persist 30 ml.
            if(bar.defaultPourMl == null) runCatching {
                remote.updateBar(bar.barId, mapOf("defaultPourMl" to 30))
            }.getOrDefault(bar) else bar
        }
        // A freshly approved application now has barId, but its selected cover
        // was not accepted by POST /api/owner-applications. Upload to the first
        // available photo slot using the existing bar photo API, once.
        val coverApplications = applications.filter {
            it.applicationType == "new_bar" && !it.businessRegistrationNumber.isNullOrBlank()
        }
        withContext(Dispatchers.IO) {
            for(application in coverApplications) {
                val businessNumber = requireNotNull(application.businessRegistrationNumber)
                pendingCoverStore.attach(subject, businessNumber, application.applicationId)
                if(application.coverPhoto != null ||
                    application.status == "canceled" || application.status == "rejected")
                    pendingCoverStore.remove(subject, application.applicationId, businessNumber)
            }
        }
        var coverWarning: String? = null
        val barsWithCovers = bars.map { bar ->
            val approvedApplication = coverApplications.firstOrNull {
                it.status == "approved" && it.bar?.barId == bar.barId
            }
            val jpeg = approvedApplication?.let { application ->
                withContext(Dispatchers.IO) {
                    pendingCoverStore.read(subject, application.applicationId)
                }
            }
            if(jpeg == null) bar
            else if(bar.photos.isNotEmpty()) {
                // A successful upload can lose its HTTP response. Do not upload
                // again on refresh and risk adding the same cover twice.
                coverWarning = "매장 사진이 이미 등록되어 있어 대표 사진을 확인해 주세요."
                bar
            } else try {
                if(accessToken()?.let(::sessionKey) != subject)
                    return
                val photo = remote.addBarPhoto(bar.barId,
                    com.zerotoone.bottlemap.data.PreparedMenuImage(
                        "owner-representative.jpg", "image/jpeg", jpeg))
                val approved = requireNotNull(approvedApplication)
                withContext(Dispatchers.IO) {
                    pendingCoverStore.remove(subject, approved.applicationId,
                        approved.businessRegistrationNumber)
                }
                bar.copy(photos = photo.photos)
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(error: Exception) {
                coverWarning = "대표 사진 업로드를 완료하지 못했어요. 매장 사진에서 다시 확인해 주세요."
                bar
            }
        }
        pendingCoverWarning = coverWarning
        val locallyStagedCoverIds = withContext(Dispatchers.IO) {
            coverApplications.filter { application ->
                application.status == "pending" &&
                    pendingCoverStore.read(subject, application.applicationId) != null
            }.mapTo(mutableSetOf()) { it.applicationId }
        }
        // Import history and published menus are separate read-only endpoints.
        // Start both together instead of paying two round trips per bar.
        val (importHistory, menus) = coroutineScope {
            val historyRequest = async {
                barsWithCovers.associate { bar ->
                    bar.barId to remote.getMenuImports(bar.barId).items
                }
            }
            val menuRequest = async {
                barsWithCovers.associate { bar ->
                    bar.barId to remote.getOwnedMenu(bar.barId)
                }
            }
            historyRequest.await() to menuRequest.await()
        }
        val detailsReadDone = SystemClock.elapsedRealtime()
        // Do not let an older in-flight Owner entry request publish after a newer one.
        if (refreshGeneration != generation.get()) return
        versionByBar.clear()
        menus.forEach { (id, menu) -> versionByBar[id] = menu.menuVersion }
        val rows = menus.flatMap { (id, menu) -> menuRows(id, menu) }
        val brands = menus.values.flatMap { it.items }.mapNotNull { item ->
            item.brandId?.let { MockBrand(it, item.brandName ?: item.displayName) }
        }.distinctBy { it.brandId }
        val products = menus.values.flatMap { it.items }.map { item ->
            MockCatalogProduct(
                productId = item.productId ?: unlinkedUiId(item.barMenuItemId),
                brandId = item.brandId ?: "",
                displayName = item.productName ?: item.displayName,
                // The server has only whisky/other here. A specific subtype such
                // as "맥주" is not persisted by PR #164; never invent it.
                category = item.category ?: if (item.kind == "whisky") "whisky" else "otherAlcohol",
                catalogMatched = item.productId != null,
            )
        }.distinctBy { it.productId }
        val mappedBars = barsWithCovers.map(::toBar)
        val selected = old.selectedBarId?.takeIf { id -> mappedBars.any { it.barId == id } }
            ?: mappedBars.firstOrNull()?.barId
        // Restore the complete latest import history after process recreation, including
        // failed and ready_for_review jobs. The server list is newest first; the
        // existing screens select the last job, so reverse it into chronological order.
        val importedJobs = barsWithCovers.flatMap { bar ->
            val histories = importHistory[bar.barId].orEmpty().asReversed().toMutableList()
            val active = bar.activeMenuImport
            if(active != null && histories.none { it.menuImportId == active.menuImportId }) {
                histories.add(com.zerotoone.bottlemap.network.MenuImportListItemDto(
                    menuImportId = active.menuImportId,
                    mode = "partial_update", status = active.status,
                    imageCount = 0, reviewVersion = 0,
                    createdAt = "1970-01-01T00:00:00Z",
                ))
            }
            histories.map { historical ->
                val previous = old.imports.firstOrNull {
                    it.menuImportId == historical.menuImportId
                }
                val serverStatus = menuImportStatus(historical.status)
                // Never disguise a ready-for-review server state as PROCESSING after
                // process death. The dedicated review repository fetches full details
                // using menuImportId; the job-list response need only carry the status.
                val changedReviewVersion = previous != null &&
                    previous.reviewVersion != maxOf(1, historical.reviewVersion)
                (previous ?: MockMenuImport(
                    menuImportId = historical.menuImportId, barId = bar.barId,
                    status = serverStatus,
                    reviewVersion = maxOf(1,historical.reviewVersion),
                    images = emptyList(),
                )).copy(
                    status = serverStatus,
                    // Never retain decisions made against a stale server review diff.
                    images = if(changedReviewVersion) emptyList() else previous?.images.orEmpty(),
                    reviewVersion = maxOf(1,historical.reviewVersion),
                    imageCount = maxOf(historical.imageCount,previous?.imageCount ?: 0),
                    completedImages = previous?.completedImages ?: 0,
                )
            }
        }
        // Never publish a response from a former session after account switch.
        if(accessToken()?.let(::sessionKey) != subject ||
            refreshGeneration != generation.get()) return
        publishSnapshot(old.copy(
            closedBars = ownedBars.closedBars.map { OwnerClosedBar(it.barId, it.name, Instant.parse(it.closedAt).toEpochMilli()) },
            bars = mappedBars, applications = applications.map { application ->
                val mapped = toApplication(application)
                if(application.applicationId in locallyStagedCoverIds)
                    mapped.copy(registrationPhotos = mapped.registrationPhotos.filterNot {
                        it.kind == MockPhotoKind.BAR_GALLERY
                    } + MockPhoto("local-pending-cover", "", MockPhotoKind.BAR_GALLERY))
                else mapped
            },
            menuItems = rows, brands = brands, products = products,
            selectedBarId = selected,
            imports = importedJobs,
        ))
        hasLoadedOwnerSnapshot = true
        if (BuildConfig.DEBUG) Log.d("BottleMapPerf",
            "owner_refresh_ms=${SystemClock.elapsedRealtime() - refreshStarted} " +
                "account_get_ms=${accountReadsDone - refreshStarted} " +
                "menu_history_ms=${detailsReadDone - accountReadsDone}")
    }

    override fun retryLoad() {
        val cached = snapshot()
        val cachedSubject = sessionSubject
        val cachedWasLoaded = hasLoadedOwnerSnapshot
        var verifiedSubject: String? = null
        lastReadySnapshot = cached
        val requested = generation.incrementAndGet()
        // Credentials can change while this singleton lives (including SDK 401
        // logout). Hide previous-owner data synchronously, BEFORE an async
        // token lookup. After verifying the SAME subject, cached data may be
        // restored immediately while the slower full refresh runs.
        local.serverLoading()
        scope.launch {
            try {
                verifiedSubject = accessToken()
                    ?.let(::sessionKey)
                if (requested != generation.get()) return@launch
                if (canRestoreVisibleOwnerCache(
                        hasLoadedOwnerSnapshot, sessionSubject, verifiedSubject)) {
                    local.replaceFromBackend(cached)
                }
                refresh(requested)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if(requested == generation.get()) {
                    if (error.isNetworkFailure()) {
                        when (val retained = ownerStateAfterNetworkLoadFailure(
                            cached, cachedWasLoaded, cachedSubject, verifiedSubject)) {
                            is MockOwnerLoadState.Ready -> publishSnapshot(retained.snapshot)
                            is MockOwnerLoadState.Empty -> publishSnapshot(retained.snapshot)
                            else -> local.serverNetworkUnavailable()
                        }
                        error.notifyNetworkError()
                    } else local.serverError(error.userMessage("매장 정보를 가져오지 못했어요."))
                }
            }
        }
    }

    /** A committed write is not a failed write just because the subsequent GET times out. */
    private suspend fun refreshAfterWrite(writeConfirmed: Boolean = true) = refreshOwnerAfterWrite(
        writeConfirmed = writeConfirmed,
        refresh = { refresh(); lastRefreshWarning = null },
        onCommittedRefreshFailure = { error ->
            if (error.notifyNetworkError()) {
                // Keep the verified snapshot/editor. A failed GET must never replace it.
                lastRefreshWarning = null
            } else {
                lastRefreshWarning = "저장은 완료됐지만 목록을 새로고침하지 못했어요. 다시 불러와 주세요."
                local.serverError(requireNotNull(lastRefreshWarning))
            }
        },
    )

    private fun write(op: suspend () -> Unit) {
        scope.launch {
            writeMutex.withLock {
                // An earlier detached cancellation refresh must not overwrite this write.
                generation.incrementAndGet()
                try {
                    op()
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    runCatching { refresh() }
                    if (!error.notifyNetworkError())
                        local.serverError(error.userMessage("저장하지 못했어요. 다시 시도해 주세요."))
                    return@withLock
                }
                refreshAfterWrite()
            }
        }
    }

    override fun selectBar(barId: String) = local.selectBar(barId)

    /** Server limits gallery to a 2048 px JPEG under 2 MB, not menu's 10 MB. */
    private suspend fun prepareGalleryPhoto(uri: String):
        com.zerotoone.bottlemap.data.PreparedMenuImage {
        val prepared = ImageUploadPreparer(app.contentResolver).prepare(Uri.parse(uri))
        // A compressed 8K photo can still allocate >150 MB when decoded at full size.
        val bounds = android.graphics.BitmapFactory.Options().apply {
            inJustDecodeBounds = true
        }
        android.graphics.BitmapFactory.decodeByteArray(
            prepared.bytes, 0, prepared.bytes.size, bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) {
            "매장 사진을 읽을 수 없어요."
        }
        val sample = sampledBitmapSize(bounds.outWidth, bounds.outHeight)
        val decoded = android.graphics.BitmapFactory.decodeByteArray(
            prepared.bytes, 0, prepared.bytes.size,
            android.graphics.BitmapFactory.Options().apply { inSampleSize = sample })
            ?: error("매장 사진을 읽을 수 없어요.")
        val maxEdge = maxOf(decoded.width, decoded.height)
        val finalBitmap = if(maxEdge > 2048) {
            val ratio = 2048f / maxEdge
            android.graphics.Bitmap.createScaledBitmap(decoded,
                maxOf(1,(decoded.width * ratio).toInt()),
                maxOf(1,(decoded.height * ratio).toInt()), true)
        } else decoded
        try {
            for(quality in listOf(85, 75, 65, 55, 45)) {
                val output = java.io.ByteArrayOutputStream()
                if(finalBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG,
                    quality, output)) {
                    val result = output.toByteArray()
                    if(result.size in 1..(2*1024*1024)) {
                        return com.zerotoone.bottlemap.data.PreparedMenuImage(
                            filename = "owner-bar-photo.jpg", mimeType = "image/jpeg", bytes = result)
                    }
                }
            }
        } finally {
            if(finalBitmap !== decoded) finalBitmap.recycle()
            decoded.recycle()
        }
        error("매장 사진을 2MB 이하로 압축하지 못했어요.")
    }

    private suspend fun syncGallery(barId: String, old: List<MockPhoto>, now: List<MockPhoto>) {
        replaceOwnerGallerySafely(
            old = old, now = now,
            prepare = { prepareGalleryPhoto(it.uri) },
            upload = { prepared ->
                val result = remote.addBarPhoto(barId, prepared)
                acceptPhotos(barId, result)
                result.photos.lastOrNull()?.photoId
                    ?: error("사진은 업로드됐지만 ID 확인에 실패했어요. 새로고침 후 확인해 주세요.")
            },
            delete = { photoId -> acceptPhotos(barId, remote.deleteBarPhoto(barId, photoId)) },
            reorder = { ids -> acceptPhotos(barId, remote.reorderBarPhotos(barId, ids)) },
        )
    }

    private suspend fun persistBar(old: MockBar, bar: MockBar): Boolean {
        val changes = mutableMapOf<String, Any?>()
        require(old.name == bar.name && old.address == bar.address &&
            old.latitude == bar.latitude && old.longitude == bar.longitude && old.phone == bar.phone) {
            "매장명, 주소, 전화번호는 매장 기본 정보에서 변경을 요청해 주세요."
        }
        if(old.phonePublic != bar.phonePublic) changes["phonePublic"] = bar.phonePublic
        if(old.description != bar.description) changes["description"] = bar.description
        if(old.defaultPourMl != bar.defaultPourMl) changes["defaultPourMl"] = bar.defaultPourMl
        if(old.tags != bar.tags) changes["tags"] = bar.tags
        if(old.weeklyHours != bar.weeklyHours) changes["weeklyHours"] =
            bar.weeklyHours.map {
                mapOf("dayOfWeek" to it.isoDayOfWeek, "closed" to it.closed,
                    "openTime" to time(it.openMinutes), "closeTime" to time(it.closeMinutes))
            }
        if(changes.isNotEmpty()) acceptBar(remote.updateBar(bar.barId, changes))
        if(old.gallery != bar.gallery) syncGallery(bar.barId, old.gallery, bar.gallery)
        return changes.isNotEmpty() || old.gallery != bar.gallery
    }

    override fun saveBar(bar: MockBar) {
        val old = snapshot().bars.firstOrNull { it.barId == bar.barId }
            ?: error("매장 정보를 먼저 불러와 주세요.")
        write { persistBar(old,bar) }
    }

    /** Used by save buttons: return only after the server commits and the UI refreshes. */
    suspend fun saveBarLive(bar: MockBar) = confirmedWriteWithResult {
        val old = snapshot().bars.firstOrNull { it.barId == bar.barId }
            ?: error("매장 정보를 먼저 불러와 주세요.")
        persistBar(old,bar)
    }

    private suspend fun sendManualItemToServer(
        item: MockBarMenuItem, newProduct: MockCatalogProduct?,
        newBrand: MockBrand?, before: MockOwnerSnapshot,
    ) {
        val old = before.menuItems.firstOrNull { it.barMenuItemId == item.barMenuItemId }
        // PR #164 manual PUT/POST both allow 1-3 options and *replace* all
        // options. A photo-published row with 4-10 options cannot be safely
        // edited here; never truncate the list and silently lose prices.
        require(item.options.size in 1..3) {
            "사진으로 등록한 옵션 4개 이상 메뉴는 직접 수정 API에서 지원하지 않아요. 기존 옵션은 유지됩니다."
        }
        val optionBodies = item.options.map { option ->
            mapOf(
                "optionLabel" to option.label, "pourMl" to option.pourMl,
                "priceKrw" to option.priceKrw,
                "discount" to option.discount?.let {
                    mapOf("discountedPriceKrw" to it.discountedPriceKrw,
                        "startsAt" to Instant.ofEpochMilli(it.startAtEpochMs).toString(),
                        "endsAt" to Instant.ofEpochMilli(it.endAtEpochMs).toString())
                },
            )
        }
        val version = versionByBar[item.barId]
        val previousProduct = before.products.firstOrNull { it.productId == item.productId }
        val display = item.displayNameOverride
            ?: newProduct?.displayName ?: previousProduct?.displayName
            ?: error("메뉴 이름이 없어요.")
        val requestedCategory = newProduct?.category ?: previousProduct?.category ?: "whisky"
        val requestedKind = if (requestedCategory == "whisky") "whisky" else "other"
        if (old != null) {
            // §3.14.4 PUT accepts name/options only. Neither kind nor category
            // can change: changing category requires a separate remove/add UX.
            val originalKind = if (previousProduct?.category == "whisky") "whisky" else "other"
            require(requestedKind == originalKind) {
                "종류 변경은 현재 서버에서 지원하지 않아요. 기존 메뉴를 삭제한 뒤 다시 추가해 주세요."
            }
            acceptMenu(item.barId, remote.updateMenuItem(item.barId, item.barMenuItemId,
                mapOf("menuVersion" to version, "displayName" to display,
                    "options" to optionBodies)))
        } else {
            val body = mutableMapOf<String, Any?>(
                "menuVersion" to version, "displayName" to display,
                "options" to optionBodies,
            )
            // A candidate fetched by catalog search may be staged only in
            // newProduct (not in before.products). Use catalogMatched to choose
            // productId vs kind, never the presence of the staging object.
            body.putAll(ownerAddMenuIdentity(item.productId, newProduct, previousProduct))
            acceptMenu(item.barId, remote.addMenuItem(item.barId, body))
        }
    }

    /** Manual menu screen awaits the HTTP response before claiming success or closing the editor. */
    suspend fun saveManualMenuItemLive(
        item: MockBarMenuItem, newProduct: MockCatalogProduct?, newBrand: MockBrand?,
    ) {
        writeMutex.withLock {
            // Invalidate any older in-flight Owner refresh before applying this mutation.
            generation.incrementAndGet()
            try {
                sendManualItemToServer(item, newProduct, newBrand, snapshot())
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(error: Exception) {
                runCatching { refresh() }
                throw error
            }
            refreshAfterWrite()
        }
    }

    override fun saveManualMenuItem(
        item: MockBarMenuItem, newProduct: MockCatalogProduct?, newBrand: MockBrand?,
    ) {
        val before = snapshot()
        write { sendManualItemToServer(item, newProduct, newBrand, before) }
    }

    override fun saveMenuItem(item: MockBarMenuItem) = saveManualMenuItem(item, null, null)

    private suspend fun confirmedWrite(operation: suspend () -> Unit) =
        confirmedWriteWithResult { operation(); true }

    private suspend fun confirmedWriteWithResult(operation: suspend () -> Boolean) {
        writeMutex.withLock {
            // Every new mutation supersedes the detached GET after import cancellation.
            generation.incrementAndGet()
            val writeConfirmed = try {
                operation()
            } catch(cancelled: CancellationException) {
                throw cancelled
            } catch(error: Exception) {
                runCatching { refresh() }
                throw error
            }
            refreshAfterWrite(writeConfirmed)
        }
    }

    suspend fun setSoldOutLive(itemId: String, value: Boolean) = confirmedWrite {
        val item = snapshot().menuItems.firstOrNull { it.barMenuItemId == itemId }
            ?: error("메뉴가 없어요.")
        acceptMenu(item.barId, remote.setSoldOut(item.barId, itemId, value))
    }

    suspend fun deleteMenuItemLive(itemId: String) = confirmedWrite {
        val item = snapshot().menuItems.firstOrNull { it.barMenuItemId == itemId }
            ?: error("메뉴가 없어요.")
        acceptMenu(item.barId, remote.deleteMenuItem(item.barId, itemId,
            versionByBar[item.barId] ?: error("메뉴 버전을 불러와 주세요.")))
    }

    suspend fun clearMenuForBarLive(barId: String) = confirmedWrite {
        acceptMenu(barId, remote.resetMenu(barId, versionByBar[barId]))
    }

    suspend fun confirmMenuInformationLive(barId: String) = confirmedWrite {
        acceptBar(remote.confirmMenu(barId, versionByBar[barId]))
    }

    suspend fun cancelPhotoImportLive(importId: String) {
        // The POST is authoritative. Never show success or delete local
        // photo copies until the server actually acknowledges cancellation.
        val queuedAt = SystemClock.elapsedRealtime()
        writeMutex.withLock {
            if (BuildConfig.DEBUG) Log.d("BottleMapPerf",
                "photo_cancel_mutex_wait_ms=${SystemClock.elapsedRealtime() - queuedAt}")
            val cancelStarted = SystemClock.elapsedRealtime()
            val confirmed = remote.cancelMenuImport(importId)
            if (BuildConfig.DEBUG) Log.d("BottleMapPerf",
                "photo_cancel_http_ms=${SystemClock.elapsedRealtime() - cancelStarted}")
            check(confirmed.menuImportId == importId && confirmed.status == "canceled") {
                "메뉴판 작업 취소 결과를 확인하지 못했어요."
            }
            // Invalidate any older full Owner GET before updating local state.
            val requested = generation.incrementAndGet()
            val previous = when (val current = state.value) {
                is MockOwnerLoadState.Ready -> current.snapshot
                is MockOwnerLoadState.Empty -> current.snapshot
                else -> lastReadySnapshot
            }
            publishSnapshot(ownerSnapshotAfterConfirmedCancel(previous, importId))
            // Full refresh is best effort and must not hold the confirm sheet
            // open after the server has already canceled the import.
            scope.launch {
                try {
                    refresh(requested)
                    lastRefreshWarning = null
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: Exception) {
                    lastRefreshWarning =
                        "취소는 완료됐지만 목록을 새로고침하지 못했어요. 다시 불러와 주세요."
                }
            }
        }
    }

    override fun setSoldOut(barMenuItemId: String, value: Boolean) {
        val row = snapshot().menuItems.firstOrNull { it.barMenuItemId == barMenuItemId }
            ?: error("메뉴가 없어요.")
        write { acceptMenu(row.barId, remote.setSoldOut(row.barId, barMenuItemId, value)) }
    }

    override fun deleteMenuItem(barMenuItemId: String) {
        val row = snapshot().menuItems.firstOrNull { it.barMenuItemId == barMenuItemId }
            ?: error("메뉴가 없어요.")
        write {
            acceptMenu(row.barId, remote.deleteMenuItem(row.barId, barMenuItemId,
                versionByBar[row.barId] ?: error("메뉴 버전을 불러와 주세요.")))
        }
    }

    override fun clearMenuForBar(barId: String) {
        write { acceptMenu(barId, remote.resetMenu(barId, versionByBar[barId])) }
    }

    override fun confirmMenuInformation(barId: String, confirmedAtEpochMs: Long) {
        write { acceptBar(remote.confirmMenu(barId, versionByBar[barId])) }
    }

    /** Called asynchronously by the existing registration form; never show success before HTTP 201 + photo PUT. */
    suspend fun cancelOwnerApplicationLive(applicationId: String) {
        val subject = accessToken()?.let(::sessionKey)
        val application = remote.cancelOwnerApplication(applicationId)
        acceptApplication(application)
        if(subject != null) withContext(Dispatchers.IO) {
            pendingCoverStore.remove(subject, applicationId,
                application.businessRegistrationNumber)
        }
        refreshAfterWrite()
    }

    suspend fun loadExistingOwnerApplicationLive(applicationId: String) {
        val existing = remote.getMyApplications().firstOrNull { it.applicationId == applicationId }
            ?: error("기존 신청 내역을 확인하지 못했어요.")
        acceptApplication(existing)
    }

    suspend fun verifyBusinessBeforeApplicationLive(
        registrationNumber: String, representativeName: String, openingDate: String,
    ): String = remote.verifyBusinessRegistration(
        registrationNumber, representativeName, openingDate,
    ).result

    /** Returns whether the representative photo must be kept locally until approval. */
    suspend fun submitRegistrationDraftLive(): Boolean {
        val draft = snapshot().registrationDraft
            ?: error("등록 신청 정보를 먼저 입력해 주세요.")
        com.zerotoone.bottlemap.ui.owner.registrationPhoneError(draft)?.let {
            throw com.zerotoone.bottlemap.ui.common.UserInputException(it)
        }
        requireLiveApplicationPhoneConsent(draft)
        val body = mutableMapOf<String, Any?>(
            "applicationType" to if(draft.kind == MockApplicationKind.EXISTING_BAR)
                "existing_bar" else "new_bar",
            "businessRegistrationNumber" to draft.businessNumberDigits,
            "representativeName" to draft.representativeName,
            "openingDate" to draft.openingDateIso,
            "contactPhone" to draft.contactPhone,
            "contactPhonePublic" to draft.contactPhonePublic,
        )
        if(draft.kind == MockApplicationKind.EXISTING_BAR) {
            body["barId"] = requireNotNull(draft.existingBarId)
            // Existing schema accepts applicantNote, not proposedBar.phone for an existing bar.
            // Preserve the applicant's choice in the operator-only note; never request public use after decline.
            body["applicantNote"] = com.zerotoone.bottlemap.ui.owner.existingBarPublicPhoneNote(draft)
        } else {
            body["proposedBar"] = mapOf(
                "name" to draft.proposedBarName,
                "address" to listOf(draft.proposedBarAddress, draft.proposedBarAddressDetail)
                    .filter { it.isNotBlank() }.joinToString(" "),
                // Explicitly linked contacts use the server's owner-contact fallback.
                "phone" to draft.proposedBusinessPhone,
                "phonePublic" to requireNotNull(draft.phonePublic),
            )
        }
        // If POST succeeded but the image PUT failed, retry the same pending application.
        val ownerSubject = accessToken()?.let(::sessionKey)
            ?: error("로그인 후 신청해 주세요.")
        if(draft.kind == MockApplicationKind.NEW_BAR) {
            val coverUri = draft.applicantGallery.firstOrNull()?.uri
                ?: error("대표 사진을 선택해 주세요.")
            // Stage before POST: if Android is terminated after a server-side
            // success, GET /me/owner-applications can recover the association.
            withContext(Dispatchers.IO) {
                val cover = prepareGalleryPhoto(coverUri)
                pendingCoverStore.stage(ownerSubject, draft.businessNumberDigits, cover.bytes)
            }
        }
        val existing = remote.getMyApplications().firstOrNull {
            matchesPendingOwnerApplication(it, draft)
        }
        existing?.let { requirePendingApplicationPhone(it,draft) }
        // Never reuse a retry ID belonging to another bar or another draft.
        val cachedId = pendingApplicationId?.takeIf { it == existing?.applicationId }
        val application = if (cachedId != null || existing != null) requireNotNull(existing)
            else remote.submitOwnerApplication(body)
        acceptApplication(application)
        val applicationId = application.applicationId
        pendingApplicationId = applicationId
        var coverUploadDeferred = false
        if(draft.kind == MockApplicationKind.NEW_BAR) {
            withContext(Dispatchers.IO) {
                pendingCoverStore.attach(ownerSubject,draft.businessNumberDigits,applicationId)
            }
            val bytes=withContext(Dispatchers.IO) {
                pendingCoverStore.read(ownerSubject,applicationId)
            } ?: error("선택한 대표 사진을 찾지 못했어요.")
            try {
                acceptApplication(remote.uploadApplicationCoverPhoto(applicationId,
                    com.zerotoone.bottlemap.data.PreparedMenuImage(
                        filename="owner-cover.jpg",mimeType="image/jpeg",bytes=bytes)))
                withContext(Dispatchers.IO) {
                    pendingCoverStore.remove(ownerSubject,applicationId,draft.businessNumberDigits)
                }
            } catch(e: com.zerotoone.bottlemap.network.BottleMapApiException) {
                // Old servers have no cover upload route: retain private staged JPEG
                // for the existing after-approval attachment fallback.
                if(e.httpStatus != 404 || e.code != "HTTP_404") throw e
                coverUploadDeferred = true
            }
        }
        if(draft.initialMenuPhotos.isNotEmpty()) {
            val preparer = ImageUploadPreparer(app.contentResolver)
            val images = draft.initialMenuPhotos.map { photo ->
                preparer.prepare(Uri.parse(photo.uri))
            }
            acceptApplication(remote.uploadApplicationMenuPhotos(applicationId, images))
        }
        pendingApplicationId = null
        local.saveRegistrationDraft(null)
        refreshAfterWrite()
        return coverUploadDeferred
    }

    suspend fun readBusinessCertificateLive(uri: String):
        com.zerotoone.bottlemap.network.OwnerCertificateOcrDto {
        val prepared = ImageUploadPreparer(app.contentResolver).prepare(Uri.parse(uri))
        return remote.readBusinessCertificate(prepared)
    }

    suspend fun searchExistingBarCandidatesLive(query: String) {
        val trimmed=query.trim()
        if(trimmed.length < 2 || trimmed.length > 100) return
        val matches=com.zerotoone.bottlemap.network.ApiClient.call {
            com.zerotoone.bottlemap.network.ApiClient.api.searchBarNames(trimmed, limit=20)
        }
        val before=snapshot()
        val (canClaim, alreadyManaged) =
            partitionOwnerApplicationBarCandidates(matches.items)
        publishSnapshot(before.copy(
            existingBarCandidates = canClaim,
            claimedBarCandidates = alreadyManaged,
        ))
    }

    suspend fun searchCatalogBrandsLive(query: String) {
        val trimmed=query.trim()
        if(trimmed.length<2 || trimmed.length>100) return
        val matches=remote.searchCatalogBrands(trimmed)
        val mapped=matches.map {
            MockBrand(it.brandId,it.canonicalName,it.matchedAlias)
        }
        val ids=mapped.mapTo(mutableSetOf()) { it.brandId }
        val previous=snapshot()
        publishSnapshot(previous.copy(
            brands=previous.brands.filterNot { it.brandId in ids } + mapped
        ))
    }

    suspend fun searchCatalogLive(query: String):
        List<com.zerotoone.bottlemap.network.OwnerCatalogProductDto> {
        val trimmed = query.trim()
        if(trimmed.isEmpty() || trimmed.length > 100) return emptyList()
        val results = remote.searchCatalogProducts(trimmed)
        val before = snapshot()
        publishSnapshot(before.copy(
            // New catalogue responses override cached activation flags.
            products = (results.map { item ->
                MockCatalogProduct(item.productId, item.brandId, item.displayName,
                    item.category, item.ageYears, item.editionName,
                    abvPercent = item.abv, isActive = item.isActive,
                    matchedAlias = item.matchedAlias)
            } + before.products).distinctBy { it.productId },
            brands = (before.brands + results.map {
                MockBrand(it.brandId, it.brandName)
            }).distinctBy { it.brandId },
        ))
        return results
    }

    /** Uploads actual Stage 7 image bytes before navigation; no local fixture job. */
    suspend fun submitPhotoImportLive(barId: String, photos: List<MockPhoto>): String {
        require(photos.isNotEmpty()) { "메뉴판 사진을 선택해 주세요." }
        val preparer = ImageUploadPreparer(app.contentResolver)
        val images = photos.map { photo -> preparer.prepare(Uri.parse(photo.uri)) }
        val fingerprint = photos.map { it.uri }
        val key = if(pendingPhotoRetryBarId == barId &&
            pendingPhotoRetry?.first == fingerprint)
            requireNotNull(pendingPhotoRetry).second
        else java.util.UUID.randomUUID().toString()
        pendingPhotoRetryBarId = barId
        pendingPhotoRetry = fingerprint to key
        val accepted = remote.uploadMenuImport(
            barId = barId,
            images = images,
            // Existing backend supports partial_update; never request full_replace.
            mode = "partial_update",
            idempotencyKey = key,
        )
        pendingPhotoRetry = null
        pendingPhotoRetryBarId = null
        val job = MockMenuImport(
            menuImportId = accepted.menuImportId, barId = barId,
            status = MockImportStatus.PROCESSING, reviewVersion = 1,
            imageCount = accepted.imageCount,
            images = photos.mapIndexed { index, photo ->
                MockPhotoExtraction(photo.photoId, photo.uri, index + 1, emptyList())
            },
        )
        val before = snapshot()
        publishSnapshot(before.copy(
            imports = before.imports.filterNot { it.menuImportId == job.menuImportId } + job))
        return accepted.menuImportId
    }

    /** Poll only real server statuses; the backend controls the OCR/matching pipeline. */
    suspend fun pollPhotoImportLive(importId: String): MockImportStatus {
        val dto = remote.getMenuImport(importId)
        val before = snapshot()
        val old = before.imports.firstOrNull { it.menuImportId == importId }
        val status = menuImportStatus(dto.status)
        val extraBrands = dto.images.flatMap { image ->
            image.items.flatMap { item -> item.candidates.map { candidate ->
                MockBrand(candidate.brandId, candidate.brandName)
            } }
        }.distinctBy { it.brandId }
        val extraProducts = dto.images.flatMap { image ->
            image.items.flatMap { item -> item.candidates.map { c ->
                MockCatalogProduct(c.productId, c.brandId, c.displayName,
                    c.category, c.ageYears, c.editionName, abvPercent = c.abv)
            } }
        }.distinctBy { it.productId }
        val images = if(dto.status == "ready_for_review") dto.images.map { image ->
            val prior = old?.images?.firstOrNull { it.imageOrder == image.imageOrder }
            MockPhotoExtraction(
                imageId = image.imageId,
                sourceUri = currentReviewImageUri(prior?.sourceUri, image.imageUrl),
                imageOrder = image.imageOrder,
                lines = image.items.map { item ->
                    val kind = when(item.effectiveLineType) {
                        "product" -> MockLineKind.PRODUCT
                        "unknown" -> MockLineKind.UNKNOWN
                        else -> MockLineKind.NON_PRODUCT
                    }
                    val options = item.options.map { option ->
                        MockMenuOption(
                            optionId = option.extractedOptionId,
                            label = option.extractedOptionLabel,
                            pourMl = option.extractedPourMl
                                ?: if(option.extractedOptionLabel?.lowercase() in
                                    listOf("bottle", "병")) null else
                                    before.bars.firstOrNull { it.barId == (old?.barId ?: dto.barId) }
                                        ?.defaultPourMl ?: 30,
                            priceKrw = option.extractedPriceKrw ?: 0,
                        )
                    }
                    val exact = item.initialResolutionStatus == "exact_match" &&
                        item.proposedProductId != null && kind == MockLineKind.PRODUCT &&
                        options.isNotEmpty() && options.all { it.priceKrw > 0 }
                    val automatic = when {
                        kind == MockLineKind.NON_PRODUCT ->
                            MockReviewDecision(MockDecisionKind.CONFIRM_NON_PRODUCT)
                        exact -> MockReviewDecision(MockDecisionKind.SELECT_PRODUCT,
                            productId = item.proposedProductId, correctedOptions = options)
                        else -> null
                    }
                    MockExtractedLine(
                        extractedItemId = item.extractedItemId,
                        sourceText = item.rawText,
                        kind = kind, suggestedProductId = item.proposedProductId,
                        candidateProductIds = item.candidates.map { it.productId },
                        options = options, decision = automatic,
                        needsPriceEntry = options.isEmpty() || options.any { it.priceKrw <= 0 },
                        sourceBox = item.sourceBox,
                        mockAutoAccepted = exact,
                    )
                },
            )
        } else old?.images.orEmpty()
        val priceCheckedImages = if(status == MockImportStatus.READY_FOR_REVIEW)
            requirePhotoPriceReviewOnConflict(images) else images
        val job = (old ?: MockMenuImport(
            menuImportId = importId, barId = dto.barId ?: before.selectedBarId.orEmpty(),
            status = status, reviewVersion = dto.reviewVersion ?: 1, images = images,
        )).copy(
            status = status,
            reviewVersion = dto.reviewVersion ?: old?.reviewVersion ?: 1,
            images = priceCheckedImages,
            imageCount = maxOf(old?.imageCount ?: 0,dto.progress?.totalImages ?: 0,
                priceCheckedImages.size),
            completedImages = dto.progress?.completedImages ?: old?.completedImages ?: 0,
            failureReason = dto.failure?.let { "메뉴판을 읽지 못했어요. 사진을 확인하고 다시 올려 주세요." },
            failureCode = dto.failure?.let { com.zerotoone.bottlemap.telemetry.ErrorCode.from(it.code) },
        )
        publishSnapshot(before.copy(
            imports = before.imports.filterNot { it.menuImportId == importId } + job,
            brands = (before.brands + extraBrands).distinctBy { it.brandId },
            products = (before.products + extraProducts).distinctBy { it.productId },
        ))
        return status
    }

    /** Apply all item decisions in one backend transaction, and never accept removals. */
    /**
     * Returns the server-confirmed number of additions only when this call
     * received a successful review-and-apply response. An import that another
     * client already applied has no observable count on this request.
     */
    private val publishedUnlinkedCounts=java.util.concurrent.ConcurrentHashMap<String,Int>()
    internal fun publishedUnlinkedWhiskyCount(importId:String):Int?=publishedUnlinkedCounts[importId]

    suspend fun publishPhotoImportLive(importId: String, version: Int): Int? {
        publishedUnlinkedCounts.remove(importId)
        val current = snapshot()
        val job = current.imports.firstOrNull { it.menuImportId == importId }
            ?: error("메뉴판 작업이 없어요.")
        val original = remote.getMenuImport(importId)
        if (!photoImportNeedsApply(original, importId, version)) {
            // Another client committed the same import while this client
            // prepared the decisions. Sync best-effort; do not POST again.
            // Never manufacture a "server-confirmed 0 additions" here:
            // the actual POST response was never received by this client.
            runCatching { pollPhotoImportLive(importId) }
            return null
        }
        require(conflictingReviewedPhotoPrices(job).isEmpty()) {
            "같은 메뉴·용량에 다른 가격을 입력했어요. 가격을 하나로 맞춘 후 게시해 주세요."
        }
        val decisions = job.images.flatMap { it.lines }.associateBy { it.extractedItemId }
        val defaultPour = current.bars.firstOrNull { it.barId == job.barId }
            ?.defaultPourMl ?: 30
        // Server §8.12 merges all lines targeting the same catalog product or
        // normalized bar-local name. Compute serving ownership for that group
        // before retaining any of the existing menu tuples.
        val originalItems = original.images.flatMap { it.items }
        val targetByLine = originalItems.mapNotNull { source ->
            val chosen = decisions[source.extractedItemId]?.decision
                ?: return@mapNotNull null
            val target = when (chosen.kind) {
                MockDecisionKind.SELECT_PRODUCT -> "product:" + requireNotNull(chosen.productId)
                MockDecisionKind.CREATE_PRODUCT -> {
                    val name = chosen.displayNameOverride ?: chosen.newProduct?.name
                        ?: source.extractedProductName.orEmpty()
                    "name:" + PhotoReviewRules.normalizedUnlinkedMenuName(name)
                }
                else -> null
            }
            target?.let { source.extractedItemId to it }
        }.toMap()
        val groupLines = originalItems.mapNotNull { source ->
            targetByLine[source.extractedItemId]?.let { it to source.extractedItemId }
        }.groupBy({ it.first }, { it.second })
        val reviewedKeys = originalItems.filter {
            it.extractedItemId in targetByLine
        }.associate { source ->
            val chosen = requireNotNull(decisions[source.extractedItemId]?.decision)
            val whisky = when (chosen.kind) {
                MockDecisionKind.SELECT_PRODUCT -> true
                MockDecisionKind.CREATE_PRODUCT -> chosen.newProduct?.category == "whisky"
                else -> false
            }
            source.extractedItemId to ownerFinalReviewOptions(
                source, chosen, defaultPour, whisky,
            ).map { option ->
                servingIdentityKey(
                    option["pourMl"] as Int?, option["optionLabel"] as String?,
                )
            }.toSet()
        }
        fun retainedFor(
            itemId: String, existing: List<MockMenuOption>,
        ): List<MockMenuOption> {
            val key = targetByLine[itemId] ?: return existing
            return ownerRetainedOptionsForGroupedLine(
                itemId, groupLines[key].orEmpty(), reviewedKeys, existing,
            )
        }

        // Validate the COMPLETE request before the first network write.
        val itemDecisions = originalItems.map { item ->
            val chosen = decisions[item.extractedItemId]?.decision
                ?: error("확인하지 않은 메뉴가 있어요.")
            when(chosen.kind) {
                MockDecisionKind.SELECT_PRODUCT -> mapOf(
                    "action" to "select_existing_product",
                    "extractedItemId" to item.extractedItemId,
                    "finalLineType" to "product",
                    "productId" to requireNotNull(chosen.productId),
                    "correctedProductName" to chosen.displayNameOverride,
                    "options" to ownerFinalReviewOptions(
                        item, chosen, defaultPour, true,
                        retainedFor(item.extractedItemId,
                            ownerPhotoSelectionExistingOptions(
                                current, original, job.barId, item.extractedItemId,
                                requireNotNull(chosen.productId),
                            )),

                    ),
                )
                MockDecisionKind.CREATE_PRODUCT -> {
                    // Internal legacy enum means an owner-confirmed unlinked item.
                    // The owner NEVER creates shared products/brands/aliases.
                    val kind = if (chosen.newProduct?.category == "whisky") "whisky" else "other"
                    // Use the confirmed Owner name, never a raw OCR price
                    // line or a silently truncated string.
                    val name = chosen.displayNameOverride
                        ?: chosen.newProduct?.name ?: item.extractedProductName
                    require(name != null && name.trim().length in 1..200) {
                        "메뉴 이름은 1~200자로 입력해 주세요."
                    }
                    mapOf(
                        "action" to "publish_without_product",
                        "extractedItemId" to item.extractedItemId,
                        "finalLineType" to "product",
                        "kind" to kind,
                        "correctedProductName" to name.trim(),
                        "options" to ownerFinalReviewOptions(
                            item, chosen, defaultPour, kind == "whisky",
                            existingOptions = retainedFor(item.extractedItemId,
                                ownerExistingUnlinkedOptions(current, job.barId, name.trim())),

                        ),
                    )
                }
                MockDecisionKind.CONFIRM_NON_PRODUCT -> mapOf(
                    "action" to "confirm_non_product",
                    "extractedItemId" to item.extractedItemId,
                    "finalLineType" to if(item.effectiveLineType == "product") "unknown"
                        else item.effectiveLineType,
                )
                MockDecisionKind.EXCLUDE -> mapOf(
                    "action" to "reject",
                    "extractedItemId" to item.extractedItemId,
                    "finalLineType" to item.effectiveLineType,
                )
            }
        }
        val publishedIds = decisions.filterValues { decision ->
            decision.decision?.kind in listOf(MockDecisionKind.SELECT_PRODUCT,
                MockDecisionKind.CREATE_PRODUCT)
        }.keys
        // Partial update: never remove an existing menu without explicit intent.
        val changes = original.proposedChanges.map { change ->
            com.zerotoone.bottlemap.network.ChangeDecisionDto(
                changeId = change.changeId,
                decision = photoImportChangeDecision(change, publishedIds),
            )
        }
        val result = remote.reviewAndApply(importId,
            com.zerotoone.bottlemap.network.ReviewAndApplyRequestDto(
                reviewVersion = version,
                itemDecisions = itemDecisions,
                changeDecisions = changes,
            ))
        publishedUnlinkedCounts[importId]=result.result.unlinkedWhisky
        // No post-publish manual edits: a 200 review result is already committed.
        // Avoid changing discounts/options in follow-up writes or retrying the import.
        publishSnapshot(current.copy(imports = current.imports.map {
            if(it.menuImportId == importId) it.copy(
                status = MockImportStatus.APPLIED,
                publishedAddedCount = result.result.added,
                publishedNewProductCount = 0,
            ) else it
        }))
        val refreshError = runCatching { refresh() }.exceptionOrNull()
        lastPublishWarning = listOfNotNull(
            result.result.unlinkedWhisky.takeIf { it > 0 }?.let {
                "BottleMap에 처음 등록되는 위스키가 있어요. 운영자가 확인한 후에 검색돼요."
            },
            refreshError?.let { "게시 후 최신 메뉴를 새로고침하지 못했어요." },
        ).joinToString("\n").ifEmpty { null }
        return result.result.added
    }

    // Local-only interactions that have no published server equivalent must not fake a save.
    override fun registerApplication(application: MockOwnerApplication) =
        error("신청서는 서버 등록을 사용해야 합니다.")
    override fun submitRegistrationDraftForFixture(): String =
        error("실제 신청 접수 API 연결 전에는 신청을 완료할 수 없습니다.")
    override fun approveForFixture(applicationId: String, bar: MockBar) =
        error("매장 승인은 운영자 웹에서 진행합니다.")
    override fun closeApplicationForFixture(applicationId: String, status: MockApplicationStatus) {
        require(status == MockApplicationStatus.CANCELED) { "운영자만 상태를 변경할 수 있습니다." }
        write { remote.cancelOwnerApplication(applicationId) }
    }

    override fun saveRegistrationDraft(draft: MockRegistrationDraft?) =
        synchronized(registrationDraftLock) {
            local.saveRegistrationDraft(draft)
            // Keep the fallback snapshot equally current while Owner refresh
            // is in flight; preserve the form even when refresh finishes last.
            lastReadySnapshot = lastReadySnapshot.copy(registrationDraft = draft)
        }
    override fun seedExistingCandidateForFixture(bar: MockBar) =
        error("매장 검색은 서버 검색 API를 사용해 주세요.")
    override fun dismissRejectedForFixture(applicationId: String) =
        local.dismissRejectedForFixture(applicationId)
    override fun dismissCanceledApplication(applicationId: String) = synchronized(registrationDraftLock) {
        val subject = checkNotNull(sessionSubject)
        val current = snapshot()
        require(current.applications.any { it.applicationId == applicationId && it.status == MockApplicationStatus.CANCELED })
        val dismissed = hiddenApplications.getStringSet(subject, emptySet()).orEmpty() + applicationId
        hiddenApplications.edit().putStringSet(subject, dismissed).apply()
        publishSnapshot(current)
    }

    override suspend fun closeBar(barId: String) = writeMutex.withLock {
        generation.incrementAndGet()
        val subject = checkNotNull(sessionSubject)
        check(accessToken()?.let(::sessionKey) == subject)
        val closed = try {
            val result = remote.closeBar(barId)
            check(result.barId == barId && result.status == "closed")
            OwnerClosedBar(barId, result.name, Instant.parse(result.closedAt).toEpochMilli())
        } catch (failure: BottleMapApiException) {
            if (failure.httpStatus != 403 && failure.code != "BAR_CLOSED") throw failure
            val card = remote.getMyBars().closedBars.firstOrNull { it.barId == barId } ?: throw failure
            OwnerClosedBar(barId, card.name, Instant.parse(card.closedAt).toEpochMilli())
        }
        if (accessToken()?.let(::sessionKey) == subject && sessionSubject == subject) {
            val current = snapshot()
            publishSnapshot(current.copy(
                bars = current.bars.filterNot { it.barId == barId },
                closedBars = listOf(closed) + current.closedBars.filterNot { it.barId == barId },
                selectedBarId = current.selectedBarId.takeUnless { it == barId },
                imports = current.imports.filterNot { it.barId == barId },
                menuItems = current.menuItems.filterNot { it.barId == barId },
            ))
        }
    }

    override suspend fun hideClosedBar(barId: String) = writeMutex.withLock {
        generation.incrementAndGet()
        val subject = checkNotNull(sessionSubject)
        check(accessToken()?.let(::sessionKey) == subject)
        remote.hideClosedBar(barId)
        if (accessToken()?.let(::sessionKey) == subject && sessionSubject == subject) {
            val current = snapshot()
            publishSnapshot(current.copy(closedBars = current.closedBars.filterNot { it.barId == barId }))
        }
    }

    private fun acceptBarChange(barId: String, result: com.zerotoone.bottlemap.network.BarChangeRequestDto?) {
        val now = snapshot()
        val changes = if (result == null) now.barChangeRequests - barId else {
            check(result.barId == barId)
            val fields = result.requested
            val status = OwnerBarChangeStatus.valueOf(result.status.uppercase(java.util.Locale.ROOT))
            now.barChangeRequests + (barId to OwnerBarChange(
                result.changeRequestId, result.barId, status,
                OwnerBarChangeFields(fields.name, fields.address, fields.latitude, fields.longitude,
                    phoneChanged = fields.phoneRemoved || fields.phone != null, phone = fields.phone),
                result.rejectionReason,
            ))
        }
        publishSnapshot(now.copy(barChangeRequests = changes), keepBarChanges = false)
    }

    private suspend fun refreshBarChange(barId: String, subject: String) {
        val hidden = hiddenRejectedChanges.getStringSet(subject, emptySet()).orEmpty()
        val newest = remote.getBarChangeRequests(barId).firstOrNull { request ->
            request.dismissedAt == null && !(request.status == "rejected" && request.changeRequestId in hidden)
        }
        if (accessToken()?.let(::sessionKey) != subject || sessionSubject != subject) return
        if (newest?.status == "approved" && snapshot().barChangeRequests[barId]?.let {
                it.id == newest.changeRequestId && it.status == OwnerBarChangeStatus.APPROVED
            } != true) {
            val bar = remote.getOwnedBar(barId)
            if (accessToken()?.let(::sessionKey) != subject || sessionSubject != subject) return
            acceptBar(bar)
        }
        acceptBarChange(barId, newest)
    }

    override suspend fun loadBarChange(barId: String) = writeMutex.withLock {
        val subject = accessToken()?.let(::sessionKey) ?: return@withLock
        if (sessionSubject == subject) refreshBarChange(barId, subject)
    }

    override suspend fun requestBarChange(barId: String, fields: OwnerBarChangeFields) = writeMutex.withLock {
        val subject = checkNotNull(accessToken()?.let(::sessionKey))
        check(sessionSubject == subject)
        val body = buildMap<String, Any> {
            fields.name?.let { put("name", it) }
            fields.address?.let { put("address", it) }
            fields.latitude?.let { put("latitude", it) }
            fields.longitude?.let { put("longitude", it) }
            if (fields.phoneChanged) put("phone", fields.phone.orEmpty())
        }
        try {
            val result = remote.requestBarChange(barId, body)
            if (accessToken()?.let(::sessionKey) == subject && sessionSubject == subject) {
                check(result.status == "pending")
                acceptBarChange(barId, result)
            }
        } catch (failure: BottleMapApiException) {
            if (failure.code == "BAR_CHANGE_REQUEST_EXISTS") refreshBarChange(barId, subject)
            throw failure
        }
    }

    override suspend fun cancelBarChange(request: OwnerBarChange) = writeMutex.withLock {
        val subject = checkNotNull(accessToken()?.let(::sessionKey))
        check(sessionSubject == subject)
        try {
            if (request.status == OwnerBarChangeStatus.REJECTED) {
                remote.dismissBarChange(request.id)
                if (accessToken()?.let(::sessionKey) == subject && sessionSubject == subject) {
                    val hidden = hiddenRejectedChanges.getStringSet(subject, emptySet()).orEmpty()
                    hiddenRejectedChanges.edit().putStringSet(subject, hidden + request.id).apply()
                    acceptBarChange(request.barId, null)
                }
                return@withLock
            }
            val result = remote.cancelBarChange(request.id)
            if (accessToken()?.let(::sessionKey) == subject && sessionSubject == subject) {
                check(result.status == "canceled" && result.changeRequestId == request.id)
                acceptBarChange(request.barId, result)
            }
        } catch (failure: BottleMapApiException) {
            if (failure.code in setOf("INVALID_CHANGE_REQUEST_STATE", "BAR_CHANGE_REQUEST_NOT_FOUND")) {
                refreshBarChange(request.barId, subject)
            }
            throw failure
        }
    }

    override suspend fun setBarPublic(barId: String, public: Boolean) = confirmedWrite {
        acceptBar(remote.updateBar(barId, mapOf("status" to if (public) "active" else "inactive")))
    }

    override suspend fun setBarPhonePublic(barId: String, public: Boolean) = confirmedWrite {
        acceptBar(remote.updateBar(barId, mapOf("phonePublic" to public)))
    }
    override fun saveBrand(brand: MockBrand) =
        error("브랜드는 메뉴 저장 시 함께 등록해 주세요.")
    override fun saveCatalogProduct(product: MockCatalogProduct) =
        error("상품은 메뉴 저장 시 함께 등록해 주세요.")
    private fun operatingExceptionBody(exception: MockOperatingException):
        Map<String, Any?> {
        val fields = mutableMapOf<String, Any?>("note" to exception.note)
        when(exception.kind) {
            MockExceptionKind.CLOSED_TODAY -> {
                fields["kind"] = "closed_today"
                fields["date"] = date(exception.fromEpochDay)
            }
            MockExceptionKind.CUSTOM_HOURS -> {
                fields["kind"] = "custom_hours"
                fields["date"] = date(exception.fromEpochDay)
                fields["openTime"] = time(exception.openMinutes)
                fields["closeTime"] = time(exception.closeMinutes)
            }
            MockExceptionKind.VACATION -> {
                fields["kind"] = "vacation"
                fields["startDate"] = date(exception.fromEpochDay)
                fields["endDate"] = date(exception.toEpochDay)
            }
        }
        return fields
    }

    suspend fun applyOperatingExceptionLive(barId: String, exception: MockOperatingException) =
        confirmedWrite { acceptBar(remote.setOperatingException(barId, operatingExceptionBody(exception))) }

    suspend fun cancelOperatingExceptionLive(barId: String) =
        confirmedWrite { acceptBar(remote.removeOperatingException(barId)) }

    override fun applyOperatingException(barId: String, exception: MockOperatingException) {
        write { acceptBar(remote.setOperatingException(barId, operatingExceptionBody(exception))) }
    }
    override fun cancelOperatingException(barId: String, exceptionId: String) {
        write { acceptBar(remote.removeOperatingException(barId)) }
    }

    override fun startPhotoImport(
        barId: String, selectedUris: List<String>, fixture: MockPhotoExtractionSource,
    ): String = error("서버 사진 업로드를 사용해 주세요.")
    override fun queuePhotoImport(barId: String, photos: List<MockPhoto>): String =
        error("사진 업로드 API 연결 전에는 가짜 작업을 만들지 않습니다.")
    override fun finishPhotoImport(importId: String, source: MockPhotoExtractionSource): MockImportStatus =
        MockImportStatus.PROCESSING
    override fun cancelPhotoImport(importId: String) {
        write {
            remote.cancelMenuImport(importId)
            val before = snapshot()
            publishSnapshot(before.copy(imports = before.imports.map {
                if(it.menuImportId == importId)
                    it.copy(status = MockImportStatus.CANCELED) else it
            }))
        }
    }
    override fun discardPhotoImport(importId: String) = cancelPhotoImport(importId)
    override fun resetPhotoReview(importId: String, expectedVersion: Int) {
        val before = snapshot()
        val job = before.imports.firstOrNull { it.menuImportId == importId }
            ?: error("메뉴판 작업을 찾지 못했어요.")
        require(job.reviewVersion == expectedVersion) { "REVIEW_OUTDATED" }
        val reset = job.copy(images = job.images.map { image ->
            image.copy(lines = image.lines.map { line ->
                if(line.mockAutoAccepted || (line.kind == MockLineKind.NON_PRODUCT &&
                    line.decision?.kind == MockDecisionKind.CONFIRM_NON_PRODUCT)) line
                else line.copy(decision = null)
            })
        })
        publishSnapshot(before.copy(imports = before.imports.map {
            if(it.menuImportId == importId) reset else it
        }))
    }
    override fun retryFailedPhotoImport(importId: String): String =
        error("사진을 다시 선택해 등록해 주세요.")
    override fun decideLine(
        importId: String, extractedItemId: String, expectedVersion: Int,
        decision: MockReviewDecision,
    ) {
        // Stage 8 edits are an uncommitted local review draft, not a server-side action.
        // The server accepts the complete set of decisions at review-and-apply.
        val job=snapshot().imports.firstOrNull { it.menuImportId==importId }
            ?: error("메뉴판 작업이 없어요.")
        val originalLine = job.images.flatMap { it.lines }.firstOrNull {
            it.extractedItemId == extractedItemId
        } ?: error("검수 항목을 찾지 못했어요.")
        decision.correctedOptions?.forEach { edited ->
            val extracted = originalLine.options.firstOrNull { it.optionId == edited.optionId }
            if(extracted != null) {
                validateReviewOptionClearing(edited, extracted)
            }
        }
        // Each itemDecisions[] is per extractedItemId (§8.1). The legacy
        // mock implementation expands EXCLUDE to related product lines and
        // requires a catalog brand for CREATE_PRODUCT. Neither rule applies
        // to the merged #164 owner bar-only review contract.
        local.stageLiveReviewDecision(importId, extractedItemId, expectedVersion, decision)
        lastReadySnapshot = snapshot()
    }
    override fun publishAddOnly(importId: String, expectedVersion: Int): Int =
        error("서버 사진 검수를 완료해야 합니다.")
    override fun preview(barId: String, nowEpochMs: Long): MockPreview? =
        local.preview(barId, nowEpochMs)
}

