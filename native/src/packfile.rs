//! Compact built-in puzzle pack ("CMPACK01").
//!
//! Puzzles are grouped by 50-point rating band, shuffled, and stored in zstd-compressed chunks of
//! up to 1024 puzzles. A small index (offset, size, band, 128-bit theme mask per chunk) lets the
//! app pick a random puzzle for any rating/theme by decompressing a single chunk, read straight
//! from the uncompressed APK asset.
//!
//! Layout (little endian):
//!   0  magic "CMPACK01"
//!   8  count u64
//!   16 nchunks u32
//!   20 nthemes u32
//!   24 index_offset u64
//!   32 themes_offset u64
//!   40 chunk data ...
//!   themes: nthemes x (u8 len, name bytes, u32 count)
//!   index:  nchunks x (u64 offset, u32 clen, u32 n, u16 band, u16 pad, u64 mask_lo, u64 mask_hi)
//! Chunk text: one puzzle per line `pid \t fen \t moves \t rating \t themeIds(space separated)`.

use std::collections::HashMap;
use std::fs::File;
use std::io::{BufReader, BufWriter, Read, Seek, SeekFrom, Write};
use std::path::Path;

pub const MAGIC: &[u8; 8] = b"CMPACK01";
pub const CHUNK: usize = 1024;
pub const INDEX_ENTRY: usize = 36;

pub struct BuildOpts {
    pub max_puzzles: usize,
    pub min_popularity: i32,
    pub validate: bool,
    pub level: i32,
    pub seed: u64,
}

impl Default for BuildOpts {
    fn default() -> Self {
        BuildOpts { max_puzzles: 5_000_000, min_popularity: -100, validate: true, level: 19, seed: 0x5EED_1234 }
    }
}

struct Rec {
    pid: String,
    fen: String,
    moves: String,
    rating: u16,
    plays: u32,
    popularity: i32,
    themes: Vec<u16>,
}

struct Rng(u64);
impl Rng {
    fn next(&mut self) -> u64 {
        let mut x = self.0;
        x ^= x >> 12;
        x ^= x << 25;
        x ^= x >> 27;
        self.0 = x;
        x.wrapping_mul(0x2545_F491_4F6C_DD1D)
    }
}

fn open_source(src: &Path) -> Result<Box<dyn Read>, String> {
    let mut f = File::open(src).map_err(|e| format!("Cannot open {}: {e}", src.display()))?;
    let mut magic = [0u8; 4];
    let n = f.read(&mut magic).map_err(|e| e.to_string())?;
    drop(f);
    let f = BufReader::with_capacity(1 << 20, File::open(src).map_err(|e| e.to_string())?);
    let zstd_frame = magic == [0x28, 0xB5, 0x2F, 0xFD];
    // pzstd (used by database.lichess.org) starts with a skippable frame 0x184D2A5?
    let skippable = magic[1..] == [0x2A, 0x4D, 0x18] && (magic[0] & 0xF0) == 0x50;
    let by_name = src.extension().map(|e| e == "zst").unwrap_or(false);
    if n == 4 && (zstd_frame || skippable || by_name) {
        Ok(Box::new(zstd::stream::read::Decoder::with_buffer(f).map_err(|e| e.to_string())?))
    } else {
        Ok(Box::new(f))
    }
}

fn valid(fen: &str, moves: &str) -> bool {
    let Ok(mut pos) = crate::rules::parse_fen(fen) else { return false };
    let mut n = 0;
    for u in moves.split_whitespace() {
        let Some(m) = crate::rules::parse_uci(&pos, u) else { return false };
        shakmaty::Position::play_unchecked(&mut pos, m);
        n += 1;
    }
    n >= 2
}

/// Builds a pack from the Lichess puzzle CSV (plain or .zst). Returns the number of puzzles.
pub fn build(src: &Path, dst: &Path, opts: &BuildOpts) -> Result<u64, String> {
    let reader = open_source(src)?;
    let mut csv = csv::ReaderBuilder::new().has_headers(true).flexible(true).from_reader(reader);
    let headers = csv.headers().map_err(|e| e.to_string())?.clone();
    let col = |name: &str| headers.iter().position(|h| h.eq_ignore_ascii_case(name));
    let c_id = col("PuzzleId").unwrap_or(0);
    let c_fen = col("FEN").ok_or("no FEN column")?;
    let c_moves = col("Moves").ok_or("no Moves column")?;
    let c_rating = col("Rating").ok_or("no Rating column")?;
    let c_pop = col("Popularity");
    let c_plays = col("NbPlays");
    let c_themes = col("Themes");

    let mut theme_ids: HashMap<String, u16> = HashMap::new();
    let mut theme_names: Vec<String> = Vec::new();
    let mut recs: Vec<Rec> = Vec::new();
    let mut rec = csv::StringRecord::new();
    let mut seen = 0u64;
    loop {
        match csv.read_record(&mut rec) {
            Ok(true) => {}
            Ok(false) => break,
            Err(_) => continue,
        }
        seen += 1;
        if seen % 500_000 == 0 {
            eprintln!("read {seen} rows, kept {}", recs.len());
        }
        let get = |i: Option<usize>| i.and_then(|i| rec.get(i)).unwrap_or("");
        let Ok(rating) = get(Some(c_rating)).trim().parse::<i32>() else { continue };
        let popularity: i32 = get(c_pop).trim().parse().unwrap_or(0);
        if popularity < opts.min_popularity {
            continue;
        }
        let fen = get(Some(c_fen)).trim();
        let moves = get(Some(c_moves)).trim();
        if opts.validate && !valid(fen, moves) {
            continue;
        }
        let mut themes = Vec::new();
        for t in get(c_themes).split_whitespace() {
            let id = *theme_ids.entry(t.to_string()).or_insert_with(|| {
                theme_names.push(t.to_string());
                (theme_names.len() - 1) as u16
            });
            themes.push(id);
        }
        recs.push(Rec {
            pid: get(Some(c_id)).trim().to_string(),
            fen: fen.to_string(),
            moves: moves.to_string(),
            rating: rating.clamp(0, 4000) as u16,
            plays: get(c_plays).trim().parse().unwrap_or(0),
            popularity,
            themes,
        });
    }
    if recs.is_empty() {
        return Err("no puzzles found".into());
    }
    // keep the most played / most liked puzzles when over the cap
    if recs.len() > opts.max_puzzles {
        recs.sort_by(|a, b| {
            (b.plays as i64 * (b.popularity as i64 + 101)).cmp(&(a.plays as i64 * (a.popularity as i64 + 101)))
        });
        recs.truncate(opts.max_puzzles);
    }

    let mut theme_counts = vec![0u32; theme_names.len()];
    for r in &recs {
        for &t in &r.themes {
            theme_counts[t as usize] += 1;
        }
    }

    // group by band, shuffle inside each band
    let mut bands: HashMap<u16, Vec<Rec>> = HashMap::new();
    for r in recs {
        bands.entry(r.rating / 50).or_default().push(r);
    }
    let mut band_keys: Vec<u16> = bands.keys().copied().collect();
    band_keys.sort();
    let mut rng = Rng(opts.seed | 1);

    let tmp = dst.with_extension("tmp");
    let mut out = BufWriter::with_capacity(1 << 20, File::create(&tmp).map_err(|e| e.to_string())?);
    out.write_all(&[0u8; 40]).map_err(|e| e.to_string())?;
    let mut offset: u64 = 40;
    let mut index: Vec<u8> = Vec::new();
    let mut nchunks: u32 = 0;
    let mut count: u64 = 0;

    for band in band_keys {
        let mut list = bands.remove(&band).unwrap();
        for i in (1..list.len()).rev() {
            let j = (rng.next() % (i as u64 + 1)) as usize;
            list.swap(i, j);
        }
        for chunk in list.chunks(CHUNK) {
            let mut text = String::with_capacity(chunk.len() * 100);
            let (mut lo, mut hi) = (0u64, 0u64);
            for r in chunk {
                text.push_str(&r.pid);
                text.push('\t');
                text.push_str(&r.fen);
                text.push('\t');
                text.push_str(&r.moves);
                text.push('\t');
                text.push_str(&r.rating.to_string());
                text.push('\t');
                for (k, t) in r.themes.iter().enumerate() {
                    if k > 0 {
                        text.push(' ');
                    }
                    text.push_str(&t.to_string());
                    if *t < 64 {
                        lo |= 1 << t;
                    } else if *t < 128 {
                        hi |= 1 << (t - 64);
                    }
                }
                text.push('\n');
            }
            let comp = zstd::bulk::compress(text.as_bytes(), opts.level).map_err(|e| e.to_string())?;
            out.write_all(&comp).map_err(|e| e.to_string())?;
            index.extend_from_slice(&offset.to_le_bytes());
            index.extend_from_slice(&(comp.len() as u32).to_le_bytes());
            index.extend_from_slice(&(chunk.len() as u32).to_le_bytes());
            index.extend_from_slice(&band.to_le_bytes());
            index.extend_from_slice(&0u16.to_le_bytes());
            index.extend_from_slice(&lo.to_le_bytes());
            index.extend_from_slice(&hi.to_le_bytes());
            offset += comp.len() as u64;
            nchunks += 1;
            count += chunk.len() as u64;
        }
    }

    let themes_offset = offset;
    for (i, name) in theme_names.iter().enumerate() {
        let b = name.as_bytes();
        out.write_all(&[b.len().min(255) as u8]).map_err(|e| e.to_string())?;
        out.write_all(&b[..b.len().min(255)]).map_err(|e| e.to_string())?;
        out.write_all(&theme_counts[i].to_le_bytes()).map_err(|e| e.to_string())?;
        offset += 1 + b.len().min(255) as u64 + 4;
    }
    let index_offset = offset;
    out.write_all(&index).map_err(|e| e.to_string())?;

    let mut f = out.into_inner().map_err(|e| e.to_string())?;
    f.seek(SeekFrom::Start(0)).map_err(|e| e.to_string())?;
    let mut header = Vec::with_capacity(40);
    header.extend_from_slice(MAGIC);
    header.extend_from_slice(&count.to_le_bytes());
    header.extend_from_slice(&nchunks.to_le_bytes());
    header.extend_from_slice(&(theme_names.len() as u32).to_le_bytes());
    header.extend_from_slice(&index_offset.to_le_bytes());
    header.extend_from_slice(&themes_offset.to_le_bytes());
    f.write_all(&header).map_err(|e| e.to_string())?;
    f.sync_all().ok();
    drop(f);
    std::fs::rename(&tmp, dst).map_err(|e| e.to_string())?;
    Ok(count)
}

/// Decompresses one chunk into its text form.
pub fn decode_chunk(data: &[u8]) -> Result<String, String> {
    let bytes = zstd::stream::decode_all(data).map_err(|e| e.to_string())?;
    String::from_utf8(bytes).map_err(|e| e.to_string())
}

/// Reader used by tests and tools (the app reads the same layout from Kotlin).
pub struct Pack {
    pub count: u64,
    pub themes: Vec<(String, u32)>,
    pub index: Vec<(u64, u32, u32, u16, u64, u64)>,
    data: Vec<u8>,
}

impl Pack {
    pub fn open(path: &Path) -> Result<Pack, String> {
        let data = std::fs::read(path).map_err(|e| e.to_string())?;
        if data.len() < 40 || &data[0..8] != MAGIC {
            return Err("not a CMPACK01 file".into());
        }
        let u64_at = |o: usize| u64::from_le_bytes(data[o..o + 8].try_into().unwrap());
        let u32_at = |o: usize| u32::from_le_bytes(data[o..o + 4].try_into().unwrap());
        let count = u64_at(8);
        let nchunks = u32_at(16) as usize;
        let nthemes = u32_at(20) as usize;
        let index_offset = u64_at(24) as usize;
        let mut o = u64_at(32) as usize;
        let mut themes = Vec::new();
        for _ in 0..nthemes {
            let l = data[o] as usize;
            let name = String::from_utf8_lossy(&data[o + 1..o + 1 + l]).to_string();
            let c = u32_at(o + 1 + l);
            themes.push((name, c));
            o += 1 + l + 4;
        }
        let mut index = Vec::new();
        for i in 0..nchunks {
            let b = index_offset + i * INDEX_ENTRY;
            let band = u16::from_le_bytes(data[b + 16..b + 18].try_into().unwrap());
            index.push((u64_at(b), u32_at(b + 8), u32_at(b + 12), band, u64_at(b + 20), u64_at(b + 28)));
        }
        Ok(Pack { count, themes, index, data })
    }

    pub fn chunk(&self, i: usize) -> Result<String, String> {
        let (off, clen, ..) = self.index[i];
        decode_chunk(&self.data[off as usize..off as usize + clen as usize])
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    const CSV: &str = "PuzzleId,FEN,Moves,Rating,RatingDeviation,Popularity,NbPlays,Themes,GameUrl,OpeningTags
00008,r6k/pp2r2p/4Rp1Q/3p4/8/1N1P2R1/PqP2bPP/7K b - - 0 24,f2g3 e6e7 b2b1 b3c1 b1c1 h6c1,1913,75,95,8000,crushing hangingPiece long middlegame,https://lichess.org/787zsVup/black#47,
0000D,5rk1/1p3ppp/pq3b2/8/8/1P1Q1N2/P4PPP/3R2K1 w - - 2 27,d3d6 f8d8 d6d8 f6d8,1505,74,96,600,advantage endgame short,https://lichess.org/F8M8OS71#53,
0001A,5rk1/1p3ppp/pq3b2/8/8/1P1Q1N2/P4PPP/3R2K1 w - - 2 27,d3d6 f8d8 d6d8 f6d8,1510,74,50,60,advantage endgame,x,
bad01,not a fen,e2e4 e7e5,1500,74,96,600,short,,
";

    #[test]
    fn build_and_read() {
        let dir = std::env::temp_dir().join(format!("cm_packfile_{}", std::process::id()));
        std::fs::create_dir_all(&dir).unwrap();
        let src = dir.join("p.csv.zst");
        let mut data = vec![0x50, 0x2A, 0x4D, 0x18, 4, 0, 0, 0, 1, 2, 3, 4]; // skippable frame like pzstd
        data.extend(zstd::encode_all(CSV.as_bytes(), 3).unwrap());
        std::fs::write(&src, data).unwrap();
        let dst = dir.join("p.pack");
        let n = build(&src, &dst, &BuildOpts { level: 3, ..Default::default() }).unwrap();
        assert_eq!(n, 3);
        let p = Pack::open(&dst).unwrap();
        assert_eq!(p.count, 3);
        assert_eq!(p.index.len(), 2); // bands 30 and 38
        let crushing = p.themes.iter().position(|(t, _)| t == "crushing").unwrap() as u64;
        let mut found = false;
        for i in 0..p.index.len() {
            let text = p.chunk(i).unwrap();
            for line in text.lines() {
                let f: Vec<_> = line.split('\t').collect();
                assert_eq!(f.len(), 5);
                if f[0] == "00008" {
                    found = true;
                    assert_eq!(f[3], "1913");
                    assert!(f[4].split(' ').any(|t| t == crushing.to_string()));
                    assert!(p.index[i].4 & (1 << crushing) != 0);
                }
            }
        }
        assert!(found);

        // cap keeps the most played
        let dst2 = dir.join("p2.pack");
        let n = build(&src, &dst2, &BuildOpts { level: 3, max_puzzles: 2, ..Default::default() }).unwrap();
        assert_eq!(n, 2);
        let p2 = Pack::open(&dst2).unwrap();
        let all: String = (0..p2.index.len()).map(|i| p2.chunk(i).unwrap()).collect();
        assert!(!all.contains("0001A"));
        std::fs::remove_dir_all(&dir).unwrap();
    }
}
