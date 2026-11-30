//! Chess rules exposed to the Android app as plain strings.
//! All positions are FEN strings; all moves are UCI strings (e1g1 for castling).

use shakmaty::{
    fen::Fen, san::SanPlus, uci::UciMove, CastlingMode, Chess, Color, EnPassantMode, Move,
    Position, Role, Square,
};

pub const FLAG_CAPTURE: u32 = 1;
pub const FLAG_CHECK: u32 = 2;
pub const FLAG_CASTLE: u32 = 4;
pub const FLAG_PROMOTION: u32 = 8;
pub const FLAG_CHECKMATE: u32 = 16;
pub const FLAG_STALEMATE: u32 = 32;
pub const FLAG_INSUFFICIENT: u32 = 64;
pub const FLAG_EN_PASSANT: u32 = 128;

pub const STARTING_FEN: &str = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1";

pub fn parse_fen(fen: &str) -> Result<Chess, String> {
    let parsed = Fen::from_ascii(fen.trim().as_bytes()).map_err(|e| format!("Bad FEN: {e}"))?;
    parsed
        .into_position::<Chess>(CastlingMode::Standard)
        .map_err(|e| format!("Illegal position: {e}"))
}

pub fn to_fen(pos: &Chess) -> String {
    Fen::from_position(pos, EnPassantMode::Legal).to_string()
}

pub fn uci_of(m: Move) -> String {
    UciMove::from_move(m, CastlingMode::Standard).to_string()
}

pub fn parse_uci(pos: &Chess, uci: &str) -> Option<Move> {
    let u = UciMove::from_ascii(uci.trim().as_bytes()).ok()?;
    u.to_move(pos).ok()
}

/// Space separated list of legal moves in UCI notation.
pub fn legal_moves(fen: &str) -> String {
    match parse_fen(fen) {
        Ok(pos) => pos
            .legal_moves()
            .iter()
            .map(|m| uci_of(*m))
            .collect::<Vec<_>>()
            .join(" "),
        Err(_) => String::new(),
    }
}

fn flags_for(before: &Chess, m: Move, after: &Chess) -> u32 {
    let mut f = 0;
    if m.is_capture() {
        f |= FLAG_CAPTURE;
    }
    if matches!(m, Move::EnPassant { .. }) {
        f |= FLAG_EN_PASSANT;
    }
    if m.is_castle() {
        f |= FLAG_CASTLE;
    }
    if m.is_promotion() {
        f |= FLAG_PROMOTION;
    }
    if after.is_check() {
        f |= FLAG_CHECK;
    }
    if after.is_checkmate() {
        f |= FLAG_CHECKMATE;
    } else if after.is_stalemate() {
        f |= FLAG_STALEMATE;
    } else if after.is_insufficient_material() {
        f |= FLAG_INSUFFICIENT;
    }
    let _ = before;
    f
}

/// Plays a UCI move. Returns `newFen \t san \t flags` or None when illegal.
pub fn play(fen: &str, uci: &str) -> Option<String> {
    let pos = parse_fen(fen).ok()?;
    let m = parse_uci(&pos, uci)?;
    let san = SanPlus::from_move(pos.clone(), m).to_string();
    let mut after = pos.clone();
    after.play_unchecked(m);
    let flags = flags_for(&pos, m, &after);
    Some(format!("{}\t{}\t{}", to_fen(&after), san, flags))
}

/// 0 = ongoing, 1 = checkmate, 2 = stalemate, 3 = insufficient material, -1 = invalid.
pub fn status(fen: &str) -> i32 {
    match parse_fen(fen) {
        Ok(p) if p.is_checkmate() => 1,
        Ok(p) if p.is_stalemate() => 2,
        Ok(p) if p.is_insufficient_material() => 3,
        Ok(_) => 0,
        Err(_) => -1,
    }
}

pub fn san_to_uci(fen: &str, san: &str) -> Option<String> {
    let pos = parse_fen(fen).ok()?;
    let sp = SanPlus::from_ascii(san.trim().as_bytes()).ok()?;
    let m = sp.san.to_move(&pos).ok()?;
    Some(uci_of(m))
}

/// SAN for a UCI move in a position.
pub fn uci_to_san(fen: &str, uci: &str) -> Option<String> {
    let pos = parse_fen(fen).ok()?;
    let m = parse_uci(&pos, uci)?;
    Some(SanPlus::from_move(pos, m).to_string())
}

/// Converts a line of UCI moves into SAN (space separated), stopping at the first illegal move.
pub fn line_to_san(fen: &str, ucis: &str) -> String {
    let Ok(mut pos) = parse_fen(fen) else { return String::new() };
    let mut out = Vec::new();
    for u in ucis.split_whitespace() {
        let Some(m) = parse_uci(&pos, u) else { break };
        out.push(SanPlus::from_move_and_play_unchecked(&mut pos, m).to_string());
    }
    out.join(" ")
}

/// Empty string when the FEN describes a legal, playable position; otherwise a readable reason.
pub fn validate_fen(fen: &str) -> String {
    match parse_fen(fen) {
        Ok(_) => String::new(),
        Err(e) => e,
    }
}

pub fn piece_value(role: Role) -> i32 {
    match role {
        Role::Pawn => 1,
        Role::Knight | Role::Bishop => 3,
        Role::Rook => 5,
        Role::Queen => 9,
        Role::King => 100,
    }
}

/// Material balance from White's point of view, in pawns.
pub fn material(pos: &Chess) -> i32 {
    let b = pos.board();
    let mut s = 0;
    for sq in Square::ALL {
        if let Some(p) = b.piece_at(sq) {
            if p.role == Role::King {
                continue;
            }
            let v = piece_value(p.role);
            s += if p.color == Color::White { v } else { -v };
        }
    }
    s
}

/// True when the move leaves the moved piece en prise in a way that loses material:
/// the destination square is attacked and either undefended or attacked by a cheaper piece,
/// and the piece is worth clearly more than what it captured.
pub fn is_sacrifice(before: &Chess, m: Move) -> bool {
    let role = m.promotion().unwrap_or(m.role());
    if role == Role::King || role == Role::Pawn {
        return false;
    }
    let captured = m.capture().map(piece_value).unwrap_or(0);
    let moved_value = piece_value(role);
    if moved_value - captured < 2 {
        return false;
    }
    let mover = before.turn();
    let mut after = before.clone();
    after.play_unchecked(m);
    let to = m.to();
    let board = after.board();
    let occ = board.occupied();
    let attackers = board.attacks_to(to, !mover, occ);
    if attackers.is_empty() {
        return false;
    }
    let defenders = board.attacks_to(to, mover, occ);
    let cheapest = attackers
        .into_iter()
        .filter_map(|sq| board.piece_at(sq))
        .map(|p| piece_value(p.role))
        .min()
        .unwrap_or(100);
    defenders.is_empty() || cheapest < moved_value
}

// ---------------------------------------------------------------- PGN

/// Parses the first game of a PGN text.
/// Output lines: `H\tName\tValue`, `F\tstartFen`, `M\tuci\tsan`, and on failure a final `E\tmessage`.
pub fn parse_pgn(text: &str) -> String {
    let mut out = String::new();
    let mut headers: Vec<(String, String)> = Vec::new();
    let mut body = String::new();
    let mut in_body = false;
    for line in text.lines() {
        let t = line.trim();
        if t.starts_with('%') {
            continue;
        }
        if !in_body && t.starts_with('[') && t.ends_with(']') {
            let inner = &t[1..t.len() - 1];
            if let Some(sp) = inner.find(char::is_whitespace) {
                let name = inner[..sp].to_string();
                let val = inner[sp..].trim().trim_matches('"').replace("\\\"", "\"");
                headers.push((name, val));
            }
            continue;
        }
        if t.is_empty() {
            if in_body {
                // blank line after movetext ends the first game
                if !body.trim().is_empty() {
                    break;
                }
            }
            continue;
        }
        if in_body && t.starts_with('[') && !body.trim().is_empty() {
            break; // next game
        }
        in_body = true;
        body.push_str(line);
        body.push('\n');
    }

    let start_fen = headers
        .iter()
        .find(|(k, _)| k.eq_ignore_ascii_case("FEN"))
        .map(|(_, v)| v.clone())
        .unwrap_or_else(|| STARTING_FEN.to_string());
    for (k, v) in &headers {
        out.push_str(&format!("H\t{}\t{}\n", k, v.replace(['\t', '\n'], " ")));
    }
    let mut pos = match parse_fen(&start_fen) {
        Ok(p) => p,
        Err(e) => {
            out.push_str(&format!("E\t{e}\n"));
            return out;
        }
    };
    out.push_str(&format!("F\t{}\n", to_fen(&pos)));

    // strip comments and variations
    let mut clean = String::with_capacity(body.len());
    let mut depth = 0usize;
    let mut chars = body.chars().peekable();
    while let Some(c) = chars.next() {
        match c {
            '{' => {
                for c2 in chars.by_ref() {
                    if c2 == '}' {
                        break;
                    }
                }
                clean.push(' ');
            }
            ';' => {
                for c2 in chars.by_ref() {
                    if c2 == '\n' {
                        break;
                    }
                }
                clean.push(' ');
            }
            '(' => depth += 1,
            ')' => depth = depth.saturating_sub(1),
            _ if depth > 0 => {}
            _ => clean.push(c),
        }
    }

    for raw in clean.split_whitespace() {
        let mut tok = raw;
        if matches!(tok, "1-0" | "0-1" | "1/2-1/2" | "*") {
            break;
        }
        if tok.starts_with('$') {
            continue;
        }
        // strip move numbers like "12." "12..." "12...e5"
        if let Some(idx) = tok.find(|c: char| !c.is_ascii_digit()) {
            if idx > 0 && tok[idx..].starts_with('.') {
                tok = tok[idx..].trim_start_matches('.');
            }
        } else {
            continue; // bare number
        }
        let tok = tok.trim_end_matches(['!', '?']);
        if tok.is_empty() {
            continue;
        }
        let tok = tok.replace('0', "O"); // 0-0 castling
        let parsed = SanPlus::from_ascii(tok.as_bytes())
            .ok()
            .and_then(|s| s.san.to_move(&pos).ok());
        match parsed {
            Some(m) => {
                let uci = uci_of(m);
                let san = SanPlus::from_move_and_play_unchecked(&mut pos, m).to_string();
                out.push_str(&format!("M\t{uci}\t{san}\n"));
            }
            None => {
                out.push_str(&format!("E\tIllegal or unreadable move: {raw}\n"));
                return out;
            }
        }
    }
    out
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn start_has_20_moves() {
        assert_eq!(legal_moves(STARTING_FEN).split(' ').count(), 20);
    }

    #[test]
    fn play_and_flags() {
        let r = play(STARTING_FEN, "e2e4").unwrap();
        let parts: Vec<_> = r.split('\t').collect();
        assert_eq!(parts[1], "e4");
        assert!(parts[0].starts_with("rnbqkbnr/pppppppp/8/8/4P3/8/PPPP1PPP/RNBQKBNR b KQkq"));
        assert!(play(STARTING_FEN, "e2e5").is_none());
    }

    #[test]
    fn castling_uci() {
        let fen = "r3k2r/8/8/8/8/8/8/R3K2R w KQkq - 0 1";
        let r = play(fen, "e1g1").unwrap();
        assert!(r.contains("\tO-O\t"));
        let flags: u32 = r.split('\t').nth(2).unwrap().parse().unwrap();
        assert!(flags & FLAG_CASTLE != 0);
        assert!(legal_moves(fen).contains("e1c1"));
    }

    #[test]
    fn mate_detect() {
        // fool's mate
        let mut fen = STARTING_FEN.to_string();
        for m in ["f2f3", "e7e5", "g2g4", "d8h4"] {
            fen = play(&fen, m).unwrap().split('\t').next().unwrap().to_string();
        }
        assert_eq!(status(&fen), 1);
    }

    #[test]
    fn pgn_basic() {
        let pgn = r#"[Event "Test"]
[White "A"]

1. e4 {best} e5 2. Nf3 (2. Bc4 Nc6) Nc6 3. Bb5 a6?! $6 4. 0-0 1-0"#;
        let out = parse_pgn(pgn);
        assert!(!out.contains("\nE\t"), "{out}");
        let moves: Vec<_> = out.lines().filter(|l| l.starts_with("M\t")).collect();
        assert_eq!(moves.len(), 7);
        assert_eq!(moves[6], "M\te1g1\tO-O");
        assert!(out.contains("H\tWhite\tA"));
    }

    #[test]
    fn pgn_error() {
        let out = parse_pgn("1. e4 e5 2. Ke3 Nf6 3. Qxf7");
        assert!(out.contains("E\t"));
    }

    #[test]
    fn san_line() {
        assert_eq!(line_to_san(STARTING_FEN, "e2e4 e7e5 g1f3"), "e4 e5 Nf3");
        assert_eq!(san_to_uci(STARTING_FEN, "Nf3").unwrap(), "g1f3");
    }

    #[test]
    fn validate() {
        assert_eq!(validate_fen(STARTING_FEN), "");
        assert!(!validate_fen("8/8/8/8/8/8/8/8 w - - 0 1").is_empty());
    }

    #[test]
    fn sacrifice() {
        // Bxh7+ greek gift style: bishop to h7 defended by king only
        let fen = "rnbq1rk1/pppn1ppp/4p3/3pP3/1b1P4/2NB1N2/PPP2PPP/R1BQK2R w KQ - 0 7";
        let pos = parse_fen(fen).unwrap();
        let m = parse_uci(&pos, "d3h7").unwrap();
        assert!(is_sacrifice(&pos, m));
        let quiet = parse_uci(&pos, "e1g1").unwrap();
        assert!(!is_sacrifice(&pos, quiet));
    }
}
