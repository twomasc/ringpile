//! How ready the body looks this morning, 0 to 100.
//!
//! This is not Oura's readiness score and does not try to match it. It is a recipe of this
//! project's own, short enough to read: the night's HRV, lowest pulse and skin temperature against
//! the wearer's own recent nights, how much was slept against what is needed, the sleep owed from
//! two weeks, and whether yesterday was much harder than usual.
//!
//! The directions are what the literature agrees on (HRV down, resting pulse up, temperature away
//! from normal, short sleep and unusual load all go with poorer recovery). The curves and weights
//! are judgement, not findings. So the parts are always given beside the number, and a part
//! without data drops out instead of counting as bad.

use serde_json::{json, Value};

/// Nights a personal normal is made of, and the fewest that will do.
const USUAL_NIGHTS: usize = 30;
pub const LEAST_NIGHTS: usize = 7;

/// One main sleep, by the morning it ended.
#[derive(Clone, Copy, Debug, Default)]
pub struct Morning {
    /// Days since 1970 on the wearer's calendar.
    pub day: i64,
    pub hrv_ms: Option<f64>,
    pub lowest_hr: Option<f64>,
    pub skin_temp: Option<f64>,
    /// All sleep that belongs to this morning, and what was needed.
    pub asleep_min: Option<f64>,
    pub need_min: f64,
    pub debt_min: Option<f64>,
    /// Minutes at moderate effort or more on the day before.
    pub active_min: Option<f64>,
}

struct Part {
    key: &'static str,
    score: f64,
    weight: f64,
    value: f64,
    usual: Option<f64>,
}

fn median(mut v: Vec<f64>) -> f64 {
    v.sort_by(f64::total_cmp);
    let mid = v.len() / 2;
    if v.len() % 2 == 0 { (v[mid - 1] + v[mid]) / 2.0 } else { v[mid] }
}

/// The wearer's normal and how much it swings, by median and MAD so that one bad night does not
/// move it. `least` keeps a very steady wearer from being marked down for nothing.
fn usual(before: &[Morning], least: impl Fn(f64) -> f64, of: impl Fn(&Morning) -> Option<f64>) -> Option<(f64, f64)> {
    let v: Vec<f64> = before.iter().rev().filter_map(of).take(USUAL_NIGHTS).collect();
    if v.len() < LEAST_NIGHTS {
        return None;
    }
    let mid = median(v.clone());
    let swing = median(v.iter().map(|x| (x - mid).abs()).collect()) * 1.4826;
    Some((mid, swing.max(least(mid))))
}

/// Straight lines between `(input, score)` points, flat outside them.
fn curve(x: f64, points: &[(f64, f64)]) -> f64 {
    let (first, last) = (points[0], points[points.len() - 1]);
    if x <= first.0 {
        return first.1;
    }
    points
        .windows(2)
        .find(|w| x <= w[1].0)
        .map(|w| w[0].1 + (x - w[0].0) / (w[1].0 - w[0].0) * (w[1].1 - w[0].1))
        .unwrap_or(last.1)
}

/// `before`: the mornings that came earlier, oldest first. `None` until there are
/// [`LEAST_NIGHTS`] of them with an HRV or a pulse: without either it would be a sleep score.
pub fn readiness(today: &Morning, before: &[Morning]) -> Option<Value> {
    // 85 is an ordinary morning; the last stretch is for one better than that.
    const GOOD_UP: [(f64, f64); 5] = [(-3.0, 15.0), (-2.0, 40.0), (-1.0, 68.0), (0.0, 85.0), (1.0, 100.0)];
    let mut parts = Vec::new();
    let mut add = |key, weight, value, usual, score| parts.push(Part { key, score, weight, value, usual });

    if let (Some(x), Some((mid, swing))) = (today.hrv_ms, usual(before, |m| m * 0.06, |m| m.hrv_ms)) {
        add("hrv", 0.30, x, Some(mid), curve((x - mid) / swing, &GOOD_UP));
    }
    if let (Some(x), Some((mid, swing))) = (today.lowest_hr, usual(before, |_| 1.5, |m| m.lowest_hr)) {
        add("pulse", 0.20, x, Some(mid), curve((mid - x) / swing, &GOOD_UP));
    }
    if parts.is_empty() {
        return None;
    }
    let mut add = |key, weight, value, usual, score| parts.push(Part { key, score, weight, value, usual });
    if let Some(x) = today.asleep_min.filter(|_| today.need_min > 0.0) {
        let share = x / today.need_min;
        add("sleep", 0.20, x, Some(today.need_min), curve(share, &[(0.4, 10.0), (0.7, 55.0), (0.85, 80.0), (1.0, 100.0)]));
    }
    if let Some(x) = today.debt_min {
        add("debt", 0.15, x, None, curve(x, &[(0.0, 100.0), (180.0, 80.0), (360.0, 60.0), (540.0, 40.0), (900.0, 15.0)]));
    }
    if let (Some(x), Some((mid, swing))) = (today.skin_temp, usual(before, |_| 0.15, |m| m.skin_temp)) {
        let off = ((x - mid) / swing).abs();
        add("temperature", 0.10, x, Some(mid), curve(off, &[(0.0, 100.0), (1.0, 92.0), (2.0, 65.0), (3.0, 35.0), (4.0, 15.0)]));
    }
    if let (Some(x), Some((mid, swing))) = (today.active_min, usual(before, |_| 20.0, |m| m.active_min)) {
        // A quiet day is not a fault.
        add("load", 0.05, x, Some(mid), curve((x - mid) / swing, &[(1.0, 100.0), (2.0, 75.0), (4.0, 40.0)]));
    }

    let weight: f64 = parts.iter().map(|p| p.weight).sum();
    let score = parts.iter().map(|p| p.score * p.weight).sum::<f64>() / weight;
    Some(json!({
        "score": score.round(),
        "parts": parts.iter().map(|p| json!({
            "key": p.key,
            "score": p.score.round(),
            "value": (p.value * 10.0).round() / 10.0,
            "usual": p.usual.map(|u| (u * 10.0).round() / 10.0),
        })).collect::<Vec<_>>(),
    }))
}

#[cfg(test)]
mod tests {
    use super::*;

    fn ordinary(day: i64) -> Morning {
        let wobble = [0.0, 3.0, -2.0, 1.0, -3.0, 2.0, -1.0][day as usize % 7];
        Morning {
            day,
            hrv_ms: Some(50.0 + wobble),
            lowest_hr: Some(50.0 - wobble / 3.0),
            skin_temp: Some(35.0 + wobble / 30.0),
            asleep_min: Some(450.0),
            need_min: 450.0,
            debt_min: Some(0.0),
            active_min: Some(60.0 + wobble),
        }
    }
    fn weeks(n: i64) -> Vec<Morning> {
        (0..n).map(ordinary).collect()
    }
    fn score(m: &Morning) -> f64 {
        readiness(m, &weeks(28)).unwrap()["score"].as_f64().unwrap()
    }

    #[test]
    fn it_waits_for_a_week_of_nights() {
        assert!(readiness(&ordinary(6), &weeks(6)).is_none());
        assert!(readiness(&ordinary(7), &weeks(7)).is_some());
        let sleep_only = Morning { hrv_ms: None, lowest_hr: None, ..ordinary(28) };
        assert!(readiness(&sleep_only, &weeks(28)).is_none());
    }

    #[test]
    fn an_ordinary_morning_is_good_and_a_rough_one_is_not() {
        let fine = score(&ordinary(28));
        assert!((85.0..=95.0).contains(&fine), "{fine}");
        let rough = score(&Morning {
            hrv_ms: Some(36.0), lowest_hr: Some(57.0), skin_temp: Some(35.8), asleep_min: Some(280.0),
            debt_min: Some(400.0), ..ordinary(28)
        });
        assert!(rough < 45.0, "{rough}");
    }

    #[test]
    fn each_part_pulls_the_right_way() {
        let base = score(&ordinary(28));
        for worse in [
            Morning { hrv_ms: Some(42.0), ..ordinary(28) },
            Morning { lowest_hr: Some(55.0), ..ordinary(28) },
            Morning { skin_temp: Some(35.6), ..ordinary(28) },
            Morning { skin_temp: Some(34.4), ..ordinary(28) },
            Morning { asleep_min: Some(330.0), ..ordinary(28) },
            Morning { debt_min: Some(400.0), ..ordinary(28) },
            Morning { active_min: Some(200.0), ..ordinary(28) },
        ] {
            assert!(score(&worse) < base, "{worse:?}");
        }
        assert_eq!(score(&Morning { active_min: Some(0.0), ..ordinary(28) }), base);
    }

    #[test]
    fn what_is_missing_drops_out() {
        let bare = Morning { asleep_min: None, debt_min: None, skin_temp: None, active_min: None, ..ordinary(28) };
        let r = readiness(&bare, &weeks(28)).unwrap();
        assert_eq!(r["parts"].as_array().unwrap().len(), 2);
        assert!((80.0..=90.0).contains(&r["score"].as_f64().unwrap()));
    }
}
