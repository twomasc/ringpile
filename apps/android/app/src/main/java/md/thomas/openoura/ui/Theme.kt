package md.thomas.openoura.ui

import androidx.compose.ui.node.invalidateDraw
import androidx.compose.animation.core.animate
import kotlinx.coroutines.launch
import kotlinx.coroutines.Job
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.FocusInteraction
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// thomas.md Quiet Ink: warm paper, serif titles, sans UI, mono numbers.
// Color is semantic, not decorative: gray when nothing is going on, green when
// something is genuinely good, orange/red when there is a problem.
//
// Port of apps/ios/OuraApp/Theme.swift — the hex values are shared verbatim, so a
// palette change belongs in both files. `edge`, `raised` and `field`, and a dark `rule` a shade
// lighter, are Android's own: the shared hairline is too faint to outline something to press. So are
// the light `good`, `bad` and `alert`, darkened until they can be read as text.

@Immutable
data class ObsColors(
    // Paper / ink — same values as thomas.md.
    val paper: Color,
    val ink: Color,
    val ink2: Color,
    val muted: Color,
    val link: Color,
    val rule: Color,
    /** The outline of what can be used, and the fills of a button and of a field. */
    val edge: Color,
    val raised: Color,
    val field: Color,
    // Diagrams sit in the same ink family. Status uses the investing-post green/orange.
    val chart: Color,
    val good: Color,
    val bad: Color,
    val alert: Color,
    // Sleep stages keep distinct hues (deep / light / REM / wake). Other charts
    // stay gray unless a value is actually good or a problem.
    val deep: Color,
    val light: Color,
    val rem: Color,
    val wake: Color,
) {
    fun stage(s: Int): Color = when (s) {
        1 -> deep
        2 -> light
        3 -> rem
        else -> wake
    }

    /** Color a delta only when it is large enough to be worth noticing. */
    fun tone(delta: Double?, goodWhenPositive: Boolean = true, threshold: Double = 8.0): Color {
        if (delta == null) return chart
        if (kotlin.math.abs(delta) < threshold) return chart
        val isGood = if (delta >= 0) goodWhenPositive else !goodWhenPositive
        return if (isGood) good else bad
    }

    fun debt(state: String): Color = when (state) {
        "none" -> good
        "low" -> chart
        "moderate" -> bad
        "high" -> alert
        else -> chart
    }
}

internal val LightColors = ObsColors(
    paper = Color(0xFFFBFAF6),
    ink = Color(0xFF26231E),
    ink2 = Color(0xFF57534B),
    muted = Color(0xFF6E695F),
    link = Color(0xFF2E2B26),
    rule = Color(0xFFE7E3DA),
    edge = Color(0xFF857F73),
    raised = Color(0xFFF5F2EA),
    field = Color(0xFFFFFFFF),
    chart = Color(0xFF6E695F),
    good = Color(0xFF12805A),
    bad = Color(0xFFB4511D),
    alert = Color(0xFFB23A24),
    deep = Color(0xFF104281),
    light = Color(0xFF6DA7EC),
    rem = Color(0xFF1BAF7A),
    wake = Color(0xFFEDA100),
)

internal val DarkColors = ObsColors(
    paper = Color(0xFF131110),
    ink = Color(0xFFEFEBE2),
    ink2 = Color(0xFFCFC9BF),
    muted = Color(0xFFA8A195),
    link = Color(0xFFE3DDD2),
    rule = Color(0xFF38342E),
    edge = Color(0xFF837B6E),
    raised = Color(0xFF24211D),
    field = Color(0xFF0A0908),
    chart = Color(0xFFA8A195),
    good = Color(0xFF2EC48C),
    bad = Color(0xFFE07A4A),
    alert = Color(0xFFE06A4F),
    deep = Color(0xFF5598E7),
    light = Color(0xFF9EC5F4),
    rem = Color(0xFF2EC48C),
    wake = Color(0xFFEDA100),
)

val LocalObsColors = staticCompositionLocalOf { LightColors }

object Obs {
    val colors: ObsColors
        @Composable @ReadOnlyComposable get() = LocalObsColors.current

    // iOS uses New York (system serif) and SF Mono. Android has neither, so we take
    // the platform's closest equivalents rather than shipping lookalike webfonts.
    val serif = FontFamily.Serif
    val mono = FontFamily.Monospace
    val prose = FontFamily.SansSerif

    val cardRadius = 10.dp
    val cardPadding = 18.dp
}

@Composable
fun OpenOuraTheme(dark: Boolean = isSystemInDarkTheme(), content: @Composable () -> Unit) {
    val colors = if (dark) DarkColors else LightColors
    CompositionLocalProvider(LocalObsColors provides colors, LocalIndication provides Touched(colors.edge), content = content)
}

/** `.obsCard()` from Theme.swift: paper fill, 1px hairline, 10dp radius. */
@Composable
fun Modifier.obsCard(padding: Dp = Obs.cardPadding, radius: Dp = Obs.cardRadius): Modifier {
    val c = Obs.colors
    val shape = RoundedCornerShape(radius)
    return this
        .background(c.paper, shape)
        .border(BorderStroke(1.dp, c.rule), shape)
        .padding(padding)
}

/**
 * What a finger on anything that can be tapped looks like: it lights up at once, and lets go slowly
 * enough for the shortest tap to be seen. One grey does for paper and for ink, in light and in dark.
 */
private data class Touched(val color: Color) : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = Node(interactionSource, color)

    private class Node(private val source: InteractionSource, private val color: Color) : Modifier.Node(), DrawModifierNode {
        private var touch = 0f
        private var focused = false

        private fun show(strength: Float) { touch = strength; invalidateDraw() }

        override fun onAttach() {
            coroutineScope.launch {
                var fading: Job? = null
                source.interactions.collect { what ->
                    when (what) {
                        is PressInteraction.Press -> { fading?.cancel(); show(1f) }
                        is PressInteraction.Release, is PressInteraction.Cancel ->
                            fading = launch { animate(1f, 0f, animationSpec = tween(280)) { now, _ -> show(now) } }
                        is FocusInteraction.Focus -> { focused = true; invalidateDraw() }
                        is FocusInteraction.Unfocus -> { focused = false; invalidateDraw() }
                    }
                }
            }
        }

        override fun ContentDrawScope.draw() {
            drawContent()
            val strength = maxOf(touch, if (focused) 0.6f else 0f) * 0.34f
            if (strength <= 0f) return
            // A little past the edge, for what has no outline of its own; one that has clips it.
            val out = 6.dp.toPx()
            drawRoundRect(
                color, Offset(-out, -out), Size(size.width + 2 * out, size.height + 2 * out),
                CornerRadius(10.dp.toPx()), alpha = strength,
            )
        }
    }
}
