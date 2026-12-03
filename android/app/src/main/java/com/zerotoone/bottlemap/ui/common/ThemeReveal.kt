package com.zerotoone.bottlemap.ui.common

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Timing and geometry of the theme reveal (stage 4): a circle spreads from the theme button and
 * shows the new theme inside it, its edge carrying one thin ring that fades as it grows, like the
 * ripple of an ice cube dropped into a glass. Pure functions, unit-tested; [ThemeRevealHost] only
 * draws what these return.
 */
object ThemeRevealMotion {
    /** Whole reveal, origin to the farthest window corner. */
    const val DURATION_MS = 450

    /** Ring stroke width (dp) when the circle starts and when it covers the window. */
    const val RING_START_WIDTH_DP = 3f
    const val RING_END_WIDTH_DP = 1f

    /** Ring opacity at the start; it falls with time to 0 at the end. */
    const val RING_MAX_ALPHA = 0.7f

    /** Time fraction clamped to 0..1 (NaN, e.g. from a zero duration, counts as finished). */
    fun fraction(t: Float): Float = if (t.isNaN()) 1f else t.coerceIn(0f, 1f)

    /** Time fraction after [elapsedMs] of a [durationMs] reveal. */
    fun fractionAt(elapsedMs: Long, durationMs: Int = DURATION_MS): Float =
        if (durationMs <= 0) 1f else fraction(elapsedMs.toFloat() / durationMs)

    /** Cubic ease-out: fast at the drop, slowing as the ripple spreads. */
    fun decelerate(t: Float): Float {
        val rest = 1f - fraction(t)
        return 1f - rest * rest * rest
    }

    /** Radius that covers the whole [size] from [origin]: the distance to the farthest corner. */
    fun maxRadius(origin: Offset, size: Size): Float = max(
        max(hypot(origin.x, origin.y), hypot(size.width - origin.x, origin.y)),
        max(hypot(origin.x, size.height - origin.y), hypot(size.width - origin.x, size.height - origin.y)),
    )

    /** Circle radius at time fraction [t]; exactly [maxRadius] at the end. */
    fun radius(t: Float, maxRadius: Float): Float = maxRadius * decelerate(t)

    /**
     * Ring opacity at time fraction [t]: fades as the circle grows (square root, so it still reads
     * half way while the edge slows down) and is invisible at the end.
     */
    fun ringAlpha(t: Float): Float = RING_MAX_ALPHA * sqrt(1f - fraction(t))

    /** Ring stroke width in dp at time fraction [t]: thins steadily as the circle grows. */
    fun ringWidthDp(t: Float): Float =
        RING_START_WIDTH_DP + (RING_END_WIDTH_DP - RING_START_WIDTH_DP) * fraction(t)
}

/** Where a reveal is: none, saving the current frame, or spreading the circle. */
enum class ThemeRevealPhase { IDLE, CAPTURING, REVEALING }

/** What the host does with a theme-button press. */
enum class ThemeRevealDecision {
    /** A reveal is running: the press is dropped (the theme and stored choice stay as they are). */
    IGNORE,

    /** Reduced motion: switch and store the theme now, no animation. */
    SWITCH_NOW,

    /** Save the current frame, then switch and store the theme and spread the circle. */
    CAPTURE,
}

/**
 * The reveal's state machine. A press while a reveal runs is ignored (the overlay already eats
 * touches; this also covers accessibility clicks), so each accepted press switches the theme
 * exactly once and the shown theme always equals the stored choice when the reveal ends.
 *
 * [phase] is snapshot state so the overlay and the system bars follow it.
 */
class ThemeRevealState {
    var phase by mutableStateOf(ThemeRevealPhase.IDLE)
        private set

    /** Circle centre in host coordinates for the current reveal. */
    var origin: Offset = Offset.Zero
        private set

    /** Theme shown when the press arrived; the system bars keep it until the reveal ends. */
    private var fromDark: Boolean? by mutableStateOf(null)

    /** True while the overlay must swallow every touch. */
    val blocksInput: Boolean get() = phase != ThemeRevealPhase.IDLE

    fun request(showingDark: Boolean, reducedMotion: Boolean, origin: Offset): ThemeRevealDecision = when {
        phase != ThemeRevealPhase.IDLE -> ThemeRevealDecision.IGNORE
        reducedMotion -> ThemeRevealDecision.SWITCH_NOW
        else -> {
            this.origin = origin
            fromDark = showingDark
            phase = ThemeRevealPhase.CAPTURING
            ThemeRevealDecision.CAPTURE
        }
    }

    /**
     * The frame was saved ([captured]) or could not be (the theme then switches without animation).
     * Returns whether to animate. The caller switches the theme right after this in both cases.
     */
    fun onCaptured(captured: Boolean): Boolean {
        check(phase == ThemeRevealPhase.CAPTURING) { "onCaptured in $phase" }
        if (captured) phase = ThemeRevealPhase.REVEALING else finish()
        return captured
    }

    /** The circle covers the window (or the reveal was cancelled): back to idle. */
    fun finish() {
        phase = ThemeRevealPhase.IDLE
        fromDark = null
    }

    /** Whether the system bars should look dark: the old theme until the reveal ends. */
    fun barsDark(themeDark: Boolean): Boolean = fromDark ?: themeDark
}
