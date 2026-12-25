//! Every measurement in a stretch of time, for a chart that opens on a day and zooms to an hour.
//!
//! The nightly trends hold one number a night, and [`crate::hourly_hr`] one bar an hour; this
//! is the layer under both. It reads the same streams by the same rules as `build_summary`: the
//! pulse the firmware's own quality gate let through and its 5-minute averages, HRV from those
//! averages, skin temperature from the sleep stream only, and oxygen as the night card has it.
//! A measurement whose time is not known for certain is left out rather than drawn somewhere.

use std::path::Path;

use anyhow::{Context, Result};
use oura_store::storage::Store;
use serde_json::{json, Value};

use crate::ring_time::RingClock;

const KINDS: [&str; 4] = ["hr", "hrv", "temp", "spo2"];

/// `{ "hr": [[unix, bpm], …], "hrv": …, "temp": …, "spo2": …, "newest": { "hr": unix, … } }`:
/// what lies in `from_unix..=to_unix`, oldest first, and when each kind was last measured at all
/// (null if never), so a chart can open where there is something to see.
pub fn signals(db: &Path, from_unix: f64, to_unix: f64) -> Result<Value> {
    let store = Store::open_read_only(db).context("opening DB")?;
    let events = store.decoded_events().context("reading events")?;
    let clock = RingClock::from_events(&events);
    let gen3_spo2 = !events
        .iter()
        .any(|(_, tag, _, _)| oura_protocol::events::event_name(*tag) == "spo2_r_pi_event");

    let mut found: [Vec<(f64, f64)>; 4] = Default::default();
    let mut newest: [Option<f64>; 4] = [None; 4];

    for (ds, tag, jstr, captured) in &events {
        let name = oura_protocol::events::event_name(*tag);
        if !matches!(
            name,
            "green_ibi_quality_event" | "hrv_event" | "sleep_temp_event" | "spo2_r_pi_event" | "spo2_event"
        ) {
            continue;
        }
        let Ok(v) = serde_json::from_str::<Value>(jstr) else {
            continue;
        };
        let mut put = |kind: usize, sample_ds: i64, value: f64| {
            let at = clock.resolve(sample_ds, *captured);
            if !at.source.is_dated() || !at.unix.is_finite() {
                return;
            }
            newest[kind] = Some(newest[kind].map_or(at.unix, |n| n.max(at.unix)));
            if (from_unix..=to_unix).contains(&at.unix) {
                found[kind].push((at.unix, value));
            }
        };
        // One event covers seconds and its values share one time: they are one measurement.
        let middle = |key: &str, low: f64, high: f64, read: fn(f64) -> f64| {
            let mut values: Vec<f64> = v[key]
                .as_array()?
                .iter()
                .filter_map(Value::as_f64)
                .filter(|x| *x > 0.0)
                .map(read)
                .filter(|x| (low..=high).contains(x))
                .collect();
            values.sort_by(f64::total_cmp);
            (!values.is_empty()).then(|| values[values.len() / 2])
        };
        let same = |x: f64| x;
        match name {
            "green_ibi_quality_event" => {
                if let Some(bpm) = middle("hr_bpm", 30.0, 240.0, same) {
                    put(0, *ds, bpm);
                }
            }
            "hrv_event" => {
                let step = crate::hrv_step_ds(&v);
                for (kind, key, low, high) in [(0, "hr_bpm", 30.0, 240.0), (1, "rmssd_ms", 1.0, 400.0)] {
                    let Some(values) = v[key].as_array() else { continue };
                    for (at, x) in crate::packed_series(*ds, values, step) {
                        if (low..=high).contains(&x) {
                            put(kind, at, x);
                        }
                    }
                }
            }
            "sleep_temp_event" => {
                if let Some(c) = middle("temps_c", 15.0, 45.0, same) {
                    put(2, *ds, c);
                }
            }
            "spo2_r_pi_event" => {
                if let Some(pct) = middle("r", 70.0, 100.0, crate::spo2_pct) {
                    put(3, *ds, pct);
                }
            }
            "spo2_event" if gen3_spo2 => {
                if let Some(pct) = middle("spo2_percent", 70.0, 100.0, same) {
                    put(3, *ds, pct);
                }
            }
            _ => {}
        }
    }

    let mut out = json!({ "newest": {} });
    for (i, kind) in KINDS.iter().enumerate() {
        let samples = &mut found[i];
        samples.sort_by(|a, b| a.0.total_cmp(&b.0));
        // The same history drained twice, across a reset, must not count double.
        samples.dedup();
        out[*kind] = samples
            .iter()
            .map(|(at, x)| json!([at.round() as i64, (x * 100.0).round() / 100.0]))
            .collect();
        out["newest"][*kind] = json!(newest[i].map(|at| at.round() as i64));
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use oura_protocol::events::RingEvent;

    #[test]
    fn a_window_holds_what_was_measured_in_it_and_nothing_else() {
        let dir = std::env::temp_dir().join(format!("oura-signals-{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let db = dir.join("oura.db");
        let _ = std::fs::remove_file(&db);
        let now = std::time::SystemTime::now()
            .duration_since(std::time::UNIX_EPOCH)
            .unwrap()
            .as_secs() as i64;
        let anchor = now - 6 * 3600;
        {
            let store = Store::open(db.to_str().unwrap()).unwrap();
            let push = |tag: u8, name: &'static str, ds: i64, decoded: Value| {
                let event = RingEvent { tag, name, timestamp: ds as u32, body: vec![0], decoded: Some(decoded) };
                store.insert_event("S1", &event).unwrap();
            };
            push(0x42, "time_sync", 0, json!({ "unix_time": anchor }));
            // one event of three beats, one of them impossible
            push(0x80, "green_ibi_quality_event", 36_000, json!({ "hr_bpm": [60, 62, 500] }));
            // two 5-minute averages, the last at the event's own time
            push(0x5d, "hrv_event", 72_000, json!({ "interval_min": 5, "hr_bpm": [50, 52], "rmssd_ms": [40, 0] }));
        }
        let at = |seconds: i64| anchor + seconds;
        let all = signals(&db, 0.0, now as f64).unwrap();
        assert_eq!(all["hr"], json!([[at(3600), 62.0], [at(6900), 50.0], [at(7200), 52.0]]), "{all}");
        assert_eq!(all["hrv"], json!([[at(6900), 40.0]]), "no HRV is not an HRV of 0: {all}");
        assert_eq!(all["temp"], json!([]));
        assert_eq!(all["newest"]["temp"], Value::Null);

        let first = signals(&db, at(3000) as f64, at(4000) as f64).unwrap();
        assert_eq!(first["hr"], json!([[at(3600), 62.0]]));
        assert_eq!(first["newest"]["hr"], json!(at(7200)), "newest looks past the window");
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
