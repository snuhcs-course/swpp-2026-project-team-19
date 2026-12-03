package com.zerotoone.bottlemap.ui.common

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import com.zerotoone.bottlemap.ui.theme.ThemeMode
import com.zerotoone.bottlemap.ui.theme.ThemeRules
import kotlin.math.hypot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class ThemeRevealTest {
    private val m = ThemeRevealMotion

    @Test fun durationIsInTheRequestedRange() {
        assertTrue(m.DURATION_MS in 400..500)
    }

    @Test fun fractionIsClampedAndNanCountsAsDone() {
        assertEquals(0f, m.fraction(-1f), 0f)
        assertEquals(1f, m.fraction(2f), 0f)
        assertEquals(0.25f, m.fraction(0.25f), 0f)
        assertEquals(1f, m.fraction(Float.NaN), 0f)
        assertEquals(0f, m.fractionAt(0), 0f)
        assertEquals(0.5f, m.fractionAt(m.DURATION_MS / 2L, m.DURATION_MS), 0.01f)
        assertEquals(1f, m.fractionAt(10_000), 0f)
        assertEquals(1f, m.fractionAt(5, durationMs = 0), 0f)
    }

    @Test fun easingDeceleratesFromZeroToOne() {
        assertEquals(0f, m.decelerate(0f), 0f)
        assertEquals(1f, m.decelerate(1f), 0f)
        assertEquals(0.875f, m.decelerate(0.5f), 1e-6f)
        // Decelerating: each equal time step covers less distance than the one before.
        val steps = (0..10).map { m.decelerate(it / 10f) }.zipWithNext { a, b -> b - a }
        steps.zipWithNext { a, b -> assertTrue("$a then $b", b < a) }
        // Monotonic and above linear in between.
        (1..9).forEach { assertTrue(m.decelerate(it / 10f) > it / 10f) }
    }

    @Test fun maxRadiusReachesTheFarthestCorner() {
        val size = Size(390f, 844f)
        // Theme button near the top-right: the farthest corner is bottom-left.
        val origin = Offset(358f, 36f)
        assertEquals(hypot(358f, 808f), m.maxRadius(origin, size), 1e-3f)
        // Centre of the window: half the diagonal.
        assertEquals(hypot(195f, 422f), m.maxRadius(Offset(195f, 422f), size), 1e-3f)
        // Each corner as origin: the full diagonal.
        val diagonal = hypot(390f, 844f)
        listOf(Offset.Zero, Offset(390f, 0f), Offset(0f, 844f), Offset(390f, 844f)).forEach {
            assertEquals(diagonal, m.maxRadius(it, size), 1e-3f)
        }
        // The circle at its end covers every corner.
        val r = m.radius(1f, m.maxRadius(origin, size))
        listOf(Offset.Zero, Offset(390f, 0f), Offset(0f, 844f), Offset(390f, 844f)).forEach {
            assertTrue(hypot(it.x - origin.x, it.y - origin.y) <= r + 1e-3f)
        }
    }

    @Test fun radiusGrowsFromZeroToMax() {
        assertEquals(0f, m.radius(0f, 900f), 0f)
        assertEquals(900f, m.radius(1f, 900f), 0f)
        assertEquals(900f * 0.875f, m.radius(0.5f, 900f), 1e-3f)
        assertEquals(900f, m.radius(3f, 900f), 0f)
    }

    @Test fun ringFadesAndThinsAsItGrows() {
        assertEquals(m.RING_MAX_ALPHA, m.ringAlpha(0f), 0f)
        assertEquals(m.RING_MAX_ALPHA * 0.5f, m.ringAlpha(0.75f), 1e-6f)
        assertEquals(0f, m.ringAlpha(1f), 0f)
        assertEquals(m.RING_MAX_ALPHA, m.ringAlpha(-1f), 0f)
        assertEquals(m.RING_START_WIDTH_DP, m.ringWidthDp(0f), 0f)
        assertEquals(m.RING_END_WIDTH_DP, m.ringWidthDp(1f), 1e-6f)
        assertEquals((m.RING_START_WIDTH_DP + m.RING_END_WIDTH_DP) / 2, m.ringWidthDp(0.5f), 1e-6f)
        // Both fall monotonically over time.
        (0..9).forEach {
            assertTrue(m.ringAlpha((it + 1) / 10f) < m.ringAlpha(it / 10f))
            assertTrue(m.ringWidthDp((it + 1) / 10f) < m.ringWidthDp(it / 10f))
        }
        // "A few dp": thin and never zero while visible.
        assertTrue(m.RING_START_WIDTH_DP <= 4f && m.RING_END_WIDTH_DP > 0f)
    }

    @Test fun pressStartsACaptureThenRevealThenIdle() {
        val state = ThemeRevealState()
        assertEquals(ThemeRevealPhase.IDLE, state.phase)
        assertFalse(state.blocksInput)
        assertEquals(ThemeRevealDecision.CAPTURE, state.request(showingDark = true, reducedMotion = false, Offset(10f, 20f)))
        assertEquals(ThemeRevealPhase.CAPTURING, state.phase)
        assertEquals(Offset(10f, 20f), state.origin)
        assertTrue(state.blocksInput)
        assertTrue(state.onCaptured(true))
        assertEquals(ThemeRevealPhase.REVEALING, state.phase)
        assertTrue(state.blocksInput)
        state.finish()
        assertEquals(ThemeRevealPhase.IDLE, state.phase)
        assertFalse(state.blocksInput)
    }

    @Test fun pressesDuringARevealAreIgnored() {
        val state = ThemeRevealState()
        state.request(showingDark = true, reducedMotion = false, Offset.Zero)
        assertEquals(ThemeRevealDecision.IGNORE, state.request(showingDark = false, reducedMotion = false, Offset(1f, 1f)))
        assertEquals(ThemeRevealDecision.IGNORE, state.request(showingDark = false, reducedMotion = true, Offset(1f, 1f)))
        assertEquals(Offset.Zero, state.origin)
        state.onCaptured(true)
        assertEquals(ThemeRevealDecision.IGNORE, state.request(showingDark = false, reducedMotion = false, Offset(1f, 1f)))
        state.finish()
        assertEquals(ThemeRevealDecision.CAPTURE, state.request(showingDark = false, reducedMotion = false, Offset(1f, 1f)))
    }

    @Test fun reducedMotionSwitchesNowAndStaysIdle() {
        val state = ThemeRevealState()
        assertEquals(ThemeRevealDecision.SWITCH_NOW, state.request(showingDark = true, reducedMotion = true, Offset.Zero))
        assertEquals(ThemeRevealPhase.IDLE, state.phase)
        assertFalse(state.blocksInput)
        assertTrue(state.barsDark(themeDark = false) == false)
    }

    @Test fun failedCaptureEndsWithoutAnimation() {
        val state = ThemeRevealState()
        state.request(showingDark = true, reducedMotion = false, Offset.Zero)
        assertFalse(state.onCaptured(false))
        assertEquals(ThemeRevealPhase.IDLE, state.phase)
        assertEquals(false, state.barsDark(themeDark = false))
    }

    @Test fun onCapturedOutsideACaptureIsAnError() {
        try {
            ThemeRevealState().onCaptured(true)
            fail("expected IllegalStateException")
        } catch (_: IllegalStateException) {
        }
    }

    @Test fun systemBarsKeepTheOldThemeUntilTheRevealEnds() {
        val state = ThemeRevealState()
        assertEquals(true, state.barsDark(themeDark = true))
        state.request(showingDark = true, reducedMotion = false, Offset.Zero)
        state.onCaptured(true)
        // The theme already switched to light underneath; the saved dark frame still covers the bars.
        assertEquals(true, state.barsDark(themeDark = false))
        state.finish()
        assertEquals(false, state.barsDark(themeDark = false))
    }

    /**
     * Any interleaving of presses, captures and reveal ends: each accepted press switches the stored
     * mode once, and when no reveal runs the shown theme equals the stored choice.
     */
    @Test fun shownThemeAndStoredChoiceAlwaysAgreeAtRest() {
        val events = listOf("tap", "tap", "captured", "tap", "end", "tap", "captured", "tap", "tap", "end",
            "reducedTap", "tap", "failed", "tap", "captured", "end", "reducedTap", "reducedTap")
        val state = ThemeRevealState()
        var stored = ThemeMode.DARK
        var accepted = 0
        fun shownDark() = ThemeRules.isDark(stored, systemDark = false)
        val initial = shownDark()
        for (event in events) {
            when (event) {
                "tap", "reducedTap" -> {
                    val showing = shownDark()
                    when (state.request(showing, reducedMotion = event == "reducedTap", Offset.Zero)) {
                        ThemeRevealDecision.IGNORE -> Unit
                        ThemeRevealDecision.SWITCH_NOW -> { stored = ThemeRules.toggled(showing); accepted++ }
                        ThemeRevealDecision.CAPTURE -> accepted++ // switches once the frame is saved
                    }
                }
                "captured", "failed" -> {
                    val before = shownDark()
                    state.onCaptured(event == "captured")
                    stored = ThemeRules.toggled(before)
                }
                "end" -> state.finish()
            }
            if (state.phase == ThemeRevealPhase.IDLE) {
                assertEquals("after $event", stored == ThemeMode.DARK, shownDark())
                assertEquals("after $event", initial xor (accepted % 2 == 1), shownDark())
                assertEquals(shownDark(), state.barsDark(shownDark()))
            }
        }
        assertEquals(ThemeRevealPhase.IDLE, state.phase)
        assertEquals(7, accepted)
    }
}
