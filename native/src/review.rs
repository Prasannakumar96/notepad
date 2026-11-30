//! Game review: turns engine evaluations into move classifications and accuracy scores.
//!
//! Input (one line per position, positions 0..=n):
//!   line 0: start FEN
//!   then for every position i: `played best kind value [kind2 value2]`
//!     - `played`  the UCI move actually played from position i ("-" for the final position)
//!     - `best`    the engine's best move in position i ("-" if none)
//!     - `kind value` the engine score of position i from the side to move: `cp 34` or `mate -3`
//!     - optional second-best line score in the same form (MultiPV 2)
//!
//! Output, one line per played move:
//!   `ply \t class \t moveAccuracy \t winBefore \t winAfter`   (win% from the mover's side)
//! followed by `A \t whiteAccuracy \t blackAccuracy` and `C \t color \t class \t count` lines.

use crate::rules::{is_sacrifice, parse_fen, parse_uci};
use shakmaty::{Color, Position};

#[derive(Clone, Copy, Debug, PartialEq)]
pub enum Score {
    Cp(i32),
    Mate(i32),
}

impl Score {
    fn parse(kind: &str, val: &str) -> Option<Score> {
        let v: i32 = val.parse().ok()?;
        match kind {
            "cp" => Some(Score::Cp(v)),
            "mate" => Some(Score::Mate(v)),
            _ => None,
        }
    }

    /// Centipawns from the side to move, mates mapped to large values.
    pub fn to_cp(self) -> i32 {
        match self {
            Score::Cp(c) => c,
            Score::Mate(0) => -100_000,
            Score::Mate(m) if m > 0 => 100_000 - m,
            Score::Mate(m) => -100_000 - m,
        }
    }
}

/// Lichess win-probability model (0..100) for a centipawn score.
pub fn win_pct(cp: i32) -> f64 {
    let c = cp.clamp(-1000, 1000) as f64;
    50.0 + 50.0 * (2.0 / (1.0 + (-0.003_682_08 * c).exp()) - 1.0)
}

/// Lichess per-move accuracy from win% lost.
pub fn move_accuracy(win_loss: f64) -> f64 {
    (103.1668 * (-0.04354 * win_loss.max(0.0)).exp() - 3.1669 + 1.0).clamp(0.0, 100.0)
}

#[derive(Clone, Copy, Debug, PartialEq, Eq, Hash)]
pub enum Class {
    Brilliant,
    Great,
    Best,
    Excellent,
    Good,
    Inaccuracy,
    Mistake,
    Miss,
    Blunder,
}

impl Class {
    pub fn name(self) -> &'static str {
        match self {
            Class::Brilliant => "brilliant",
            Class::Great => "great",
            Class::Best => "best",
            Class::Excellent => "excellent",
            Class::Good => "good",
            Class::Inaccuracy => "inaccuracy",
            Class::Mistake => "mistake",
            Class::Miss => "miss",
            Class::Blunder => "blunder",
        }
    }
    pub const ALL: [Class; 9] = [
        Class::Brilliant,
        Class::Great,
        Class::Best,
        Class::Excellent,
        Class::Good,
        Class::Inaccuracy,
        Class::Mistake,
        Class::Miss,
        Class::Blunder,
    ];
}

struct Row {
    played: Option<String>,
    best: Option<String>,
    score: Score,
    second: Option<Score>,
}

fn harmonic_mixed(v: &[f64]) -> f64 {
    if v.is_empty() {
        return 0.0;
    }
    let mean = v.iter().sum::<f64>() / v.len() as f64;
    let harm = v.len() as f64 / v.iter().map(|x| 1.0 / x.max(1.0)).sum::<f64>();
    (mean + harm) / 2.0
}

pub fn review(input: &str) -> Result<String, String> {
    let mut lines = input.lines().filter(|l| !l.trim().is_empty());
    let fen = lines.next().ok_or("empty input")?;
    let mut pos = parse_fen(fen)?;
    let mut rows = Vec::new();
    for l in lines {
        let p: Vec<&str> = l.split_whitespace().collect();
        if p.len() < 4 {
            return Err(format!("bad line: {l}"));
        }
        let opt = |s: &str| if s == "-" { None } else { Some(s.to_string()) };
        let score = Score::parse(p[2], p[3]).ok_or(format!("bad score: {l}"))?;
        let second = if p.len() >= 6 { Score::parse(p[4], p[5]) } else { None };
        rows.push(Row { played: opt(p[0]), best: opt(p[1]), score, second });
    }

    let mut out = String::new();
    let mut acc_white = Vec::new();
    let mut acc_black = Vec::new();
    let mut counts: std::collections::HashMap<(Color, Class), u32> = Default::default();
    let mut prev_class: Option<Class> = None;

    for i in 0..rows.len() {
        let Some(played) = rows[i].played.clone() else { break };
        let Some(next) = rows.get(i + 1) else { break };
        let mover = pos.turn();
        let m = parse_uci(&pos, &played).ok_or(format!("illegal move at ply {}: {played}", i + 1))?;

        let win_before = win_pct(rows[i].score.to_cp());
        // next position is evaluated from the opponent's side
        let win_after = 100.0 - win_pct(next.score.to_cp());
        let loss = (win_before - win_after).max(0.0);
        let is_best = rows[i].best.as_deref() == Some(played.as_str());

        let mut class = if is_best || loss < 1.0 {
            Class::Best
        } else if loss < 2.5 {
            Class::Excellent
        } else if loss < 6.0 {
            Class::Good
        } else if loss < 12.0 {
            Class::Inaccuracy
        } else if loss < 22.0 {
            Class::Mistake
        } else {
            Class::Blunder
        };

        if class == Class::Best {
            let sac = is_sacrifice(&pos, m);
            if sac && win_after >= 50.0 && win_before < 97.0 {
                class = Class::Brilliant;
            } else if is_best {
                if let Some(second) = rows[i].second {
                    let gap = win_before - win_pct(second.to_cp());
                    if gap >= 12.0 && win_after >= 45.0 && win_before < 97.0 {
                        class = Class::Great;
                    }
                }
            }
        }

        // failing to punish an opponent's error
        if matches!(prev_class, Some(Class::Mistake) | Some(Class::Blunder))
            && matches!(class, Class::Inaccuracy | Class::Mistake)
            && loss >= 8.0
        {
            class = Class::Miss;
        }

        let acc = move_accuracy(loss);
        if mover == Color::White {
            acc_white.push(acc);
        } else {
            acc_black.push(acc);
        }
        *counts.entry((mover, class)).or_default() += 1;
        out.push_str(&format!(
            "{}\t{}\t{:.1}\t{:.1}\t{:.1}\n",
            i + 1,
            class.name(),
            acc,
            win_before,
            win_after
        ));
        prev_class = Some(class);
        pos.play_unchecked(m);
    }

    out.push_str(&format!(
        "A\t{:.1}\t{:.1}\n",
        harmonic_mixed(&acc_white),
        harmonic_mixed(&acc_black)
    ));
    for color in [Color::White, Color::Black] {
        for c in Class::ALL {
            let n = counts.get(&(color, c)).copied().unwrap_or(0);
            out.push_str(&format!(
                "C\t{}\t{}\t{}\n",
                if color == Color::White { "w" } else { "b" },
                c.name(),
                n
            ));
        }
    }
    Ok(out)
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::rules::STARTING_FEN;

    #[test]
    fn win_curve() {
        assert!((win_pct(0) - 50.0).abs() < 1e-9);
        assert!(win_pct(300) > 70.0 && win_pct(300) < 80.0);
        assert!(win_pct(100_000) > 97.0);
        assert!((move_accuracy(0.0) - 100.0).abs() < 0.01);
    }

    #[test]
    fn classifies_blunder_and_best() {
        // 1.e4 (best) e5 2.Qh5 Nc6 3.Bc4 Nf6?? 4.Qxf7#
        let input = format!(
            "{STARTING_FEN}\n\
             e2e4 e2e4 cp 30\n\
             e7e5 e7e5 cp -30\n\
             d1h5 g1f3 cp 35\n\
             b8c6 b8c6 cp 0\n\
             f1c4 f1c4 cp 20\n\
             g8f6 g7g6 cp -40\n\
             h5f7 h5f7 mate 1\n\
             - - mate 0\n"
        );
        let out = review(&input).unwrap();
        let lines: Vec<_> = out.lines().collect();
        assert!(lines[0].contains("\tbest\t"), "{out}");
        assert!(lines[5].contains("\tblunder\t"), "{out}");
        assert!(lines[6].contains("\tbest\t") || lines[6].contains("\tgreat\t"), "{out}");
        assert!(out.contains("A\t"));
    }
}
