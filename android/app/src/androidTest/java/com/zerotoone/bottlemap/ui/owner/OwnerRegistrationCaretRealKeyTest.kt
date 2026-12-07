package com.zerotoone.bottlemap.ui.owner

import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.zerotoone.bottlemap.data.owner.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Sends real key events without idle waits between keys (unlike performTextInput),
 * so a StateFlow-backed value that lags one dispatch behind the field is exposed. */
@RunWith(AndroidJUnit4::class)
class OwnerRegistrationCaretRealKeyTest {
    @get:Rule val compose=createAndroidComposeRule<ComponentActivity>()
    private val inst get()=InstrumentationRegistry.getInstrumentation()

    private fun show():OwnerMockViewModel {
        val vm=OwnerMockViewModel(LocalOwnerMockRepository(InMemoryMockOwnerStateStore(MockOwnerSnapshot())))
        compose.setContent {
            MaterialTheme { OwnerOnboardingScreen(vm,onBack={},onManagerPreview={},startRegistration=true) }
        }
        compose.onNodeWithText("시작하기").performClick()
        compose.onNodeWithText("직접 입력하기").performClick()
        return vm
    }
    private fun draft(vm:OwnerMockViewModel)=(vm.state.value as MockOwnerLoadState.Ready).snapshot.registrationDraft!!
    private fun shown(tag:String):String {
        val c=compose.onNodeWithTag(tag).fetchSemanticsNode().config
        return "text=${c.getOrNull(SemanticsProperties.EditableText)} sel=${c.getOrNull(SemanticsProperties.TextSelectionRange)}"
    }
    private fun selection(tag:String):TextRange? =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)
    private fun focus(tag:String){ compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }
    private fun keys(s:String){ s.forEach { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_0+(it-'0')) } }
    private fun press(code:Int,times:Int=1){ repeat(times){ inst.sendKeyDownUpSync(code) } }

    private val bn="registration-business-number"
    private val date="registration-opening-date"

    // Typing in one go.
    private fun businessByString() {
        val vm=show(); focus(bn)
        inst.sendStringSync("1234567891"); compose.waitForIdle()
        assertEquals("1234567891",draft(vm).businessNumberDigits)
    }
    @Test fun bnString1()=businessByString()
    @Test fun bnString2()=businessByString()
    @Test fun bnString3()=businessByString()

    @Test fun bnKeyLoop() {
        val vm=show(); focus(bn)
        keys("1234567891"); compose.waitForIdle()
        assertEquals("1234567891",draft(vm).businessNumberDigits)
    }

    /** An 11th digit typed at the end is undone, and the caret stays at the end. */
    @Test fun bnEleventhDigitIsRejectedAndCaretStays() {
        val vm=show(); focus(bn)
        keys("1234567891"); compose.waitForIdle()
        keys("5"); compose.waitForIdle()
        assertEquals("1234567891",draft(vm).businessNumberDigits)
        assertEquals(TextRange(12),selection(bn))   // "123-45-67891|"
    }

    // Editing in the middle with fast arrow presses.
    @Test fun bnMiddleEdit() {
        val vm=show(); focus(bn)
        keys("123456789"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,3)
        keys("0"); compose.waitForIdle()
        assertEquals("1234560789",draft(vm).businessNumberDigits)
    }

    @Test fun bnCaretShowsAfterDigitFollowingSeparator() {
        show(); focus(bn)
        keys("1234"); compose.waitForIdle()
        assertEquals(TextRange(5),selection(bn))   // "123-4|"
    }

    /** "123-45-6789|": ←×5 passes the second '-' in one press and lands between 4 and 5. */
    @Test fun bnLeftPassesSeparatorInOnePress() {
        val vm=show(); focus(bn)
        keys("123456789"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,5)
        keys("0"); compose.waitForIdle()
        assertEquals("1234056789",draft(vm).businessNumberDigits)
    }

    /** From the start, →×4 passes the first '-' in one press: "123-4|5-..." */
    @Test fun bnRightPassesSeparatorInOnePress() {
        val vm=show(); focus(bn)
        keys("123456789"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,9)
        press(KeyEvent.KEYCODE_DPAD_RIGHT,4)
        keys("0"); compose.waitForIdle()
        assertEquals("1234056789",draft(vm).businessNumberDigits)
    }

    /** Backspace next to a separator deletes a digit, never just the separator. */
    @Test fun bnBackspaceNextToSeparatorDeletesDigit() {
        val vm=show(); focus(bn)
        keys("123456789"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,4)          // "123-45|-6789"
        press(KeyEvent.KEYCODE_DEL); compose.waitForIdle()
        assertEquals("12346789",draft(vm).businessNumberDigits)
        press(KeyEvent.KEYCODE_DPAD_LEFT)            // "123-4|6-789" → "123|-46-789", skipping "123-|4"
        press(KeyEvent.KEYCODE_DEL); compose.waitForIdle()
        assertEquals("1246789",draft(vm).businessNumberDigits)
    }

    // IME path (what a soft keyboard uses): commitText per character.
    private fun imeCommit(chars:String, separateMessages:Boolean) {
        lateinit var ic:android.view.inputmethod.InputConnection
        inst.runOnMainSync { val view=compose.activity.window.decorView.findFocus()!!
            ic=view.onCreateInputConnection(android.view.inputmethod.EditorInfo())!! }
        val h=android.os.Handler(android.os.Looper.getMainLooper())
        if(separateMessages) chars.forEach { c -> h.post { ic.commitText(c.toString(),1) } }
        else inst.runOnMainSync { chars.forEach { ic.commitText(it.toString(),1) } }
        Thread.sleep(300); compose.waitForIdle()
    }
    @Test fun bnImePosted() {
        val vm=show(); focus(bn); imeCommit("1234567891",true)
        assertEquals("1234567891",draft(vm).businessNumberDigits)
    }
    @Test fun bnImeBurst() {
        val vm=show(); focus(bn); imeCommit("1234567891",false)
        assertEquals("1234567891",draft(vm).businessNumberDigits)
    }
    @Test fun dateImePosted() {
        val vm=show(); toDate(); imeCommit("20190514",true)
        assertEquals("2019-05-14",draft(vm).openingDateIso)
    }

    private fun toDate() {
        focus(bn); keys("1234567891"); compose.waitForIdle()
        compose.onNodeWithText("다음").performClick()
        compose.onNodeWithTag("registration-representative").performTextInput("김민준")
        compose.onNodeWithText("다음").performClick()
        focus(date)
    }
    private fun dateByString() {
        val vm=show(); toDate()
        inst.sendStringSync("20190514"); compose.waitForIdle()
        assertEquals("2019-05-14",draft(vm).openingDateIso)
    }
    @Test fun dateString1()=dateByString()
    @Test fun dateString2()=dateByString()
    @Test fun dateString3()=dateByString()

    /** "2019.51.4|": ←×3 passes the second '.' in one press and lands at "2019|.51.4". */
    @Test fun dateMiddleEdit() {
        val vm=show(); toDate()
        keys("2019514"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,3)
        keys("0"); compose.waitForIdle()
        assertEquals("2019-05-14",draft(vm).openingDateIso)
    }

    /** Control: same field component, but value held in synchronous Compose state (no StateFlow). */
    @org.junit.Ignore("manual: run alone and drive with adb shell input")
    @Test fun holdControlSyncState() {
        var stored=""
        compose.setContent { MaterialTheme {
            var s by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            RegistrationInput(s,{ s=ownerBusinessDigits(it); stored=s },"000-00-00000",
                keyboard=androidx.compose.ui.text.input.KeyboardType.Number,
                tag=bn,format=RegistrationDigitFormat.BusinessNumber)
        } }
        focus(bn)
        Log.i("CARET","READY_FOR_ADB")
        var last=""; repeat(80){ Thread.sleep(250); val n=shown(bn); if(n!=last){ Log.i("CARET","t=$it $n"); last=n } }
        Log.i("CARET","CONTROL adb stored=$stored ${shown(bn)}")
    }

    /** Holds the screen so `adb shell input text` can be sent from the host. */
    @org.junit.Ignore("manual: run alone and drive with adb shell input")
    @Test fun holdForAdbInput() {
        val vm=show(); focus(bn)
        Log.i("CARET","READY_FOR_ADB")
        var last=""; repeat(80){ Thread.sleep(250); val n=shown(bn); if(n!=last){ Log.i("CARET","t=$it $n"); last=n } }
        Log.i("CARET","BN adb stored=${draft(vm).businessNumberDigits} ${shown(bn)}")
    }
}
