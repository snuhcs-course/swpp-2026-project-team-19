package com.zerotoone.bottlemap.ui.owner

import androidx.compose.ui.text.AnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Test

class RegistrationDigitFormatTest {
    @Test fun everyDigitTypedAtTheEndKeepsTheCaretAtTheEnd() {
        assertTypingAtEnd(
            RegistrationDigitFormat.BusinessNumber,
            "", "1", "12", "123", "123-4", "123-45", "123-45-6", "123-45-67",
            "123-45-678", "123-45-6789", "123-45-67891",
        )
        assertTypingAtEnd(
            RegistrationDigitFormat.OpeningDate,
            "", "2", "20", "201", "2019", "2019.0", "2019.05", "2019.05.1", "2019.05.14",
        )
    }

    @Test fun eitherSideOfASeparatorMapsToTheSameDigitOffset() {
        val business = RegistrationDigitFormat.BusinessNumber.filter(AnnotatedString("1234567891"))
        val date = RegistrationDigitFormat.OpeningDate.filter(AnnotatedString("20190514"))

        assertEquals(3, business.offsetMapping.transformedToOriginal(3))
        assertEquals(3, business.offsetMapping.transformedToOriginal(4))
        assertEquals(5, business.offsetMapping.transformedToOriginal(6))
        assertEquals(5, business.offsetMapping.transformedToOriginal(7))
        assertEquals(4, date.offsetMapping.transformedToOriginal(4))
        assertEquals(4, date.offsetMapping.transformedToOriginal(5))
        assertEquals(6, date.offsetMapping.transformedToOriginal(7))
        assertEquals(6, date.offsetMapping.transformedToOriginal(8))
    }

    private fun assertTypingAtEnd(format: RegistrationDigitFormat, vararg displays: String) {
        for (display in displays) {
            val digits = display.filter(Char::isDigit)
            val transformed = format.filter(AnnotatedString(digits))
            assertEquals(display, transformed.text.text)
            assertEquals(display.length, transformed.offsetMapping.originalToTransformed(digits.length))
            for (offset in 0..digits.length) {
                val shownOffset = transformed.offsetMapping.originalToTransformed(offset)
                assertEquals(offset, transformed.offsetMapping.transformedToOriginal(shownOffset))
            }
        }
    }
}
