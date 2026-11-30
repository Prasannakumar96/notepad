//! Converts the Lichess puzzle database (`lichess_db_puzzle.csv` or `.csv.zst`) into an
//! indexed SQLite pack the app queries offline.
//!
//! Lookup is done by `(band, r)`: `band` is rating / 50 and `r` is a random key assigned at
//! import time, so "a random puzzle near rating X" is a single index seek even with millions of rows.

use rusqlite::{params, Connection};
use std::collections::HashMap;
use std::fs::File;
use std::io::{BufReader, Read};
use std::path::Path;
use std::sync::atomic::{AtomicBool, AtomicU64, Ordering};

#[derive(Clone, Debug)]
pub struct ImportOpts {
    pub min_popularity: i32,
    pub min_plays: i32,
    /// Keep at most this many puzzles per 50-point rating band (reservoir sampled). None = keep all.
    pub per_band_cap: Option<usize>,
    /// Replay every puzzle with the rules engine and drop broken rows.
    pub validate: bool,
    pub seed: u64,
}

impl Default for ImportOpts {
    fn default() -> Self {
        ImportOpts { min_popularity: -100, min_plays: 0, per_band_cap: None, validate: false, seed: 0x9E37_79B9_7F4A_7C15 }
    }
}

pub const SCHEMA: &str = "
CREATE TABLE meta(k TEXT PRIMARY KEY, v TEXT);
CREATE TABLE puzzles(
  id INTEGER PRIMARY KEY,
  pid TEXT NOT NULL,
  fen TEXT NOT NULL,
  moves TEXT NOT NULL,
  rating INTEGER NOT NULL,
  popularity INTEGER NOT NULL,
  plays INTEGER NOT NULL,
  themes TEXT NOT NULL,
  opening TEXT NOT NULL,
  band INTEGER NOT NULL,
  r INTEGER NOT NULL
);
CREATE TABLE themes(theme TEXT PRIMARY KEY, n INTEGER NOT NULL);
";

struct Rng(u64);
impl Rng {
    fn next(&mut self) -> u64 {
        // xorshift64*
        let mut x = self.0;
        x ^= x >> 12;
        x ^= x << 25;
        x ^= x >> 27;
        self.0 = x;
        x.wrapping_mul(0x2545_F491_4F6C_DD1D)
    }
}

#[derive(Clone)]
struct Puzzle {
    pid: String,
    fen: String,
    moves: String,
    rating: i32,
    popularity: i32,
    plays: i32,
    themes: String,
    opening: String,
}

fn open_source(src: &Path) -> Result<Box<dyn Read>, String> {
    let mut f = File::open(src).map_err(|e| format!("Cannot open {}: {e}", src.display()))?;
    let mut magic = [0u8; 4];
    let n = f.read(&mut magic).map_err(|e| e.to_string())?;
    drop(f);
    let f = BufReader::with_capacity(1 << 20, File::open(src).map_err(|e| e.to_string())?);
    if n == 4 && magic == [0x28, 0xB5, 0x2F, 0xFD] {
        Ok(Box::new(zstd::stream::read::Decoder::with_buffer(f).map_err(|e| e.to_string())?))
    } else {
        Ok(Box::new(f))
    }
}

fn valid(p: &Puzzle) -> bool {
    let Ok(mut pos) = crate::rules::parse_fen(&p.fen) else { return false };
    let mut n = 0;
    for u in p.moves.split_whitespace() {
        let Some(m) = crate::rules::parse_uci(&pos, u) else { return false };
        shakmaty::Position::play_unchecked(&mut pos, m);
        n += 1;
    }
    n >= 2
}

/// Imports puzzles. Returns the number of puzzles written.
pub fn import(
    src: &Path,
    dst: &Path,
    opts: &ImportOpts,
    progress: &AtomicU64,
    cancel: &AtomicBool,
) -> Result<u64, String> {
    let reader = open_source(src)?;
    let mut csv = csv::ReaderBuilder::new().has_headers(true).flexible(true).from_reader(reader);
    let headers = csv.headers().map_err(|e| e.to_string())?.clone();
    let col = |name: &str| headers.iter().position(|h| h.eq_ignore_ascii_case(name));
    let c_id = col("PuzzleId").unwrap_or(0);
    let c_fen = col("FEN").ok_or("CSV has no FEN column — is this the Lichess puzzle file?")?;
    let c_moves = col("Moves").ok_or("CSV has no Moves column")?;
    let c_rating = col("Rating").ok_or("CSV has no Rating column")?;
    let c_pop = col("Popularity");
    let c_plays = col("NbPlays");
    let c_themes = col("Themes");
    let c_open = col("OpeningTags");

    let tmp = dst.with_extension("tmp");
    let _ = std::fs::remove_file(&tmp);
    let mut db = Connection::open(&tmp).map_err(|e| e.to_string())?;
    db.execute_batch("PRAGMA journal_mode=OFF; PRAGMA synchronous=OFF; PRAGMA page_size=4096;")
        .map_err(|e| e.to_string())?;
    db.execute_batch(SCHEMA).map_err(|e| e.to_string())?;

    let mut rng = Rng(opts.seed | 1);
    let mut theme_counts: HashMap<String, i64> = HashMap::new();
    let mut reservoirs: HashMap<i32, (u64, Vec<Puzzle>)> = HashMap::new();
    let mut written: u64 = 0;

    let write = |tx: &rusqlite::Transaction, p: &Puzzle, r: u64, tc: &mut HashMap<String, i64>| -> Result<(), String> {
        for t in p.themes.split_whitespace() {
            *tc.entry(t.to_string()).or_default() += 1;
        }
        tx.prepare_cached(
            "INSERT INTO puzzles(pid,fen,moves,rating,popularity,plays,themes,opening,band,r) VALUES(?,?,?,?,?,?,?,?,?,?)",
        )
        .and_then(|mut s| {
            s.execute(params![
                p.pid,
                p.fen,
                p.moves,
                p.rating,
                p.popularity,
                p.plays,
                format!(" {} ", p.themes.trim()),
                p.opening,
                p.rating / 50,
                (r >> 33) as i64
            ])
        })
        .map(|_| ())
        .map_err(|e| e.to_string())
    };

    let mut tx = db.transaction().map_err(|e| e.to_string())?;
    let mut rec = csv::StringRecord::new();
    let mut seen: u64 = 0;
    loop {
        match csv.read_record(&mut rec) {
            Ok(true) => {}
            Ok(false) => break,
            Err(_) => continue,
        }
        seen += 1;
        if seen % 4096 == 0 {
            progress.store(seen, Ordering::Relaxed);
            if cancel.load(Ordering::Relaxed) {
                drop(tx);
                let _ = std::fs::remove_file(&tmp);
                return Err("cancelled".into());
            }
        }
        let get = |i: Option<usize>| i.and_then(|i| rec.get(i)).unwrap_or("").to_string();
        let Ok(rating) = get(Some(c_rating)).trim().parse::<i32>() else { continue };
        let p = Puzzle {
            pid: get(Some(c_id)),
            fen: get(Some(c_fen)),
            moves: get(Some(c_moves)),
            rating,
            popularity: get(c_pop).trim().parse().unwrap_or(0),
            plays: get(c_plays).trim().parse().unwrap_or(0),
            themes: get(c_themes),
            opening: get(c_open),
        };
        if p.popularity < opts.min_popularity || p.plays < opts.min_plays {
            continue;
        }
        if opts.validate && !valid(&p) {
            continue;
        }
        match opts.per_band_cap {
            None => {
                let r = rng.next();
                write(&tx, &p, r, &mut theme_counts)?;
                written += 1;
                if written % 50_000 == 0 {
                    tx.commit().map_err(|e| e.to_string())?;
                    tx = db.transaction().map_err(|e| e.to_string())?;
                }
            }
            Some(cap) => {
                let entry = reservoirs.entry(rating / 50).or_insert_with(|| (0, Vec::new()));
                entry.0 += 1;
                if entry.1.len() < cap {
                    entry.1.push(p);
                } else {
                    let j = (rng.next() % entry.0) as usize;
                    if j < cap {
                        entry.1[j] = p;
                    }
                }
            }
        }
    }
    if opts.per_band_cap.is_some() {
        let mut bands: Vec<_> = reservoirs.into_iter().collect();
        bands.sort_by_key(|(b, _)| *b);
        for (_, (_, ps)) in bands {
            for p in ps {
                let r = rng.next();
                write(&tx, &p, r, &mut theme_counts)?;
                written += 1;
            }
        }
    }
    for (t, n) in &theme_counts {
        tx.execute("INSERT INTO themes(theme,n) VALUES(?,?)", params![t, n]).map_err(|e| e.to_string())?;
    }
    tx.execute("INSERT INTO meta(k,v) VALUES('count',?)", params![written.to_string()]).map_err(|e| e.to_string())?;
    tx.execute("INSERT INTO meta(k,v) VALUES('format','checkmate-pack-1')", []).map_err(|e| e.to_string())?;
    tx.commit().map_err(|e| e.to_string())?;
    db.execute_batch("CREATE INDEX idx_band_r ON puzzles(band, r); ANALYZE;").map_err(|e| e.to_string())?;
    db.execute_batch("VACUUM;").map_err(|e| e.to_string())?;
    drop(db);
    progress.store(seen, Ordering::Relaxed);
    if written == 0 {
        let _ = std::fs::remove_file(&tmp);
        return Err("No puzzles found in the file.".into());
    }
    std::fs::rename(&tmp, dst).map_err(|e| e.to_string())?;
    Ok(written)
}

#[cfg(test)]
mod tests {
    use super::*;

    const CSV: &str = "PuzzleId,FEN,Moves,Rating,RatingDeviation,Popularity,NbPlays,Themes,GameUrl,OpeningTags
00008,r6k/pp2r2p/4Rp1Q/3p4/8/1N1P2R1/PqP2bPP/7K b - - 0 24,f2g3 e6e7 b2b1 b3c1 b1c1 h6c1,1913,75,95,8000,crushing hangingPiece long middlegame,https://lichess.org/787zsVup/black#47,
0000D,5rk1/1p3ppp/pq3b2/8/8/1P1Q1N2/P4PPP/3R2K1 w - - 2 27,d3d6 f8d8 d6d8 f6d8,1505,74,96,600,advantage endgame short,https://lichess.org/F8M8OS71#53,
bad01,not a fen,e2e4 e7e5,1500,74,96,600,short,,
";

    #[test]
    fn imports_plain_and_zstd() {
        let dir = std::env::temp_dir().join(format!("cm_pack_{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let src = dir.join("p.csv");
        std::fs::write(&src, CSV).unwrap();
        let dst = dir.join("p.db");
        let prog = AtomicU64::new(0);
        let cancel = AtomicBool::new(false);
        let opts = ImportOpts { validate: true, ..Default::default() };
        let n = import(&src, &dst, &opts, &prog, &cancel).unwrap();
        assert_eq!(n, 2);
        let db = Connection::open(&dst).unwrap();
        let fork: i64 = db
            .query_row("SELECT n FROM themes WHERE theme='crushing'", [], |r| r.get(0))
            .unwrap();
        assert_eq!(fork, 1);
        let band: i64 = db.query_row("SELECT band FROM puzzles WHERE pid='0000D'", [], |r| r.get(0)).unwrap();
        assert_eq!(band, 30);

        let zsrc = dir.join("p.csv.zst");
        std::fs::write(&zsrc, zstd::encode_all(CSV.as_bytes(), 3).unwrap()).unwrap();
        let dst2 = dir.join("p2.db");
        let opts = ImportOpts { per_band_cap: Some(1), ..Default::default() };
        let n = import(&zsrc, &dst2, &opts, &prog, &cancel).unwrap();
        assert_eq!(n, 2);
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
