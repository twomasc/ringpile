//! The stretches of a day when the wearer was on the move, found in the ring's minute-by-minute
//! MET. What the movement was (a walk, a ride) takes a model; that there was some does not.

use std::collections::BTreeMap;

/// 3 MET is a brisk walk, 6 MET a run: the usual limits for moderate and vigorous.
const MODERATE: f64 = 3.0;
const VIGOROUS: f64 = 6.0;
/// Shorter than this is a trip to the kitchen.
const LEAST_ACTIVE: i64 = 10;
/// A red light does not end a walk.
const MOST_PAUSE: i64 = 2;

#[derive(Debug, Clone, PartialEq)]
pub struct Spell {
    /// Minutes since 1970 on the wearer's clock.
    pub start: i64,
    /// From the first active minute to the last, short pauses included.
    pub minutes: i64,
    pub mean_met: f64,
}

impl Spell {
    pub fn vigorous(&self) -> bool {
        self.mean_met >= VIGOROUS
    }
}

/// `met`: local minute to the MET the ring gave it. A minute that is missing counts as a pause.
pub fn spells(met: &BTreeMap<i64, f64>) -> Vec<Spell> {
    let mut found = Vec::new();
    // first minute, last minute, active minutes, their MET added up
    let mut open: Option<(i64, i64, i64, f64)> = None;
    let mut close = |s: Option<(i64, i64, i64, f64)>| {
        if let Some((first, last, active, sum)) = s.filter(|s| s.2 >= LEAST_ACTIVE) {
            found.push(Spell { start: first, minutes: last - first + 1, mean_met: sum / active as f64 });
        }
    };
    for (&minute, &m) in met.iter().filter(|(_, m)| **m >= MODERATE) {
        open = match open {
            Some((first, last, active, sum)) if minute - last - 1 <= MOST_PAUSE => {
                Some((first, minute, active + 1, sum + m))
            }
            ended => {
                close(ended);
                Some((minute, minute, 1, m))
            }
        };
    }
    close(open);
    found
}

#[cfg(test)]
mod tests {
    use super::*;

    fn day(parts: &[(i64, f64)]) -> BTreeMap<i64, f64> {
        let mut at = 1000;
        let mut out = BTreeMap::new();
        for &(minutes, met) in parts {
            for _ in 0..minutes {
                out.insert(at, met);
                at += 1;
            }
        }
        out
    }

    #[test]
    fn a_short_pause_does_not_split_a_walk() {
        let found = spells(&day(&[(5, 1.1), (12, 3.5), (2, 1.2), (9, 3.5), (30, 1.0)]));
        assert_eq!(found, vec![Spell { start: 1005, minutes: 23, mean_met: 3.5 }]);
        assert!(!found[0].vigorous());
    }

    #[test]
    fn a_longer_pause_does_and_the_short_half_is_left_out() {
        let found = spells(&day(&[(15, 7.0), (3, 1.2), (9, 7.0)]));
        assert_eq!(found.len(), 1);
        assert_eq!((found[0].start, found[0].minutes), (1000, 15));
        assert!(found[0].vigorous());
    }

    #[test]
    fn minutes_the_ring_never_sent_are_not_bridged() {
        let mut met = day(&[(10, 4.0)]);
        met.extend((1060..1070).map(|m| (m, 4.0)));
        assert_eq!(spells(&met).len(), 2);
        assert!(spells(&BTreeMap::new()).is_empty());
    }

    #[test]
    fn standing_and_pottering_are_not_a_spell() {
        assert!(spells(&day(&[(60, 2.4), (9, 3.2), (60, 1.8)])).is_empty());
    }
}
