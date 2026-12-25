package md.thomas.openoura.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import md.thomas.openoura.store.Prefs

/** Light, dark, or as the phone has it. */
enum class Look(val label: String) {
    PHONE("As the phone"), LIGHT("Light"), DARK("Dark");

    fun dark(phone: Boolean): Boolean = when (this) {
        PHONE -> phone
        LIGHT -> false
        DARK -> true
    }

    companion object {
        private const val KEY = "ui.look"

        var now by mutableStateOf(PHONE)
            private set

        fun load(context: Context) {
            val name = Prefs.of(context).getString(KEY, null)
            now = entries.firstOrNull { it.name == name } ?: PHONE
        }

        fun choose(context: Context, look: Look) {
            now = look
            Prefs.of(context).edit().putString(KEY, look.name).apply()
        }
    }
}
