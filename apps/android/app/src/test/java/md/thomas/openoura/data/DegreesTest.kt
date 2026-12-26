package md.thomas.openoura.data

import md.thomas.openoura.ui.biomarkerFigure
import md.thomas.openoura.ui.figure
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

class DegreesTest {
    @After fun back() = Degrees.use("celsius")

    @Test
    fun `a phone set to Fahrenheit sees Fahrenheit everywhere`() {
        Degrees.use("fahrenhe") // Android cuts it to eight letters
        assertEquals("°F", VitalKind.TEMP.unit)
        assertEquals(listOf(Sample(10.0, 95.0)), Signals(temp = listOf(listOf(10.0, 35.0))).of(VitalKind.TEMP))
        assertEquals(listOf(Sample(10.0, 35.0)), Signals(hr = listOf(listOf(10.0, 35.0))).of(VitalKind.HEART_RATE))
        assertEquals("0.9 °F", biomarkerFigure("TemperatureDeviation", 0.5))
        assertEquals("14.2", biomarkerFigure("AverageBreath", 14.2))
        assertEquals("95.7 °F, usually 95.0 °F", figure(ReadinessPart("temperature", 60.0, 35.4, 35.0)))
    }

    @Test
    fun `anything else is Celsius`() {
        for (unit in listOf("celsius", "kelvin", "")) {
            Degrees.use(unit)
            assertEquals("°C", VitalKind.TEMP.unit)
            assertEquals(listOf(Sample(10.0, 35.0)), Signals(temp = listOf(listOf(10.0, 35.0))).of(VitalKind.TEMP))
        }
    }
}
