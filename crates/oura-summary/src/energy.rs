//! What is left of the day, 0 to 100, a quarter of an hour at a time.
//!
//! A day starts at the morning's [`crate::readiness`]. Being awake costs a little all the time,
//! moving costs by how much it is of the wearer's own usual day, and sitting still with a pulse
//! above one's own quiet pulse costs too. Sitting still with it well below gives a little back,
//! and a nap gives more.
//!
//! The shape (down through a day, up with sleep, faster with load) is common to the scores of
//! this kind; the amounts are judgement, not findings, and nobody else's score is copied. Where
//! the ring sent nothing, only being awake is counted and the time is reported as blind. The day
//! ends at the newest reading: nothing is guessed up to now.

use std::collections::BTreeMap;

use serde_json::{json, Value};

const STEP_S: i64 = 900;
/// Without a night after it, a day is not followed further than this.
const LONGEST_DAY_S: i64 = 20 * 3600;
/// A main sleep that starts later than this belongs to another day: a night is missing between.
const NEXT_NIGHT_S: i64 = 26 * 3600;
const USUAL_DAYS: usize = 30;
const LEAST_DAYS: usize = 7;

/// Points: a quarter awake, a usual day's movement in all, a quarter asleep in the daytime.
const AWAKE: f64 = 0.5;
const USUAL_MOVEMENT: f64 = 25.0;
const NAP: f64 = 2.0;
/// It never says that nothing at all is left.
const FLOOR: f64 = 5.0;

/// Up to this MET a minute is sitting, standing or pottering, and costs no more than being awake.
const STILL_MET: f64 = 1.5;
/// MET-minutes above [`STILL_MET`]: a usual day before there is a personal one, and the limits a
/// personal one is held to, so that one walk in a sedentary month does not empty the day.
const USUAL_LOAD: f64 = 300.0;
const LOAD_LIMITS: (f64, f64) = (200.0, 900.0);
/// A pulse swings by at least this much for everybody.
const LEAST_SWING: f64 = 3.0;

/// One day to follow, from waking up.
#[derive(Clone, Copy, Debug)]
pub struct Day {
    /// Days since 1970 on the wearer's calendar, as [`crate::readiness::Morning::day`].
    pub day: i64,
    pub woke: i64,
    /// When the sleep it woke from began.
    pub slept_from: i64,
    /// The next main sleep, whichever day it comes.
    pub next_bed: Option<i64>,
    pub readiness: Option<f64>,
}

/// What the ring sent, by unix time.
#[derive(Default)]
pub struct Readings {
    /// Unix minute (seconds / 60) to MET.
    pub met: BTreeMap<i64, f64>,
    /// Unix second and bpm, day and night, in any order.
    pub pulse: Vec<(f64, f64)>,
    /// Sleeps that are not the main one, from and to.
    pub naps: Vec<(i64, i64)>,
}

#[derive(Default, Clone)]
struct Quarter {
    seen: bool,
    load: f64,
    /// Minutes at rest were seen for this quarter and the one before.
    still: bool,
    moving: bool,
    pulse: Option<f64>,
    nap: bool,
}

/// What a day teaches about the wearer's usual one.
struct Lesson {
    load: f64,
    quiet_pulse: Vec<f64>,
}

fn median(mut v: Vec<f64>) -> f64 {
    v.sort_by(f64::total_cmp);
    let mid = v.len() / 2;
    if v.len() % 2 == 0 { (v[mid - 1] + v[mid]) / 2.0 } else { v[mid] }
}

fn quarters(day: &Day, r: &Readings, pulse: &[(f64, f64)]) -> (Vec<Quarter>, bool) {
    let night = day.next_bed.filter(|bed| *bed > day.woke && bed - day.woke <= NEXT_NIGHT_S);
    let limit = night.unwrap_or(day.woke + LONGEST_DAY_S).min(day.next_bed.unwrap_or(i64::MAX)).max(day.woke);
    let from = pulse.partition_point(|p| p.0 < day.woke as f64);
    let to = pulse.partition_point(|p| p.0 < limit as f64);
    let pulse = &pulse[from..to.max(from)];
    let first_minute = day.woke.div_euclid(60);
    let last_minute = limit.div_euclid(60);
    let met = || r.met.range(first_minute..last_minute.max(first_minute));
    let end = match night {
        Some(bed) => bed,
        // The day is still going, or the ring was off: as far as it has told.
        None => met()
            .next_back()
            .map_or(day.woke, |(m, _)| (m + 1) * 60)
            .max(pulse.last().map_or(day.woke, |p| p.0 as i64))
            .min(limit),
    };
    let n = ((end - day.woke) / STEP_S) as usize;
    let mut out = vec![Quarter::default(); n];
    let mut minutes = vec![(0u32, 0.0f64); n];
    for (&m, &v) in met() {
        // The first minute may have begun just before waking up.
        let i = ((m * 60 - day.woke).max(0) / STEP_S) as usize;
        if let Some(q) = out.get_mut(i) {
            q.seen = true;
            q.load += (v - STILL_MET).max(0.0);
            minutes[i].0 += 1;
            minutes[i].1 += v;
        }
    }
    let mut beats: Vec<Vec<f64>> = vec![Vec::new(); n];
    for &(at, bpm) in pulse {
        let i = ((at - day.woke as f64) / STEP_S as f64) as usize;
        if let Some(b) = beats.get_mut(i) {
            b.push(bpm);
        }
    }
    for (i, b) in beats.into_iter().enumerate() {
        out[i].seen |= !b.is_empty();
        out[i].pulse = (!b.is_empty()).then(|| median(b));
        let resting = |j: usize| minutes[j].0 > 0 && minutes[j].1 / (minutes[j].0 as f64) < STILL_MET;
        out[i].moving = minutes[i].0 > 0 && !resting(i);
        out[i].still = resting(i) && i > 0 && resting(i - 1);
        let middle = day.woke + i as i64 * STEP_S + STEP_S / 2;
        out[i].nap = r.naps.iter().any(|(a, b)| (*a..*b).contains(&middle));
    }
    (out, night.is_some())
}

/// `days` oldest first. Days without a readiness are left out of the answer but still teach what
/// is usual; what is usual is only ever learned from the days before.
pub fn energy(days: &[Day], mut readings: Readings) -> Vec<(i64, Value)> {
    readings.pulse.sort_by(|a, b| a.0.total_cmp(&b.0));
    let pulse = std::mem::take(&mut readings.pulse);
    let mut lessons: Vec<Lesson> = Vec::new();
    let mut out = Vec::new();
    for day in days {
        let (quarters, whole) = quarters(day, &readings, &pulse);
        if let Some(start) = day.readiness {
            out.push((day.day, follow(day, start, &quarters, whole, &lessons)));
        }
        let seen = quarters.iter().filter(|q| q.seen).count();
        // Ten hours of it, or it says little about a day.
        if seen >= 40 {
            lessons.push(Lesson {
                load: quarters.iter().map(|q| q.load).sum(),
                quiet_pulse: quarters.iter().filter(|q| q.still && !q.nap).filter_map(|q| q.pulse).collect(),
            });
        }
    }
    out
}

fn follow(day: &Day, start: f64, quarters: &[Quarter], whole: bool, lessons: &[Lesson]) -> Value {
    let recent = &lessons[lessons.len().saturating_sub(USUAL_DAYS)..];
    let load = if recent.len() >= LEAST_DAYS { median(recent.iter().map(|l| l.load).collect()) } else { USUAL_LOAD }
        .clamp(LOAD_LIMITS.0, LOAD_LIMITS.1);
    let quiet = {
        let days = recent.iter().filter(|l| !l.quiet_pulse.is_empty()).count();
        let all: Vec<f64> = recent.iter().flat_map(|l| l.quiet_pulse.iter().copied()).collect();
        (days >= LEAST_DAYS).then(|| {
            let mid = median(all.clone());
            (mid, (median(all.iter().map(|x| (x - mid).abs()).collect()) * 1.4826).max(LEAST_SWING))
        })
    };

    let mut level = start.clamp(FLOOR, 100.0);
    let from = level;
    let mut levels = vec![level.round()];
    let mut kinds = String::with_capacity(quarters.len());
    let mut heights = Vec::with_capacity(quarters.len());
    let (mut awake, mut movement, mut pulse, mut rest) = (0.0, 0.0, 0.0, 0.0);
    for q in quarters {
        let (mut a, mut m, mut p, mut r) = (0.0, 0.0, 0.0, 0.0);
        let off = quiet.zip(q.pulse).filter(|_| q.still && !q.nap).map(|((mid, swing), bpm)| (bpm - mid) / swing);
        let (kind, height) = match off {
            _ if q.nap => ('n', 0.0),
            _ if !q.seen => ('-', 0.0),
            // A run is about 7.5 above rest, minute for minute.
            _ if q.moving => ('m', q.load / 15.0 / 7.5 * 100.0),
            Some(off) => (if off > 1.0 { 'h' } else if off < -1.0 { 'c' } else { 'o' }, 40.0 + 20.0 * off),
            None => ('u', 0.0),
        };
        kinds.push(kind);
        heights.push(if "mhco".contains(kind) { height.clamp(5.0, 100.0).round() } else { 0.0 });
        if q.nap {
            r = NAP;
        } else {
            a = AWAKE;
            m = q.load / load * USUAL_MOVEMENT;
            if let Some(off) = off {
                if off > 1.0 {
                    p = (0.4 + 0.4 * (off - 1.0)).min(1.5);
                } else if off < -1.0 {
                    r = (0.4 + 0.6 * (-off - 1.0)).min(1.0);
                }
            }
        }
        // At either end only what there was room for is counted, so the parts add up.
        let cost = a + m + p;
        let share = if cost > 0.0 { ((level + r - FLOOR) / cost).clamp(0.0, 1.0) } else { 1.0 };
        let given = r.min(100.0 - level + cost * share);
        level = level + given - cost * share;
        awake += a * share;
        movement += m * share;
        pulse += p * share;
        rest += given;
        levels.push(level.round());
    }
    let round1 = |x: f64| (x * 10.0).round() / 10.0;
    let blind = quarters.iter().filter(|q| !q.seen).count();
    json!({
        "slept_from_unix": day.slept_from,
        "woke_unix": day.woke,
        "end_unix": day.woke + quarters.len() as i64 * STEP_S,
        "start": from.round(),
        "now": level.round(),
        // One at waking up, then one every quarter of an hour.
        "levels": levels,
        // What each quarter was, a letter apiece: `m` moving, `h` still with a high pulse, `c` with a
        // calm one, `o` with an ordinary one, `n` a nap, `u` seen but not to be judged, `-` not seen.
        "kinds": kinds,
        // How hard (`m`) or how high the pulse was (`h`, `c`, `o`; 40 is usual), 0 to 100.
        "heights": heights,
        "awake": round1(awake),
        "movement": round1(movement),
        "pulse": round1(pulse),
        "rest": round1(rest),
        "blind_min": blind * 15,
        // Followed all the way to the next night, with the ring on for most of it.
        "whole": whole && !quarters.is_empty() && blind * 3 <= quarters.len(),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const WOKE: i64 = 1_000_000 * 60;
    const DAY: i64 = 86_400;

    /// `n` days of 16 hours at a desk (pulse 65, give or take 2) with an hour's brisk walk at noon.
    fn usual(n: i64) -> (Vec<Day>, Readings) {
        let days = (0..n)
            .map(|i| Day { day: i, woke: WOKE + i * DAY, slept_from: WOKE + i * DAY - 8 * 3600, next_bed: Some(WOKE + i * DAY + 16 * 3600), readiness: Some(85.0) })
            .collect();
        let mut r = Readings::default();
        for i in 0..n {
            for m in 0..960 {
                r.met.insert((WOKE + i * DAY) / 60 + m, if (300..360).contains(&m) { 4.0 } else { 1.2 });
                if m % 5 == 0 {
                    r.pulse.push(((WOKE + i * DAY + m * 60) as f64, 65.0 + [-2.0, 0.0, 2.0][(m / 15 % 3) as usize]));
                }
            }
        }
        (days, r)
    }
    fn change(r: &mut Readings, day: i64, minutes: std::ops::Range<i64>, met: Option<f64>, bpm: f64) {
        let base = WOKE + day * DAY;
        for m in minutes.clone() {
            if let Some(met) = met {
                r.met.insert(base / 60 + m, met);
            }
        }
        for p in r.pulse.iter_mut() {
            if (base + minutes.start * 60..base + minutes.end * 60).contains(&(p.0 as i64)) {
                p.1 = bpm;
            }
        }
    }
    fn last(days: &[Day], r: Readings) -> Value {
        energy(days, r).pop().unwrap().1
    }
    fn n(v: &Value, key: &str) -> f64 {
        v[key].as_f64().unwrap()
    }

    #[test]
    fn a_usual_day_goes_from_ready_to_ready_for_bed() {
        let (days, r) = usual(20);
        let e = last(&days, r);
        assert_eq!(n(&e, "start"), 85.0);
        assert_eq!(e["levels"].as_array().unwrap().len(), 65);
        assert!((20.0..=45.0).contains(&n(&e, "now")), "{e}");
        assert_eq!(e["whole"], true);
        assert_eq!(n(&e, "pulse"), 0.0);
        assert!((n(&e, "start") - n(&e, "awake") - n(&e, "movement") + n(&e, "rest") - n(&e, "now")).abs() < 1.0);
    }

    #[test]
    fn exercise_and_a_raised_pulse_cost_and_rest_gives_back() {
        let (days, r) = usual(20);
        let plain = n(&last(&days, r), "now");
        let with = |minutes, met, bpm| {
            let (days, mut r) = usual(20);
            change(&mut r, 19, minutes, met, bpm);
            last(&days, r)
        };
        let run = with(600..640, Some(9.0), 150.0);
        assert!(n(&run, "now") < plain - 15.0, "{run}");
        let tense = with(600..780, None, 85.0);
        assert!(n(&tense, "pulse") > 5.0 && n(&tense, "now") < plain - 5.0, "{tense}");
        // A pulse raised by moving is the movement's, not counted twice.
        assert_eq!(n(&with(300..360, None, 120.0), "pulse"), 0.0);
        let calm = with(600..780, None, 55.0);
        assert!(n(&calm, "rest") > 3.0 && n(&calm, "now") > plain, "{calm}");
        let (days, mut r) = usual(20);
        r.naps.push((WOKE + 19 * DAY + 600 * 60, WOKE + 19 * DAY + 690 * 60));
        assert_eq!(n(&last(&days, r), "rest"), 12.0);
    }

    #[test]
    fn every_quarter_says_what_it_was() {
        let (days, mut r) = usual(20);
        change(&mut r, 19, 600..660, None, 85.0);
        change(&mut r, 19, 660..720, None, 55.0);
        let start = WOKE + 19 * DAY;
        r.naps.push((start + 720 * 60, start + 750 * 60));
        let off = start / 60 + 900..start / 60 + 960;
        r.met.retain(|m, _| !off.contains(m));
        r.pulse.retain(|p| !off.contains(&((p.0 as i64) / 60)));
        let e = last(&days, r);
        let kinds = e["kinds"].as_str().unwrap();
        assert_eq!((kinds.len(), e["heights"].as_array().unwrap().len()), (64, 64));
        // The first quarter, and the first after a walk, are too early to judge.
        assert_eq!(kinds, format!("u{}mmmmu{}hhhhccccnn{}----", "o".repeat(19), "o".repeat(15), "o".repeat(10)));
        assert_eq!(e["heights"][20], 33.0);
        assert!(e["heights"][40].as_f64().unwrap() > 80.0 && e["heights"][44].as_f64().unwrap() < 20.0);
    }

    #[test]
    fn it_stops_at_the_newest_reading_and_says_what_it_did_not_see() {
        let (mut days, mut r) = usual(20);
        days[19].next_bed = None;
        let start = WOKE + 19 * DAY;
        r.met.retain(|m, _| *m < start / 60 + 301);
        r.pulse.retain(|p| p.0 < (start + 300 * 60) as f64);
        let e = last(&days, r);
        assert_eq!(e["end_unix"].as_i64().unwrap(), start + 300 * 60);
        assert_eq!((n(&e, "blind_min"), e["whole"].as_bool().unwrap()), (0.0, false));

        let (days, mut r) = usual(20);
        let off = start / 60 + 120..start / 60 + 600;
        r.met.retain(|m, _| !off.contains(m));
        r.pulse.retain(|p| !off.contains(&((p.0 as i64) / 60)));
        let e = last(&days, r);
        assert_eq!((n(&e, "blind_min"), e["whole"].as_bool().unwrap()), (480.0, false));
    }

    #[test]
    fn a_missing_night_does_not_make_a_day_of_forty_hours() {
        let (mut days, r) = usual(20);
        days.remove(18);
        let before = energy(&days, r).remove(17).1;
        assert_eq!(before["end_unix"].as_i64().unwrap() - before["woke_unix"].as_i64().unwrap(), 16 * 3600);
        let (mut days, r) = usual(20);
        days.remove(18);
        days[17].next_bed = Some(WOKE + 18 * DAY + 16 * 3600);
        let e = &energy(&days, r)[17].1;
        assert!(e["end_unix"].as_i64().unwrap() - WOKE - 17 * DAY <= LONGEST_DAY_S);
        assert_eq!(e["whole"], false);
    }

    #[test]
    fn it_stays_between_the_ends_and_the_parts_still_add_up() {
        let (days, mut r) = usual(20);
        change(&mut r, 19, 100..500, Some(10.0), 150.0);
        let e = last(&days, r);
        assert_eq!(n(&e, "now"), FLOOR);
        let left = n(&e, "start") - n(&e, "awake") - n(&e, "movement") - n(&e, "pulse") + n(&e, "rest");
        assert!((left - FLOOR).abs() < 0.5, "{e}");
        assert!(energy(&[Day { readiness: None, ..days[0] }], Readings::default()).is_empty());
        let nothing = energy(&days[..1], Readings::default()).remove(0).1;
        assert_eq!((n(&nothing, "now"), n(&nothing, "blind_min")), (53.0, 960.0));
    }

    #[test]
    fn the_first_days_do_not_judge_the_pulse() {
        let (days, mut r) = usual(3);
        change(&mut r, 2, 600..780, None, 95.0);
        assert_eq!(n(&last(&days, r), "pulse"), 0.0);
    }
}
