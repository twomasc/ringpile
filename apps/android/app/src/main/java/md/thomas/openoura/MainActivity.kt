package md.thomas.openoura

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.runtime.DisposableEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import md.thomas.openoura.ble.RingSync
import md.thomas.openoura.ui.AppNav
import md.thomas.openoura.ui.Look
import md.thomas.openoura.ui.OpenOuraTheme
import md.thomas.openoura.ui.SummaryViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        Look.load(this)
        setContent {
            val dark = Look.now.dark(isSystemInDarkTheme())
            // The clock and the battery sign follow the app, also when it differs from the phone.
            DisposableEffect(dark) {
                val bars = SystemBarStyle.auto(Color.TRANSPARENT, Color.TRANSPARENT) { dark }
                enableEdgeToEdge(bars, bars)
                onDispose { }
            }
            OpenOuraTheme(dark) {
                val vm: SummaryViewModel = viewModel()
                val ring: RingSync = viewModel()
                // System-bar insets are applied once inside AppNav, so every destination
                // gets them rather than only the ones that accept a modifier.
                AppNav(vm = vm, ring = ring)
            }
        }
    }
}
