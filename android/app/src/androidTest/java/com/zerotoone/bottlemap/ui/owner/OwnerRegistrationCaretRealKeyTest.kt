package com.zerotoone.bottlemap.ui.owner

import android.util.Log
import android.view.KeyEvent
import androidx.activity.ComponentActivity
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.text.input.insert
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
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
    private fun focus(tag:String){ compose.onNodeWithTag(tag).performClick(); compose.waitForIdle() }
    private fun keys(s:String){ s.forEach { inst.sendKeyDownUpSync(KeyEvent.KEYCODE_0+(it-'0')) } }

    private fun businessByString(run:Int) {
        val vm=show(); focus("registration-business-number")
        inst.sendStringSync("1234567891")
        compose.waitForIdle()
        val got=draft(vm).businessNumberDigits
        Log.i("CARET","BN sendStringSync run=$run stored=$got ${shown("registration-business-number")}")
        assertEquals("1234567891",got)
    }
    @Test fun bnString1()=businessByString(1)
    @Test fun bnString2()=businessByString(2)
    @Test fun bnString3()=businessByString(3)
    @Test fun bnString4()=businessByString(4)
    @Test fun bnString5()=businessByString(5)

    @Test fun bnKeyLoop() {
        val vm=show(); focus("registration-business-number")
        keys("1234567891"); compose.waitForIdle()
        val got=draft(vm).businessNumberDigits
        Log.i("CARET","BN keyLoop stored=$got ${shown("registration-business-number")}")
        assertEquals("1234567891",got)
    }

    @Test fun bnMiddleEdit() {
        val vm=show(); focus("registration-business-number")
        keys("123456789"); compose.waitForIdle()
        repeat(3){ inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT) }
        keys("0"); compose.waitForIdle()
        val got=draft(vm).businessNumberDigits
        Log.i("CARET","BN middle stored=$got ${shown("registration-business-number")}")
        assertEquals("1234560789",got)
    }

    @Test fun bnMiddleEditDiag() {
        val vm=show(); focus("registration-business-number")
        keys("123456789"); compose.waitForIdle()
        Log.i("CARET","diag after type ${shown("registration-business-number")}")
        repeat(3){ inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT); compose.waitForIdle()
            Log.i("CARET","diag after left ${shown("registration-business-number")}") }
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_0); compose.waitForIdle()
        Log.i("CARET","diag after 0 stored=${draft(vm).businessNumberDigits} ${shown("registration-business-number")}")
        inst.sendKeyDownUpSync(KeyEvent.KEYCODE_5); compose.waitForIdle()
        Log.i("CARET","diag after 5 stored=${draft(vm).businessNumberDigits} ${shown("registration-business-number")}")
    }

    @Test fun bnMiddleEditNoIdleDiag() {
        val vm=show(); focus("registration-business-number")
        keys("123456789"); compose.waitForIdle()
        repeat(3){ inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT) }
        compose.waitForIdle()
        Log.i("CARET","nidiag after 3 left ${shown("registration-business-number")}")
        keys("0"); compose.waitForIdle()
        Log.i("CARET","nidiag after 0 stored=${draft(vm).businessNumberDigits} ${shown("registration-business-number")}")
    }

    /** IME path (what a soft keyboard uses): commitText per character, each as its own main-thread message. */
    private fun imeCommit(chars:String, separateMessages:Boolean) {
        lateinit var ic:android.view.inputmethod.InputConnection
        inst.runOnMainSync { val view=compose.activity.window.decorView.findFocus()!!
            Log.i("CARET","focused view ${view.javaClass.name} ime=${view.onCheckIsTextEditor()}")
            ic=view.onCreateInputConnection(android.view.inputmethod.EditorInfo())!! }
        val h=android.os.Handler(android.os.Looper.getMainLooper())
        if(separateMessages) chars.forEach { c -> h.post { ic.commitText(c.toString(),1) } }
        else inst.runOnMainSync { chars.forEach { ic.commitText(it.toString(),1) } }
        Thread.sleep(300); compose.waitForIdle()
    }
    private fun bnIme(run:Int, separate:Boolean) {
        val vm=show(); focus("registration-business-number")
        imeCommit("1234567891",separate)
        val got=draft(vm).businessNumberDigits
        Log.i("CARET","BN ime separate=$separate run=$run stored=$got ${shown("registration-business-number")}")
        assertEquals("1234567891",got)
    }
    @Test fun bnImePosted1()=bnIme(1,true)
    @Test fun bnImePosted2()=bnIme(2,true)
    @Test fun bnImePosted3()=bnIme(3,true)
    @Test fun bnImeBurst()=bnIme(1,false)
    @Test fun dateImePosted() {
        val vm=show(); toDate(vm)
        imeCommit("20190514",true)
        val got=draft(vm).openingDateIso
        Log.i("CARET","DATE ime stored=$got ${shown("registration-opening-date")}")
        assertEquals("2019-05-14",got)
    }

    private fun toDate(vm:OwnerMockViewModel) {
        focus("registration-business-number"); keys("1234567891"); compose.waitForIdle()
        compose.onNodeWithText("다음").performClick()
        compose.onNodeWithTag("registration-representative").performTextInput("김민준")
        compose.onNodeWithText("다음").performClick()
        focus("registration-opening-date")
    }
    private fun dateByString(run:Int) {
        val vm=show(); toDate(vm)
        inst.sendStringSync("20190514"); compose.waitForIdle()
        val got=draft(vm).openingDateIso
        Log.i("CARET","DATE sendStringSync run=$run stored=$got ${shown("registration-opening-date")}")
        assertEquals("2019-05-14",got)
    }
    @Test fun dateString1()=dateByString(1)
    @Test fun dateString2()=dateByString(2)
    @Test fun dateString3()=dateByString(3)
    @Test fun dateString4()=dateByString(4)
    @Test fun dateString5()=dateByString(5)

    @Test fun dateMiddleEdit() {
        val vm=show(); toDate(vm)
        keys("2019514"); compose.waitForIdle()
        // "2019.51.4|": three digits back plus one press across the '.' separator.
        repeat(4){ inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT) }
        keys("0"); compose.waitForIdle()
        val got=draft(vm).openingDateIso
        Log.i("CARET","DATE middle stored=$got ${shown("registration-opening-date")}")
        assertEquals("2019-05-14",got)
    }

    /** Control: same field component, but value held in synchronous Compose state (no StateFlow). */
    @org.junit.Ignore("manual: run alone and drive with adb shell input")
    @Test fun holdControlSyncState() {
        var stored=""
        compose.setContent { MaterialTheme {
            var s by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
            RegistrationInput(s,{ s=ownerBusinessDigits(it); stored=s },"000-00-00000",
                keyboard=androidx.compose.ui.text.input.KeyboardType.Number,
                tag="registration-business-number",format=RegistrationDigitFormat.BusinessNumber)
        } }
        focus("registration-business-number")
        Log.i("CARET","READY_FOR_ADB")
        var last=""; repeat(80){ Thread.sleep(250); val n=shown("registration-business-number"); if(n!=last){ Log.i("CARET","t=$it $n"); last=n } }
        Log.i("CARET","CONTROL adb stored=$stored ${shown("registration-business-number")}")
    }

    /** Prototype: TextFieldState field (input handled synchronously by the state). */
    @Test fun textFieldStateNoIdleMiddleEdit() {
        val st=androidx.compose.foundation.text.input.TextFieldState()
        compose.setContent { MaterialTheme {
            androidx.compose.foundation.text.BasicTextField(st,
                modifier=androidx.compose.ui.Modifier.testTag("tfs"),
                inputTransformation=androidx.compose.foundation.text.input.InputTransformation {
                    val d=asCharSequence().filter(Char::isDigit).take(10).toString()
                    if(d!=asCharSequence().toString()) replace(0,length,d)
                },
                outputTransformation=androidx.compose.foundation.text.input.OutputTransformation {
                    if(length>5) insert(5,"-"); if(length>3) insert(3,"-")
                })
        } }
        focus("tfs")
        keys("123456789"); compose.waitForIdle()
        repeat(3){ inst.sendKeyDownUpSync(KeyEvent.KEYCODE_DPAD_LEFT) }
        keys("0"); compose.waitForIdle()
        Log.i("CARET","TFS middle text=${st.text} sel=${st.selection}")
        assertEquals("1234560789",st.text.toString())
    }

    /** Holds the screen so `adb shell input text` can be sent from the host. */
    @org.junit.Ignore("manual: run alone and drive with adb shell input")
    @Test fun holdForAdbInput() {
        val vm=show(); focus("registration-business-number")
        Log.i("CARET","READY_FOR_ADB")
        var last=""; repeat(80){ Thread.sleep(250); val n=shown("registration-business-number"); if(n!=last){ Log.i("CARET","t=$it $n"); last=n } }
        Log.i("CARET","BN adb stored=${draft(vm).businessNumberDigits} ${shown("registration-business-number")}")
    }
}
