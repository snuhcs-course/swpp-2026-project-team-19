package com.zerotoone.bottlemap.ui.owner

import androidx.compose.foundation.text.input.OutputTransformation
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation

/** Formats the displayed digits and maps the caret over the inserted separators. */
internal enum class RegistrationDigitFormat(
    private val firstGroupEnd: Int,
    private val secondGroupEnd: Int,
    private val displaySeparator: Char,
    /** The field rejects any edit that would leave more digits than this. */
    val maxDigits: Int,
) : VisualTransformation {
    BusinessNumber(3, 5, '-', 10),
    OpeningDate(4, 6, '.', 8);

    fun format(digits: String, separator: Char = displaySeparator): String = buildString {
        digits.forEachIndexed { index, digit ->
            if (index == firstGroupEnd || index == secondGroupEnd) append(separator)
            append(digit)
        }
    }

    /**
     * Separators for a TextFieldState field. Each separator replaces the digit after it with
     * "separator + digit" rather than being inserted on its own, so the separator and that digit
     * form one mapped range: the caret has no stop between them, and one arrow press passes it.
     */
    val output: OutputTransformation = OutputTransformation {
        for (groupEnd in listOf(secondGroupEnd, firstGroupEnd)) {
            if (length > groupEnd) replace(groupEnd, groupEnd + 1, "$displaySeparator${charAt(groupEnd)}")
        }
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
