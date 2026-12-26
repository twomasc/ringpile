package md.thomas.openoura.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp
import md.thomas.openoura.data.Signals
import md.thomas.openoura.data.TimeWindow

// A page opens in its final shape at once. What still has to be read has a quiet block in its place,
// and comes forward when it is there: nothing jumps, and nothing blinks.

private const val FADE_MS = 240

/** From 0 to 1 once [there]. Something that is there from the start is simply there. */
@Composable
internal fun comingForward(there: Boolean): Float {
    val seen by animateFloatAsState(if (there) 1f else 0f, tween(FADE_MS), label = "coming forward")
    return seen
}

@Composable
internal fun Modifier.appears(there: Boolean): Modifier {
    val seen = comingForward(there)
    return graphicsLayer { alpha = seen }
}

/** How strongly the blocks show: slowly up and down, so that a wait looks like one. */
@Composable
internal fun breathing(): Float {
    val strength by rememberInfiniteTransition(label = "waiting").animateFloat(
        0.9f, 0.45f, infiniteRepeatable(tween(900), RepeatMode.Reverse), label = "waiting",
    )
    return strength
}

/** A block as large as [content] will be, whatever the phone's text size. */
@Composable
internal fun Placeholder(strength: Float, content: @Composable () -> Unit) {
    val color = Obs.colors.rule
    Box(
        Modifier.drawWithContent {
            drawRoundRect(color, cornerRadius = CornerRadius(4.dp.toPx()), alpha = strength.coerceIn(0f, 1f))
        }
    ) { Box(Modifier.alpha(0f)) { content() } }
}

/** The measurements read last. A page that shows some of them again opens with them, and reads on behind it. */
internal object LastRead {
    class Read(val signals: Signals, val reach: TimeWindow)

    private var summary: Any? = null
    private var read: Read? = null

    /** What was read since [summary] was worked out; anything older may have changed. */
    fun of(summary: Any?): Read? = read.takeIf { summary != null && summary === this.summary }

    fun keep(summary: Any?, signals: Signals, reach: TimeWindow) {
        if (signals.error != null) return
        this.summary = summary
        read = Read(signals, reach)
    }
}
