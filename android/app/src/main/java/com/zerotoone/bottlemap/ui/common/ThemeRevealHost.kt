package com.zerotoone.bottlemap.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.zerotoone.bottlemap.ui.theme.BottleMapPalette
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/** Test tag of the touch-eating overlay that draws the reveal. */
const val THEME_REVEAL_OVERLAY_TAG = "theme-reveal-overlay"

/** What the theme button talks to; null outside a [ThemeRevealHost] (the switch is then instant). */
interface ThemeRevealController {
    /**
     * Press of the theme button whose centre is [originInWindow] while [showingDark] is shown.
     * [switchTheme] switches and stores the theme; it runs at most once, now or after the frame
     * is saved, and not at all when the press is ignored (a reveal is already running).
     */
    fun reveal(originInWindow: Offset, showingDark: Boolean, switchTheme: () -> Unit)

    /** Whether the system bars should look dark now (the old theme until the reveal ends). */
    fun barsDark(themeDark: Boolean): Boolean
}

val LocalThemeReveal = staticCompositionLocalOf<ThemeRevealController?> { null }

/**
 * Root of the app's content that animates theme switches (stage 4). The content is drawn
 * through a graphics layer, so on a press the current frame can be saved as a bitmap; the theme
 * then switches at once underneath and the saved frame is drawn on top with a growing circular
 * hole (the new theme shows through it) and one fading ring on the hole's edge. Until the circle
 * covers the window an overlay swallows every touch. With animations turned off in the system
 * settings, or if the frame cannot be saved, the theme switches instantly.
 */
@Composable
fun ThemeRevealHost(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val state = remember { ThemeRevealState() }
    val layer = rememberGraphicsLayer()
    val progress = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<ImageBitmap?>(null) }
    var hostInWindow by remember { mutableStateOf(Offset.Zero) }

    val controller = remember(state) {
        object : ThemeRevealController {
            override fun reveal(originInWindow: Offset, showingDark: Boolean, switchTheme: () -> Unit) {
                val origin = originInWindow - hostInWindow
                when (state.request(showingDark, isReducedMotion(context), origin)) {
                    ThemeRevealDecision.IGNORE -> Unit
                    ThemeRevealDecision.SWITCH_NOW -> switchTheme()
                    ThemeRevealDecision.CAPTURE -> scope.launch {
                        var switched = false
                        try {
                            // Nothing drawn yet (no frame to save): switch without animation.
                            val frame = if (layer.size.width <= 0 || layer.size.height <= 0) null else try {
                                layer.toImageBitmap()
                            } catch (e: CancellationException) {
                                throw e
                            } catch (_: Exception) {
                                null
                            }
                            val animate = state.onCaptured(frame != null)
                            if (animate) progress.snapTo(0f)
                            // No suspension from here to the switch: the saved frame and the new
                            // theme reach the screen in the same frame.
                            snapshot = frame
                            switched = true
                            switchTheme()
                            if (animate) {
                                progress.animateTo(1f, tween(ThemeRevealMotion.DURATION_MS, easing = LinearEasing))
                            }
                        } finally {
                            // A cancelled capture still applies the press, so theme and choice agree.
                            if (!switched) switchTheme()
                            snapshot = null
                            state.finish()
                        }
                    }
                }
            }

            override fun barsDark(themeDark: Boolean): Boolean = state.barsDark(themeDark)
        }
    }

    CompositionLocalProvider(LocalThemeReveal provides controller) {
        Box(Modifier.fillMaxSize().onGloballyPositioned { hostInWindow = it.positionInWindow() }) {
            Box(
                Modifier.fillMaxSize().drawWithContent {
                    layer.record { this@drawWithContent.drawContent() }
                    drawLayer(layer)
                },
            ) { content() }
            if (state.blocksInput) {
                RevealOverlay(state.origin, { snapshot }, { progress.value })
            }
        }
    }
}

/** Swallows every touch; draws the saved frame outside the growing circle, plus the ring. */
@Composable
private fun RevealOverlay(origin: Offset, frame: () -> ImageBitmap?, fraction: () -> Float) {
    Canvas(
        Modifier.fillMaxSize().testTag(THEME_REVEAL_OVERLAY_TAG).pointerInput(Unit) {
            awaitPointerEventScope {
                while (true) {
                    awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
        },
    ) {
        val image = frame() ?: return@Canvas // Saving the frame: the old theme is still live below.
        val t = fraction()
        val radius = ThemeRevealMotion.radius(t, ThemeRevealMotion.maxRadius(origin, size))
        val hole = Path().apply { addOval(Rect(origin, radius)) }
        clipPath(hole, ClipOp.Difference) { drawImage(image) }
        val alpha = ThemeRevealMotion.ringAlpha(t)
        if (radius > 0f && alpha > 0f) {
            drawCircle(
                color = RING_COLOR,
                radius = radius,
                center = origin,
                alpha = alpha,
                style = Stroke(width = ThemeRevealMotion.ringWidthDp(t).dp.toPx()),
            )
        }
    }
}

/**
 * Light whisky amber (the dark theme's accent), like light caught on the ripple; it reads against
 * both canvases, whichever side of the edge it falls on.
 */
private val RING_COLOR = BottleMapPalette.primary
