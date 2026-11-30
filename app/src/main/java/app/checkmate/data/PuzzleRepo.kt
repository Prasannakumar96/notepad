package app.checkmate.data

import android.content.Context
import android.content.res.AssetFileDescriptor
import android.util.Log
import android.util.LruCache
import app.checkmate.core.NativeCore
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import kotlin.random.Random

data class Puzzle(
    val id: Long,
    val pid: String,
    val fen: String,
    val moves: List<String>,
    val rating: Int,
    val themes: List<String>,
)

data class ThemeCount(val theme: String, val count: Int)

/**
 * Built-in puzzle pack (assets/puzzles.pack, stored uncompressed in the APK and read in place).
 * See native/src/packfile.rs for the format.
 */
class PuzzleRepo(private val context: Context) {
    private var afd: AssetFileDescriptor? = null
    private var channel: FileChannel? = null
    private var base = 0L

    var count: Long = 0; private set
    private var themeNames: List<String> = emptyList()
    private var themeCounts: List<Int> = emptyList()
    private var offsets = LongArray(0)
    private var clens = IntArray(0)
    private var bands = IntArray(0)
    private var maskLo = LongArray(0)
    private var maskHi = LongArray(0)

    private class Row(val pid: String, val fen: String, val moves: String, val rating: Int, val themes: IntArray)
    private val cache = LruCache<Int, List<Row>>(12)

    val isOpen: Boolean get() = channel != null

    @Synchronized
    fun ensureOpen() { if (channel == null) open() }

    @Synchronized
    fun open() {
        try {
            val fd = context.assets.openFd("puzzles.pack")
            val ch = FileInputStream(fd.fileDescriptor).channel
            afd = fd; channel = ch; base = fd.startOffset

            val header = read(0, 40)
            val magic = ByteArray(8).also { header.get(it) }
            if (String(magic) != "CMPACK01") error("bad puzzle pack")
            count = header.long
            val nchunks = header.int
            val nthemes = header.int
            val indexOffset = header.long
            val themesOffset = header.long

            val tb = read(themesOffset, (indexOffset - themesOffset).toInt())
            val names = ArrayList<String>(nthemes)
            val counts = ArrayList<Int>(nthemes)
            repeat(nthemes) {
                val len = tb.get().toInt() and 0xFF
                val b = ByteArray(len).also { tb.get(it) }
                names.add(String(b)); counts.add(tb.int)
            }
            themeNames = names; themeCounts = counts

            val ib = read(indexOffset, nchunks * 36)
            offsets = LongArray(nchunks); clens = IntArray(nchunks); bands = IntArray(nchunks)
            maskLo = LongArray(nchunks); maskHi = LongArray(nchunks)
            for (i in 0 until nchunks) {
                offsets[i] = ib.long
                clens[i] = ib.int
                ib.int // n
                bands[i] = ib.short.toInt() and 0xFFFF
                ib.short
                maskLo[i] = ib.long
                maskHi[i] = ib.long
            }
        } catch (t: Throwable) {
            Log.e("PuzzleRepo", "cannot open puzzle pack", t)
            channel = null; count = 0
        }
    }

    private fun read(offset: Long, len: Int): ByteBuffer {
        val ch = channel ?: error("closed")
        val buf = ByteBuffer.allocate(len).order(ByteOrder.LITTLE_ENDIAN)
        var pos = base + offset
        while (buf.hasRemaining()) {
            val n = ch.read(buf, pos)
            if (n <= 0) break
            pos += n
        }
        buf.flip()
        return buf
    }

    private fun chunk(i: Int): List<Row> {
        cache.get(i)?.let { return it }
        val bytes = read(offsets[i], clens[i]).array()
        val text = NativeCore.decodeChunk(bytes)
        val rows = text.split('\n').mapNotNull { line ->
            val f = line.split('\t')
            if (f.size < 5) null else Row(
                f[0], f[1], f[2], f[3].toIntOrNull() ?: 1500,
                if (f[4].isBlank()) IntArray(0) else f[4].split(' ').mapNotNull { it.toIntOrNull() }.toIntArray()
            )
        }
        cache.put(i, rows)
        return rows
    }

    private fun chunkHasTheme(i: Int, t: Int): Boolean = when {
        t < 64 -> (maskLo[i] ushr t) and 1L == 1L
        t < 128 -> (maskHi[i] ushr (t - 64)) and 1L == 1L
        else -> true
    }

    @Synchronized
    fun themes(): List<ThemeCount> =
        themeNames.indices.map { ThemeCount(themeNames[it], themeCounts[it]) }.sortedByDescending { it.count }

    /** A random puzzle rated within [min, max] (widened if needed), optionally of one theme. */
    @Synchronized
    fun random(min: Int, max: Int, theme: String? = null, exclude: Set<Long> = emptySet()): Puzzle? {
        if (channel == null) return null
        val tid = theme?.let { themeNames.indexOf(it) }?.takeIf { it >= 0 }
        if (theme != null && tid == null) return null
        for (widen in 0..12) {
            val lo = (min - widen * 50) / 50
            val hi = (max + widen * 50) / 50
            val candidates = bands.indices.filter { bands[it] in lo..hi && (tid == null || chunkHasTheme(it, tid)) }
            if (candidates.isEmpty()) continue
            repeat(6) {
                val c = candidates[Random.nextInt(candidates.size)]
                val rows = chunk(c)
                val ok = rows.indices.filter { i ->
                    val r = rows[i]
                    (tid == null || tid in r.themes) &&
                        (widen > 0 || r.rating in min..max) &&
                        ((c.toLong() shl 16) or i.toLong()) !in exclude
                }
                if (ok.isNotEmpty()) {
                    val i = ok[Random.nextInt(ok.size)]
                    val r = rows[i]
                    return Puzzle(
                        id = (c.toLong() shl 16) or i.toLong(),
                        pid = r.pid,
                        fen = r.fen,
                        moves = r.moves.split(' ').filter { it.isNotEmpty() },
                        rating = r.rating,
                        themes = r.themes.map { themeNames.getOrElse(it) { "" } }.filter { it.isNotEmpty() },
                    )
                }
            }
        }
        return null
    }

    companion object {
        private val names = mapOf(
            "mateIn1" to "Mate in 1", "mateIn2" to "Mate in 2", "mateIn3" to "Mate in 3",
            "mateIn4" to "Mate in 4", "mateIn5" to "Mate in 5+", "oneMove" to "One move",
            "short" to "Short", "long" to "Long", "veryLong" to "Very long",
            "middlegame" to "Middlegame", "endgame" to "Endgame", "opening" to "Opening",
            "crushing" to "Crushing", "advantage" to "Advantage", "equality" to "Equality",
            "hangingPiece" to "Hanging piece", "backRankMate" to "Back-rank mate",
            "smotheredMate" to "Smothered mate", "doubleCheck" to "Double check",
            "enPassant" to "En passant", "xRayAttack" to "X-ray attack",
            "kingsideAttack" to "Kingside attack", "queensideAttack" to "Queenside attack",
        )

        fun themeName(t: String): String = names[t]
            ?: t.replace(Regex("([a-z])([A-Z0-9])"), "$1 $2").replaceFirstChar { it.uppercase() }
    }
}
