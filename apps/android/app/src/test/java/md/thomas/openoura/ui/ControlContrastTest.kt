package md.thomas.openoura.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertTrue
import org.junit.Test

/** WCAG 2.2: 3:1 for the outline of a control (1.4.11), 4.5:1 for text (1.4.3). */
class ControlContrastTest {
    private fun contrast(a: Color, b: Color): Float {
        val (hi, lo) = listOf(a.luminance(), b.luminance()).sortedDescending()
        return (hi + 0.05f) / (lo + 0.05f)
    }

    @Test
    fun `controls can be seen and read in light and dark`() {
        for ((name, c) in listOf("light" to LightColors, "dark" to DarkColors)) {
            fun atLeast(least: Float, what: String, a: Color, b: Color) =
                contrast(a, b).let { assertTrue("$name $what: $it", it >= least) }
            atLeast(3f, "outline on paper", c.edge, c.paper)
            atLeast(3f, "outline on a button", c.edge, c.raised)
            atLeast(3f, "outline on a field", c.edge, c.field)
            atLeast(3f, "a switch that is on", c.good, c.paper)
            for ((what, ground) in listOf("paper" to c.paper, "button" to c.raised, "field" to c.field)) {
                atLeast(4.5f, "ink on $what", c.ink, ground)
                atLeast(4.5f, "ink2 on $what", c.ink2, ground)
                atLeast(4.5f, "muted on $what", c.muted, ground)
            }
            for ((what, color) in listOf("good" to c.good, "bad" to c.bad, "alert" to c.alert)) atLeast(4.5f, "$what as text", color, c.paper)
            atLeast(4.5f, "a dangerous button", c.alert, c.raised)
            atLeast(4.5f, "a disabled button", c.ink2, c.rule)
            atLeast(4.5f, "the chosen of several", c.paper, c.ink)
        }
    }
}
