package app.checkmate.core

import android.util.LruCache

const val START_FEN = "rnbqkbnr/pppppppp/8/8/8/8/PPPPPPPP/RNBQKBNR w KQkq - 0 1"

object Flags {
    const val CAPTURE = 1
    const val CHECK = 2
    const val CASTLE = 4
    const val PROMOTION = 8
    const val CHECKMATE = 16
    const val STALEMATE = 32
    const val INSUFFICIENT = 64
    const val EN_PASSANT = 128
}

/** Squares are 0..63 with a1 = 0, b1 = 1 ... h8 = 63. */
object Sq {
    fun file(sq: Int) = sq % 8
    fun rank(sq: Int) = sq / 8
    fun of(file: Int, rank: Int) = rank * 8 + file
    fun parse(s: String): Int = of(s[0] - 'a', s[1] - '1')
    fun name(sq: Int): String = "${'a' + file(sq)}${'1' + rank(sq)}"
}

data class Ply(
    val uci: String,
    val san: String,
    val fenBefore: String,
    val fenAfter: String,
    val flags: Int,
) {
    val from: Int get() = Sq.parse(uci.substring(0, 2))
    val to: Int get() = Sq.parse(uci.substring(2, 4))
    fun has(flag: Int) = flags and flag != 0
}

/** Lightweight read-only view of a FEN for drawing and bookkeeping. */
class Fen(val fen: String) {
    private val parts = fen.trim().split(" ")
    val board: Array<Char?> = Array(64) { null }
    val whiteToMove: Boolean = parts.getOrNull(1) != "b"
    val halfmove: Int = parts.getOrNull(4)?.toIntOrNull() ?: 0
    val fullmove: Int = parts.getOrNull(5)?.toIntOrNull() ?: 1

    init {
        var rank = 7
        var file = 0
        for (c in parts[0]) {
            when {
                c == '/' -> { rank--; file = 0 }
                c.isDigit() -> file += c - '0'
                else -> {
                    if (rank in 0..7 && file in 0..7) board[Sq.of(file, rank)] = c
                    file++
                }
            }
        }
    }

    /** Position identity for repetition checks (placement, side, castling, ep). */
    val key: String get() = parts.take(4).joinToString(" ")

    fun kingSquare(white: Boolean): Int = board.indexOfFirst { it == if (white) 'K' else 'k' }

    companion object {
        fun isWhite(p: Char) = p.isUpperCase()
        fun value(p: Char): Int = when (p.lowercaseChar()) {
            'p' -> 1; 'n', 'b' -> 3; 'r' -> 5; 'q' -> 9; else -> 0
        }
    }
}

object Rules {
    private val legalCache = LruCache<String, List<String>>(64)

    fun legal(fen: String): List<String> {
        legalCache.get(fen)?.let { return it }
        val l = NativeCore.legalMoves(fen).split(' ').filter { it.length >= 4 }
        legalCache.put(fen, l)
        return l
    }

    /** from-square -> list of uci moves. */
    fun legalByFrom(fen: String): Map<Int, List<String>> =
        legal(fen).groupBy { Sq.parse(it.substring(0, 2)) }

    fun play(fen: String, uci: String): Ply? {
        val r = NativeCore.play(fen, uci)
        if (r.isEmpty()) return null
        val p = r.split('\t')
        return Ply(uci, p[1], fen, p[0], p[2].toInt())
    }

    fun status(fen: String) = NativeCore.status(fen)
}

enum class GameResult(val pgn: String) { WhiteWins("1-0"), BlackWins("0-1"), Draw("1/2-1/2"), Ongoing("*") }

data class Outcome(val result: GameResult, val reason: String)

/** A linear game (main line) with a cursor for browsing. */
class GameLine(val startFen: String = START_FEN) {
    val plies = ArrayList<Ply>()

    val fen: String get() = plies.lastOrNull()?.fenAfter ?: startFen
    fun fenAt(index: Int): String = if (index <= 0) startFen else plies[index - 1].fenAfter

    fun push(p: Ply) { plies.add(p) }
    fun truncate(n: Int) { while (plies.size > n) plies.removeAt(plies.size - 1) }

    fun outcome(): Outcome? {
        val fen = fen
        val f = Fen(fen)
        when (Rules.status(fen)) {
            1 -> return Outcome(if (f.whiteToMove) GameResult.BlackWins else GameResult.WhiteWins, "checkmate")
            2 -> return Outcome(GameResult.Draw, "stalemate")
            3 -> return Outcome(GameResult.Draw, "insufficient material")
        }
        if (f.halfmove >= 100) return Outcome(GameResult.Draw, "50-move rule")
        val key = f.key
        var count = if (Fen(startFen).key == key) 1 else 0
        for (p in plies) if (Fen(p.fenAfter).key == key) count++
        if (count >= 3) return Outcome(GameResult.Draw, "repetition")
        return null
    }

    fun toPgn(headers: Map<String, String>, result: GameResult): String {
        val sb = StringBuilder()
        val h = LinkedHashMap(headers)
        if (startFen != START_FEN) { h["SetUp"] = "1"; h["FEN"] = startFen }
        h["Result"] = result.pgn
        for ((k, v) in h) sb.append("[").append(k).append(" \"").append(v.replace("\"", "'")).append("\"]\n")
        sb.append("\n")
        val start = Fen(startFen)
        var moveNo = start.fullmove
        var white = start.whiteToMove
        plies.forEachIndexed { i, p ->
            if (white) sb.append(moveNo).append(". ") else if (i == 0) sb.append(moveNo).append("... ")
            sb.append(p.san).append(' ')
            if (!white) moveNo++
            white = !white
        }
        sb.append(result.pgn)
        return sb.toString()
    }

    companion object {
        /** Builds a game from parsed PGN output; returns line plus headers, or an error message. */
        fun fromPgn(pgn: String): Pair<GameLine?, Map<String, String>> {
            val out = NativeCore.parsePgn(pgn)
            val headers = LinkedHashMap<String, String>()
            var line: GameLine? = null
            var error: String? = null
            for (l in out.lines()) {
                val p = l.split('\t')
                when (p[0]) {
                    "H" -> if (p.size >= 3) headers[p[1]] = p[2]
                    "F" -> line = GameLine(p[1])
                    "M" -> {
                        val g = line ?: continue
                        val ply = Rules.play(g.fen, p[1]) ?: continue
                        g.push(ply)
                    }
                    "E" -> error = p.getOrNull(1)
                }
            }
            if (error != null) headers["__error"] = error
            return line to headers
        }
    }
}

/** Material captured so far, derived from the current placement. */
object Material {
    private val full = mapOf('p' to 8, 'n' to 2, 'b' to 2, 'r' to 2, 'q' to 1)

    /** Pieces of [ofWhite]'s opponent that [ofWhite] has captured, sorted by value (as piece chars). */
    fun captured(fen: Fen, byWhite: Boolean): List<Char> {
        val res = ArrayList<Char>()
        for ((p, n) in full) {
            val target = if (byWhite) p else p.uppercaseChar()
            val present = fen.board.count { it == target }
            repeat((n - present).coerceAtLeast(0)) { res.add(target) }
        }
        return res.sortedBy { Fen.value(it) }
    }

    /** Material balance in pawns from White's view. */
    fun balance(fen: Fen): Int =
        fen.board.filterNotNull().sumOf { if (Fen.isWhite(it)) Fen.value(it) else -Fen.value(it) }
}
