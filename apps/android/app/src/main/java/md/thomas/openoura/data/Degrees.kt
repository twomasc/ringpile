package md.thomas.openoura.data

import androidx.core.text.util.LocalePreferences

/**
 * Celsius or Fahrenheit, as the phone has it: the regional preference where Android has one, or else
 * the region. Everything is kept and worked out in Celsius and turned only on its way to the screen.
 */
enum class Degrees(val unit: String, val widest: String) {
    CELSIUS("°C", "00.0"), FAHRENHEIT("°F", "100.0");

    fun of(celsius: Double): Double = if (this == FAHRENHEIT) celsius * 9 / 5 + 32 else celsius

    /** A difference, which has no zero point to move. */
    fun change(celsius: Double): Double = if (this == FAHRENHEIT) celsius * 9 / 5 else celsius

    companion object {
        var now = CELSIUS
            private set

        /** Android starts the page again when the setting changes, so once per start is enough. */
        fun load() = use(LocalePreferences.getTemperatureUnit())

        internal fun use(unit: String) {
            now = if (unit == LocalePreferences.TemperatureUnit.FAHRENHEIT) FAHRENHEIT else CELSIUS
        }
    }
}
