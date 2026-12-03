package com.zerotoone.bottlemap.ui.customer

import com.zerotoone.bottlemap.network.BarOperatingExceptionDto
import com.zerotoone.bottlemap.network.BarWeeklyHoursDto
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** #240: the next opening shown on bar detail while a bar is closed. 2026-12-01 is a Tuesday. */
class CustomerP18NextOpeningTest {
    private val seoul = ZoneId.of("Asia/Seoul")
    private fun tue(hour: Int, minute: Int = 0) = ZonedDateTime.of(2026, 12, 1, hour, minute, 0, 0, seoul)
    private fun open(day: Int, from: String, to: String) = BarWeeklyHoursDto(day, false, from, to)
    private fun closed(day: Int) = BarWeeklyHoursDto(day, true)
    private val everyNight = (1..7).map { open(it, "18:00", "02:00") }

    @Test fun laterTodayShowsToday() {
        val status = p18BusinessStatus(everyNight, null, tue(15))
        assertEquals("영업 종료", status.text)
        assertFalse(status.open)
        assertEquals("오늘 18:00 오픈", status.next)
    }

    @Test fun closedTodayShowsTomorrow() {
        val hours = listOf(open(1, "19:00", "02:00"), closed(2), open(3, "19:00", "02:00"))
        assertEquals("내일 19:00 오픈", p18NextOpening(hours, null, tue(20)))
        assertEquals("내일 19:00 오픈", p18BusinessStatus(hours, null, tue(20)).next)
    }

    @Test fun todaysOpeningAlreadyPassedShowsTomorrow() {
        val hours = listOf(open(2, "12:00", "14:00"), open(3, "12:00", "14:00"))
        assertEquals("내일 12:00 오픈", p18NextOpening(hours, null, tue(15)))
    }

    @Test fun severalDaysAheadUsesTheFullWeekday() {
        val hours = listOf(closed(2), closed(3), closed(4), open(5, "18:00", "23:00"))
        assertEquals("금요일 18:00 오픈", p18NextOpening(hours, null, tue(20)))
        // Six days ahead (Monday) is still inside the window.
        assertEquals("월요일 17:30 오픈",
            p18NextOpening(listOf(open(1, "17:30", "23:00")), null, tue(20)))
    }

    @Test fun sameWeekdayNextWeekIsOutsideTheWindow() {
        val hours = listOf(open(2, "18:00", "19:00"))
        assertNull(p18NextOpening(hours, null, tue(20)))
        val status = p18BusinessStatus(hours, null, tue(20))
        assertEquals("영업 종료", status.text)
        assertNull(status.next)
    }

    @Test fun overnightHoursAfterClosingShowTonight() {
        val hours = listOf(open(1, "19:00", "02:00"), open(2, "19:00", "02:00"))
        // 03:00: Monday's overnight session ended at 02:00.
        val afterClose = p18BusinessStatus(hours, null, tue(3))
        assertEquals("영업 종료", afterClose.text)
        assertEquals("오늘 19:00 오픈", afterClose.next)
        // 01:00: still inside Monday's overnight session, no opening text.
        val carry = p18BusinessStatus(hours, null, tue(1))
        assertTrue(carry.open)
        assertEquals("종료 02:00", carry.next)
        // 20:00: open until after midnight.
        assertEquals("익일 02:00 종료", p18BusinessStatus(hours, null, tue(20)).next)
    }

    @Test fun temporaryClosureSpanningDaysSkipsToTheFirstOpenDay() {
        val closure = BarOperatingExceptionDto("temporary_closure", "2026-12-01", "2026-12-03", note = "내부 공사")
        val status = p18BusinessStatus(everyNight, closure, tue(15))
        assertEquals("임시 휴무", status.text)
        assertEquals("내부 공사", status.note)
        assertEquals("금요일 18:00 오픈", status.next)
    }

    @Test fun closureCoveringTheWholeWindowHasNoNextOpening() {
        val closure = BarOperatingExceptionDto("temporary_closure", "2026-12-01", "2026-12-10")
        assertNull(p18NextOpening(everyNight, closure, tue(15)))
    }

    @Test fun customHoursExceptionReplacesTheWeeklyOpening() {
        val today = BarOperatingExceptionDto("custom_hours", "2026-12-01", "2026-12-01", "21:00", "23:00")
        val status = p18BusinessStatus(everyNight, today, tue(19))
        assertEquals("영업 종료", status.text)
        assertEquals("오늘 21:00 오픈", status.next)

        val tomorrow = BarOperatingExceptionDto("custom_hours", "2026-12-02", "2026-12-02", "17:00", "22:00")
        val hours = listOf(closed(2), open(3, "19:00", "02:00"))
        assertEquals("내일 17:00 오픈", p18NextOpening(hours, tomorrow, tue(20)))
    }

    @Test fun unknownHoursKeepTodaysText() {
        val status = p18BusinessStatus(emptyList(), null, tue(15))
        assertEquals("영업시간 정보 없음", status.text)
        assertNull(status.next)
        assertNull(p18NextOpening(emptyList(), null, tue(15)))
        // Every day closed: closed, but nothing to announce.
        val allClosed = (1..7).map { closed(it) }
        assertEquals("영업 종료", p18BusinessStatus(allClosed, null, tue(15)).text)
        assertNull(p18BusinessStatus(allClosed, null, tue(15)).next)
    }

    @Test fun usesSeoulTimeWhateverTheCallerZone() {
        // 06:00 UTC = 15:00 in Seoul.
        val utc = ZonedDateTime.of(2026, 12, 1, 6, 0, 0, 0, ZoneId.of("UTC"))
        assertEquals("오늘 18:00 오픈", p18NextOpening(everyNight, null, utc))
    }
}
