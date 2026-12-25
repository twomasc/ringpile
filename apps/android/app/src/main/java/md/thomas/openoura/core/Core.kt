package md.thomas.openoura.core

import android.content.Context
import md.thomas.openoura.data.Signals
import md.thomas.openoura.data.Summary
import md.thomas.openoura.data.SummaryJson
import md.thomas.openoura.store.DB
import md.thomas.openoura.store.ZoneLog
import uniffi.oura_core.quickSummaryJson
import uniffi.oura_core.phoneSummaryJson
import uniffi.oura_core.signalsJson

/**
 * The shared Rust brain, as seen from Android. `summary_json` is the SAME
 * `oura_summary::build_summary()` the web dashboard and the iOS app render — see
 * docs/clients.md. Port of apps/ios/OuraApp/Core.swift.
 */
object Core {

    /**
     * Fast, model-free summary (vitals, activity ridges, device) straight from the
     * shared-core JSON — safe to compute on a background dispatcher and show at once.
     */
    fun base(context: Context): Summary {
        val path = DB.readPath(context) // synced DB if present, else the seed
        val json = try {
            phoneSummaryJson(path, ZoneLog.changes(context))
        } catch (e: Throwable) {
            return Summary(error = "core call failed: ${e.message ?: e.toString()}")
        }
        return decode(json)
    }

    /** Every measurement between two moments: what the zooming charts are drawn from. */
    fun signals(context: Context, from: Double, to: Double): Signals = try {
        SummaryJson.decodeFromString(Signals.serializer(), signalsJson(DB.readPath(context), from, to))
    } catch (e: Throwable) {
        Signals(error = e.message ?: e.toString())
    }

    /** `{serials, device, event_counts, decoded_events}` — used by the diagnostics panel. */
    fun quick(context: Context): String = try {
        quickSummaryJson(DB.readPath(context))
    } catch (e: Throwable) {
        """{"error":"${e.message ?: e.toString()}"}"""
    }

    internal fun decode(json: String): Summary = try {
        SummaryJson.decodeFromString(Summary.serializer(), json)
    } catch (e: Exception) {
        Summary(error = "decode failed: ${e.message ?: e.toString()}")
    }
}
