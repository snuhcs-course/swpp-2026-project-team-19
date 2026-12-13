package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.ui.common.actionErrorMessage
import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import java.io.File
import androidx.core.content.FileProvider
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.data.owner.*
import com.zerotoone.bottlemap.network.BottleMapApiException
import com.zerotoone.bottlemap.ui.common.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

/** ACTION_FIRST v4 registration UI; live mode uses the current application APIs. */
private enum class RegPage {
    HOME, INTRO, METHOD, READING, BN, REP, DATE, BIZCHECK, VERIFYING, VERIFIED,
    BARNAME, BARPHOTO, ADDRESS, BARPHONE, MENUS, CONTACT, REVIEW, DONE, VIEW_APPLICATION
}
private enum class VerifyFixture { MATCHED, FAILED, UNAVAILABLE, LIMITED }
private fun regStage(page: RegPage): Int = when(page) {
    RegPage.METHOD, RegPage.READING, RegPage.BN, RegPage.REP, RegPage.DATE,
    RegPage.BIZCHECK, RegPage.VERIFYING, RegPage.VERIFIED -> 1
    RegPage.BARNAME, RegPage.BARPHOTO, RegPage.ADDRESS -> 2
    RegPage.MENUS -> 3
    RegPage.CONTACT, RegPage.BARPHONE, RegPage.REVIEW -> 4
    else -> 0
}
/** Verification belongs to the exact inputs sent to the live business check. */
internal fun ownerBusinessVerificationKey(draft: MockRegistrationDraft): String =
    listOf(
        draft.businessNumberDigits.filter(Char::isDigit),
        draft.representativeName.trim(),
        draft.openingDateIso.trim().replace(".", "-"),
    ).joinToString("|")

internal fun ownerBusinessVerificationIsCurrent(
    verifiedKey: String?, draft: MockRegistrationDraft,
): Boolean = verifiedKey != null && verifiedKey == ownerBusinessVerificationKey(draft)

private fun bnFormat(value: String): String =
    RegistrationDigitFormat.BusinessNumber.format(ownerBusinessDigits(value))

private fun openingDateDigits(value: String): String = value.filter(Char::isDigit).take(8)
/** Only local fixture onboarding should bypass the Owner dashboard automatically. */
internal fun shouldAutoOpenOwnerRegistrationIntro(
    usesProductionOwnerApi: Boolean,
    startRegistration: Boolean,
    barCount: Int,
    applicationCount: Int,
    hasDraft: Boolean,
): Boolean =
    !usesProductionOwnerApi && !startRegistration &&
        barCount==0 && applicationCount==0 && !hasDraft

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OwnerOnboardingScreen(
    viewModel: OwnerMockViewModel,
    onBack: () -> Unit,
    onManagerPreview: () -> Unit,
    startRegistration: Boolean = false,
    onSubmitted: () -> Unit = {},
) {
    val state by viewModel.state.collectAsState()
    val snapshot = when(val s=state) {
        is MockOwnerLoadState.Ready -> s.snapshot
        is MockOwnerLoadState.Empty -> s.snapshot
        else -> null
    }
    var submittingDraft by remember { mutableStateOf<MockRegistrationDraft?>(null) }
    val draft=submittingDraft ?: snapshot?.registrationDraft ?: MockRegistrationDraft()
    val bars=snapshot?.bars.orEmpty()
    val candidates=snapshot?.existingBarCandidates.orEmpty()
    val ctx=LocalContext.current
    val submitScope=rememberCoroutineScope()
    var businessVerificationJob by remember { mutableStateOf<Job?>(null) }
    var screen by rememberSaveable { mutableStateOf(if(startRegistration)RegPage.INTRO else RegPage.HOME) }
    var history by rememberSaveable { mutableStateOf(listOf<String>()) }
    var initialDraftHandled by rememberSaveable { mutableStateOf(false) }
    var inputMethod by rememberSaveable { mutableStateOf("manual") }
    var verify by rememberSaveable { mutableStateOf(VerifyFixture.MATCHED) }
    var showCertificateSheet by remember { mutableStateOf(false) }
    var showPhoneConsent by rememberSaveable { mutableStateOf(false) }
    var certificateCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var showMenuPhotoSource by remember { mutableStateOf(false) }
    var menuCapturePath by rememberSaveable { mutableStateOf<String?>(null) }
    var cancelId by remember { mutableStateOf<String?>(null) }
    var dismissId by remember { mutableStateOf<String?>(null) }
    var dismissCanceledId by remember { mutableStateOf<String?>(null) }
    var hidingClosed by remember { mutableStateOf(false) }
    var dismissClosedId by remember { mutableStateOf<String?>(null) }
    var activeApplicationId by rememberSaveable { mutableStateOf<String?>(null) }
    var editingReview by rememberSaveable { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var submittedNewBar by rememberSaveable { mutableStateOf(false) }
    var coverUploadDeferred by rememberSaveable { mutableStateOf(false) }
    val reviewScrollState = rememberScrollState()

    fun historyFor(page: String, kind: MockApplicationKind): List<String> =
        registrationHistoryFor(page,kind).filterNot {
            viewModel.usesProductionOwnerApi() && it=="VERIFIED"
        }

    fun latestDraft(): MockRegistrationDraft? = when(val now=viewModel.state.value) {
        is MockOwnerLoadState.Ready -> now.snapshot.registrationDraft
        is MockOwnerLoadState.Empty -> now.snapshot.registrationDraft
        else -> null
    }
    // The passed check lives in the draft, not in this screen's state: a draft resumed
    // later (back from the dashboard, a new entry) must not be sent back to the business
    // check from review when its business fields have not changed.
    fun verifiedBusinessKey(): String? = (latestDraft() ?: draft).verifiedBusinessKey
    fun rememberVerifiedBusinessKey(key: String?) {
        val current = latestDraft() ?: draft
        if (current.verifiedBusinessKey != key)
            viewModel.saveRegistrationDraft(current.copy(verifiedBusinessKey = key))
    }
    fun save(value:MockRegistrationDraft){
        val latest = latestDraft() ?: draft
        val businessChanged =
            ownerBusinessVerificationKey(value) != ownerBusinessVerificationKey(latest)
        if(businessChanged) {
            // Any edited BN/name/opening date invalidates the previous check.
            verify = VerifyFixture.UNAVAILABLE
        }
        // A copy of an older composed draft must not drop or revive a check.
        viewModel.saveRegistrationDraft(value.copy(
            verifiedBusinessKey = if (businessChanged) null else latest.verifiedBusinessKey))
        error=null
    }
    // Every resume of a saved draft goes through here. The draft keeps which business
    // fields passed, not the result screen's outcome (match, mismatch, daily limit), so a
    // server-backed draft saved on VERIFIED resumes at the check, never on a guessed result.
    fun resumePageFor(saved: MockRegistrationDraft): String =
        registrationResumePage(saved).let {
            if (viewModel.usesProductionOwnerApi() && it == RegPage.VERIFIED.name)
                RegPage.BIZCHECK.name else it
        }
    fun checkpoint(target:RegPage){
        if(!registrationCheckpointable(target.name))return
        val current=latestDraft() ?: if(target==RegPage.METHOD) MockRegistrationDraft() else return
        if(current.resumePageKey!=target.name)
            viewModel.saveRegistrationDraft(current.copy(resumePageKey=target.name))
    }
    fun go(target:RegPage){
        initialDraftHandled = true
        if (target != screen) {
            checkpoint(target)
            history = history + screen.name
            screen = target
        }
        error = null
    }
    fun showDashboard() {
        // Keep the registration draft/checkpoint intact while managing an owned bar.
        screen=RegPage.HOME
        history=emptyList()
        editingReview=false
        error=null
    }
    fun back() {
        if (screen == RegPage.REVIEW && busy) return
        if (screen == RegPage.BIZCHECK) businessVerificationJob?.cancel()
        val previous = if (history.isEmpty() && registrationCheckpointable(screen.name))
            historyFor(screen.name, draft.kind) else history
        val stack = registrationBackStack(screen.name, previous, photoInput = inputMethod == "photo")
        if(stack.isEmpty()) {
            if(bars.isNotEmpty())showDashboard() else onBack()
        } else {
            screen=RegPage.valueOf(stack.last())
            history=stack.dropLast(1)
            checkpoint(screen)
        }
        error=null
    }
    fun forward(target:RegPage) {
        if(editingReview && target==RegPage.BARPHONE && (latestDraft()?:draft).phonePublic==null) {
            go(RegPage.BARPHONE);return
        }
        if(editingReview) { editingReview=false;go(RegPage.REVIEW) } else go(target)
    }
    fun continueAfterBusinessCheck() {
        // Re-verification is a fresh forward transition. Do not append an
        // old failed VERIFIED/BIZCHECK/BACK cycle to the navigation stack.
        editingReview = false
        val next = RegPage.BARNAME
        val kind = (latestDraft() ?: draft).kind
        checkpoint(next)
        history = historyFor(next.name, kind)
        screen = next
        error = null
    }
    fun edit(target:RegPage){ editingReview=true;go(target) }
    BackHandler(enabled=screen!=RegPage.HOME && screen!=RegPage.DONE) { back() }

    val certificatePicker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){ uri ->
        if(uri!=null){
            persistSelectedUri(ctx,uri)
            inputMethod="photo"
            save((latestDraft()?:draft).copy(certificatePhoto=MockPhoto(UUID.randomUUID().toString(),uri.toString(),MockPhotoKind.REGISTRATION_ATTACHMENT)))
            go(RegPage.READING)
        }
    }
    // App-owned camera output, never a public upload or production OCR request.
    val certificateCamera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ ok ->
        val file=certificateCapturePath?.let(::File)
        if(ok && file?.isFile==true && file.length()>0L) {
            val uri=FileProvider.getUriForFile(ctx,
                "${ctx.packageName}.owner.camera.provider",file)
            inputMethod="photo"
            save((latestDraft()?:draft).copy(certificatePhoto=MockPhoto(
                UUID.randomUUID().toString(),uri.toString(),MockPhotoKind.REGISTRATION_ATTACHMENT)))
            go(RegPage.READING)
        } else {
            file?.delete()
            if(ok) error="촬영한 사진을 읽지 못했어요. 다시 찍어 주세요."
        }
        certificateCapturePath=null
    }
    val coverPicker=rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()){ uri ->
        if(uri!=null){
            persistSelectedUri(ctx,uri)
            save((latestDraft()?:draft).copy(applicantGallery=listOf(MockPhoto(UUID.randomUUID().toString(),uri.toString(),MockPhotoKind.BAR_GALLERY))))
        }
    }
    val menuPicker=rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(15)){ uris ->
        val latest=latestDraft()?:draft
        val old=latest.initialMenuPhotos
        val oldUris=old.map{it.uri}.toSet()
        val added=uris.distinctBy{it.toString()}.filterNot{it.toString() in oldUris}
            .take((15-old.size).coerceAtLeast(0)).map{
                persistSelectedUri(ctx,it)
                MockPhoto(UUID.randomUUID().toString(),it.toString(),MockPhotoKind.MENU_CAPTURE)
            }
        if(added.isNotEmpty())save(latest.copy(initialMenuPhotos=old+added))
    }

    // Registration capture uses the same camera provider/source choices as PR96.
    val menuCamera=rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()){ ok ->
        val path=menuCapturePath
        menuCapturePath=null
        val file=path?.let(::File)
        if(ok && file?.isFile==true && file.length()>0L) {
            val selected=(latestDraft()?:draft)
            if(selected.initialMenuPhotos.size<15) {
                val uri=FileProvider.getUriForFile(ctx,
                    "${ctx.packageName}.owner.camera.provider",file)
                save(selected.copy(initialMenuPhotos=selected.initialMenuPhotos+
                    MockPhoto(UUID.randomUUID().toString(),uri.toString(),MockPhotoKind.MENU_CAPTURE)))
            } else file.delete()
        } else {
            file?.delete()
            if(ok) error="촬영한 사진을 열 수 없어요. 다시 찍어주세요."
        }
    }
    fun takeMenuPhoto() {
        if((latestDraft()?:draft).initialMenuPhotos.size>=15)return
        try {
            val dir=File(ctx.filesDir,"owner-menu-captures").apply {mkdirs()}
            val file=File.createTempFile("registration-menu-", ".jpg",dir)
            menuCapturePath=file.absolutePath
            val uri=FileProvider.getUriForFile(ctx,
                "${ctx.packageName}.owner.camera.provider",file)
            menuCamera.launch(uri)
        }catch(_:Exception) {
            menuCapturePath?.let {File(it).delete()}
            menuCapturePath=null
            error="카메라를 열지 못했어요. 갤러리에서 선택하거나 다시 시도해 주세요."
        }
    }

    LaunchedEffect(screen) {
        if (screen in listOf(RegPage.HOME, RegPage.INTRO, RegPage.METHOD, RegPage.DONE)) {
            reviewScrollState.scrollTo(0)
        }
        if(screen==RegPage.READING){
            val current=latestDraft() ?: draft
            val uri=current.certificatePhoto?.uri
            if(uri==null) {
                // Restored here after the app was closed, with the in-memory draft and its
                // photo gone: never fill in made-up values, ask for the photo again.
                screen=RegPage.METHOD
                history=historyFor(RegPage.METHOD.name,current.kind)
                checkpoint(RegPage.METHOD)
                error="사업자등록증 사진을 다시 골라 주세요. 직접 입력해도 돼요."
                return@LaunchedEffect
            }
            try {
                val extracted=viewModel.readBusinessCertificateLive(uri)
                if(extracted!=null) {
                    save(current.copy(
                        businessNumberDigits=extracted.businessRegistrationNumber
                            ?.filter(Char::isDigit) ?: current.businessNumberDigits,
                        representativeName=extracted.representativeName ?: current.representativeName,
                        openingDateIso=extracted.openingDate ?: current.openingDateIso,
                        proposedBarName=extracted.businessName ?: current.proposedBarName,
                        proposedBarAddress=extracted.address ?: current.proposedBarAddress,
                    ))
                }
                // A local (Mock) repository reads nothing: the review then asks for each field.
                go(RegPage.BIZCHECK)
            } catch(cancelled: CancellationException) {
                // Leaving this page cancels its LaunchedEffect normally.
                // Cancellation is never a user-facing NTS or OCR error.
                throw cancelled
            } catch(e: Exception) {
                go(RegPage.BIZCHECK)
                error=certificateOcrFailureMessage(e)
            }
        } else if(screen==RegPage.VERIFYING){
            // The actual NTS verification happens on POST /api/owner-applications.
            delay(350)
            // The direct Mock UI test retains its explicit demo verification flow.
            // Live NTS validation happens only on application POST, never here.
            verify=if(viewModel.usesProductionOwnerApi()) VerifyFixture.UNAVAILABLE
                else VerifyFixture.MATCHED
            go(RegPage.VERIFIED)
        }
    }
    LaunchedEffect(snapshot, startRegistration) {
        // Restore a saved draft at entry. Saving a checkpoint or returning to the
        // dashboard during this visit must not start another restoration.
        if (initialDraftHandled) return@LaunchedEffect
        val loaded = snapshot ?: return@LaunchedEffect
        initialDraftHandled = true
        val saved = loaded.registrationDraft ?: return@LaunchedEffect
        // Only an empty dashboard gives way to the draft. An owner with a pending
        // application must see it; its "new bar" action resumes the draft from there.
        if ((startRegistration || loaded.registrationDashboardEntries().isEmpty) &&
            (screen == RegPage.HOME || (startRegistration && screen == RegPage.INTRO))) {
            val target = resumePageFor(saved)
            screen = RegPage.valueOf(target)
            history = historyFor(target, saved.kind)
        }
    }

    LaunchedEffect(snapshot?.bars?.size,snapshot?.applications?.size,startRegistration) {
        if(snapshot!=null && screen==RegPage.HOME &&
            shouldAutoOpenOwnerRegistrationIntro(
                usesProductionOwnerApi=viewModel.usesProductionOwnerApi(),
                startRegistration=startRegistration,
                barCount=snapshot.bars.size,
                applicationCount=snapshot.applications.size,
                hasDraft=snapshot.registrationDraft!=null,
            )){
            // Local fixture only. A production Owner may briefly have 0 cached bars
            // while GET /api/me/bars is still loading; never navigate on that state.
            screen=RegPage.INTRO
        }
    }
    LaunchedEffect(snapshot?.bars?.size,snapshot?.registrationDraft,startRegistration) {
        if(viewModel.usesProductionOwnerApi() && !startRegistration &&
            snapshot?.bars?.isNotEmpty()==true && snapshot.registrationDraft==null &&
            screen==RegPage.INTRO && history.isEmpty()){
            // Recover a previously saved transient Intro once owned bars arrive.
            screen=RegPage.HOME
        }
    }

    LaunchedEffect(screen, draft.proposedBarName) {
        if(screen==RegPage.BARNAME && draft.proposedBarName.trim().length>=2 &&
            viewModel.usesProductionOwnerApi()) {
            delay(300)
            runCatching {
                viewModel.searchExistingBarCandidatesLive(draft.proposedBarName)
            }.onFailure {
                if(it is CancellationException) throw it
                error=it.actionErrorMessage("기존 매장을 검색하지 못했어요.")
            }
        }
    }
    val exactMatches=candidates.filter{
        draft.proposedBarName.isNotBlank() &&
            it.name.trim().equals(draft.proposedBarName.trim(),ignoreCase=true)
    }
    // §3.11.11: hasOwner=true is public, but cannot be claimed. Keep it visible
    // with an operator-contact explanation instead of silently hiding the bar.
    val claimedMatches=snapshot?.claimedBarCandidates.orEmpty().filter {
        draft.proposedBarName.isNotBlank() &&
            it.name.trim().equals(draft.proposedBarName.trim(),ignoreCase=true)
    }
    // StateFlow collection can trail a synchronous local draft edit for a
    // composition. Use the repository's *current* fields for verification
    // validity, never a captured stale Compose copy from before correction.
    val verificationCurrent = !viewModel.usesProductionOwnerApi() ||
        ownerBusinessVerificationIsCurrent(
            verifiedBusinessKey(), latestDraft() ?: draft)
    val displayedVerification = if(verificationCurrent) verify else VerifyFixture.UNAVAILABLE
    // A stale matched result must never become another result screen when
    // going Back or restoring saved navigation state.
    LaunchedEffect(screen, verificationCurrent, busy) {
        if(viewModel.usesProductionOwnerApi() &&
            screen in listOf(RegPage.VERIFIED, RegPage.REVIEW) &&
            !verificationCurrent && !busy) {
            // No unverified edits may reach submission, even after process
            // recreation or navigating backward through prior result pages.
            screen = RegPage.BIZCHECK
            history = history.filterNot {
                it == RegPage.VERIFIED.name || it == RegPage.REVIEW.name
            }.dropLastWhile { it == RegPage.BIZCHECK.name }
        }
    }
    val validContact=draft.contactPhone.isNotBlank()&&validOwnerPhone(draft.contactPhone)
    val businessPrecheck=ownerRegistrationPrecheckError(
        draft.businessNumberDigits, draft.representativeName, draft.openingDateIso)
    val dashboardEntries = remember(snapshot) { snapshot?.registrationDashboardEntries() }
    // An empty dashboard already shows the intro. It uses the same fixed CTA
    // and advances to METHOD without pushing another copy of the intro.
    val visibleScreen = if (screen == RegPage.HOME && dashboardEntries?.isEmpty == true)
        RegPage.INTRO else screen
    val stage=regStage(visibleScreen)
    val cta=when(visibleScreen){
        RegPage.INTRO->"시작하기"
        RegPage.BN,RegPage.REP,RegPage.DATE,
        RegPage.BARNAME,RegPage.BARPHOTO,RegPage.ADDRESS,RegPage.BARPHONE,
        RegPage.MENUS,RegPage.CONTACT->"다음"
        RegPage.BIZCHECK->"확인하기"
        RegPage.VERIFIED->when(displayedVerification) {
            VerifyFixture.FAILED->"다시 확인하기"
            VerifyFixture.UNAVAILABLE->"계속하기"
            VerifyFixture.LIMITED->"돌아가기"
            VerifyFixture.MATCHED->"다음"
        }
        RegPage.REVIEW->if(busy) "신청 중…" else "신청하기"
        RegPage.DONE->"확인"
        else->null
    }
    val enabled=!busy&&when(screen){
        RegPage.BN->validBusinessRegistrationNumber(draft.businessNumberDigits)
        RegPage.REP->draft.representativeName.trim().length in 1..100
        RegPage.DATE->validOpeningDate(draft.openingDateIso)
        RegPage.BIZCHECK->businessPrecheck==null
        RegPage.BARNAME->draft.proposedBarName.trim().length in 1..150&&
            exactMatches.isEmpty()&&claimedMatches.isEmpty()
        RegPage.BARPHOTO->draft.applicantGallery.isNotEmpty()
        RegPage.ADDRESS->draft.proposedBarAddress.isNotBlank() &&
            listOf(draft.proposedBarAddress,draft.proposedBarAddressDetail)
                .filter{it.isNotBlank()}.joinToString(" ").trim().length in 1..500
        RegPage.BARPHONE->draft.storePhone.isNotBlank()&&validOwnerPhone(draft.storePhone)
        RegPage.MENUS->draft.initialMenuPhotos.isNotEmpty()
        RegPage.CONTACT->validContact
        RegPage.REVIEW->registrationPhoneError(draft)==null&&draft.initialMenuPhotos.isNotEmpty()&&
            businessPrecheck==null&&verificationCurrent
        else->true
    }
    fun primaryAction(){
        when(visibleScreen){
            RegPage.INTRO->go(RegPage.METHOD)
            RegPage.BN->forward(if(inputMethod=="photo")RegPage.BIZCHECK else RegPage.REP)
            RegPage.REP->forward(if(inputMethod=="photo")RegPage.BIZCHECK else RegPage.DATE)
            RegPage.DATE->forward(RegPage.BIZCHECK)
            RegPage.BIZCHECK->if(viewModel.usesProductionOwnerApi()) {
                if(!busy) {
                    busy=true
                    val requested = latestDraft() ?: draft
                    val requestKey = ownerBusinessVerificationKey(requested)
                    rememberVerifiedBusinessKey(null)
                    businessVerificationJob = submitScope.launch {
                        try {
                            val observed = viewModel.verifyBusinessBeforeApplicationLive(
                                requested.businessNumberDigits,requested.representativeName,
                                requested.openingDateIso)
                            if(ownerBusinessVerificationKey(latestDraft() ?: requested) != requestKey) {
                                // An asynchronous response is not valid for changed inputs.
                                verify = VerifyFixture.UNAVAILABLE
                                go(RegPage.BIZCHECK)
                                return@launch
                            }
                            rememberVerifiedBusinessKey(requestKey)
                            verify=when(observed) {
                                "matched" -> VerifyFixture.MATCHED
                                "not_matched" -> VerifyFixture.FAILED
                                else -> VerifyFixture.UNAVAILABLE
                            }
                            go(RegPage.VERIFIED)
                        } catch(e: BottleMapApiException) {
                            when {
                                e.httpStatus==404 && e.code=="HTTP_404" -> {
                                    // The existing POST still performs NTS verification.
                                    rememberVerifiedBusinessKey(requestKey)
                                    verify=VerifyFixture.UNAVAILABLE
                                    go(RegPage.VERIFIED)
                                }
                                e.code=="RATE_LIMITED" -> {
                                    rememberVerifiedBusinessKey(requestKey)
                                    verify=VerifyFixture.LIMITED
                                    go(RegPage.VERIFIED)
                                }
                                e.code=="BUSINESS_VERIFICATION_UNAVAILABLE" -> {
                                    rememberVerifiedBusinessKey(requestKey)
                                    verify=VerifyFixture.UNAVAILABLE
                                    go(RegPage.VERIFIED)
                                }
                                else -> error=e.actionErrorMessage("사업자 정보를 확인하지 못했어요.")
                            }
                        } catch(cancelled: CancellationException) {
                            throw cancelled
                        } catch(e: Exception) {
                            error=e.actionErrorMessage("사업자 정보를 확인하지 못했어요.")
                        } finally { busy=false }
                    }
                }
            } else go(RegPage.VERIFYING)
            RegPage.VERIFIED->if(viewModel.usesProductionOwnerApi() &&
                !ownerBusinessVerificationIsCurrent(
                    verifiedBusinessKey(), latestDraft() ?: draft)) {
                // Fail closed only for genuinely edited business fields, not
                // a stale recomposition or old saved navigation history.
                go(RegPage.BIZCHECK)
            } else when(verify){
                VerifyFixture.MATCHED,VerifyFixture.UNAVAILABLE->{
                    continueAfterBusinessCheck()
                }
                VerifyFixture.FAILED->{
                    go(RegPage.BIZCHECK)
                    // A failed result must not remain the previous Back
                    // destination after an owner corrects the opening date.
                    history=history.dropLastWhile {
                        it==RegPage.VERIFIED.name || it==RegPage.BIZCHECK.name
                    }
                }
                VerifyFixture.LIMITED->{history=emptyList();onBack()}
            }
            RegPage.BARNAME->forward(RegPage.BARPHOTO)
            RegPage.BARPHOTO->forward(RegPage.ADDRESS)
            RegPage.ADDRESS->forward(RegPage.MENUS)
            RegPage.MENUS->forward(RegPage.CONTACT)
            RegPage.CONTACT->forward(RegPage.BARPHONE)
            RegPage.BARPHONE->{ showPhoneConsent=true }
            RegPage.REVIEW->{
                if(!busy){
                    busy=true
                    error=null
                    val submittedDraft = latestDraft() ?: draft
                    submittingDraft = submittedDraft
                    submitScope.launch {
                        try {
                            coverUploadDeferred=viewModel.submitRegistrationDraftLive()
                            submittedNewBar=submittedDraft.kind==MockApplicationKind.NEW_BAR
                            history=emptyList()
                            screen=RegPage.DONE
                            onSubmitted()
                            error=null
                        } catch(cancelled: CancellationException) {
                            throw cancelled
                        } catch(e: Exception) {
                            val code=(e as? BottleMapApiException)?.code
                            when(code) {
                                "OWNER_APPLICATION_EXISTS" -> {
                                    val existingId = (e as? BottleMapApiException)?.details
                                        ?.get("applicationId") as? String
                                    if (existingId.isNullOrBlank()) {
                                        error=e.actionErrorMessage()
                                    } else try {
                                        // Read only this account's applications before opening the server-provided ID.
                                        viewModel.loadExistingOwnerApplicationLive(existingId)
                                        activeApplicationId=existingId
                                        go(RegPage.VIEW_APPLICATION)
                                    } catch (cancelled: CancellationException) {
                                        throw cancelled
                                    } catch (loadError: Exception) {
                                        error=loadError.actionErrorMessage("기존 신청을 불러오지 못했어요. 다시 확인해 주세요.")
                                    }
                                }
                                "BUSINESS_VERIFICATION_FAILED" -> {
                                    // The server rejected exactly the three submitted
                                    // fields: show the pre-existing mismatch result
                                    // (not a new error screen or an inline workaround).
                                    rememberVerifiedBusinessKey(
                                        ownerBusinessVerificationKey(latestDraft() ?: draft))
                                    verify = VerifyFixture.FAILED
                                    go(RegPage.VERIFIED)
                                }
                                "INVALID_BUSINESS_NUMBER","DATE_IN_FUTURE" -> {
                                    go(RegPage.BIZCHECK)
                                    error=ownerRegistrationPrecheckError(
                                        draft.businessNumberDigits,
                                        draft.representativeName,draft.openingDateIso)
                                        ?: "사업자등록번호와 개업일을 다시 확인해 주세요."
                                }
                                "RATE_LIMITED" ->
                                    error="오늘 사업자 정보 확인 횟수를 모두 사용했어요. 내일 다시 신청해 주세요."
                                else -> error=e.actionErrorMessage("신청을 접수하지 못했어요.")
                            }
                        } finally {
                            submittingDraft=null
                            busy=false
                        }
                    }
                }
            }
            RegPage.DONE->onBack()
            else->Unit
        }
    }

    if(cancelId!=null) RegistrationApplicationConfirmSheet(
        kind=RegistrationApplicationSheet.CANCEL,
        onClose={cancelId=null},
        onConfirm={
            cancelId?.let { id ->
                if(!busy) {
                    busy=true
                    submitScope.launch {
                        try {
                            viewModel.cancelOwnerApplicationLive(id)
                            cancelId=null
                            error=null
                        } catch(cancelled: CancellationException) {
                            throw cancelled
                        } catch(e: Exception) {
                            error=e.actionErrorMessage("신청을 취소하지 못했어요.")
                        } finally {busy=false}
                    }
                }
            }
        }
    )
    if(dismissId!=null) RegistrationApplicationConfirmSheet(
        kind=RegistrationApplicationSheet.DISMISS,
        onClose={dismissId=null},
        onConfirm={
            dismissId?.let { id ->
                runCatching {viewModel.dismissRejectedForFixture(id)}
                    .onSuccess {dismissId=null}.onFailure {error=it.actionErrorMessage()}
            }
        }
    )
    dismissCanceledId?.let { id ->
        com.zerotoone.bottlemap.ui.common.OwnerBottomConfirmSheet(
            title = "이 신청을 목록에서 삭제할까요?",
            message = "내 매장 관리에서 이 카드가 사라져요. 같은 매장은 다시 신청할 수 있어요.",
            confirmLabel = "목록에서 삭제", cancelLabel = "닫기",
            onConfirm = {
                runCatching { viewModel.dismissCanceledApplication(id) }
                    .onSuccess { dismissCanceledId = null }.onFailure { error = it.actionErrorMessage() }
            },
            onDismiss = { dismissCanceledId = null },
        )
    }
    dismissClosedId?.let { id ->
        com.zerotoone.bottlemap.ui.common.OwnerBottomConfirmSheet(
            title = "이 매장을 목록에서 삭제할까요?",
            message = "폐업 처리된 매장 카드가 내 목록에서 사라져요.",
            confirmLabel = "목록에서 삭제", cancelLabel = "닫기",
            onConfirm = {
                if (!hidingClosed) {
                    hidingClosed = true
                    submitScope.launch {
                        try {
                            viewModel.hideClosedBar(id)
                            dismissClosedId = null
                        } catch (failure: Exception) {
                            error = failure.actionErrorMessage()
                        } finally {
                            hidingClosed = false
                        }
                    }
                }
            },
            enabled = !hidingClosed, error = error,
            onDismiss = { if (!hidingClosed) { dismissClosedId = null; error = null } },
        )
    }
    if(showPhoneConsent && screen==RegPage.BARPHONE) ModalBottomSheet(
        onDismissRequest={showPhoneConsent=false},containerColor=RegistrationV4.surface,
        contentColor=RegistrationV4.text,
    ) {
        Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=28.dp),
            verticalArrangement=Arrangement.spacedBy(16.dp)) {
            Text("전화번호를 공개할까요?",fontSize=BottleMapTextSize.legacySectionTitle18,fontWeight=FontWeight.SemiBold)
            Text("승인 후 매장 정보에서 바꿀 수 있어요.",fontSize=BottleMapTextSize.legacyBody14,color=RegistrationV4.secondary)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                OwnerActionButton("나중에",{
                    save((latestDraft()?:draft).copy(phonePublic=false))
                    showPhoneConsent=false;forward(RegPage.REVIEW)
                },Modifier.weight(1f).testTag("registration-phone-later"),secondary=true)
                OwnerActionButton("동의",{
                    save((latestDraft()?:draft).copy(phonePublic=true))
                    showPhoneConsent=false;forward(RegPage.REVIEW)
                },Modifier.weight(1f).testTag("registration-phone-agree"),
                    minimumHeight=com.zerotoone.bottlemap.ui.theme.BottleMapSizes.secondaryButtonMinHeight)
            }
        }
    }
    if(showCertificateSheet) ModalBottomSheet(
        onDismissRequest={showCertificateSheet=false},
        containerColor=RegistrationV4.surface,
        contentColor=RegistrationV4.text,
        dragHandle={Box(Modifier.padding(top=12.dp,bottom=12.dp)
            .size(width=32.dp,height=4.dp)
            .background(RegistrationV4.muted,RoundedCornerShape(4.dp)))}
    ) {
        Column(Modifier.fillMaxWidth().padding(start=20.dp,end=20.dp,bottom=28.dp),
            verticalArrangement=Arrangement.spacedBy(12.dp)) {
            Text("사업자등록증 사진",color=RegistrationV4.text,
                fontWeight=FontWeight.SemiBold,fontSize=BottleMapTextSize.legacySectionTitle18)
            Text("글자가 잘 보이게, 네 모서리가 모두 나오게 찍어 주세요.",
                color=RegistrationV4.secondary,fontSize=BottleMapTextSize.legacyBody14)
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp)
                .ownerQuietClick {
                    showCertificateSheet=false
                    try {
                        val dir=File(ctx.filesDir,"owner-menu-captures").apply{mkdirs()}
                        val file=File.createTempFile("registration-cert-", ".jpg",dir)
                        certificateCapturePath=file.absolutePath
                        val uri=FileProvider.getUriForFile(ctx,
                            "${ctx.packageName}.owner.camera.provider",file)
                        certificateCamera.launch(uri)
                    } catch(e:Exception) {
                        certificateCapturePath?.let {File(it).delete()}
                        certificateCapturePath=null
                        error="카메라를 열지 못했어요. 앨범에서 선택해 주세요."
                    }
                },verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                RegistrationGlyph("camera")
                Text("바로 찍기",fontSize=BottleMapTextSize.legacyButton16,color=RegistrationV4.text)
            }
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp)
                .ownerQuietClick {
                    showCertificateSheet=false
                    certificatePicker.launch(PickVisualMediaRequest(
                        ActivityResultContracts.PickVisualMedia.ImageOnly))
                },verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                RegistrationGlyph("picture")
                Text("앨범에서 고르기",fontSize=BottleMapTextSize.legacyButton16,color=RegistrationV4.text)
            }
        }
    }
    if(showMenuPhotoSource) OwnerMenuPhotoSourceDialog(
        onDismiss={showMenuPhotoSource=false},
        onCamera={showMenuPhotoSource=false;takeMenuPhoto()},
        onGallery={
            showMenuPhotoSource=false
            menuPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        }
    )
    Column(Modifier.fillMaxSize().background(RegistrationV4.bg).imePadding()) {
        if(screen!=RegPage.DONE) {
            if(screen==RegPage.HOME || screen==RegPage.VIEW_APPLICATION)
                OwnerHeader("내 매장 관리",if(screen==RegPage.HOME)onBack else ::back)
            else RegistrationBackBar(::back)
        }
        if(stage!=0) RegistrationProgress(stage)
        val centered=screen in listOf(RegPage.READING,RegPage.VERIFYING,
            RegPage.VERIFIED,RegPage.DONE)
        val submitting=screen==RegPage.REVIEW && busy
        val scrollModifier = when {
            centered -> Modifier
            screen==RegPage.REVIEW -> Modifier.verticalScroll(reviewScrollState)
            else -> Modifier.verticalScroll(key(visibleScreen) { rememberScrollState() })
        }
        Column(Modifier.fillMaxWidth().weight(1f)
            .then(scrollModifier)
            .padding(horizontal=20.dp,vertical=if(centered)0.dp else 12.dp),
            horizontalAlignment=if(centered)Alignment.CenterHorizontally else Alignment.Start,
            verticalArrangement=if(centered)Arrangement.Center else Arrangement.spacedBy(16.dp)) {
            if(bars.isNotEmpty() && screen!=RegPage.HOME && screen!=RegPage.DONE &&
                screen!=RegPage.VIEW_APPLICATION) {
                TextButton(onClick=::showDashboard,enabled=!submitting) { Text("내 매장 목록으로 돌아가기") }
            }
            when(val s=state){
                MockOwnerLoadState.NetworkUnavailable -> Unit // Navigation aborts this failed entry.
                MockOwnerLoadState.Loading -> OwnerLoading(
                    if(viewModel.usesProductionOwnerApi()) "매장 정보를 불러오는 중" else "Mock 저장소 불러오는 중")
                is MockOwnerLoadState.Error -> {
                    Text(s.message,color=MaterialTheme.colorScheme.error)
                    OwnerActionButton("다시 시도",viewModel::retry)
                }
                else -> when(visibleScreen){
                    RegPage.HOME -> {
                        OwnerRegistrationDashboard(
                            snapshot=requireNotNull(snapshot),
                            entries=requireNotNull(dashboardEntries),
                            onRegister={
                                val saved=snapshot?.registrationDraft
                                if(saved!=null) {
                                    val target=RegPage.valueOf(resumePageFor(saved))
                                    history=historyFor(target.name,saved.kind)
                                    screen=target
                                    error=null
                                } else {
                                    save(MockRegistrationDraft());go(RegPage.INTRO)
                                }
                            },
                            onManage={ bar ->
                                viewModel.selectBar(bar.barId)
                                // Approval always opens the bar management home.
                                // Menu review, if required, is reachable from there.
                                onManagerPreview()
                            },
                            onViewApplication={ id ->
                                activeApplicationId=id;go(RegPage.VIEW_APPLICATION)
                            },
                            onCancel={id->cancelId=id},
                            onDismiss={id->dismissId=id},
                            onDismissCanceled = { dismissCanceledId = it },
                            onDismissClosed = { error = null; dismissClosedId = it },
                            onReapply={app->
                                save(reapplicationDraftFromRejected(app))
                                editingReview=false
                                history=emptyList()
                                go(RegPage.INTRO)
                            },

                        )
                    }
                    RegPage.INTRO -> RegistrationIntro()
                    RegPage.METHOD -> {
                        OwnerV4Question("사업자등록증으로\n한 번에 채울까요?",
                            "사진을 찍으면 사업자등록번호, 대표자 성명, 개업일을 읽어 채워 드려요.")
                        Spacer(Modifier.height(0.dp))
                        Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                            RegistrationChoice("camera","사진으로 채우기",
                                "읽은 내용은 다음 화면에서 확인해요","추천") { showCertificateSheet=true }
                            RegistrationChoice("pen","직접 입력하기","세 가지를 하나씩 입력해요") {
                                inputMethod="manual";go(RegPage.BN)
                            }
                        }
                    }
                    RegPage.READING -> RegistrationCenterContent(
                        "사업자등록증을\n읽고 있어요","잠시만 기다려 주세요.",loading=true)
                    RegPage.BN -> {
                        OwnerV4Question("사업자등록번호를\n알려주세요")
                        Spacer(Modifier.height(0.dp))
                        RegistrationInput(ownerBusinessDigits(draft.businessNumberDigits),{ entered ->
                            save(draft.copy(businessNumberDigits=ownerBusinessDigits(entered)))
                        },"000-00-00000",keyboard=KeyboardType.Number,
                            tag="registration-business-number",highlight=true,
                            format=RegistrationDigitFormat.BusinessNumber,normalize=::ownerBusinessDigits)
                        Text("숫자 10자리. 하이픈은 자동으로 들어가요.",
                            fontSize=BottleMapTextSize.caption,color=RegistrationV4.secondary)
                        if(draft.businessNumberDigits.length==10 &&
                            !validBusinessRegistrationNumber(draft.businessNumberDigits))
                            Text("번호를 다시 확인해 주세요. 사업자등록증의 10자리와 같아야 해요.",
                                fontSize=BottleMapTextSize.caption,color=RegistrationV4.error)
                    }
                    RegPage.REP -> {
                        OwnerV4Question("대표자 성명을\n알려주세요","사업자등록증에 적힌 이름 그대로 입력해 주세요.")
                        Spacer(Modifier.height(0.dp))
                        RegistrationInput(draft.representativeName,{
                            save(draft.copy(representativeName=it))},
                            "홍길동",tag="registration-representative",highlight=true,
                            normalize = { it.take(100) })
                        Spacer(Modifier.height(0.dp))
                        OwnerV4Previous("사업자등록번호",bnFormat(draft.businessNumberDigits)){go(RegPage.BN)}
                    }
                    RegPage.DATE -> {
                        OwnerV4Question("개업일을\n알려주세요","사업자등록증의 개업연월일이에요.")
                        Spacer(Modifier.height(0.dp))
                        RegistrationInput(openingDateDigits(draft.openingDateIso),{ entered ->
                            val iso = RegistrationDigitFormat.OpeningDate.format(openingDateDigits(entered), '-')
                            save(draft.copy(openingDateIso=iso))
                        },"YYYY.MM.DD",keyboard=KeyboardType.Number,
                            tag="registration-opening-date",highlight=true,
                            format=RegistrationDigitFormat.OpeningDate,normalize=::openingDateDigits)
                        if(draft.openingDateIso.length==10 && !validOpeningDate(draft.openingDateIso))
                            Text("날짜를 다시 확인해 주세요. 오늘 이후 날짜는 넣을 수 없어요.",
                                fontSize=BottleMapTextSize.caption,color=RegistrationV4.error)
                        Spacer(Modifier.height(0.dp))
                        OwnerV4Previous("대표자 성명",draft.representativeName){go(RegPage.REP)}
                        OwnerV4Previous("사업자등록번호",bnFormat(draft.businessNumberDigits)){go(RegPage.BN)}
                    }
                    RegPage.BIZCHECK -> {
                        val ocrPartial=inputMethod=="photo" &&
                            (draft.businessNumberDigits.isBlank() ||
                                draft.representativeName.isBlank() || draft.openingDateIso.isBlank())
                        if(ocrPartial) {
                            RegistrationOcrPartialReview(
                                bnFormat(draft.businessNumberDigits),
                                draft.representativeName,
                                draft.openingDateIso.replace("-","."),
                                onEdit={ target ->
                                    go(when(target){
                                        "bn"->RegPage.BN
                                        "rep"->RegPage.REP
                                        else->RegPage.DATE
                                    })
                                })
                        } else {
                            OwnerV4Question(
                                if(inputMethod=="photo")"읽은 내용이\n맞는지 확인해 주세요"
                                else "이 정보로\n확인할게요",
                                if(viewModel.usesProductionOwnerApi())
                                    "입력 형식을 먼저 확인해요. 국세청 검증은 신청할 때 진행돼요."
                                else if(inputMethod=="photo")
                                    "사진과 한 글자씩 비교해 주세요. 하나라도 다르면 확인에 실패해요."
                                else "국세청에 등록된 정보와 같은지 확인해요.")
                            Spacer(Modifier.height(0.dp))
                            Column(Modifier.fillMaxWidth()) {
                                OwnerV4Summary("사업자등록번호",bnFormat(draft.businessNumberDigits)){go(RegPage.BN)}
                                OwnerV4Summary("대표자 성명",draft.representativeName){go(RegPage.REP)}
                                OwnerV4Summary("개업일",draft.openingDateIso.replace("-",".")){go(RegPage.DATE)}
                            }
                        }
                        if(viewModel.usesProductionOwnerApi()) {
                            RegistrationHint(
                                "사업자 정보를 확인해 주세요. 국세청 확인 결과를 다음 화면에서 안내해요.")
                        }
                    }
                    RegPage.VERIFYING -> RegistrationCenterContent(
                        "사업자 정보를\n확인하고 있어요","국세청 정보와 비교하고 있어요.",loading=true)
                    RegPage.VERIFIED -> {
                        when(displayedVerification){
                            VerifyFixture.MATCHED->RegistrationCenterContent(
                                "사업자 정보가\n확인됐어요","이제 매장 정보를 알려주세요.")
                            VerifyFixture.FAILED->RegistrationVerifyException(OwnerVerifyOutcome.MISMATCH)
                            VerifyFixture.UNAVAILABLE->RegistrationVerifyException(OwnerVerifyOutcome.UNAVAILABLE)
                            VerifyFixture.LIMITED->RegistrationVerifyException(OwnerVerifyOutcome.LIMIT)
                        }
                    }

                    RegPage.BARNAME -> {
                        OwnerV4Question("매장 이름을\n알려주세요",
                            "손님에게 보이는 이름이에요. 사업자등록증의 상호와 간판이 다르면 간판 이름으로 고쳐 주세요.")
                        Spacer(Modifier.height(0.dp))
                        RegistrationInput(draft.proposedBarName,{
                            val edited=updatedBarNameDraft(draft,it)
                            if(needsNewBarDetailsAfterClaimEdit(editingReview,draft.kind,edited.kind)) {
                                editingReview=false
                                history=historyFor(RegPage.BARNAME.name,edited.kind)
                            }
                            save(edited)
                        },"예: 몰트 앤 무드",tag="registration-bar-name",highlight=true)
                        claimedMatches.forEach { candidate ->
                            Column(Modifier.fillMaxWidth()
                                .background(RegistrationV4.surface,RoundedCornerShape(16.dp))
                                .padding(16.dp),
                                verticalArrangement=Arrangement.spacedBy(6.dp)) {
                                Text("BottleMap에 이미 등록된 매장이 있어요",
                                    color=RegistrationV4.text,fontSize=BottleMapTextSize.legacyBody14)
                                Text(candidate.name + " · " + candidate.address,
                                    color=RegistrationV4.secondary,fontSize=BottleMapTextSize.caption)
                                Text("이미 업주가 등록된 매장입니다. 운영자에게 문의해 주세요.",
                                    color=RegistrationV4.secondary,fontSize=BottleMapTextSize.caption,
                                    modifier=Modifier.testTag("registration-bar-already-owned"))
                            }
                        }
                        exactMatches.forEach { candidate ->
                            RegistrationExistingBarCard(candidate.name,candidate.address,
                                onMine={
                                    save(draft.copy(kind=MockApplicationKind.EXISTING_BAR,
                                        existingBarId=candidate.barId,proposedBarName=candidate.name))
                                    go(RegPage.MENUS)
                                },
                                onOther={
                                    if(needsNewBarDetailsAfterClaimEdit(
                                            editingReview,draft.kind,MockApplicationKind.NEW_BAR)) {
                                        editingReview=false
                                        history=historyFor(
                                            RegPage.BARNAME.name,MockApplicationKind.NEW_BAR)
                                    }
                                    save(draft.copy(kind=MockApplicationKind.NEW_BAR,existingBarId=null))
                                    go(RegPage.BARPHOTO)
                                })
                        }
                    }
                    RegPage.BARPHOTO -> {
                        OwnerV4Question("매장 사진을\n올려 주세요",
                            if(viewModel.usesProductionOwnerApi())
                                "대표 사진을 골라 주세요. 신청 시 전송하고 승인되면 첫 매장 사진이 돼요."
                            else "갤러리에서 사진을 선택해 주세요. 등록한 사진은 대표 사진으로 지정돼요.")
                        Spacer(Modifier.height(0.dp))
                        val cover=draft.applicantGallery.firstOrNull()
                        Box(Modifier.fillMaxWidth().aspectRatio(4f/3f)
                            .clip(RoundedCornerShape(16.dp))
                            .background(RegistrationV4.surface)
                            .then(if(cover==null)Modifier.registrationDashedBorder(RegistrationV4.muted,16.dp)
                                else Modifier)
                            .ownerQuietClick {
                                coverPicker.launch(PickVisualMediaRequest(
                                    ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }.testTag("registration-cover-photo"),
                            contentAlignment=Alignment.Center) {
                            if(cover!=null) {
                                OwnerV4Thumbnail(cover.uri,Modifier.fillMaxSize())
                                Box(Modifier.align(Alignment.BottomEnd).padding(10.dp)
                                    .background(RegistrationV4.bg,RoundedCornerShape(20.dp))
                                    .padding(horizontal=12.dp,vertical=8.dp)) {
                                    Text("바꾸기",color=RegistrationV4.text,fontSize=BottleMapTextSize.label)
                                }
                            } else Column(horizontalAlignment=Alignment.CenterHorizontally,
                                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                                RegistrationGlyph("camera",color=RegistrationV4.primary)
                                Text("사진 올리기",color=RegistrationV4.secondary,fontSize=BottleMapTextSize.label)
                            }
                        }
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            RegistrationHint("간판이나 입구, 매장 안쪽이 잘 보이는 사진")
                            RegistrationHint("사람 얼굴이 크게 나오지 않은 사진")
                        }
                    }
                    RegPage.ADDRESS -> {
                        OwnerV4Question("매장 주소를\n알려주세요",
                            "손님이 지도에서 찾을 수 있게 정확히 입력해 주세요.")
                        Spacer(Modifier.height(0.dp))
                        RegistrationInput(draft.proposedBarAddress,{
                            save(draft.copy(proposedBarAddress=it.take(500)))
                        },"도로명 주소 또는 건물명 입력",
                            label="주소",tag="registration-address")
                        RegistrationInput(draft.proposedBarAddressDetail,{
                            save(draft.copy(proposedBarAddressDetail=it))
                        },"예: 2층",label="상세 주소",tag="registration-address-detail")
                    }
                    RegPage.BARPHONE -> {
                        OwnerV4Question("매장 전화번호를\n알려주세요",
                            "손님의 예약·문의 전화를 받을 번호예요.")
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,
                            verticalAlignment=Alignment.CenterVertically) {
                            RegistrationVisibility(public=draft.phonePublic==true)
                            Box(Modifier.heightIn(min=com.zerotoone.bottlemap.ui.theme.BottleMapSizes.minTouchTarget)
                                .ownerQuietClick(enabled=validContact) {
                                    save(registrationUseContactPhone(draft))
                                }.testTag("registration-use-contact-phone"),
                                contentAlignment=Alignment.Center) {
                                Text("연락용 번호와 같아요",color=RegistrationV4.primary,fontSize=BottleMapTextSize.legacyButton12,
                                    fontWeight=FontWeight.SemiBold)
                            }
                        }
                        RegistrationPhoneInput(draft.storePhone,{
                            save(registrationStorePhoneChanged(draft,it))
                        },"예: 02-123-4567",tag="registration-store-phone")
                    }
                    RegPage.MENUS -> {
                        OwnerV4Question("메뉴판 사진을\n올려 주세요",
                            "AI가 메뉴를 읽어 두면, 승인된 뒤에 확인만 하고 공개할 수 있어요.")
                        Spacer(Modifier.height(0.dp))
                        val photoItems = draft.initialMenuPhotos
                        // Photo tiles and source popup follow PR96 Stage 7. Only this strip changes.
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                            photoItems.forEachIndexed { index,photo ->
                                Box(Modifier.width(112.dp).height(144.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .background(BottleMapColors.legacyPhotoTileBg,RoundedCornerShape(7.dp))
                                    .testTag("registration-menu-photo-${index+1}")) {
                                    OwnerV4Thumbnail(photo.uri,Modifier.fillMaxSize())
                                    Text((index+1).toString(),
                                        Modifier.align(Alignment.BottomStart).padding(5.dp)
                                            .background(RegistrationV4.bg,RoundedCornerShape(50))
                                            .padding(horizontal=6.dp,vertical=3.dp),
                                        color=RegistrationV4.text,fontSize=BottleMapTextSize.legacyPhotoOverlay10)
                                    // 48dp touch corner; the × badge draws where it did before.
                                    Box(Modifier.align(Alignment.TopEnd)
                                        .size(com.zerotoone.bottlemap.ui.theme.BottleMapSizes.minTouchTarget)
                                        .ownerQuietClick {
                                            save(draft.copy(initialMenuPhotos=photoItems.filterIndexed {
                                                i,_->i!=index }))
                                            // Never delete a capture retained by a submitted
                                            // application, another job or the persisted draft.
                                            val persisted=latestDraft()
                                            val retainedByDraft=persisted?.initialMenuPhotos
                                                ?.any { it.photoId==photo.photoId } == true
                                            val retainedByApplication=snapshot?.applications.orEmpty()
                                                .any { app -> app.registrationPhotos.any {
                                                    it.uri==photo.uri
                                                } }
                                            val retainedByImport=snapshot?.imports.orEmpty().any { job ->
                                                job.images.any { it.sourceUri==photo.uri }
                                            }
                                            if(!retainedByDraft && !retainedByApplication && !retainedByImport)
                                                deleteOwnedRegistrationMenuCapture(ctx,Uri.parse(photo.uri))
                                        }.testTag("registration-remove-menu-$index"),
                                        contentAlignment=Alignment.TopEnd) {
                                        Text("×",Modifier.padding(4.dp)
                                            .background(RegistrationV4.bg,RoundedCornerShape(50))
                                            .padding(horizontal=7.dp),
                                            color=RegistrationV4.text,fontSize=BottleMapTextSize.legacyGlyph15)
                                    }
                                }
                            }
                            if(photoItems.size<15) {
                                Column(Modifier.width(112.dp).height(144.dp)
                                    .border(1.dp,RegistrationV4.border,RoundedCornerShape(7.dp))
                                    .background(RegistrationV4.surface,RoundedCornerShape(7.dp))
                                    .ownerQuietClick {showMenuPhotoSource=true}
                                    .testTag("registration-add-menu"),
                                    verticalArrangement=Arrangement.Center,
                                    horizontalAlignment=Alignment.CenterHorizontally) {
                                    Text("+",color=RegistrationV4.primary,fontSize=BottleMapTextSize.legacyGlyph28,
                                        fontWeight=FontWeight.Light,lineHeight=28.sp)
                                    Text("사진 추가",color=RegistrationV4.secondary,fontSize=BottleMapTextSize.legacyButton13)
                                }
                            }
                        }
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text("메뉴판 순서대로 올려 주세요",
                                fontSize=BottleMapTextSize.caption,color=RegistrationV4.secondary)
                            Text(photoItems.size.toString()+"/15",
                                fontSize=BottleMapTextSize.caption,color=RegistrationV4.secondary)
                        }
                        Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                            RegistrationHint("한 장에 한 면씩, 글자와 가격이 잘리지 않게")
                            RegistrationHint("빛 반사 없이 정면에서")
                        }
                    }
                    RegPage.CONTACT -> {
                        OwnerV4Question("연락받을 번호를\n알려주세요",
                            "운영팀이 신청 확인을 위해 연락드려요.")
                        RegistrationVisibility(public=false)
                        RegistrationPhoneInput(draft.contactPhone,{
                            save(registrationContactChanged(draft,it))
                        },"예: 010-1234-5678",tag="registration-contact")
                    }
                    RegPage.REVIEW -> {
                        OwnerV4Question("이렇게\n신청할게요","한 번 더 확인하고 신청해 주세요.")
                        if(viewModel.usesProductionOwnerApi()) {
                            RegistrationHint("국세청 정보 확인은 '신청하기'를 누를 때 진행돼요.")
                        }
                        Spacer(Modifier.height(8.dp))
                        RegistrationReviewDetails(
                            values=RegistrationReviewValues(
                                number=bnFormat(draft.businessNumberDigits),
                                representative=draft.representativeName,
                                openingDate=draft.openingDateIso.replace("-","."),
                                name=draft.proposedBarName,
                                representativePhotoCount=if(draft.kind==MockApplicationKind.NEW_BAR)
                                    draft.applicantGallery.size else null,
                                address=if(draft.kind==MockApplicationKind.NEW_BAR)
                                    listOf(draft.proposedBarAddress,draft.proposedBarAddressDetail)
                                        .filter {it.isNotBlank()}.joinToString(" ") else null,
                                phone=formatOwnerPhone(draft.storePhone),
                                menuPhotoCount=draft.initialMenuPhotos.size,
                                contact=formatOwnerPhone(draft.contactPhone),
                                // "나중에" on the phone consent sends phonePublic=false (3.11.2).
                                phonePublic=draft.phonePublic==true,
                            ),
                            readOnly=false,onEdit={ key ->
                                if(!submitting) edit(when(key) {
                                    "barname"->RegPage.BARNAME
                                    "barphoto"->RegPage.BARPHOTO
                                    "address"->RegPage.ADDRESS
                                    "barphone"->RegPage.BARPHONE
                                    "menus"->RegPage.MENUS
                                    else->RegPage.CONTACT
                                })
                            }
                        )
                    }
                    RegPage.DONE -> {
                        RegistrationCenterContent("신청을 마쳤어요",
                            if(submittedNewBar) {
                                "운영팀이 검토한 후 등록돼요.\n마이페이지 › 내 매장 관리에서 진행 내역을 확인할 수 있어요."
                            } else {
                                "운영팀이 실제 매장인지 확인한 뒤 승인해요.\n진행 상황은 마이페이지의 내 매장 관리에서 볼 수 있어요."
                            })
                        if(coverUploadDeferred) {
                            RegistrationHint(
                                "대표 사진은 승인 후 자동 등록돼요. 승인될 때까지 앱 데이터와 사진을 삭제하지 마세요.")
                        }
                    }
                    RegPage.VIEW_APPLICATION -> {
                        OwnerV4Question("신청한 내용","검토 중에는 내용을 수정할 수 없어요.")
                        val application=snapshot?.applications?.firstOrNull {
                            it.applicationId==activeApplicationId
                        }
                        if(application==null) Text("신청을 찾지 못했어요.")
                        else {
                            Spacer(Modifier.height(8.dp))
                            RegistrationReviewDetails(
                                values=RegistrationReviewValues(
                                    number=bnFormat(application.businessNumberDigits.orEmpty()),
                                    representative=application.representativeName.orEmpty(),
                                    openingDate=application.openingDateIso.orEmpty().replace("-","."),
                                    name=application.proposedBarName,
                                    representativePhotoCount=if(application.kind==MockApplicationKind.NEW_BAR)
                                        application.registrationPhotos.count {it.kind==MockPhotoKind.BAR_GALLERY}
                                        else null,
                                    address=application.proposedBarAddress,
                                    phone=application.storePhone?.takeIf { it.isNotBlank() }?.let(::formatOwnerPhone),
                                    menuPhotoCount=application.registrationPhotos.count {
                                        it.kind==MockPhotoKind.MENU_CAPTURE
                                    },
                                    contact=formatOwnerPhone(application.contactPhone.orEmpty()),
                                    contactFallbackPublic=application.kind==MockApplicationKind.NEW_BAR &&
                                        application.storePhone.isNullOrBlank() &&
                                        !application.contactPhone.isNullOrBlank() && application.contactPhonePublic,
                                    phonePublic=application.phonePublic,
                                ),
                                readOnly=true,onEdit={}
                            )
                        }
                    }
                }
            }
            // For application submission, the exact existing message moves
            // to the persistent CTA region below; other screens stay inline.
            if(screen != RegPage.REVIEW) {
                error?.let{Text(it,color=MaterialTheme.colorScheme.error)}
            }
        }
        if (cta != null && snapshot != null) {
            Column(Modifier.fillMaxWidth()
                .then(if(screen==RegPage.BN||screen==RegPage.DATE)Modifier
                    else Modifier.navigationBarsPadding())
                .padding(start=20.dp,end=20.dp,top=12.dp,
                    bottom=if(screen==RegPage.BN||screen==RegPage.DATE)8.dp else 24.dp),
                verticalArrangement=Arrangement.spacedBy(8.dp)) {
                if(screen==RegPage.REVIEW) {
                    error?.let {
                        Text(it,color=MaterialTheme.colorScheme.error,fontSize=BottleMapTextSize.legacyError13,
                            modifier=Modifier.testTag("registration-submit-error"))
                    }
                }
                // A lambda, not ::primaryAction: Compose treats references to the same local
                // function as equal, so the button would keep the first step's visibleScreen.
                RegistrationButton(cta,enabled=enabled,onClick={ primaryAction() })
            }
        }
    }
}

@Composable private fun OwnerV4Question(title:String,subtitle:String?=null) {
    RegistrationHeading(title,subtitle)
}
@Composable private fun OwnerV4Panel(value:String) {
    Box(Modifier.fillMaxWidth().background(RegistrationV4.surface,RoundedCornerShape(16.dp))
        .padding(16.dp)){Text(value,color=RegistrationV4.text,fontSize=BottleMapTextSize.legacyInput14)}
}
@Composable private fun OwnerV4Previous(label:String,value:String,action:()->Unit) {
    Column(Modifier.fillMaxWidth().ownerQuietClick(onClick=action).padding(vertical=8.dp)){
        Text(label,fontSize=BottleMapTextSize.legacyFieldLabel12,color=RegistrationV4.secondary)
        Text(value,fontSize=BottleMapTextSize.body,color=RegistrationV4.text)
        Spacer(Modifier.height(8.dp))
        HorizontalDivider(color=RegistrationV4.border)
    }
}
@Composable private fun OwnerV4Summary(label:String,value:String,edit:(()->Unit)?) {
    RegistrationRow(label,value,edit)
}
@Composable private fun OwnerV4Input(label:String,value:String,change:(String)->Unit,
    keyboard:KeyboardType=KeyboardType.Text,placeholder:String="") {
    RegistrationInput(value,change,placeholder,keyboard=keyboard,
        tag="registration-field-"+label)
}
private fun persistSelectedUri(context:Context,uri:Uri){
    try{
        context.contentResolver.takePersistableUriPermission(uri,Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }catch(_:SecurityException){/* The picker may grant temporary URI only. */}
}
/**
 * A cropped preview sized to its box, off the main thread. A fixed 1/8 decode was soft in the
 * full-width cover box and still large for very high-resolution photos, so the photo is
 * decoded just large enough to fill the box, scaled to it, and turned upright from its EXIF.
 */
@Composable private fun OwnerV4Thumbnail(uri:String,modifier:Modifier){
    val ctx=LocalContext.current
    androidx.compose.foundation.layout.BoxWithConstraints(modifier) {
        val boxEdge=with(androidx.compose.ui.platform.LocalDensity.current) {
            val edge=maxOf(maxWidth,maxHeight)
            if(edge.value.isFinite()) edge.roundToPx() else OWNER_PREVIEW_FALLBACK_EDGE
        }
        val image by produceState<androidx.compose.ui.graphics.ImageBitmap?>(null,uri,boxEdge){
            value=withContext(Dispatchers.IO){
                try{ decodeOwnerPreview(ctx,Uri.parse(uri),boxEdge)?.asImageBitmap() }
                catch(_:Exception){null}
            }
        }
        if(image!=null)Image(bitmap=image!!,contentDescription="선택한 사진",
            modifier=Modifier.fillMaxSize(),contentScale=ContentScale.Crop)
        else Box(Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.surface,RoundedCornerShape(12.dp)),
            contentAlignment=Alignment.Center){
            Text("사진 미리보기 불가",style=MaterialTheme.typography.labelSmall)
        }
    }
}

private const val OWNER_PREVIEW_FALLBACK_EDGE = 1080

/**
 * The largest power-of-two sample that keeps the photo's short edge at least [minShortEdge],
 * so a cropped preview of a box whose longer side is [minShortEdge] is never upscaled.
 */
internal fun ownerPreviewSampleSize(width:Int,height:Int,minShortEdge:Int):Int {
    val shortEdge=minOf(width,height)
    if(shortEdge<=0 || minShortEdge<=0) return 1
    var sample=1
    while(shortEdge/(sample*2)>=minShortEdge) sample*=2
    return sample
}

/** The scale that brings the short edge down to [minShortEdge]; never above 1. */
internal fun ownerPreviewScale(width:Int,height:Int,minShortEdge:Int):Float {
    val shortEdge=minOf(width,height)
    if(shortEdge<=0 || minShortEdge<=0) return 1f
    return minOf(1f,minShortEdge.toFloat()/shortEdge)
}

private fun decodeOwnerPreview(context:Context,uri:Uri,boxEdge:Int):android.graphics.Bitmap? {
    val resolver=context.contentResolver
    val bounds=BitmapFactory.Options().apply { inJustDecodeBounds=true }
    resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,bounds) }
    if(bounds.outWidth<=0 || bounds.outHeight<=0) return null
    val orientation=resolver.openInputStream(uri)?.use { stream ->
        runCatching {
            androidx.exifinterface.media.ExifInterface(stream).getAttributeInt(
                androidx.exifinterface.media.ExifInterface.TAG_ORIENTATION,
                androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL)
    } ?: androidx.exifinterface.media.ExifInterface.ORIENTATION_NORMAL
    val options=BitmapFactory.Options().apply {
        inSampleSize=ownerPreviewSampleSize(bounds.outWidth,bounds.outHeight,boxEdge)
    }
    val decoded=resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }
        ?: return null
    val scale=ownerPreviewScale(decoded.width,decoded.height,boxEdge)
    val sized=if(scale<1f) {
        android.graphics.Bitmap.createScaledBitmap(decoded,
            (decoded.width*scale).toInt().coerceAtLeast(1),
            (decoded.height*scale).toInt().coerceAtLeast(1),true)
            .also { if(it!==decoded) decoded.recycle() }
    } else decoded
    return orientOwnerStoredBitmap(sized,orientation)
}

