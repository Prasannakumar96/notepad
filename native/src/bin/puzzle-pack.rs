//! Host tool: builds the bundled puzzle pack (or a full pack) from the Lichess CSV.
//! usage: puzzle-pack <lichess_db_puzzle.csv[.zst]> <out.db> [--per-band N] [--min-popularity P] [--min-plays N] [--validate]
use checkmate_core::pack::{import, ImportOpts};
use std::sync::atomic::{AtomicBool, AtomicU64};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.len() < 3 {
        eprintln!("usage: puzzle-pack <src> <dst.db> [--per-band N] [--min-popularity P] [--min-plays N] [--validate]");
        std::process::exit(2);
    }
    let mut opts = ImportOpts::default();
    let mut i = 3;
    while i < args.len() {
        let next = || args.get(i + 1).and_then(|v| v.parse::<i64>().ok()).expect("number expected");
        match args[i].as_str() {
            "--per-band" => { opts.per_band_cap = Some(next() as usize); i += 1; }
            "--min-popularity" => { opts.min_popularity = next() as i32; i += 1; }
            "--min-plays" => { opts.min_plays = next() as i32; i += 1; }
            "--validate" => opts.validate = true,
            other => { eprintln!("unknown option {other}"); std::process::exit(2); }
        }
        i += 1;
    }
    let prog = AtomicU64::new(0);
    let cancel = AtomicBool::new(false);
    match import(std::path::Path::new(&args[1]), std::path::Path::new(&args[2]), &opts, &prog, &cancel) {
        Ok(n) => println!("wrote {n} puzzles to {}", args[2]),
        Err(e) => { eprintln!("error: {e}"); std::process::exit(1); }
    }
}
