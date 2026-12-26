//! What a ring is called. It says so itself, in two short codes: the hardware (`ORE_06`) and the
//! product (design, size and colour). The tables are `oura_protocol`'s; here they become the name
//! people know, and a code nobody has seen before becomes nothing rather than a guess.

use oura_protocol::device::ring_identity;

#[derive(Debug, PartialEq)]
pub struct RingName {
    pub model: String,
    pub color: Option<&'static str>,
    pub size: Option<u8>,
}

/// The generation from the hardware alone, for a ring that keeps its product code to itself.
fn generation(hardware_id: &str) -> Option<&'static str> {
    match hardware_id.get(..4)? {
        "BLB_" => Some("Oura Ring 3"),
        "KTH_" | "ORE_" | "JAD_" => Some("Oura Ring 4"),
        "COR_" => Some("Oura Ring 5"),
        _ => None,
    }
}

pub fn ring_name(hardware_id: &str, product_code: Option<&[u8]>) -> Option<RingName> {
    let generation = generation(hardware_id);
    let known = product_code.and_then(|code| ring_identity(hardware_id, code));
    let design = known.as_ref().map(|k| k.model).filter(|m| *m != "Oura Ring");
    let model = match (generation, design) {
        // already a whole name: "Oura Ring 4 Ceramic", "Gucci x Oura Ring"
        (_, Some(design)) if design.contains("Oura Ring") => design.to_string(),
        (Some(generation), Some(design)) => format!("{generation} {design}"),
        (Some(generation), None) => generation.to_string(),
        (None, Some(design)) => format!("Oura Ring {design}"),
        (None, None) => return None,
    };
    Some(RingName {
        model,
        color: known.as_ref().and_then(|k| k.color),
        size: known.and_then(|k| k.size).filter(|size| (4..=16).contains(size)),
    })
}

#[cfg(test)]
mod tests {
    use super::*;

    fn named(hardware: &str, design: u8, size: u8, color: u8) -> Option<(String, Option<&'static str>, Option<u8>)> {
        ring_name(hardware, Some(&[design, 0, 0, 0, size, 0, 0, 0, color])).map(|r| (r.model, r.color, r.size))
    }

    #[test]
    fn a_ring_gets_the_name_people_know() {
        assert_eq!(named("ORE_06", 1, 10, 4), Some(("Oura Ring 4".into(), Some("Black"), Some(10))));
        assert_eq!(named("JAD_01", 2, 8, 9), Some(("Oura Ring 4 Ceramic".into(), Some("Tide"), Some(8))));
        assert_eq!(named("BLB_03", 6, 9, 3), Some(("Oura Ring 3 Horizon".into(), Some("Stealth"), Some(9))));
        assert_eq!(named("COR_01", 1, 11, 2), Some(("Oura Ring 5".into(), Some("Gold"), Some(11))));
    }

    #[test]
    fn what_is_not_known_is_left_out() {
        // no product code, or one too short to read: the generation still stands
        for code in [None, Some(&[1u8, 0][..])] {
            let ring = ring_name("ORE_06", code).unwrap();
            assert_eq!((ring.model.as_str(), ring.color, ring.size), ("Oura Ring 4", None, None));
        }
        // a design, colour and size outside the tables
        assert_eq!(named("ORE_06", 77, 200, 77), Some(("Oura Ring 4".into(), None, None)));
        // hardware nobody has seen
        assert_eq!(named("XYZ_01", 1, 10, 1), None);
        assert_eq!(ring_name("", None), None);
    }
}
