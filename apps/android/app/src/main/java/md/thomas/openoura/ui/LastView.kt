package md.thomas.openoura.ui

import android.content.Context
import md.thomas.openoura.data.TimeWindow
import md.thomas.openoura.data.VitalKind
import md.thomas.openoura.store.Prefs

/** How each page with a chart was last looked at, so it opens that way again. */
internal object LastView {
    private const val DEBT = "view.debt-cumulative"

    fun span(context: Context, kind: VitalKind): Span {
        val name = Prefs.of(context).getString("view.span.${kind.name}", null)
        return Span.entries.firstOrNull { it.name == name && (it != Span.DAY || kind.hasDay) }
            ?: if (kind == VitalKind.ENERGY) Span.DAY else Span.MONTH
    }

    fun keepSpan(context: Context, kind: VitalKind, span: Span) =
        Prefs.of(context).edit().putString("view.span.${kind.name}", span.name).apply()

    /** Seconds across the day chart. Where it stood is not kept: it opens at the newest. */
    fun width(context: Context, kind: VitalKind): Double? =
        Prefs.of(context).getFloat("view.width.${kind.name}", 0f).toDouble().takeIf { it in TimeWindow.NARROWEST..TimeWindow.WIDEST }

    fun keepWidth(context: Context, kind: VitalKind, width: Double) =
        Prefs.of(context).edit().putFloat("view.width.${kind.name}", width.toFloat()).apply()

    fun batteryDays(context: Context): Int = Prefs.of(context).getInt("view.battery-days", 0)

    fun keepBatteryDays(context: Context, days: Int) = Prefs.of(context).edit().putInt("view.battery-days", days).apply()

    fun debtCumulative(context: Context): Boolean = Prefs.of(context).getBoolean(DEBT, true)

    fun keepDebtCumulative(context: Context, on: Boolean) = Prefs.of(context).edit().putBoolean(DEBT, on).apply()
}
