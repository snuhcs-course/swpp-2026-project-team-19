package com.zerotoone.bottlemap.ui.auth

import android.content.Context
import androidx.core.content.edit
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import com.zerotoone.bottlemap.R
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import com.zerotoone.bottlemap.ui.common.BmLineIcon
import com.zerotoone.bottlemap.ui.common.BmLineIconId
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.zerotoone.bottlemap.BuildConfig
import com.zerotoone.bottlemap.ui.common.UxColor
import com.zerotoone.bottlemap.ui.common.UxMainButton
import com.zerotoone.bottlemap.ui.common.UxSecondaryButton
import com.zerotoone.bottlemap.ui.common.quietClick
import com.zerotoone.bottlemap.ui.common.uxText
import com.zerotoone.bottlemap.ui.theme.BottleMapSizes
import com.zerotoone.bottlemap.ui.theme.BottleMapTextSize

/**
 * Whether the first-launch welcome was completed. Kept apart from the auth session: a
 * guest finishes the welcome too, and logging out does not show it again.
 */
interface FirstLaunchStore {
    fun isDone(): Boolean
    fun markDone()
    fun isAgeConfirmed(): Boolean = false
    fun confirmAge() {}
}

class SharedPrefsFirstLaunchStore(context: Context) : FirstLaunchStore {
    private val prefs = context.applicationContext.getSharedPreferences("bottlemap-first-launch", Context.MODE_PRIVATE)
    override fun isDone() = prefs.getBoolean(KEY_DONE, false) && isAgeConfirmed()
    override fun isAgeConfirmed() = prefs.getBoolean("age-18-confirmed", false)
    override fun confirmAge() = prefs.edit { putBoolean("age-18-confirmed", true) }
    override fun markDone() {
        check(isAgeConfirmed()) { "Age self-confirmation is required before entry" }
        prefs.edit { putBoolean(KEY_DONE, true) }
    }

    /** Debug builds only: show the welcome again for UX review. */
    fun reset() = prefs.edit { remove(KEY_DONE); remove("age-18-confirmed") }

    private companion object {
        const val KEY_DONE = "welcome-done"
    }
}

@Composable
fun WelcomeScreen(
    onBrowseAsGuest: () -> Unit,
    onGoogle: () -> Unit,
    onOwner: () -> Unit,
    ageConfirmed: Boolean,
    onAgeConfirmed: (sendUsageRecords: Boolean) -> Boolean,
    onCloseApp: () -> Unit,
    busy: Boolean = false,
    inlineError: String? = null,
    onNotice: (String) -> Unit = {},
) {
    val context = LocalContext.current
    if (!ageConfirmed) {
        Box(Modifier.fillMaxSize().background(UxColor.bg))
        FirstLaunchConsentDialog(
            canSendUsageRecords = BuildConfig.FIREBASE_ENABLED,
            onConfirm = onAgeConfirmed,
            onCloseApp = onCloseApp,
            onOpenPolicy = { openPrivacyPolicy(context, onNotice) },
        )
        return
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(UxColor.bg).testTag("welcome-screen")) {
        val viewportHeight = maxHeight
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        Column(Modifier.fillMaxWidth().heightIn(min = viewportHeight)
            .padding(start = 20.dp, end = 20.dp, top = 22.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.Bottom) {
            // Keep the entire welcome composition low on the screen.
            // The pin stays left-aligned and its bottom meets the headline top.
            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Column(verticalArrangement = Arrangement.spacedBy(0.dp)) {
                    Image(painterResource(R.drawable.bottlemap_welcome_pin), "위스키 잔을 담은 지도 핀",
                        Modifier.size(width = 79.dp, height = 97.dp).testTag("welcome-pin"),
                        contentScale = ContentScale.Fit, alignment = Alignment.BottomStart)
                    Text("Find the bottle first,\nthen the bar.",
                        style = uxText(BottleMapTextSize.display.value, 700, UxColor.text, 1.27f, serif = true, letterSpacing = (-0.9).sp),
                        modifier = Modifier.fillMaxWidth().testTag("welcome-headline"))
                }
                UxMainButton("Google로 계속", onGoogle, Modifier.testTag("welcome-google"), enabled = !busy)
                UxSecondaryButton("로그인 없이 둘러보기", onBrowseAsGuest, Modifier.testTag("welcome-guest"), enabled = !busy)
                if (inlineError != null) InlineAlert(inlineError)

                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally)) {
                    Text("사장님이신가요?", style = uxText(BottleMapTextSize.caption.value, 400, UxColor.muted))
                    Box(Modifier.heightIn(min = 48.dp).quietClick(enabled = !busy, onClick = onOwner)
                        .testTag("welcome-owner"), contentAlignment = Alignment.Center) {
                        Text("매장 등록하기", style = uxText(BottleMapTextSize.legacyButton12.value, 700, UxColor.gold))
                    }
                }

                Box(Modifier.fillMaxWidth().padding(top = 5.dp),
                    contentAlignment = Alignment.Center) {
                    // The link's touch area is 48dp tall; the underlined text stays centred in it.
                    Box(Modifier.sizeIn(minWidth = BottleMapSizes.minTouchTarget, minHeight = BottleMapSizes.minTouchTarget)
                        .quietClick { openPrivacyPolicy(context, onNotice) }
                        .padding(horizontal = 6.dp).testTag("welcome-privacy"),
                        contentAlignment = Alignment.Center) {
                        Text("개인정보처리방침", style = uxText(BottleMapTextSize.legacyButton11.value, 400, UxColor.sub),
                            textDecoration = TextDecoration.Underline)
                    }
                }
            }
        }
    }
}
}

@Composable
internal fun FirstLaunchConsentDialog(
    canSendUsageRecords: Boolean,
    onConfirm: (sendUsageRecords: Boolean) -> Boolean,
    onCloseApp: () -> Unit,
    onOpenPolicy: () -> Unit,
) {
    var usageChecked by rememberSaveable { mutableStateOf(false) }
    var saveFailed by rememberSaveable { mutableStateOf(false) }
    Dialog(onDismissRequest = onCloseApp, properties = DialogProperties(dismissOnClickOutside = false)) {
        Column(
            Modifier.fillMaxWidth().background(UxColor.surface, RoundedCornerShape(16.dp))
                .verticalScroll(rememberScrollState()).padding(16.dp).testTag("first-launch-consent"),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("만 19세 이상만\n이용할 수 있어요",
                style = uxText(19f, 700, UxColor.text, lineHeight = 1.25f))
            Text("계속하려면 만 19세 이상인지 확인해 주세요.",
                style = uxText(BottleMapTextSize.legacyBody14.value, 400, UxColor.muted))
            Spacer(Modifier.fillMaxWidth().height(1.dp).background(UxColor.line))
            Column {
                UsageConsentCheck(usageChecked, enabled = canSendUsageRecords) { usageChecked = it }
                val description = if (canSendUsageRecords)
                    "앱 개선을 위해 사용 기록, 오류·비정상 종료 기록, 기기·앱 정보를 Google Firebase에 보내요. 내 정보에서 언제든 끌 수 있어요."
                else "이 빌드에서는 사용 기록을 보내지 않아요."
                Text(description, style = uxText(BottleMapTextSize.caption.value, 400, UxColor.muted))
            }
            Box(Modifier.heightIn(min = 48.dp).quietClick(onClick = onOpenPolicy)
                .testTag("first-launch-privacy"), contentAlignment = Alignment.CenterStart) {
                Text("개인정보처리방침", style = uxText(BottleMapTextSize.legacyBody14.value, 500, UxColor.gold),
                    textDecoration = TextDecoration.Underline)
            }
            if (saveFailed) InlineAlert("설정을 저장하지 못했어요. 다시 시도해 주세요.")
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp)
                .background(UxColor.gold, RoundedCornerShape(8.dp))
                .quietClick { saveFailed = !onConfirm(canSendUsageRecords && usageChecked) }
                .padding(horizontal = 12.dp, vertical = 8.dp).testTag("welcome-age-confirmation"),
                contentAlignment = Alignment.Center) {
                Text("만 19세 이상입니다", style = uxText(BottleMapTextSize.legacyBody14.value, 700, UxColor.goldOn))
            }
            Box(Modifier.fillMaxWidth().heightIn(min = 48.dp).quietClick(onClick = onCloseApp)
                .testTag("welcome-close-app"), contentAlignment = Alignment.Center) {
                Text("앱 닫기", style = uxText(BottleMapTextSize.legacyBody14.value, 500, UxColor.text))
            }
        }
    }
}

@Composable
private fun UsageConsentCheck(checked: Boolean, enabled: Boolean, onChecked: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 44.dp)
        .toggleable(checked, enabled = enabled, role = Role.Checkbox, onValueChange = onChecked)
        .testTag("welcome-usage-consent"), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        Box(Modifier.size(18.dp).background(if(checked) UxColor.gold else UxColor.surface, RoundedCornerShape(3.dp))
            .border(1.dp, if(checked) UxColor.gold else UxColor.outline, RoundedCornerShape(3.dp)),
            contentAlignment = Alignment.Center) {
            if(checked) BmLineIcon(BmLineIconId.CHECK,14.dp,UxColor.goldOn)
        }
        Text("사용 기록 보내기 (선택)", style = uxText(BottleMapTextSize.legacyBody14.value, 700, UxColor.text))
    }
}

@Composable
private fun InlineAlert(message: String) {
    Box(Modifier.fillMaxWidth().background(UxColor.alertBg, RoundedCornerShape(10.dp))
        .border(1.dp, UxColor.alertBorder, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 11.dp)) {
        Text(message, style = uxText(BottleMapTextSize.caption.value, 400, UxColor.error))
    }
}

/**
 * Full-screen sign-in failure (v18 `loginError`): "다시 시도" opens the Google account
 * picker again at once. Also used for an expired session with [title] "로그인이 만료됐어요.".
 */
@Composable
fun LoginErrorScreen(
    title: String,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onBrowseAsGuest: () -> Unit,
    busy: Boolean = false,
) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().background(UxColor.bg).testTag("login-error-screen")) {
        Row(Modifier.fillMaxWidth().height(59.dp).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
            Box(Modifier.size(48.dp).quietClick(onClick = onBack).semantics { contentDescription = "뒤로" },
                contentAlignment = Alignment.Center) {
                BmLineIcon(BmLineIconId.BACK, 19.dp, UxColor.sub)
            }
            Text("로그인", style = uxText(BottleMapTextSize.legacyTopBarTitle17.value, 750, letterSpacing = (-0.45).sp))
        }
        Column(
            Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, top = 65.dp, bottom = 22.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            Box(Modifier.padding(bottom = 8.dp).size(68.dp).background(UxColor.surface, CircleShape)
                .border(1.dp, UxColor.line, CircleShape), contentAlignment = Alignment.Center) {
                BmLineIcon(BmLineIconId.ALERT, 28.dp, UxColor.error)
            }
            Text(title, style = uxText(BottleMapTextSize.legacyHeroTitle23.value, 700, lineHeight = 1.4f, serif = true), textAlign = TextAlign.Center,
                modifier = Modifier.widthIn(max = 342.dp).testTag("login-error-title"))
            Column(Modifier.fillMaxWidth().padding(top = 15.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                UxMainButton("다시 시도", onRetry, Modifier.testTag("login-error-retry"), enabled = !busy)
                UxSecondaryButton("로그인 없이 둘러보기", onBrowseAsGuest, Modifier.testTag("login-error-guest"), enabled = !busy)
            }
        }
    }
}
