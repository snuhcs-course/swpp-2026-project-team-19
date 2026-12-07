package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.foundation.text.input.insert
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/** Formats the displayed digits and maps the caret over the inserted separators. */
internal enum class RegistrationDigitFormat(
    private val firstGroupEnd: Int,
    private val secondGroupEnd: Int,
    private val displaySeparator: Char,
) : VisualTransformation {
    BusinessNumber(3, 5, '-'),
    OpeningDate(4, 6, '.');

    fun format(digits: String, separator: Char = displaySeparator): String = buildString {
        digits.forEachIndexed { index, digit ->
            if (index == firstGroupEnd || index == secondGroupEnd) append(separator)
            append(digit)
        }
    }

    /** Separators for a TextFieldState field; the caret maps over them automatically. */
    val output: OutputTransformation = OutputTransformation {
        if (length > secondGroupEnd) insert(secondGroupEnd, displaySeparator.toString())
        if (length > firstGroupEnd) insert(firstGroupEnd, displaySeparator.toString())
    }

    override fun filter(text: AnnotatedString): TransformedText {
        val separatorOffsets = listOf(firstGroupEnd, secondGroupEnd).filter { it < text.length }
        val offsets = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                offset + separatorOffsets.count { it <= offset }

            override fun transformedToOriginal(offset: Int): Int =
                offset - separatorOffsets.withIndex().count { (index, position) ->
                    position + index < offset
                }
        }
        return TransformedText(AnnotatedString(format(text.text)), offsets)
    }
}
