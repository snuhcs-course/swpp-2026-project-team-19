package com.zerotoone.bottlemap.ui.owner

import com.zerotoone.bottlemap.ui.auth.AccountHeader
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.composed
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Shared Owner action: no temporary highlight/ripple; unfocus and hide the keyboard. */
internal fun Modifier.ownerQuietClick(
    enabled: Boolean = true, onClick: () -> Unit,
): Modifier = composed {
    val interaction = remember { MutableInteractionSource() }
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    clickable(enabled = enabled, interactionSource = interaction, indication = null) {
        focus.clearFocus()
        keyboard?.hide()
        onClick()
    }
}

/** Exact manager HTML CSS palette (ACTION_FIRST_v4 MANAGER_DOCUMENT). */
internal object V4Color {
    val background = Color(0xFF211E1B)
    val surface = Color(0xFF302B27)
    val elevated = Color(0xFF3A332E)
    val primary = Color(0xFFC99D6B)
    val text = Color(0xFFF2EDE8)
    val sub = Color(0xFFC7BBB0)
    val line = Color(0xFF51473F)
    val positive = Color(0xFFB9DFC8)
}
@Composable
internal fun V4FormField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    singleLine: Boolean = true,
    keyboardType: KeyboardType = KeyboardType.Text,
    testTag: String? = null,
    labelTrailing: (@Composable ()->Unit)? = null,
) {
    Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(5.dp)) {
        if(labelTrailing==null) Text(label, color = V4Color.text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        else Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,
            horizontalArrangement=Arrangement.SpaceBetween) {
            Text(label,color=V4Color.text,fontSize=13.sp,fontWeight=FontWeight.SemiBold)
            labelTrailing()
        }
        BasicTextField(
            value = value, onValueChange = onValueChange,
            singleLine = singleLine,
            keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
            modifier = Modifier.fillMaxWidth()
                .then(if (testTag == null) Modifier else Modifier.testTag(testTag))
                .heightIn(min = if (singleLine) 48.dp else 75.dp)
                .background(V4Color.elevated, RoundedCornerShape(9.dp))
                .border(1.dp, V4Color.line, RoundedCornerShape(9.dp))
                .padding(horizontal = 12.dp, vertical = if (singleLine) 0.dp else 11.dp),
            textStyle = TextStyle(fontSize = 14.sp, color = V4Color.text, lineHeight = 20.sp),
            decorationBox = { inner ->
                Box(Modifier.fillMaxWidth().then(if (singleLine) Modifier.heightIn(min = 48.dp)
                    else Modifier), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
                    if (value.isEmpty() && placeholder.isNotEmpty()) {
                        Text(placeholder, color = Color(0xFFA69B91), fontSize = 13.sp)
                    }
                    inner()
                }
            }
        )
    }
}

@Composable
internal fun V4CompactCheck(label: String, checked: Boolean, onChange: (Boolean)->Unit) {
    val focus = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val interaction = remember { MutableInteractionSource() }
    Row(verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.heightIn(min = 48.dp).clickable(interactionSource = interaction, indication = null) {
            focus.clearFocus()
            keyboard?.hide()
            onChange(!checked)
        },
        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(Modifier.size(15.dp).background(if (checked) V4Color.primary else
            V4Color.elevated, RoundedCornerShape(4.dp))
            .border(1.dp, V4Color.line, RoundedCornerShape(4.dp)),
            contentAlignment = Alignment.Center) {
            if (checked) Canvas(Modifier.size(11.dp)) {
                val check = Path().apply {
                    moveTo(size.width * 0.14f, size.height * 0.50f)
                    lineTo(size.width * 0.40f, size.height * 0.72f)
                    lineTo(size.width * 0.87f, size.height * 0.25f)
                }
                drawPath(check, V4Color.background, style = Stroke(
                    width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        Text(label, color = V4Color.sub, fontSize = 11.sp, maxLines = 2)
    }
}

@Composable
internal fun V4HourButton(text: String, onClick: ()->Unit, modifier: Modifier = Modifier) {
    // Preserve a 48dp tap target but draw the frame close to the text.
    // With larger system fonts, the inner frame can grow naturally.
    Box(modifier.widthIn(min = 48.dp).heightIn(min = 48.dp)
        .ownerQuietClick(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier
            .background(V4Color.elevated, RoundedCornerShape(6.dp))
            .border(1.dp, V4Color.line, RoundedCornerShape(6.dp))
            .padding(horizontal = 5.dp, vertical = 4.dp)
            .testTag("owner-hour-visual"),
            contentAlignment = Alignment.Center) {
            Text(text, color = V4Color.text, fontSize = 11.sp,
                textAlign = TextAlign.Center)
        }
    }
}

/** HTML top bar: small section caption next to a standalone back arrow. */
@Composable
internal fun V4Toolbar(title: String?, onBack: () -> Unit, trailing: (@Composable () -> Unit)? = null) {
    // All owner back arrows use the same x/y, 48dp touch target and title style
    // as the account '내 정보' header. A blank title preserves back-only screens.
    Box(Modifier.fillMaxWidth().background(V4Color.background)) {
        AccountHeader(title.orEmpty(), onBack)
        if (trailing != null) Box(Modifier.align(Alignment.CenterEnd)) { trailing() }
    }
}

@Composable
internal fun V4SearchField(value: String, onChange: (String) -> Unit, tag: String, hint: String) {
    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp)
        .background(V4Color.elevated, RoundedCornerShape(9.dp))
        .border(1.dp, V4Color.line, RoundedCornerShape(9.dp))
        .padding(horizontal = 13.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("⌕", color = V4Color.sub, fontSize = 21.sp, lineHeight = 22.sp)
        BasicTextField(
            value = value, onValueChange = onChange, singleLine = true,
            modifier = Modifier.weight(1f).heightIn(min = 26.dp).testTag(tag),
            textStyle = TextStyle(fontSize = 13.sp, color = V4Color.text,
                lineHeight = 19.sp),
            decorationBox = { inner ->
                // Center BOTH the placeholder and actual editable inner text field.
                // With an empty value Compose otherwise anchors its caret at Box top.
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterStart) {
                    if (value.isEmpty()) Text(hint, fontSize = 13.sp,
                        lineHeight = 19.sp, color = Color(0xFF938780))
                    inner()
                }
            }
        )
    }
}

@Composable
internal fun V4TagChip(label: String, selected: Boolean = false, onClick: ()->Unit) {
    Box(Modifier.heightIn(min = 48.dp).ownerQuietClick(onClick = onClick),
        contentAlignment = Alignment.Center) {
        Box(Modifier
            .background(if (selected) Color(0xFF4A382A) else V4Color.elevated,
                RoundedCornerShape(7.dp))
            .border(1.dp, if (selected) V4Color.primary else V4Color.line,
                RoundedCornerShape(7.dp))
            .padding(horizontal = 9.dp, vertical = 5.dp),
            contentAlignment = Alignment.Center) {
            Text(label, fontSize = 12.sp, color = if (selected) Color(0xFFF7DFBF)
                else V4Color.text, lineHeight = 17.sp)
        }
    }
}
