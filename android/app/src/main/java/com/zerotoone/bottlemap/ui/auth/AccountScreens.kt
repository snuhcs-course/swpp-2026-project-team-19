
package com.zerotoone.bottlemap.ui.auth

import com.zerotoone.bottlemap.telemetry.SignInEntry
import com.zerotoone.bottlemap.ui.common.userMessage
import com.zerotoone.bottlemap.ui.common.notifyNetworkError
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import com.zerotoone.bottlemap.ui.theme.BottleMapColors
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize
import androidx.compose.runtime.Composable
import android.os.SystemClock
import android.util.Log
import com.zerotoone.bottlemap.BuildConfig
import androidx.compose.runtime.produceState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerotoone.bottlemap.data.OwnerRepository
import com.zerotoone.bottlemap.ui.common.BmIcon
import com.zerotoone.bottlemap.ui.common.BmIconId
import com.zerotoone.bottlemap.ui.common.ThemeToggleButton
import com.zerotoone.bottlemap.ui.customer.P18Bg
import com.zerotoone.bottlemap.ui.customer.P18Surface
import com.zerotoone.bottlemap.ui.customer.P18Elevated
import com.zerotoone.bottlemap.ui.customer.P18Line
import com.zerotoone.bottlemap.ui.customer.P18Muted
import com.zerotoone.bottlemap.ui.customer.P18Gold
import com.zerotoone.bottlemap.ui.customer.P18Text
import com.zerotoone.bottlemap.ui.customer.P18Back
import com.zerotoone.bottlemap.ui.customer.P18Action

/**
 * ACTION_FIRST P18 HTML pp.23-27. Back button on My Page is an explicit
 * user-approved correction to the source PDF (both guest and signed-in states).
 * Google auth remains owned by AuthViewModel and Credential Manager.
 */
private sealed interface OwnerAreaLoad {
    data object Loading : OwnerAreaLoad
    data object NetworkUnavailable : OwnerAreaLoad
    data class Ready(val hasBars: Boolean, val hasApplication: Boolean) : OwnerAreaLoad
    data class Error(val message: String) : OwnerAreaLoad
}

@Composable
fun AccountScreen(
    state: AuthUiState,
    onBack: () -> Unit,
    onOpenLogin: () -> Unit,
    onLogout: () -> Unit,
    onRetryAccount: () -> Unit,
    onOpenOwner: () -> Unit = {},
    onNotice: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val reportViewModel = viewModel { ProblemReportViewModel(createSavedStateHandle()) }
    val privacy = remember(context) { UserPrivacySettings.get(context) }
    val usageEnabled by privacy.usageEnabled.collectAsState()
    // Owner access is based on the authenticated server account, never demo fixture data.
    val signedInUser=(state as? AuthUiState.SignedIn)?.user
    var ownerRetryNonce by remember(signedInUser?.userId) { mutableStateOf(0) }
    var lastKnownOwnerArea by remember(signedInUser?.userId) {
        mutableStateOf<OwnerAreaLoad.Ready?>(null)
    }
    val ownerStatus by produceState<OwnerAreaLoad>(
        initialValue=OwnerAreaLoad.Loading,
        key1=signedInUser?.userId, key2=ownerRetryNonce,
    ) {
        value=OwnerAreaLoad.Loading
        if(signedInUser==null) {
            value=OwnerAreaLoad.Ready(false,false)
        } else try {
            val owner=OwnerRepository()
            val startedAt = SystemClock.elapsedRealtime()
            // Independent reads: one slow endpoint must not delay starting the other.
            val (bars, applications) = coroutineScope {
                val barsRequest = async { owner.getMyBars() }
                val applicationsRequest = async { owner.getMyApplications() }
                barsRequest.await() to applicationsRequest.await()
            }
            if (BuildConfig.DEBUG) Log.d("BottleMapPerf",
                "account_owner_read_ms=${SystemClock.elapsedRealtime() - startedAt}")
            val loaded=OwnerAreaLoad.Ready(
                bars.items.isNotEmpty() || bars.closedBars.isNotEmpty(), applications.any {
                    it.status=="pending" || it.status=="rejected"
                })
            lastKnownOwnerArea=loaded
            value=loaded
        } catch(cancelled: CancellationException) {
            throw cancelled
        } catch(error: Exception) {
            value=if (error.notifyNetworkError()) lastKnownOwnerArea ?: OwnerAreaLoad.NetworkUnavailable
                else OwnerAreaLoad.Error(error.userMessage("매장 상태를 확인하지 못했어요."))
        }
    }
    val area=(ownerStatus as? OwnerAreaLoad.Ready)
    val retryOwnerLookup=ownerStatus == OwnerAreaLoad.NetworkUnavailable
    val hasArea=area?.let { it.hasBars || it.hasApplication } == true || retryOwnerLookup
    val subtitle=when {
        area?.hasBars==true -> "매장을 관리해 주세요"
        area?.hasApplication==true -> "매장 등록 신청 상태를 확인하세요"
        else -> "매장 등록 상태를 확인하세요"
    }
    var infoDialog by remember {mutableStateOf<String?>(null)}
    if(infoDialog!=null) AlertDialog(onDismissRequest={infoDialog=null},
        title={Text(infoDialog.orEmpty())},
        text={Text("이 기능은 준비 중이에요.")},
        confirmButton={TextButton(onClick={infoDialog=null}) {Text("확인")}})
    Column(Modifier.fillMaxSize().background(P18Bg).testTag("customer-my-page")) {
        AccountHeader("내 정보",onBack) { ThemeToggleButton() }
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start=20.dp,end=20.dp,top=17.dp,bottom=30.dp),
            verticalArrangement=Arrangement.spacedBy(0.dp)) {
            val user=(state as? AuthUiState.SignedIn)?.user
            Row(Modifier.fillMaxWidth().heightIn(min=56.dp)
                .then(if(user==null && state !is AuthUiState.SigningOut)
                    Modifier.clickable(onClick=onOpenLogin) else Modifier),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(48.dp).background(P18Elevated,CircleShape),
                    contentAlignment=Alignment.Center) {
                    BmIcon(BmIconId.ACCOUNT,null,Modifier.size(26.dp),tint=P18Text)
                }
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(2.dp)) {
                    Text(user?.displayName?.takeIf{it.isNotBlank()}
                        ?:user?.email?.substringBefore('@')?.takeIf{it.isNotBlank()}
                        ?: if(state is AuthUiState.SigningOut) "로그아웃 처리 중" else "로그인하기",
                        fontSize=BottleMapTextSize.legacyHeroTitle22,lineHeight=30.sp,fontWeight=FontWeight.Bold,color=P18Text)
                    Text(user?.email ?: if(state is AuthUiState.SigningOut)
                        "이전 계정 연결을 정리하고 있어요." else "Google 계정으로 로그인",
                        fontSize=BottleMapTextSize.legacyBody14,lineHeight=20.sp,color=P18Muted)
                }
                if(user==null) Text("›",color=P18Muted,fontSize=BottleMapTextSize.legacyGlyph22)
            }
            if(user!=null && ownerStatus is OwnerAreaLoad.Loading) {
                Row(Modifier.fillMaxWidth().padding(top=28.dp),
                    verticalAlignment=Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                    Spacer(Modifier.width(12.dp))
                    Text("매장 상태를 확인하고 있어요.", color=P18Muted)
                }
            }
            if(user!=null && ownerStatus is OwnerAreaLoad.Error) {
                Column(Modifier.fillMaxWidth().padding(top=28.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    Text("매장 상태를 불러오지 못했어요.", color=P18Text)
                    Text((ownerStatus as OwnerAreaLoad.Error).message,
                        color=P18Muted, fontSize=BottleMapTextSize.legacyMeta13)
                    TextButton(onClick={ ownerRetryNonce++ }) { Text("다시 시도") }
                }
            }
            if(user!=null && hasArea) {
                Row(Modifier.fillMaxWidth().padding(top=28.dp).heightIn(min=96.dp)
                    .background(BottleMapColors.legacyOwnerEntryCardBg,
                        RoundedCornerShape(16.dp))
                    .border(1.dp,BottleMapColors.legacyOwnerEntryCardBorder,
                        RoundedCornerShape(16.dp))
                    .clickable(onClick={ if(retryOwnerLookup) ownerRetryNonce++ else onOpenOwner() })
                    .testTag("customer-owner-entry")
                    .padding(horizontal=16.dp,vertical=18.dp),
                    verticalAlignment=Alignment.CenterVertically,
                    horizontalArrangement=Arrangement.spacedBy(14.dp)) {
                    Box(Modifier.size(40.dp)
                        .background(BottleMapColors.legacyOwnerEntryIconBg,
                            RoundedCornerShape(10.dp)),contentAlignment=Alignment.Center) {
                        BmIcon(BmIconId.MANAGE_BAR,null,Modifier.size(23.dp),tint=P18Gold)
                    }
                    Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(4.dp)) {
                        Text("내 매장 관리",color=P18Text,fontSize=BottleMapTextSize.legacyCardTitle17,
                            lineHeight=24.sp,fontWeight=FontWeight.Bold)
                        Text(subtitle,color=P18Muted,fontSize=BottleMapTextSize.legacyBody14)
                    }
                    Text("›",color=P18Muted,fontSize=BottleMapTextSize.legacyGlyph21)
                }
            }
            Column(Modifier.fillMaxWidth().padding(top=28.dp)) {
                AccountNavRow("공지사항"){infoDialog="공지사항"}
                AccountNavRow("문제 신고하기") {
                    if (reportViewModel.open { launchProblemReport(context) } == ReportLaunchResult.FAILED) {
                        onNotice("문제 신고 폼을 열지 못했어요. 브라우저를 확인해 주세요.")
                    }
                }
                AccountNavRow("개인정보처리방침") { openPrivacyPolicy(context, onNotice) }
                if(user!=null) AccountNavRow("로그아웃",onLogout)
                if(state is AuthUiState.SignInError) AccountNavRow(
                    "다시 로그인하기",if(state.canRetryProfile)onRetryAccount else onOpenLogin)
            }
            if (BuildConfig.FIREBASE_ENABLED) Row(Modifier.fillMaxWidth().toggleable(usageEnabled, role=Role.Switch) { enabled ->
                    if (!privacy.setUsageEnabled(enabled)) return@toggleable
                    onNotice(if(enabled) "사용 기록 보내기를 켰어요." else "사용 기록 보내기를 껐어요.")
                }.testTag("account-usage-consent").padding(vertical=16.dp),
                verticalAlignment=Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(5.dp)) {
                    Text("사용 기록 보내기",fontSize=BottleMapTextSize.label,fontWeight=FontWeight.SemiBold,color=P18Text)
                    Text("앱 개선을 위한 오류·사용 기록이에요.",fontSize=BottleMapTextSize.legacyMeta11,color=P18Muted)
                }
                Box(Modifier.size(width=44.dp,height=26.dp)
                    .background(if(usageEnabled)P18Gold else P18Surface,RoundedCornerShape(99.dp))
                    .border(1.dp,if(usageEnabled)P18Gold else P18Muted,RoundedCornerShape(99.dp))) {
                    Box(Modifier.padding(start=if(usageEnabled)21.dp else 3.dp,top=3.dp)
                        .size(18.dp).background(if(usageEnabled)BottleMapColors.onPrimary else P18Muted,CircleShape))
                }
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(P18Line))
            if(!hasArea && (user==null || ownerStatus is OwnerAreaLoad.Ready)) {
                Row(Modifier.fillMaxWidth().padding(top=32.dp),
                    horizontalArrangement=Arrangement.Center,
                    verticalAlignment=Alignment.CenterVertically) {
                    Text("사장님이신가요?",color=P18Muted,fontSize=BottleMapTextSize.legacyBody15)
                    Spacer(Modifier.width(6.dp))
                    Row(Modifier.heightIn(min=48.dp)
                        .clickable(onClick=if(user==null)onOpenLogin else onOpenOwner),
                        verticalAlignment=Alignment.CenterVertically) {
                        Text("매장 등록하기",fontSize=BottleMapTextSize.legacyButton15,color=P18Gold,
                            fontWeight=FontWeight.Bold,
                            textDecoration=androidx.compose.ui.text.style.TextDecoration.Underline)
                        Text("›",color=P18Gold)
                    }
                }
            }
            // Google Credential Manager owns the account picker. No auth
            // progress animation is shown behind the system dialog (v20).
        }
    }
}

@Composable
private fun AccountNavRow(label:String,onClick:()->Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min=58.dp).clickable(onClick=onClick)
        .testTag("customer-account-${label}")
        .padding(horizontal=0.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.SpaceBetween) {
        Text(label,color=P18Text,fontSize=BottleMapTextSize.label,fontWeight=FontWeight.SemiBold)
        Text("›",color=P18Muted,fontSize=BottleMapTextSize.legacyGlyph22)
    }
    Box(Modifier.fillMaxWidth().height(1.dp)
        .background(BottleMapColors.legacyAccountRowDivider))
}

/** Existing Google credential exchange; this only changes visual presentation. */
@Composable
fun GoogleLoginScreen(
    state: AuthUiState,
    authViewModel: AuthViewModel,
    onBack: () -> Unit,
    onContinueGuest: () -> Unit,
    forRegistration: Boolean = false,
    onGoogleStarted: () -> Unit = {},
) {
    val isSigningOut = state is AuthUiState.SigningOut
    // Avoid returning to a clickable Account login row before old credentials
    // are removed. Both system Back and the header action are gated.
    BackHandler(enabled = isSigningOut) { }
    Column(Modifier.fillMaxSize().background(P18Bg).testTag("customer-google-login")) {
        AccountHeader("로그인", onBack, backEnabled = !isSigningOut)
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp,vertical=12.dp),
            verticalArrangement=Arrangement.spacedBy(20.dp)) {
            Text(if (forRegistration) "매장을 등록하려면 Google로 로그인해 주세요."
                else "Google 계정으로 선택적으로 로그인해요.",
                style=MaterialTheme.typography.headlineSmall,fontSize=BottleMapTextSize.screenTitle,
                lineHeight=34.sp,color=P18Text)
            if(state is AuthUiState.SignInError) {
                Row(verticalAlignment=Alignment.Top,
                    horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    BmIcon(BmIconId.ERROR,null,Modifier.size(18.dp),
                        tint=BottleMapColors.error)
                    Text("로그인을 완료하지 못했습니다. 설정과 네트워크를 확인한 뒤 다시 시도해 주세요.",
                        fontSize=BottleMapTextSize.legacyError14,lineHeight=21.sp,color=BottleMapColors.error)
                }
            }
            if(state is AuthUiState.SigningOut) {
                Text("이전 계정 연결을 정리하고 있어요.",color=P18Muted)
            } else if(state is AuthUiState.Initializing || state is AuthUiState.SigningIn) {
                // Static state copy only; never animate a spinner under Google picker.
                Text("로그인 중이에요",color=P18Muted)
            }
            Column(verticalArrangement=Arrangement.spacedBy(12.dp)) {
                GoogleSignInButton(viewModel=authViewModel,
                    entry = if (forRegistration) SignInEntry.WELCOME else SignInEntry.ACCOUNT,
                    onStarted = onGoogleStarted,
                    enabled=state is AuthUiState.Guest || state is AuthUiState.SignInError)
                Box(Modifier.fillMaxWidth().height(52.dp)
                    .border(1.dp,com.zerotoone.bottlemap.ui.theme.BottleMapColors.outline,
                        RoundedCornerShape(12.dp))
                    .clickable(enabled = !isSigningOut, onClick=onContinueGuest),
                    contentAlignment=Alignment.Center) {
                    Text(if (forRegistration) "취소" else "취소하고 Guest로 계속",
                        color=if(isSigningOut) P18Muted else P18Text,fontSize=BottleMapTextSize.legacyButton15,
                        fontWeight=FontWeight.SemiBold)
                }
            }
        }
    }
}

/**
 * Explicit P18 correction: back icon consumes 48dp at the exact original x=8. An optional
 * [trailing] 48dp action (the theme button on 내 정보) sits at the mirrored x=8 from the end.
 */
@Composable
internal fun AccountHeader(title:String,onBack:()->Unit,backEnabled:Boolean=true,
    trailing:(@Composable ()->Unit)?=null) {
    Row(Modifier.fillMaxWidth().height(72.dp)
        .padding(start=8.dp,end=if(trailing==null)20.dp else 8.dp,top=8.dp,bottom=8.dp),
        verticalAlignment=Alignment.CenterVertically,
        horizontalArrangement=Arrangement.spacedBy(4.dp)) {
        if(backEnabled) P18Back(onBack) else Spacer(Modifier.size(48.dp))
        Text(title,color=P18Text,fontSize=BottleMapTextSize.legacySheetTitle18,lineHeight=26.sp,
            fontFamily=MaterialTheme.typography.headlineSmall.fontFamily,
            fontWeight=FontWeight.Bold)
        if(trailing!=null) {
            Spacer(Modifier.weight(1f))
            trailing()
        }
    }
}

