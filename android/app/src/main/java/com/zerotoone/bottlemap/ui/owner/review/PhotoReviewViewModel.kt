package com.zerotoone.bottlemap.ui.owner.review

import com.zerotoone.bottlemap.telemetry.*
import com.zerotoone.bottlemap.ui.common.userMessage
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.network.menuWriteErrorText
import com.zerotoone.bottlemap.data.owner.review.PhotoReviewRepository
import com.zerotoone.bottlemap.data.owner.review.ReviewAlreadyAppliedException
import com.zerotoone.bottlemap.data.owner.review.ReviewVersionConflictException
import com.zerotoone.bottlemap.data.owner.review.ReviewDraftConflictException
import com.zerotoone.bottlemap.data.owner.review.ReviewDraftLocalEditingException
import com.zerotoone.bottlemap.data.owner.review.ReviewDraftTooLargeLocalException
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewRules.OptionField
import com.zerotoone.bottlemap.ui.owner.review.PhotoReviewRules.RematchOutcome
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface PhotoReviewLoad {
    data object Loading : PhotoReviewLoad
    data object Applied : PhotoReviewLoad
    data class Error(val message: String, val kind: ReviewLoadErrorKind = ReviewLoadErrorKind.OTHER) : PhotoReviewLoad
    data class Ready(val review: PhotoReviewState) : PhotoReviewLoad
}

enum class ReviewLoadErrorKind { NETWORK, AUTH, FORBIDDEN, OTHER }

/** Screen-safe message: never print Retrofit/OkHttp or coroutine diagnostics. */
internal fun reviewLoadError(error: Throwable): PhotoReviewLoad.Error {
    val api = error as? BottleMapApiException
    return when {
        api?.code == "NETWORK_ERROR" ->
            PhotoReviewLoad.Error("인터넷 연결을 확인한 뒤 다시 시도해 주세요.", ReviewLoadErrorKind.NETWORK)
        api?.httpStatus == 401 ->
            PhotoReviewLoad.Error("로그인이 만료됐어요. 다시 로그인해 주세요.", ReviewLoadErrorKind.AUTH)
        api?.httpStatus == 403 ->
            PhotoReviewLoad.Error("검수할 권한이 없어요. 매장 관리에서 권한을 확인해 주세요.", ReviewLoadErrorKind.FORBIDDEN)
        else ->
            PhotoReviewLoad.Error("검수 정보를 불러오지 못했어요. 다시 시도해 주세요.")
    }
}

enum class PublishFailure { NETWORK, SERVER, FORBIDDEN, VALIDATION, CONFLICT, AUTH, UNKNOWN }

sealed interface PublishOutcome {
    data class Submitting(val summary: ReviewStats, val newWhisky: Boolean) : PublishOutcome
    data class Checking(val summary: ReviewStats, val newWhisky: Boolean) : PublishOutcome
    data class Success(val summary: ReviewStats, val newWhisky: Boolean,
        val confirmedAddedCount: Int? = null) : PublishOutcome
    data class Failed(
        val summary: ReviewStats,
        val newWhisky: Boolean,
        val reason: PublishFailure,
        val detail: String? = null,
    ) : PublishOutcome
}

internal fun classifyPublishFailure(error: Throwable): PublishFailure {
    val api = error as? BottleMapApiException
    return when {
        api?.httpStatus == 401 || api?.code == "UNAUTHORIZED" -> PublishFailure.AUTH
        api?.httpStatus == 403 -> PublishFailure.FORBIDDEN
        api?.httpStatus == 409 || error is ReviewVersionConflictException || error is ReviewDraftConflictException ||
            error.message == "REVIEW_OUTDATED" -> PublishFailure.CONFLICT
        api?.httpStatus == 422 || error is IllegalArgumentException ->
            PublishFailure.VALIDATION
        api?.code == "NETWORK_ERROR" -> PublishFailure.NETWORK
        api?.httpStatus != null && api.httpStatus >= 500 -> PublishFailure.SERVER
        else -> PublishFailure.UNKNOWN
    }
}

sealed interface PhotoReviewEvent {
    data class Toast(val message: String) : PhotoReviewEvent
    /** Leave the photo flow for the existing menu-management screen. */
    data object Leave : PhotoReviewEvent
    data class FocusReviewName(val itemId: String) : PhotoReviewEvent
    data class FocusDetailName(val itemId: String) : PhotoReviewEvent
}

/**
 * State and transitions of the one-page review (v18 flow 02). Every user action of the
 * prototype has one method here; the composables only call them.
 */
class PhotoReviewViewModel(
    private val repository: PhotoReviewRepository,
    private val telemetry: Telemetry = AppTelemetry.current,
    private val clock: () -> Long = { System.nanoTime() / 1_000_000 },
) : ViewModel() {
    private var reviewStartedAt: Long? = null
    private var initialNeededCheck = CheckCount.ZERO
    private var measuredPublication = false
    private fun reviewOpened(state: PhotoReviewState) {
        if (reviewStartedAt != null) return
        reviewStartedAt = clock()
        initialNeededCheck = CheckCount.from(PhotoReviewRules.stats(state).pending.size)
        telemetry.log(TelemetryEvent.MenuReviewOpened)
    }
    private fun publicationConfirmed() {
        if (measuredPublication) return
        val started = reviewStartedAt ?: return
        measuredPublication = true
        telemetry.log(TelemetryEvent.MenuPublished(initialNeededCheck,
            ReviewTime.fromMillis((clock() - started).coerceAtLeast(0))))
    }
    private val _load = MutableStateFlow<PhotoReviewLoad>(PhotoReviewLoad.Loading)
    val load: StateFlow<PhotoReviewLoad> = _load.asStateFlow()
    private val _publishing = MutableStateFlow(false)
    val publishing: StateFlow<Boolean> = _publishing.asStateFlow()
    private val _savingDefaultPour = MutableStateFlow(false)
    val savingDefaultPour: StateFlow<Boolean> = _savingDefaultPour.asStateFlow()
    private val _draftProblem = MutableStateFlow<String?>(null)
    val draftProblem: StateFlow<String?> = _draftProblem.asStateFlow()
    private val _draftRetryable = MutableStateFlow(false)
    val draftRetryable: StateFlow<Boolean> = _draftRetryable.asStateFlow()
    private val _draftOversized = MutableStateFlow(false)
    val draftOversized: StateFlow<Boolean> = _draftOversized.asStateFlow()
    private val _draftConflictChoice = MutableStateFlow(false)
    val draftConflictChoice: StateFlow<Boolean> = _draftConflictChoice.asStateFlow()
    private val _draftEditingLocal = MutableStateFlow(false)
    val draftEditingLocal: StateFlow<Boolean> = _draftEditingLocal.asStateFlow()
    private val _draftResolving = MutableStateFlow(false)
    val draftResolving: StateFlow<Boolean> = _draftResolving.asStateFlow()
    private val localOnlyNotice = "이 기기에는 저장됐어요. 서버 저장을 다시 시도해 주세요."
    private val oversizedNotice =
        "이 기기에는 저장됐어요. 서버 256KB 제한을 초과했어요. 입력 내용을 줄이면 서버에 저장할 수 있어요."
    private val _publishOutcome = MutableStateFlow<PublishOutcome?>(null)
    val publishOutcome: StateFlow<PublishOutcome?> = _publishOutcome.asStateFlow()

    private val draftSaveMutex = Mutex()
    // Device file IO must never queue behind a slow remote PUT.
    private val draftCheckpointMutex = Mutex()
    private var latestDraftRevision = 0L
    private var offlineCheckpoint: Job? = null
    private var leaving = false
    private val latestRematchRequest = mutableMapOf<String, Int>()
    private val latestCatalogSearchRequest = mutableMapOf<String, Int>()

    private val _events = Channel<PhotoReviewEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        reload()
    }

    fun reload() {
        if (_publishing.value) return
        // Invalidate all queued writes before the repository changes its loaded
        // reviewVersion. Also wait for any already-running save to finish at the
        // old version; otherwise it could persist stale decisions as the new one.
        ++latestDraftRevision
        _load.value = PhotoReviewLoad.Loading
        viewModelScope.launch {
            var resumeServerSync: PhotoReviewState? = null
            draftSaveMutex.withLock {
                // No checkpoint from the old screen may land after a reload
                // has read the server and recovered the latest device edit.
                draftCheckpointMutex.withLock {
                    _load.value = try {
                        repository.loadReview().let { fresh ->
                            _draftConflictChoice.value = repository.hasPendingDraftConflict()
                            _draftEditingLocal.value = false
                            _draftOversized.value = repository.hasOversizedPendingDraft()
                            val resumable = repository.hasPendingLocalDraft() &&
                                !_draftConflictChoice.value &&
                                !repository.hasOversizedPendingDraft()
                            // Restore immediately and attempt a normal CAS
                            // automatically after both load locks are released.
                            // No user-visible "reload/choose draft" control.
                            _draftRetryable.value = false
                            _draftProblem.value = when {
                                _draftConflictChoice.value ->
                                    "서버 검수와 기기에 보관된 내용이 달라요. 기기 수정사항은 보존했어요."
                                repository.hasOversizedPendingDraft() -> oversizedNotice
                                resumable -> localOnlyNotice
                                else -> null
                            }
                            repository.consumeDraftNotice()?.let { notice ->
                                if (_draftProblem.value == null) _draftProblem.value = notice
                            }
                            if (resumable) resumeServerSync = fresh
                            reviewOpened(fresh)
                            PhotoReviewLoad.Ready(fresh)
                        }
                    } catch (applied: ReviewAlreadyAppliedException) {
                        PhotoReviewLoad.Applied
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (error: Exception) {
                        reviewLoadError(error)
                    }
                }
            }
            // This must run OUTSIDE the reload mutexes: saveDraft takes
            // draftSaveMutex itself and checkpoints to an independent file.
            resumeServerSync?.let(::saveDraft)
        }
    }

    private val review: PhotoReviewState?
        get() = (_load.value as? PhotoReviewLoad.Ready)?.review

    private fun item(id: String) = review?.items?.firstOrNull { it.id == id }

    private fun toast(message: String) {
        _events.trySend(PhotoReviewEvent.Toast(message))
    }

    /** The owner requires online-only review. A disconnected interaction is
     * rejected before it changes UI state. Preserve only the PREVIOUS valid
     * draft; never delete its recoverable device backup on a failed network.
     * Reuse the existing Review Error / Retry page, not a new toast or modal.
     */
    private fun blockDisconnectedReview(): Boolean {
        if (repository.hasUsableNetwork()) return false
        val previous = review ?: return true
        ++latestDraftRevision // Older queued saves cannot overwrite this checkpoint.
        _load.value = PhotoReviewLoad.Error(
            "인터넷 연결을 확인한 뒤 다시 시도해 주세요.", ReviewLoadErrorKind.NETWORK)
        offlineCheckpoint = viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                draftCheckpointMutex.withLock { repository.checkpointDraft(previous) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _draftProblem.value = "기기 검수 초안 저장에 실패했어요."
            }
        }
        return true
    }

    /** Replaces the state without regrouping (typing, opening a modal). */
    private fun set(state: PhotoReviewState) {
        // Freeze the reviewed snapshot after the owner confirms a conflict
        // choice. Late input callbacks must not create edits during CAS.
        if (_draftResolving.value || blockDisconnectedReview()) return
        _load.value = PhotoReviewLoad.Ready(state)
        // Persist every field change, including unfinished typing, so a
        // process kill never discards the current owner review draft.
        saveDraft(state)
    }

    /** Keep decided cards in place and fold them after the owner resolves them. */
    private fun mutate(
        reopenId: String? = null,
        keepExpandedId: String? = null,
        change: (PhotoReviewState) -> PhotoReviewState,
    ) {
        if (_draftResolving.value || blockDisconnectedReview()) return
        val before = review ?: return
        val pendingBefore = PhotoReviewRules.stats(before).pending.size
        val oldGroups = before.items.associate { it.id to PhotoReviewRules.displayGroup(before, it) }
        val changed = change(before)
        val reviewedIds = changed.reviewedItemIds.toMutableSet()
        val items = changed.items.map { x ->
            val group = PhotoReviewRules.itemGroup(x, changed)
            val previous = oldGroups[x.id]
            if (x.mergedInto == null && previous != null && previous != group) {
                reviewedIds += x.id
                x.copy(expanded = x.id == keepExpandedId ||
                    (x.id == reopenId && group != ReviewGroup.PENDING))
            } else x
        }
        val next = changed.copy(items = items, reviewedItemIds = reviewedIds, typingSnapshots = emptyMap())
        set(next)
        if (review === next && PhotoReviewRules.stats(next).pending.size < pendingBefore)
            toast("확인 완료")
    }

    private fun mutateItem(
        id: String,
        keepExpanded: Boolean = false,
        change: (ReviewItem) -> ReviewItem,
    ) = mutate(keepExpandedId = id.takeIf { keepExpanded }) { s ->
        s.copy(items = s.items.map { if (it.id == id) change(it) else it })
    }

    private fun setItem(id: String, change: (ReviewItem) -> ReviewItem) {
        val s = review ?: return
        set(s.copy(items = s.items.map { if (it.id == id) change(it) else it }))
    }

    /** Serialized, latest-state-only writes. An older suspended snapshot
     * cannot overwrite an owner's more recent edit when its IO completes.
     */
    private fun saveDraft(state: PhotoReviewState) {
        val revision = ++latestDraftRevision
        viewModelScope.launch(start = CoroutineStart.UNDISPATCHED) {
            // The local AtomicFile write runs in its own lane. Older network
            // saves may continue, but cannot delay this latest edit.
            try {
                draftCheckpointMutex.withLock {
                    if (revision != latestDraftRevision) return@launch
                    repository.checkpointDraft(state)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                _draftProblem.value = error.userMessage("기기 검수 초안 저장에 실패했어요.")
                _draftRetryable.value = false
                toast(_draftProblem.value.orEmpty())
                return@launch
            }
            draftSaveMutex.withLock {
                if (revision == latestDraftRevision) {
                    try {
                        repository.saveDraft(state)
                        _draftProblem.value = null
                        _draftRetryable.value = false
                        _draftOversized.value = false
                        _draftConflictChoice.value = false
                        _draftEditingLocal.value = false
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: ReviewDraftConflictException) {
                        // The server has a newer acknowledged CAS version.
                        // No conflict copy/choice UI or toast is shown: the
                        // repository will select its latest readable draft and
                        // resume only a newer current-base unsent checkpoint.
                        _draftProblem.value = null
                        _draftRetryable.value = false
                        reload()
                    } catch (error: ReviewDraftLocalEditingException) {
                        _draftEditingLocal.value = true
                        _draftConflictChoice.value = true
                        _draftOversized.value = repository.hasOversizedPendingDraft()
                        _draftRetryable.value = false
                        _draftProblem.value =
                            "서버 검수와 기기 수정사항이 달라요. 수정 내용은 기기에 보관했어요."
                    } catch (error: ReviewDraftTooLargeLocalException) {
                        _draftProblem.value = oversizedNotice
                        _draftRetryable.value = false
                        _draftOversized.value = true
                        toast(oversizedNotice)
                    } catch (error: BottleMapApiException) {
                        // Transient disconnects are retried on Leave; permanent
                        // permission/size/state errors block publication.
                        if (error.httpStatus in setOf(401, 403, 409)) {
                            _draftProblem.value = error.userMessage()
                            _draftRetryable.value = false
                            toast(error.userMessage())
                        } else {
                            // §5.9: failed server save must remain durable on
                            // device and be retried explicitly, not silently.
                            val recoverable = repository.hasPendingLocalDraft()
                            _draftRetryable.value = recoverable
                            _draftProblem.value = if (recoverable) localOnlyNotice
                                else error.userMessage()
                            // A retryable saved-on-device draft must have a visible
                            // recovery path. Reuse the existing Error/Retry page;
                            // reloading restores the protected checkpoint and
                            // resumes a version-checked server save.
                            if (recoverable) _load.value = when {
                                error.code == "NETWORK_ERROR" -> reviewLoadError(error)
                                else -> PhotoReviewLoad.Error(
                                    "검수 초안을 서버에 저장하지 못했어요. 다시 시도해 주세요.")
                            }
                            else toast(_draftProblem.value.orEmpty())
                        }
                    } catch (error: IllegalStateException) {
                        _draftProblem.value = error.userMessage("검수 초안 저장에 실패했어요.")
                        _draftRetryable.value = false
                        toast(_draftProblem.value.orEmpty())
                    } catch (error: Exception) {
                        _draftRetryable.value = repository.hasPendingLocalDraft()
                        _draftProblem.value = if (_draftRetryable.value) localOnlyNotice
                            else error.userMessage("검수 초안 저장에 실패했어요.")
                        if (_draftRetryable.value)
                            _load.value = PhotoReviewLoad.Error(
                                "검수 초안을 서버에 저장하지 못했어요. 다시 시도해 주세요.")
                        else toast(_draftProblem.value.orEmpty())
                    }
                }
            }
        }
    }

    // ---- Screen-level actions ----

    fun retryDraftSave() {
        if (_publishing.value || !_draftRetryable.value ||
            _draftConflictChoice.value || _draftResolving.value) return
        review?.let(::saveDraft)
    }

    /** Enter a device-only editing view; no automatic CAS or backup deletion. */
    fun editConflictedLocalDraft() {
        if (_publishing.value || !_draftConflictChoice.value || _draftResolving.value) return
        _draftResolving.value = true
        ++latestDraftRevision
        viewModelScope.launch {
            try {
                val local = draftSaveMutex.withLock {
                    repository.startEditingLocalDraft()
                }
                _load.value = PhotoReviewLoad.Ready(local)
                _draftEditingLocal.value = true
                _draftOversized.value = repository.hasOversizedPendingDraft()
                _draftRetryable.value = false
                _draftProblem.value =
                    "이 기기 초안 편집 중이에요. 수정은 기기에만 보관돼요. 서버 반영은 별도 확인이 필요해요."
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ReviewDraftConflictException) {
                toast(error.userMessage())
                reload()
            } catch (error: Exception) {
                _draftProblem.value = error.userMessage("기기 초안을 열 수 없어요.")
                toast(_draftProblem.value.orEmpty())
            } finally {
                _draftResolving.value = false
            }
        }
    }

    /** §5.9: never resolve a local/remote collision without an explicit tap. */
    fun resolveDraftConflict(useLocal: Boolean) {
        if (_publishing.value || !_draftConflictChoice.value || _draftResolving.value) return
        // Snapshot the user's final visible edit BEFORE invalidating its queued
        // autosave. Without this, explicit CAS can publish a stale AtomicFile.
        val unsavedLocal = if (useLocal && _draftEditingLocal.value)
            review?.copy(modal = null) ?: return
        else null
        _draftResolving.value = true
        ++latestDraftRevision // invalidate queued writes; flush the snapshot under the mutex
        viewModelScope.launch {
            try {
                draftSaveMutex.withLock {
                    if (unsavedLocal != null) {
                        // The Live repository writes the account/import-scoped
                        // *working* AtomicFile and signals device-only success
                        // with this typed exception. No server PUT is allowed.
                        val deviceOnly = try {
                            repository.saveDraft(unsavedLocal)
                            false
                        } catch (_: ReviewDraftLocalEditingException) {
                            true
                        }
                        check(deviceOnly) {
                            "이 기기 초안 저장을 확인하지 못했어요. 서버 덮어쓰기를 중단했어요."
                        }
                    }
                    // CAS may clear both local files only AFTER the confirmed
                    // current in-memory review has been durably flushed.
                    if (useLocal) repository.chooseLocalDraft()
                    else repository.chooseServerDraft()
                }
                _draftConflictChoice.value = false
                _draftProblem.value = null
                _draftRetryable.value = false
                _draftOversized.value = false
                _draftEditingLocal.value = false
                // Rebind all current OCR and reviewed fields from the server,
                // never keep a stale ViewModel copy after a successful choice.
                reload()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: ReviewDraftConflictException) {
                // A third party saved again while the owner was choosing.
                // Keep the local backup, refresh the remote draft and require
                // a NEW affirmative choice against the new CAS version.
                _draftConflictChoice.value = false
                toast(error.userMessage())
                reload()
            } catch (error: Exception) {
                _draftProblem.value = error.userMessage("초안 선택에 실패했어요. 최신 서버 검수를 확인해 주세요.")
                toast(_draftProblem.value.orEmpty())
            } finally {
                _draftResolving.value = false
            }
        }
    }

    fun leave() {
        // A device-vs-server CAS choice remains in flight through its reload.
        // Leaving now could enqueue a stale server-preview snapshot after
        // the chosen device draft and silently overwrite that explicit choice.
        if (_publishing.value || leaving || _draftResolving.value) return
        leaving = true
        val final = review?.takeIf { _publishOutcome.value == null }?.copy(modal = null)
        if (final == null) {
            // The network error screen can appear before its last safe local
            // checkpoint completes. Do not dispose the ViewModel mid-write.
            val pending = offlineCheckpoint
            if (pending?.isActive == true) {
                viewModelScope.launch {
                    pending.join()
                    _events.send(PhotoReviewEvent.Leave)
                }
            } else _events.trySend(PhotoReviewEvent.Leave)
            return
        }
        // Do not pop the ViewModel until its final draft is durably saved.
        _load.value = PhotoReviewLoad.Ready(final)
        ++latestDraftRevision // invalidate any queued older save
        viewModelScope.launch {
            // Guarantee the last visible edit is safely on device before
            // waiting for any older in-flight server request.
            val localSaved = try {
                draftCheckpointMutex.withLock { repository.checkpointDraft(final) }
                true
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                leaving = false
                _draftProblem.value = error.userMessage("기기 검수 초안 저장에 실패했어요.")
                toast(_draftProblem.value.orEmpty())
                false
            }
            if (!localSaved) return@launch
            val saved = draftSaveMutex.withLock {
                try {
                    repository.saveDraft(final)
                    _draftProblem.value = null
                    _draftRetryable.value = false
                    true
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (error: ReviewDraftLocalEditingException) {
                    // The working copy was committed to device storage. Leave
                    // without submitting an unconfirmed conflicting server PUT.
                    _draftProblem.value =
                        "검수 수정사항은 기기에 안전하게 보관했어요."
                    repository.hasPendingLocalDraft()
                } catch (error: ReviewDraftTooLargeLocalException) {
                    // §5.9 allows device-only storage above the server limit.
                    // Leave is safe ONLY after the local AtomicFile was written.
                    _draftRetryable.value = false
                    _draftOversized.value = true
                    _draftProblem.value = oversizedNotice
                    repository.hasPendingLocalDraft() &&
                        repository.hasOversizedPendingDraft()
                } catch (error: ReviewDraftConflictException) {
                    // UAT 4.4: an already-preserved device draft must not trap
                    // the owner in the review screen when another CAS advanced.
                    // Never PUT or discard it; leave only with a durable backup.
                    _draftRetryable.value = false
                    _draftProblem.value = error.userMessage()
                    repository.hasPendingLocalDraft()
                } catch (error: Exception) {
                    // An offline/5xx server failure must never lock the owner
                    // on screen when the latest edit is already durable on
                    // this device. Do not interpret device-only as server ACK.
                    val safeDeviceCopy = repository.hasPendingLocalDraft()
                    _draftRetryable.value = safeDeviceCopy &&
                        !repository.hasOversizedPendingDraft()
                    _draftProblem.value = if (safeDeviceCopy) localOnlyNotice
                        else error.userMessage("검수 초안 저장에 실패했어요.")
                    safeDeviceCopy
                }
            }
            if (saved) {
                if (repository.hasOversizedPendingDraft()) toast(oversizedNotice)
                _events.send(PhotoReviewEvent.Leave)
            }
            else {
                leaving = false
                toast(_draftProblem.value ?: "검수 초안 저장에 실패했어요. 다시 시도해 주세요.")
            }
        }
    }

    fun toggleReviewList() {
        val s = review ?: return
        set(s.copy(reviewListExpanded = !s.reviewListExpanded))
    }

    fun typeDefaultPour(text: String) {
        val s = review ?: return
        set(s.copy(draftDefaultPourText = text))
    }

    fun saveDefaultPour(text: String) {
        if (_savingDefaultPour.value || _publishing.value || blockDisconnectedReview()) return
        val n = readNumeric(text)
        if (!validDefaultPour(n)) {
            toast("1 ~ 999 사이의 숫자를 입력해주세요.")
            return
        }
        _savingDefaultPour.value = true
        viewModelScope.launch {
            // Claim a saved default only after the real bar API succeeds. A
            // failed request must not silently unlock the Publish button.
            try {
                repository.saveDefaultPour(n.toInt())
                mutate { s ->
                    s.copy(defaultPour = n, draftDefaultPourText = "",
                        items = s.items.map { PhotoReviewRules.applyDefaultPour(it, n) })
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                toast(error.userMessage("기본 잔 용량을 저장하지 못했어요. 다시 시도해 주세요."))
            } finally {
                _savingDefaultPour.value = false
            }
        }
    }

    fun requestPublish() {
        if (_publishing.value || blockDisconnectedReview()) return
        if (_savingDefaultPour.value) {
            toast("기본 잔 용량을 저장하는 중이에요.")
            return
        }
        if (_draftProblem.value != null) {
            toast("서버 검수 초안 상태를 확인해 주세요. 최신 내용을 다시 불러와 주세요.")
            return
        }
        if (review?.let { PhotoReviewRules.stats(it).canPublish } != true) return
        commitOptionField()
        val s = review ?: return
        if (PhotoReviewRules.stats(s).canPublish) set(s.copy(modal = ReviewModal(ReviewModalType.PUBLISH)))
    }

    private fun summaryFor(state: PhotoReviewState) =
        PhotoReviewRules.stats(state) to state.items.any {
            !it.excluded && it.mergedInto == null && it.type == ReviewItemType.WHISKY &&
                it.linkedProductId == null && it.match == ReviewMatch.NEW
        }

    private fun submit(state: PhotoReviewState, summary: ReviewStats, newWhisky: Boolean) {
        if (_publishing.value) return
        _publishing.value = true
        _publishOutcome.value = PublishOutcome.Submitting(summary, newWhisky)
        viewModelScope.launch {
            try {
                // Verify the server draft CAS BEFORE the final publish. Older
                // queued writes are invalidated, and no 409 can be missed.
                ++latestDraftRevision
                val final = state.copy(modal = null)
                draftCheckpointMutex.withLock { repository.checkpointDraft(final) }
                draftSaveMutex.withLock {
                    repository.flushBeforePublish(final)
                }
                _draftProblem.value = null
                repository.publish(state)
                publicationConfirmed()
                _publishOutcome.value = PublishOutcome.Success(
                    summary, repository.hasNewWhiskyAfterPublish(newWhisky), repository.publishedAddedCount())
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: ReviewDraftConflictException) {
                telemetry.log(TelemetryEvent.MenuPublishFailed(ErrorCode.REVIEW_DRAFT_OUTDATED))
                // A newer server draft won the CAS. Re-open the review against
                // its latest acknowledged content; never display the generic
                // PublishFailure.CONFLICT page for this draft-only condition.
                // No blind overwrite or second publish request is issued.
                _publishOutcome.value = null
                _publishing.value = false
                reload()
            } catch (error: Exception) {
                telemetry.log(TelemetryEvent.MenuPublishFailed(
                    if (error is ReviewVersionConflictException) ErrorCode.REVIEW_OUTDATED else ErrorCode.from(error)))
                val reason = classifyPublishFailure(error)
                _publishOutcome.value = PublishOutcome.Failed(
                    summary, newWhisky, reason,
                    detail = if (reason == PublishFailure.VALIDATION)
                        menuWriteErrorText(error) else null,
                )
            } finally {
                _publishing.value = false
            }
        }
    }

    fun confirmPublish() {
        if (_publishing.value || blockDisconnectedReview() || _savingDefaultPour.value ||
            _draftProblem.value != null || _publishOutcome.value != null) return
        val state = review ?: return
        if (state.modal?.type != ReviewModalType.PUBLISH ||
            !PhotoReviewRules.stats(state).canPublish) return
        val (summary, newWhisky) = summaryFor(state)
        set(state.copy(modal = null))
        submit(state, summary, newWhisky)
    }

    /** Unknown responses can already be committed. Never resubmit before GET. */
    fun checkPublishStatus(retryWhenReady: Boolean = false) {
        if (_publishing.value) return
        val result = _publishOutcome.value as? PublishOutcome.Failed ?: return
        _publishing.value = true
        _publishOutcome.value = PublishOutcome.Checking(result.summary, result.newWhisky)
        viewModelScope.launch {
            try {
                when (repository.checkPublishedStatus()) {
                    true -> {
                        publicationConfirmed()
                        _publishOutcome.value = PublishOutcome.Success(result.summary, repository.hasNewWhiskyAfterPublish(result.newWhisky),
                            repository.publishedAddedCount())
                    }
                    false -> if (retryWhenReady && result.reason == PublishFailure.NETWORK &&
                        review?.let { PhotoReviewRules.stats(it).canPublish } == true) {
                        _publishing.value = false
                        submit(requireNotNull(review), result.summary, result.newWhisky)
                        return@launch
                    } else {
                        _publishOutcome.value = null
                        toast("게시되지 않았어요. 검수 내용을 확인한 뒤 다시 게시해 주세요.")
                    }
                    null -> _publishOutcome.value = PublishOutcome.Failed(
                        result.summary, result.newWhisky, PublishFailure.UNKNOWN)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _publishOutcome.value = PublishOutcome.Failed(
                    result.summary, result.newWhisky, PublishFailure.UNKNOWN)
            } finally {
                if (_publishOutcome.value !is PublishOutcome.Submitting)
                    _publishing.value = false
            }
        }
    }

    fun returnToReview() {
        if (_publishing.value) return
        when ((_publishOutcome.value as? PublishOutcome.Failed)?.reason) {
            PublishFailure.CONFLICT -> {
                _publishOutcome.value = null
                // Current reviewVersion is stale. The repository will restore a
                // compatible draft only when server IDs and version still match.
                reload()
                toast("메뉴 정보가 변경돼 최신 검수 내용을 불러와요. 이전 버전의 입력은 자동 적용되지 않아요.")
            }
            PublishFailure.NETWORK, PublishFailure.VALIDATION, PublishFailure.AUTH -> {
                _publishOutcome.value = null
                review?.let { set(it.copy(modal = null)) }
            }
            else -> Unit
        }
    }

    /**
     * 최종 확인 (시안 12): the owner tapped a menu on the board. Close the board and show that
     * menu's cards opened so the name or the price can be corrected.
     */
    fun editFromFinalCheck(ids: List<String>) {
        if (_publishing.value) return
        val s = review ?: return
        // A line of the board can be several review lines published as one item (API spec 8.12):
        // every one of them is opened, since the wrong value can be on any.
        val cards = ids.mapNotNull(::item)
        if (cards.isEmpty()) return
        val opened = cards.mapTo(mutableSetOf()) { it.id }
        set(s.copy(
            modal = null,
            reviewListExpanded = true,
            items = s.items.map { if (it.id in opened) it.copy(expanded = true) else it },
        ))
    }

    fun dismissModal() {
        if (_publishing.value) return
        val s = review ?: return
        set(s.copy(modal = null))
    }

    suspend fun refreshSourcePhotoUrl(itemId: String): String? =
        repository.refreshSourcePhotoUrl(itemId)

    fun openSourcePhoto(id: String, mergeIndex: Int? = null) {
        val s = review ?: return
        set(s.copy(modal = ReviewModal(ReviewModalType.SOURCE_PHOTO, id, mergeIndex)))
    }

    // ---- Card actions ----

    fun toggleExpanded(id: String) = mutateItem(id) { it.copy(expanded = !it.expanded) }

    /** OCR grouping is advisory: if two lines are NOT the same whisky the owner
     * can undo the inferred grouping without losing either source line.
     * Already-confirmed prices are intentionally restored to their OCR values.
     */
    fun splitMerged(id: String) {
        val loaded = review ?: return
        val master = loaded.items.firstOrNull { it.id == id } ?: return
        if (master.mergeSources.isEmpty()) return
        val allChildren = loaded.items.filter { it.mergedInto == id }.map { it.id }.toSet()
        if (allChildren.isEmpty()) return
        val localPrices = try {
            loaded.items.filter { (it.id == id || it.id in allChildren) &&
                it.linkedProductId == null
            }.associate { it.id to repository.existingUnlinkedServingPrices(it.name) }
        } catch (_: Exception) {
            toast("기존 메뉴 가격을 확인하지 못했어요. 다시 시도해 주세요.")
            return
        }
        mutate { state ->
        val original = master.preMergeOptions
        val first = original.firstOrNull()
        state.copy(
            reviewListExpanded = true,
            items = state.items.map { item ->
                when {
                    item.id == id -> {
                        val split = item.copy(
                        mergeSources = emptyList(),
                        manuallySplitGroup = true,
                        preMergeOptions = emptyList(),
                        primaryHasOption = first != null,
                        price = first?.price ?: 0.0,
                        volume = first?.volume ?: item.volume,
                        bottle = first?.bottle ?: false,
                        primarySourceOptionId = first?.sourceOptionId,
                        primaryOptionLabel = first?.label,
                        options = original.drop(1),
                        priceCandidates = item.priceCandidates.filter { candidate ->
                            !candidate.existing && candidate.sourceItemId == id
                        },
                        chosenServingPrices = emptyMap(),
                        volumeChoices = emptyList(),
                        chosenVolumeKeys = emptySet(),
                        volumeChoicesConfirmed = true,
                        expanded = false,
                        )
                        if (split.linkedProductId == null)
                            PhotoReviewRules.rebindUnlinkedPrices(
                                split, localPrices[split.id].orEmpty())
                        else split
                    }
                    item.id in allChildren -> {
                        val split = item.copy(
                            mergedInto = null, excluded = false, required = true,
                            manuallySplitGroup = true, expanded = false,
                        )
                        if (split.linkedProductId == null)
                            PhotoReviewRules.rebindUnlinkedPrices(
                                split, localPrices[split.id].orEmpty())
                        else split
                    }
                    else -> item
                }
            },
        )
        }
    }

    fun toggleBottle(id: String, index: Int?) {
        val pour = review?.defaultPour ?: return
        mutateItem(id) { PhotoReviewRules.toggleBottle(it, index, pour) }
    }

    fun confirmMatch(id: String) {
        val x = item(id) ?: return
        val product = x.candidates.singleOrNull()
        if (product == null) {
            toast("후보를 다시 선택해 주세요.")
            return
        }
        confirmCandidate(id, product)
    }

    fun chooseCandidate(id: String, productId: String) {
        val x = item(id) ?: return
        if (x.candidates.any { it.productId == productId }) mutateItem(id) { it.copy(selectedCandidateId = productId) }
        else toast("상품 후보를 다시 확인해 주세요.")
    }

    fun confirmSelectedCandidate(id: String) {
        val x = item(id) ?: return
        val product = x.candidates.firstOrNull { it.productId == x.selectedCandidateId }
        if (product == null) {
            toast("위스키를 먼저 선택해 주세요.")
            return
        }
        confirmCandidate(id, product)
    }

    private fun confirmCandidate(id: String, product: CatalogProduct) {
        mutateItem(id) {
            val linked = if (it.linkedProductId == product.productId)
                it.copy(match = ReviewMatch.EXACT, matchConfirmed = true, nameSaved = true)
            else PhotoReviewRules.linkChosenProduct(it, product, false)
            linked.copy(selectedCandidateId = product.productId)
        }
    }

    fun selectSearchResult(id: String, productId: String) {
        val x = item(id) ?: return
        if (x.searchResults?.any { it.productId == productId && it.isActive } == true) {
            mutateItem(id) { it.copy(selectedSearchId = productId) }
        }
    }

    fun confirmSelectedSearch(id: String) {
        val x = item(id) ?: return
        val product = x.searchResults?.firstOrNull {
            it.productId == x.selectedSearchId && it.isActive
        }
        if (product == null) toast("위스키를 먼저 선택해 주세요.") else linkChosen(x, product)
    }

    /** Contract §8.7: server handles age/edition conflicts after linking. */
    private fun linkChosen(x: ReviewItem, product: CatalogProduct) {
        mutateItem(x.id) { PhotoReviewRules.linkChosenProduct(it, product, false) }
    }

    fun confirmNew(id: String) {
        val x = item(id) ?: return
        if (x.name.trim().length !in 1..200 || PhotoReviewRules.normalizedUnlinkedMenuName(x.name).isBlank()) {
            editReviewName(id)
            return
        }
        mutateItem(id) {
            it.copy(nameSaved = true, newConfirmed = true, matchConfirmed = true,
                nameEditMode = false, reviewNameDraft = null, linkedProductId = null, linkedProductName = null,
                match = ReviewMatch.NEW, operatorPending = true, operatorReason = OperatorReason.NEW)
        }
    }

    fun editReviewName(id: String) {
        setItem(id) {
            // The latest owner-visible name wins over a stale OCR draft.
            it.copy(nameEditMode = true,
                reviewNameDraft = it.reviewNameDraft ?: it.name)
        }
        review?.let(::saveDraft)
        _events.trySend(PhotoReviewEvent.FocusReviewName(id))
    }

    fun typeReviewName(id: String, text: String) = setItem(id) { it.copy(reviewNameDraft = text) }

    fun clearReviewName(id: String) {
        setItem(id) { it.copy(reviewNameDraft = "") }
        _events.trySend(PhotoReviewEvent.FocusReviewName(id))
    }

    fun saveReviewName(id: String) {
        val x = item(id) ?: return
        val proposed = (x.reviewNameDraft ?: x.name).trim()
        if (proposed.isEmpty() || proposed.length > 200 ||
            PhotoReviewRules.normalizedUnlinkedMenuName(proposed).isBlank()) {
            toast("메뉴 이름을 다시 확인해 주세요.")
            _events.trySend(PhotoReviewEvent.FocusReviewName(id))
            return
        }
        renameAndRematch(id, proposed, "메뉴 이름 저장 · 상품 연결은 관리자 검토 대상이에요.") {
            it.copy(name = proposed, newProductName = proposed, nameSaved = true, nameConfirmed = true,
                reviewNameDraft = null, nameEditMode = false)
        }
    }

    fun confirmName(id: String) {
        val x = item(id) ?: return
        if (x.name.isBlank() ||
            PhotoReviewRules.normalizedUnlinkedMenuName(x.name).isBlank()) {
            toast("메뉴 이름을 확인해 주세요.")
            return
        }
        mutateItem(id) { it.copy(nameConfirmed = true, nameSaved = true, nameEditMode = false) }
    }

    fun editDetailName(id: String) {
        mutateItem(id) { it.copy(detailNameEditing = true, detailNameDraft = it.name, expanded = true) }
        _events.trySend(PhotoReviewEvent.FocusDetailName(id))
    }

    fun typeDetailName(id: String, text: String) = setItem(id) { it.copy(detailNameDraft = text) }

    fun saveDetailName(id: String) {
        val x = item(id) ?: return
        val proposed = (x.detailNameDraft ?: x.name).trim()
        if (proposed.isEmpty() || proposed.length > 200 ||
            PhotoReviewRules.normalizedUnlinkedMenuName(proposed).isBlank()) {
            toast("메뉴 이름을 다시 확인해 주세요.")
            _events.trySend(PhotoReviewEvent.FocusDetailName(id))
            return
        }
        renameAndRematch(id, proposed, "메뉴 이름 저장 · 미매칭 상품은 관리자 검토 대상이에요.") {
            it.copy(name = proposed, detailNameDraft = null, detailNameEditing = false, nameSaved = true,
                nameConfirmed = true)
        }
    }

    /** Decision 2: renaming a whisky line rematches it by the new name. */
    private fun renameAndRematch(id: String, name: String, operatorToast: String, rename: (ReviewItem) -> ReviewItem) {
        val x = item(id) ?: return
        if (x.type != ReviewItemType.WHISKY) {
            val saved = try {
                repository.existingUnlinkedServingPrices(name)
            } catch (_: Exception) {
                toast("기존 메뉴 가격을 확인하지 못했어요. 다시 시도해 주세요.")
                return
            }
            mutateItem(id) { PhotoReviewRules.rebindUnlinkedPrices(rename(it), saved) }
            return
        }
        val sequence = (latestRematchRequest[id] ?: 0) + 1
        latestRematchRequest[id] = sequence
        viewModelScope.launch {
            val matches = try {
                repository.exactMatches(name)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // A failed search is not a zero-match result. Keep the saved link.
                if (latestRematchRequest[id] == sequence)
                    toast("위스키 검색에 실패했어요. 연결을 유지하고 다시 시도해 주세요.")
                return@launch
            }
            // Responses may arrive out of order (A then B, but A finishes last).
            // An edit still being typed is newer than the submitted request.
            if (latestRematchRequest[id] != sequence) return@launch
            val current = item(id) ?: return@launch
            if (current.reviewNameDraft?.trim()?.let { it != name } == true ||
                current.detailNameDraft?.trim()?.let { it != name } == true) return@launch
            // Only unlinked results are compared against the bar-local
            // normalized name key. Linked results use their product ID.
            val saved = if (matches.size == 1) emptyList() else try {
                repository.existingUnlinkedServingPrices(name)
            } catch (_: Exception) {
                toast("기존 메뉴 가격을 확인하지 못했어요. 다시 시도해 주세요.")
                return@launch
            }
            var outcome = RematchOutcome.OTHER
            mutateItem(id) {
                val (rematched, result) = PhotoReviewRules.applyRematch(rename(it), matches)
                outcome = result
                if (rematched.linkedProductId == null)
                    PhotoReviewRules.rebindUnlinkedPrices(rematched, saved)
                else rematched
            }
            if (outcome == RematchOutcome.OPERATOR) toast(operatorToast)
        }
    }

    fun startCatalogSearch(id: String) = mutateItem(id) {
        it.copy(searchMode = true, searchDraft = it.searchDraft.ifEmpty { it.name }, searchResults = null,
            selectedCandidateId = null, selectedSearchId = null, nameEditMode = false)
    }

    fun typeCatalogQuery(id: String, text: String) {
        latestCatalogSearchRequest[id] = (latestCatalogSearchRequest[id] ?: 0) + 1
        setItem(id) { it.copy(searchDraft = text, searchResults = null, selectedSearchId = null) }
    }

    fun searchCatalog(id: String) {
        val x = item(id) ?: return
        val query = x.searchDraft.trim()
        if (query.isEmpty()) {
            toast("검색할 위스키 이름을 입력해 주세요.")
            return
        }
        val generation = (latestCatalogSearchRequest[id] ?: 0) + 1
        latestCatalogSearchRequest[id] = generation
        viewModelScope.launch {
            val results = try {
                repository.searchCatalog(query)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (latestCatalogSearchRequest[id] == generation)
                    toast("검색하지 못했어요. 다시 시도해 주세요.")
                return@launch
            }
            val current = item(id) ?: return@launch
            if (latestCatalogSearchRequest[id] != generation ||
                !current.searchMode || current.searchDraft.trim() != query) return@launch
            mutateItem(id) { it.copy(searchResults = results, selectedSearchId = null) }
        }
    }

    fun registerAsNew(id: String) {
        mutateItem(id, change = PhotoReviewRules::markAsNewForOperator)
        _events.trySend(PhotoReviewEvent.FocusReviewName(id))
    }

    fun chooseServingPrice(id: String, servingKey: String, price: Int) {
        val x = item(id) ?: return
        if (PhotoReviewRules.priceCandidatesForServing(x, servingKey).none {
            it.priceKrw == price
        }) return
        mutateItem(id) { PhotoReviewRules.chooseServingPrice(it, servingKey, price) }
    }

    fun toggleVolumeChoice(id: String, servingKey: String) {
        val x = item(id) ?: return
        val exists = x.volumeChoices.any { PhotoReviewRules.servingKey(it) == servingKey }
        if (!exists || x.volumeChoicesConfirmed) return
        val selected = x.chosenVolumeKeys
        if (servingKey !in selected &&
            selected.size >= PhotoReviewRules.MAX_PICKED_VOLUMES) {
            toast("용량은 최대 3가지까지 설정 가능해요.")
            return
        }
        mutateItem(id) { it.copy(chosenVolumeKeys =
            if (servingKey in selected) selected - servingKey else selected + servingKey
        ) }
    }

    fun confirmVolumeChoices(id: String) {
        val x = item(id) ?: return
        if (x.chosenVolumeKeys.isEmpty()) {
            toast("등록할 용량을 선택해 주세요.")
            return
        }
        mutateItem(id, change = PhotoReviewRules::confirmVolumeChoices)
    }

    fun choosePrice(id: String, choice: PriceChoice) = mutateItem(id) {
        it.copy(priceChoice = choice, price = (if (choice == PriceChoice.OLD) it.oldPrice else it.photoPrice) ?: it.price)
    }

    fun chooseConflictPrice(id: String, price: Double) = mutateItem(id) { it.copy(conflictChoice = price, price = price) }

    fun typeInlinePrice(id: String, text: String) = setItem(id) { it.copy(draftPriceText = text) }

    fun typeInlineVolume(id: String, text: String) = setItem(id) { it.copy(draftVolumeText = text) }

    fun commitInlinePrice(id: String) {
        val x = item(id) ?: return
        val pour = review?.defaultPour ?: return
        val n = priceValue(x.draftPriceText)
        if (!validPrice(n)) {
            toast("가격을 확인해 주세요.")
            return
        }
        mutateItem(id) {
            val base = if (!it.primaryHasOption && it.options.isEmpty()) {
                // Zero-option OCR lines need a real first final option. For
                // non-whisky, pourMl remains optional (not the bar default).
                if (it.type == ReviewItemType.WHISKY) it.copy(primaryHasOption = true,
                    bottle = false, volume = pour, volumeSource = VolumeSource.DEFAULT)
                else it.copy(primaryHasOption = true, bottle = false, volume = Double.NaN)
            } else it
            base.copy(price = n, priceChoice = PriceChoice.MANUAL, draftPriceText = "")
        }
    }

    fun commitInlineVolume(id: String) {
        val x = item(id) ?: return
        val n = readNumeric(x.draftVolumeText)
        if (!validVolume(n)) {
            toast("1 ~ 32767 사이의 숫자를 입력해주세요.")
            return
        }
        mutateItem(id) {
            val base = if (it.type == ReviewItemType.WHISKY && !it.primaryHasOption) {
                it.copy(primaryHasOption = true, price = 0.0)
            } else it
            base.copy(volume = n, volumeSource = VolumeSource.MANUAL, draftVolumeText = "")
        }
    }

    /** One keystroke in a detail option field. The card stays in its group until [commitOptionField]. */
    fun typeOptionField(id: String, field: OptionField, index: Int?, text: String) {
        val s = review ?: return
        val x = item(id) ?: return
        val frozen = s.typingSnapshots[id] ?: x
        set(s.copy(
            items = s.items.map { if (it.id == id) PhotoReviewRules.editOption(it, field, index, text) else it },
            typingSnapshots = s.typingSnapshots + (id to frozen),
        ))
    }

    /** The field lost focus: regroup the card, as the prototype's change event does. */
    fun commitOptionField() {
        val s = review ?: return
        if (s.typingSnapshots.isEmpty()) return
        mutate { it }
    }

    fun reclassify(id: String) = changeClassification(id)

    private fun changeClassification(id: String, reopen: Boolean = false) {
        val pour = review?.defaultPour ?: return
        val original = item(id) ?: return
        val revised = PhotoReviewRules.reclassify(original, pour)
        val update = if (revised.linkedProductId == null) {
            // Without a catalog link, publishing resolves the target by name,
            // whether the owner switched to OTHER or back to unlinked WHISKY.
            val existing = try {
                repository.existingUnlinkedServingPrices(revised.name)
            } catch (_: Exception) {
                toast("기존 메뉴 가격을 확인하지 못했어요. 다시 시도해 주세요.")
                return
            }
            PhotoReviewRules.rebindUnlinkedPrices(revised, existing)
        } else {
            // Undoing reclassification restores the old catalog link. Do not
            // carry price candidates from an unrelated bar-local menu name.
            revised.copy(
                priceCandidates = revised.priceCandidates.filterNot { it.existing },
                chosenServingPrices = emptyMap(),
            )
        }
        mutate(reopenId = id.takeIf { reopen }) { s ->
            s.copy(items = s.items.map { if (it.id == id) update else it })
        }
    }

    fun requestExclude(id: String) {
        val s = review ?: return
        set(s.copy(modal = ReviewModal(ReviewModalType.EXCLUDE, id)))
    }

    fun confirmExclude(id: String) = mutate { s ->
        s.copy(modal = null, items = s.items.map { if (it.id == id) it.copy(excluded = true) else it })
    }

    fun editReviewedItem(id: String) {
        val s = review ?: return
        val x = item(id) ?: return
        val candidate = x.linkedProductId?.takeIf { productId ->
            productId == x.selectedCandidateId ||
                (productId != x.recognizedProductId &&
                    x.candidates.any { it.productId == productId })
        }
        val edited = when {
            x.excluded -> x.copy(excluded = false)
            x.type == ReviewItemType.OTHER && x.classificationSnapshot?.type == ReviewItemType.WHISKY -> {
                changeClassification(id, reopen = true)
                return
            }
            candidate != null -> {
                val multiple = x.candidates.size > 1
                x.copy(
                    match = if (multiple) ReviewMatch.CANDIDATE else ReviewMatch.AMBIGUOUS,
                    matchConfirmed = false, nameSaved = multiple, selectedCandidateId = candidate,
                )
            }
            x.type == ReviewItemType.WHISKY && x.match == ReviewMatch.NEW && x.operatorReason == OperatorReason.NEW ->
                x.copy(nameSaved = false, newConfirmed = false, matchConfirmed = false)
            else -> x.copy(expanded = true)
        }
        set(s.copy(items = s.items.map {
            if (it.id != id) it else edited.copy(
                expanded = edited.expanded || x.excluded && PhotoReviewRules.problems(edited, s).isEmpty(),
            )
        }))
    }

    fun addOption(id: String): Boolean {
        val x = item(id) ?: return false
        val pour = review?.defaultPour ?: return false
        val whisky = x.type == ReviewItemType.WHISKY
        val count = PhotoReviewRules.countOptions(x)
        val limit = if (whisky) PhotoReviewRules.MAX_PICKED_VOLUMES else PhotoReviewRules.MAX_OPTIONS
        if (count >= limit) {
            toast(if (whisky) "용량은 최대 3가지까지 설정 가능해요."
                else "검수 옵션은 최대 3개까지 등록할 수 있어요.")
            return false
        }
        mutateItem(id, keepExpanded = true) { PhotoReviewRules.addOption(it, pour) }
        return item(id)?.let(PhotoReviewRules::countOptions) == count + 1
    }

    fun removeOption(id: String, index: Int?) = mutateItem(id) { PhotoReviewRules.removeOption(it, index) }

    class Factory(private val repository: PhotoReviewRepository) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T = PhotoReviewViewModel(repository) as T
    }
}

