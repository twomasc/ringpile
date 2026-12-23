//! `cargo run -p oura-core --example phone_summary -- <db> [from_unix:offset_hours ...]`
//! prints the summary JSON the Android app draws.
fn main() {
    let mut args = std::env::args().skip(1);
    let db = args.next().expect("a database path");
    let changes = args
        .map(|a| {
            let (from, offset) = a.split_once(':').expect("from_unix:offset_hours");
            oura_core::ClockChange {
                from_unix: from.parse().unwrap(),
                offset_hours: offset.parse().unwrap(),
            }
        })
        .collect();
    println!("{}", oura_core::phone_summary_json(db, changes));
}
