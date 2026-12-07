package com.zerotoone.bottlemap.ui.owner

import android.content.ClipData
import android.content.ClipboardManager
import android.os.SystemClock
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.text.TextRange
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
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
    private fun selection(tag:String):TextRange? =
        compose.onNodeWithTag(tag).fetchSemanticsNode().config.getOrNull(SemanticsProperties.TextSelectionRange)
    /**
     * Taps a field and waits for the on-screen keyboard before any key is sent, as a person
     * would. Gboard takes a hardware key that arrives while it is still starting its input view
     * and sends it back later through InputConnection.sendKeyEvent, so the next key can overtake
     * it (seen as 20190514 → 0219-05-14). Where no on-screen keyboard appears, stop after 2 s.
     */
    private fun focus(tag:String){
        compose.onNodeWithTag(tag).performClick(); compose.waitForIdle()
        val until=SystemClock.uptimeMillis()+2000
        while(!keyboardShown() && SystemClock.uptimeMillis()<until) Thread.sleep(20)
        compose.waitForIdle()
    }
    private fun keyboardShown():Boolean {
        var shown=false
        inst.runOnMainSync { shown=ViewCompat.getRootWindowInsets(compose.activity.window.decorView)
            ?.isVisible(WindowInsetsCompat.Type.ime())==true }
        return shown
    }
    /** The keyboard slides in and moves the bottom button; tap it once it has stopped moving. */
    private fun clickNext() {
        val next=compose.onNodeWithText("다음")
        var last=next.fetchSemanticsNode().boundsInRoot
        var still=0
        val until=SystemClock.uptimeMillis()+3000
        while(still<3 && SystemClock.uptimeMillis()<until) {
            Thread.sleep(50); compose.waitForIdle()
            val now=next.fetchSemanticsNode().boundsInRoot
            if(now==last) still++ else { still=0; last=now }
        }
        next.performClick()
    }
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

    /** With all 10 digits in, a digit typed in the middle is rejected: nothing changes, the caret stays. */
    @Test fun bnFullNumberRejectsMiddleDigit() {
        val vm=show(); focus(bn)
        keys("1234567891"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,4)          // "123-45-6|7891"
        compose.waitForIdle()
        val before=selection(bn)
        keys("5"); compose.waitForIdle()
        assertEquals("1234567891",draft(vm).businessNumberDigits)
        assertEquals(before,selection(bn))
    }

    /** A paste (one multi-digit commit) that would go past 10 digits is rejected as a whole. */
    @Test fun bnPastePastMaxIsRejected() {
        val vm=show(); focus(bn)
        keys("123456789"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,3)
        lateinit var ic:android.view.inputmethod.InputConnection
        inst.runOnMainSync { val view=compose.activity.window.decorView.findFocus()!!
            ic=view.onCreateInputConnection(android.view.inputmethod.EditorInfo())!!
            ic.commitText("55",1) }                  // one commit, as a paste would be
        compose.waitForIdle()
        assertEquals("123456789",draft(vm).businessNumberDigits)
    }

    private fun paste(tag: String, text: String) {
        compose.runOnIdle {
            val clipboard = requireNotNull(compose.activity.getSystemService(ClipboardManager::class.java))
            clipboard.setPrimaryClip(ClipData.newPlainText("Registration test", text))
        }
        compose.onNodeWithTag(tag).performSemanticsAction(SemanticsActions.PasteText) { action ->
            check(action())
        }
        compose.waitForIdle()
    }

    @Test fun bnPasteWithSeparatorKeepsCaretAfterInsertedDigit() {
        val vm = show()
        focus(bn)
        keys("123456")
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT, 2)
        assertEquals(TextRange(5), selection(bn)) // 123-4|5-6

        paste(bn, "7-")

        assertEquals("1234756", draft(vm).businessNumberDigits)
        assertEquals(TextRange(6), selection(bn)) // 123-47|-56
        keys("8")
        compose.waitForIdle()
        assertEquals("12347856", draft(vm).businessNumberDigits)
    }

    @Test fun datePasteWithSeparatorKeepsCaretAfterInsertedDigit() {
        val vm = show()
        toDate()
        keys("2019514")
        compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT, 3)
        assertEquals(TextRange(4), selection(date)) // 2019|.51.4

        paste(date, ".0")

        assertEquals("2019-05-14", draft(vm).openingDateIso)
        assertEquals(TextRange(6), selection(date)) // 2019.0|5.14
    }

    @Test fun representativeNameStaysInSyncWithDraftAtLengthLimit() {
        val vm = show()
        focus(bn)
        keys("1234567891")
        clickNext()
        val tag = "registration-representative"
        focus(tag)
        val name = compose.onNodeWithTag(tag)
        val fullName = "가".repeat(100)
        name.performTextInput(fullName)
        compose.waitUntil(5_000) { draft(vm).representativeName == fullName }
        assertEquals(fullName, name.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)

        name.performTextInput("나")
        compose.waitForIdle()

        assertEquals(fullName, draft(vm).representativeName)
        assertEquals(fullName, name.fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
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
        clickNext()
        compose.onNodeWithTag("registration-representative").performTextInput("김민준")
        clickNext()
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

    /** With all 8 date digits in, a digit typed in the middle is rejected: nothing changes, the caret stays. */
    @Test fun dateFullRejectsMiddleDigit() {
        val vm=show(); toDate()
        keys("20190514"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,3)
        compose.waitForIdle()
        val before=selection(date)
        keys("0"); compose.waitForIdle()
        assertEquals("2019-05-14",draft(vm).openingDateIso)
        assertEquals(before,selection(date))
    }

    /** "2019.51.4|": ←×3 passes the second '.' in one press and lands at "2019|.51.4". */
    @Test fun dateMiddleEdit() {
        val vm=show(); toDate()
        keys("2019514"); compose.waitForIdle()
        press(KeyEvent.KEYCODE_DPAD_LEFT,3)
        keys("0"); compose.waitForIdle()
        assertEquals("2019-05-14",draft(vm).openingDateIso)
    }
}
