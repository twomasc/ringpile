package md.thomas.openoura.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import md.thomas.openoura.store.Prefs
import kotlin.math.max

/** How a night's stages are drawn. One choice for the whole app: the two turn opposite ways, and side by side they mislead. */
enum class StageLook(val label: String, val about: String) {
    LINES("Lines", "Awake is at the top and deep sleep at the bottom, as sleep researchers draw it."),
    BARS("Bars", "The deeper the sleep, the taller the bar.");

    companion object {
        private const val KEY = "ui.stages"

        var now by mutableStateOf(LINES)
            private set

        fun load(context: Context) {
            val name = Prefs.of(context).getString(KEY, null)
            now = entries.firstOrNull { it.name == name } ?: LINES
        }

        fun choose(context: Context, look: StageLook) {
            now = look
            Prefs.of(context).edit().putString(KEY, look.name).apply()
        }
    }
}

/** One stretch in one stage, as shares of the night. */
internal data class StageRun(val stage: Int, val from: Float, val to: Float)

internal fun stageRuns(stages: List<Int>): List<StageRun> {
    val out = ArrayList<StageRun>()
    var i = 0
    while (i < stages.size) {
        var j = i
        while (j < stages.size && stages[j] == stages[i]) j++
        out.add(StageRun(stages[i], i / stages.size.toFloat(), j / stages.size.toFloat()))
        i = j
    }
    return out
}

/** 0 for awake to 3 for deep. */
internal fun depth(stage: Int): Int = when (stage) { 1 -> 3; 2 -> 2; 3 -> 1; else -> 0 }

/** A night's sleep stages, the way that was chosen. */
@Composable
internal fun StageChart(stages: List<Int>, height: Dp, modifier: Modifier = Modifier) {
    val colors = Obs.colors
    val look = StageLook.now
    Canvas(modifier.fillMaxWidth().height(height)) {
        val runs = stageRuns(stages)
        // A short awakening still has to be seen.
        fun wide(r: StageRun) = max(size.width * (r.to - r.from), 1.5.dp.toPx())
        if (look == StageLook.BARS) {
            for (r in runs) {
                val tall = size.height * floatArrayOf(0.28f, 0.48f, 0.72f, 1f)[depth(r.stage)]
                drawRect(colors.stage(r.stage), Offset(size.width * r.from, size.height - tall), Size(wide(r), tall))
            }
            return@Canvas
        }
        // Thinner in a small chart, or the four levels run together.
        val thick = minOf(7.dp.toPx(), size.height / 7)
        fun y(depth: Int) = thick / 2 + depth / 3f * (size.height - thick)
        for (d in 0..3) drawLine(colors.rule.copy(alpha = 0.25f), Offset(0f, y(d)), Offset(size.width, y(d)), 0.5.dp.toPx())
        runs.zipWithNext { a, b ->
            drawLine(colors.rule.copy(alpha = 0.6f), Offset(size.width * b.from, y(depth(a.stage))), Offset(size.width * b.from, y(depth(b.stage))), 0.8.dp.toPx())
        }
        for (r in runs) {
            val x = size.width * r.from
            drawLine(colors.stage(r.stage), Offset(x, y(depth(r.stage))), Offset(x + wide(r), y(depth(r.stage))), thick)
        }
    }
}
