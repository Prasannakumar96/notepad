//! Host tool: builds the built-in puzzle pack from the Lichess CSV.
//! usage: puzzle-pack <lichess_db_puzzle.csv[.zst]> <out.pack> [--max N] [--min-popularity P] [--level L] [--no-validate]
use checkmate_core::packfile::{build, BuildOpts};

fn main() {
    let args: Vec<String> = std::env::args().collect();
    if args.len() < 3 {
        eprintln!("usage: puzzle-pack <src> <dst.pack> [--max N] [--min-popularity P] [--level L] [--no-validate]");
        std::process::exit(2);
    }
    let mut opts = BuildOpts::default();
    let mut i = 3;
    while i < args.len() {
        let num = |k: usize| args.get(k).and_then(|v| v.parse::<i64>().ok()).expect("number expected");
        match args[i].as_str() {
            "--max" => { opts.max_puzzles = num(i + 1) as usize; i += 1; }
            "--min-popularity" => { opts.min_popularity = num(i + 1) as i32; i += 1; }
            "--level" => { opts.level = num(i + 1) as i32; i += 1; }
            "--no-validate" => opts.validate = false,
            other => { eprintln!("unknown option {other}"); std::process::exit(2); }
        }
        i += 1;
    }
    let t = std::time::Instant::now();
    match build(std::path::Path::new(&args[1]), std::path::Path::new(&args[2]), &opts) {
        Ok(n) => {
            let size = std::fs::metadata(&args[2]).map(|m| m.len()).unwrap_or(0);
            println!("wrote {n} puzzles to {} ({:.1} MB, {:.1} bytes/puzzle) in {:?}", args[2], size as f64 / 1e6, size as f64 / n as f64, t.elapsed());
        }
        Err(e) => { eprintln!("error: {e}"); std::process::exit(1); }
    }
}
