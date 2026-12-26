package md.thomas.openoura.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** The app says how it works the numbers out. This is what keeps that true when the core changes. */
class HowTest {
    private val core = generateSequence(File("").absoluteFile) { it.parentFile }
        .map { File(it, "crates/oura-summary/src") }.first { it.isDirectory }

    /** [says] stands in the text, and [code] is what makes it so. */
    private fun holds(how: How, says: String, file: String, code: String) {
        assertTrue("${how.title} no longer says: $says", (how.steps + how.limits + how.what).any { says in it })
        assertTrue("$file no longer has `$code`, so the page about ${how.title} is wrong", code in File(core, file).readText())
    }

    @Test
    fun `the figures are the ones the core uses`() {
        holds(How.ENERGY, "half a point a quarter", "energy.rs", "const AWAKE: f64 = 0.5;")
        holds(How.ENERGY, "costs 25 points", "energy.rs", "const USUAL_MOVEMENT: f64 = 25.0;")
        holds(How.ENERGY, "up to 1.5 points", "energy.rs", ".min(1.5)")
        holds(How.ENERGY, "up to 1 point back", "energy.rs", ".min(1.0)")
        holds(How.ENERGY, "gives 2 points", "energy.rs", "const NAP: f64 = 2.0;")
        holds(How.ENERGY, "never goes under 5", "energy.rs", "const FLOOR: f64 = 5.0;")
        holds(How.ENERGY, "last 30 days", "energy.rs", "const USUAL_DAYS: usize = 30;")
        holds(How.ENERGY, "at least 7 days", "energy.rs", "const LEAST_DAYS: usize = 7;")

        for ((says, key, weight) in listOf(
            Triple("HRV 30%", "hrv", "0.30"), Triple("lowest pulse 20%", "pulse", "0.20"), Triple("sleep last night 20%", "sleep", "0.20"),
            Triple("sleep debt 15%", "debt", "0.15"), Triple("skin temperature 10%", "temperature", "0.10"), Triple("activity 5%", "load", "0.05"),
        )) holds(How.READINESS, says, "readiness.rs", "add(\"$key\", $weight,")
        holds(How.READINESS, "last 30 nights", "readiness.rs", "const USUAL_NIGHTS: usize = 30;")
        holds(How.READINESS, "at least 7 nights", "readiness.rs", "LEAST_NIGHTS: usize = 7;")
        holds(How.READINESS, "85 is an ordinary", "readiness.rs", "(0.0, 85.0)")

        holds(How.SLEEP_DEBT, "last 14 days", "lib.rs", "const SLEEP_DEBT_DAYS: i64 = 14;")
        holds(How.SLEEP_DEBT, "last 90 days", "lib.rs", "const SLEEP_NEED_WINDOW_DAYS: i64 = 90;")
        holds(How.SLEEP_DEBT, "Until there are 14 days it is 8 hours", "lib.rs", "const SLEEP_NEED_MIN_VALID_DAYS: usize = 14;")
        holds(How.SLEEP_DEBT, "it is 8 hours", "lib.rs", "const SLEEP_NEED_DEFAULT_H: f64 = 8.0;")
        holds(How.SLEEP_DEBT, "between 7 and 9 hours", "lib.rs", "const SLEEP_NEED_FLOOR_S: f64 = 7.0 * 3600.0;")

        holds(How.SLEEP, "at least an hour of sleep signals", "lib.rs", "const MIN_DERIVED_BED_DS: i64 = 60 * 60 * 10;")
        holds(How.SLEEP, "less than an hour apart", "lib.rs", "const MAX_BED_BREAK_DS: i64 = 60 * 60 * 10;")
        holds(How.OXYGEN, "between 85 and 100", "lib.rs", ".clamp(85.0, 100.0)")

        holds(How.ACTIVITY, "105 for a minute", "lib.rs", "105.0")
        holds(How.ACTIVITY, "150 for a minute", "lib.rs", "150.0")
        holds(How.ACTIVITY, "ten such active minutes", "spells.rs", "const LEAST_ACTIVE: i64 = 10;")
        holds(How.ACTIVITY, "up to two minutes", "spells.rs", "const MOST_PAUSE: i64 = 2;")

        holds(How.BATTERY, "rises by at least 3", "battery.rs", "const RISE: i64 = 3;")
        holds(How.BATTERY, "under 5 is a top-up", "battery.rs", "const LEAST_CHARGE: i64 = 5;")
        holds(How.BATTERY, "at least 12 hours", "battery.rs", "const LEAST_RUN_S: f64 = 12.0 * 3600.0;")
        holds(How.BATTERY, "and 4 percent", "battery.rs", "const LEAST_DROP: i64 = 4;")
        holds(How.BATTERY, "last 90 days", "battery.rs", "const USUAL_DAYS: f64 = 90.0;")
        holds(How.BATTERY, "less than 30 minutes apart", "battery.rs", "const LONGEST_PAUSE_S: f64 = 30.0 * 60.0;")

        holds(How.SYMPTOMS, "at least 2 swings", "symptoms.rs", "const DEVIATION_Z: f64 = 2.0;")
        holds(How.SYMPTOMS, "at least 3 swings", "symptoms.rs", "const STRONG_Z: f64 = 3.0;")
        holds(How.SYMPTOMS, "at least 7 nights", "symptoms.rs", "MIN_BASELINE_NIGHTS: usize = 7;")
        holds(How.SYMPTOMS, "Three make a large one", "symptoms.rs", "flags >= 3 || (flags >= 2 && strong >= 1)")
    }

    @Test
    fun `the sleep score's parts are the core's and add up`() {
        val code = File(core, "sleep_score.rs").readText()
        val weights = Regex("""key: "(\w+)",[\s\S]*?weight: (0\.\d+)""").findAll(code).associate { it.groupValues[1] to it.groupValues[2].toDouble() }
        val said = mapOf(
            "duration" to "Time asleep counts 30%", "efficiency" to "Efficiency counts 20%", "waso" to "Time awake in the night counts 15%",
            "onset_latency" to "Time to fall asleep counts 10%", "architecture" to "Deep and REM sleep count 10%",
            "physiology" to "earlier nights count 10%", "awakenings" to "awakenings 5%",
        )
        assertTrue("the core scores $weights", weights.keys == said.keys)
        for ((key, says) in said) {
            assertTrue(says, How.SLEEP_SCORE.steps.any { says in it })
            assertTrue("$key weighs ${weights[key]}", says.endsWith("${(weights.getValue(key) * 100).toInt()}%"))
        }
        assertTrue(Math.abs(weights.values.sum() - 1) < 1e-9)
    }

    @Test
    fun `every chart leads to its own page, and all of them can be read`() {
        assertTrue(VitalKind.entries.map(How::of).toSet().size == VitalKind.entries.size)
        for (how in How.entries) {
            assertTrue(how.title, how.steps.isNotEmpty() && how.limits.isNotEmpty())
            for (text in how.steps + how.limits + how.sources + how.what) assertFalse(text, text.any { it == '\u2014' || it == '\u2013' })
        }
    }
}
