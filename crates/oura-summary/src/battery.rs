//! How the ring's battery is used: when it was charged, how fast, and how long a charge lasts.
//!
//! The ring reports its level by itself, in percent, when it changes. Nothing says "on the
//! charger", so a charge is a level that rises. Levels wobble by a point, and a ring that lies
//! full on its charger drops and tops up again, so a turn only counts when it is clear.

use serde_json::{json, Value};

/// A rise this big is a charge under way, and a fall this big is the end of one.
const RISE: i64 = 3;
const FALL: i64 = 2;
/// A smaller charge than this is a top-up: it is passed over in the list and in the averages.
const LEAST_CHARGE: i64 = 5;
/// Readings further apart than this say that the ring was charged, but not how fast.
const LONGEST_PAUSE_S: f64 = 30.0 * 60.0;
/// What it takes to say how fast a ring charges, and how fast it runs down.
const LEAST_TIMED: i64 = 10;
const LEAST_RUN_S: f64 = 12.0 * 3600.0;
const LEAST_DROP: i64 = 4;
/// Usual is over this long: a battery wears, and so do habits.
const USUAL_DAYS: f64 = 90.0;
/// Enough to look back on without the summary growing for ever.
const MOST_CHARGES: usize = 60;

#[derive(Clone, Debug, PartialEq)]
pub struct Charge {
    pub start_unix: f64,
    pub end_unix: f64,
    pub from: i64,
    pub to: i64,
    /// How long it took, when the readings were close enough to tell.
    pub minutes: Option<i64>,
    /// How long the ring then ran, and what was left when it was charged again (or now).
    pub lasted_h: Option<f64>,
    pub down_to: Option<i64>,
}

#[derive(Clone, Debug, PartialEq)]
pub struct Battery {
    pub at_unix: f64,
    pub pct: i64,
    pub charging: bool,
    /// Percent a day: since the last charge, and over the last three months.
    pub per_day_now: Option<f64>,
    pub per_day_usual: Option<f64>,
    /// From the newest reading until empty, or until full while it charges.
    pub hours_left: Option<f64>,
    pub minutes_to_full: Option<i64>,
    /// Percent an hour on the charger, on average.
    pub per_hour: Option<f64>,
    /// Newest first.
    pub charges: Vec<Charge>,
}

impl Battery {
    pub fn json(&self) -> Value {
        let charges: Vec<Value> = self.charges.iter().map(|c| json!({
            "start_unix": c.start_unix, "end_unix": c.end_unix, "from": c.from, "to": c.to,
            "minutes": c.minutes, "lasted_h": c.lasted_h, "down_to": c.down_to,
        })).collect();
        json!({
            "at_unix": self.at_unix, "pct": self.pct, "charging": self.charging,
            "per_day_now": self.per_day_now, "per_day_usual": self.per_day_usual,
            "hours_left": self.hours_left, "minutes_to_full": self.minutes_to_full,
            "per_hour": self.per_hour, "charges": charges,
        })
    }
}

/// One way for a while. Indexes into the readings, both ends included.
#[derive(Clone, Copy, Debug, PartialEq)]
struct Spell {
    up: bool,
    first: usize,
    last: usize,
}

fn spells(r: &[(f64, i64)]) -> Vec<Spell> {
    let mut out = Vec::new();
    let Some(newest) = r.len().checked_sub(1) else { return out };
    // the last time at the lowest, and the first and last time at the highest, since the turn
    let (mut low, mut high, mut high_end) = (0, 0, 0);
    let mut way: Option<(bool, usize)> = None;
    for i in 1..r.len() {
        let pct = r[i].1;
        if pct <= r[low].1 {
            low = i;
        }
        if pct > r[high].1 {
            (high, high_end) = (i, i);
        } else if pct == r[high].1 {
            high_end = i;
        }
        let up = way.map(|w| w.0);
        if up != Some(true) && pct >= r[low].1 + RISE {
            if let Some((_, first)) = way {
                out.push(Spell { up: false, first, last: low });
            }
            way = Some((true, low));
            (high, high_end) = (i, i);
        } else if up != Some(false) && pct <= r[high].1 - FALL {
            if let Some((_, first)) = way {
                out.push(Spell { up: true, first, last: high });
            }
            way = Some((false, high_end));
            low = i;
        }
    }
    if let Some((up, first)) = way {
        out.push(Spell { up, first, last: if up { high } else { newest } });
    }
    out
}

/// The part of a charge whose readings follow each other closely. The first step is often left
/// out: the last level before the charger can be hours old.
fn timed(r: &[(f64, i64)], s: Spell) -> Option<(usize, usize)> {
    let mut best: Option<(usize, usize)> = None;
    let mut from = s.first;
    for i in s.first..=s.last {
        if i > s.first && r[i].0 - r[i - 1].0 > LONGEST_PAUSE_S {
            from = i;
        }
        if best.is_none_or(|(a, b)| r[i].1 - r[from].1 > r[b].1 - r[a].1) {
            best = Some((from, i));
        }
    }
    best.filter(|&(a, b)| r[b].1 - r[a].1 >= LEAST_TIMED)
}

/// Percent per second over several stretches: the long ones count for more.
fn pooled(parts: impl Iterator<Item = (i64, f64)>) -> Option<f64> {
    let (points, seconds) = parts.fold((0, 0.0), |sum, part| (sum.0 + part.0, sum.1 + part.1));
    (points > 0 && seconds > 0.0).then(|| points as f64 / seconds)
}

/// `readings` are `(unix seconds, percent)` in any order.
pub fn battery(readings: &[(f64, i64)]) -> Option<Battery> {
    let mut r = readings.to_vec();
    r.sort_by(|a, b| a.0.total_cmp(&b.0));
    r.dedup();
    let &(at, pct) = r.last()?;
    let spells = spells(&r);
    let recent = |s: &&Spell| r[s.last].0 >= at - USUAL_DAYS * 86_400.0;

    let run = |s: &Spell| (r[s.first].1 - r[s.last].1, r[s.last].0 - r[s.first].0);
    let tells = |part: &(i64, f64)| part.0 >= LEAST_DROP && part.1 >= LEAST_RUN_S;
    let usual = pooled(spells.iter().filter(|s| !s.up).filter(recent).map(run).filter(tells));
    let last = spells.last();
    let now = last.filter(|s| !s.up).map(run).filter(tells).and_then(|part| pooled(std::iter::once(part)));

    let speed = pooled(
        spells.iter().filter(|s| s.up).filter(recent)
            .filter_map(|s| timed(&r, *s))
            .map(|(a, b)| (r[b].1 - r[a].1, r[b].0 - r[a].0)),
    );
    // Full and still on the charger looks just like full and on the finger.
    // One point under the top, and it has come off.
    let charging = last.is_some_and(|s| s.up && r[s.last].1 == pct) && pct < 100;

    let mut charges: Vec<Charge> = spells.iter().enumerate()
        .filter(|(_, s)| s.up && r[s.last].1 - r[s.first].1 >= LEAST_CHARGE)
        .map(|(i, s)| {
            let (from, to) = (r[s.first].1, r[s.last].1);
            // Most of it has to be timed, or the time is of something else than what it says.
            let took = timed(&r, *s).filter(|&(a, b)| (r[b].1 - r[a].1) * 10 >= (to - from) * 8);
            // top-ups in between do not end a run
            let next = spells[i + 1..].iter().position(|n| n.up && r[n.last].1 - r[n.first].1 >= LEAST_CHARGE);
            let after = &spells[i + 1..next.map_or(spells.len(), |n| i + 1 + n)];
            let end = after.iter().rfind(|n| !n.up);
            let start = after.iter().find(|n| !n.up);
            Charge {
                start_unix: r[took.map_or(s.first, |t| t.0)].0,
                end_unix: r[s.last].0,
                from,
                to,
                minutes: took.map(|(a, b)| ((r[b].0 - r[a].0) / 60.0).round() as i64),
                lasted_h: start.zip(end).map(|(a, b)| ((r[b.last].0 - r[a.first].0) / 360.0).round() / 10.0),
                down_to: end.map(|n| r[n.last].1),
            }
        })
        .collect();
    charges.reverse();
    charges.truncate(MOST_CHARGES);

    let tenth = |x: f64| (x * 10.0).round() / 10.0;
    Some(Battery {
        at_unix: at,
        pct,
        charging,
        per_day_now: now.map(|p| tenth(p * 86_400.0)),
        per_day_usual: usual.map(|p| tenth(p * 86_400.0)),
        hours_left: if charging { None } else { now.or(usual).map(|p| tenth(pct as f64 / p / 3600.0)) },
        minutes_to_full: speed.filter(|_| charging).map(|p| ((100 - pct) as f64 / p / 60.0).round() as i64),
        per_hour: speed.map(|p| tenth(p * 3600.0)),
        charges,
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    const H: f64 = 3600.0;

    /// `count` readings from `(at, pct)`, each `gap` seconds and `step` points on.
    fn line(out: &mut Vec<(f64, i64)>, count: usize, gap: f64, step: i64) {
        for _ in 0..count {
            let &(at, pct) = out.last().unwrap();
            out.push((at + gap, pct + step));
        }
    }

    /// Four days down to 20%, an hour and twenty minutes on the charger, a day down again.
    fn a_week() -> Vec<(f64, i64)> {
        let mut r = vec![(0.0, 100)];
        line(&mut r, 80, 1.2 * H, -1); // 20 points a day
        line(&mut r, 80, 60.0, 1);
        line(&mut r, 20, 1.2 * H, -1);
        r
    }

    #[test]
    fn a_charge_and_the_run_on_either_side() {
        let b = battery(&a_week()).unwrap();
        assert_eq!((b.pct, b.charging), (80, false));
        assert_eq!((b.per_day_now, b.per_day_usual, b.hours_left), (Some(20.0), Some(20.0), Some(96.0)));
        assert_eq!(b.per_hour, Some(60.0));
        assert_eq!(b.charges.len(), 1);
        let c = &b.charges[0];
        assert_eq!((c.from, c.to, c.minutes), (20, 100, Some(80)));
        assert_eq!((c.lasted_h, c.down_to), (Some(24.0), Some(80)));
    }

    #[test]
    fn a_wobble_is_not_a_charge() {
        let wobble: Vec<_> = (0..200).map(|i| (i as f64 * H, 90 - i / 10 + i % 2)).collect();
        let b = battery(&wobble).unwrap();
        assert!(b.charges.is_empty() && !b.charging);
        assert!((b.per_day_now.unwrap() - 2.4).abs() < 0.2, "{:?}", b.per_day_now);
    }

    #[test]
    fn a_ring_that_tops_up_on_its_charger_was_charged_once() {
        let mut r = a_week();
        r.truncate(161); // full again
        for pct in [98, 97, 99, 100, 98, 97, 100] {
            r.push((r.last().unwrap().0 + H, pct));
        }
        line(&mut r, 30, H, -1);
        let b = battery(&r).unwrap();
        assert_eq!(b.charges.len(), 1);
        assert_eq!(b.charges[0].down_to, Some(70));
    }

    #[test]
    fn a_charge_nobody_saw_is_counted_and_not_timed() {
        // empty, silent for two days, and then at 90%
        let mut r = vec![(0.0, 30)];
        line(&mut r, 29, H, -1);
        r.push((80.0 * H, 90));
        line(&mut r, 10, H, -1);
        let b = battery(&r).unwrap();
        assert_eq!((b.charges[0].from, b.charges[0].to, b.charges[0].minutes), (1, 90, None));
        assert_eq!(b.per_hour, None);
    }

    #[test]
    fn the_wait_before_the_charger_is_not_part_of_the_charge() {
        // the level was last heard three hours before the ring was put on the charger
        let mut r = vec![(0.0, 40), (4.0 * H, 36), (7.0 * H, 37)];
        line(&mut r, 60, 60.0, 1);
        let c = &battery(&r).unwrap().charges[0];
        assert_eq!((c.from, c.to, c.minutes, c.start_unix), (36, 97, Some(60), 7.0 * H));
    }

    #[test]
    fn while_it_charges_it_says_when_it_is_full() {
        let mut r = a_week();
        line(&mut r, 10, 60.0, 1);
        let b = battery(&r).unwrap();
        assert_eq!((b.pct, b.charging, b.hours_left, b.minutes_to_full), (90, true, None, Some(10)));
        line(&mut r, 1, H, -1); // taken off
        let b = battery(&r).unwrap();
        assert_eq!((b.charging, b.hours_left, b.minutes_to_full), (false, Some(106.8), None));
    }

    #[test]
    fn too_little_says_nothing() {
        assert_eq!(battery(&[]), None);
        let b = battery(&[(0.0, 80)]).unwrap();
        assert_eq!((b.pct, b.hours_left, b.per_hour, b.per_day_usual), (80, None, None, None));
        // half a day is not a rate
        let b = battery(&[(0.0, 80), (2.0 * H, 76)]).unwrap();
        assert_eq!(b.per_day_now, None);
    }

    #[test]
    fn what_was_usual_long_ago_is_not_now() {
        let mut r = vec![(0.0, 100)];
        line(&mut r, 90, 0.5 * H, -1); // a hard day long ago
        r.push((200.0 * 86_400.0, 100));
        line(&mut r, 50, 2.4 * H, -1); // ten a day
        assert_eq!(battery(&r).unwrap().per_day_usual, Some(10.0));
    }
}
