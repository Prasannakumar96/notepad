package app.checkmate.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.util.Log
import java.io.File
import kotlin.random.Random

data class Puzzle(
    val id: Long,
    val pid: String,
    val fen: String,
    val moves: List<String>,
    val rating: Int,
    val themes: List<String>,
    val opening: String,
    val plays: Int,
)

data class ThemeCount(val theme: String, val count: Int)

/**
 * Offline puzzle storage. Ships with a bundled pack (assets/puzzles.db). A full Lichess pack can be
 * imported on the device; when present it is used instead.
 */
class PuzzleRepo(private val context: Context) {
    private val dir = File(context.filesDir, "puzzles").apply { mkdirs() }
    val bundledFile = File(dir, "bundled.db")
    val fullFile = File(dir, "full.db")
    private var db: SQLiteDatabase? = null
    var count: Long = 0; private set
    var usingFullPack = false; private set

    @Synchronized
    fun ensureOpen() { if (db == null) open() }

    @Synchronized
    fun open() {
        db?.close()
        db = null
        ensureBundled()
        val file = when {
            fullFile.exists() && fullFile.length() > 0 -> fullFile.also { usingFullPack = true }
            else -> bundledFile.also { usingFullPack = false }
        }
        if (!file.exists()) { count = 0; return }
        try {
            val d = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY or SQLiteDatabase.NO_LOCALIZED_COLLATORS)
            db = d
            count = d.rawQuery("SELECT v FROM meta WHERE k='count'", null).use { c ->
                if (c.moveToFirst()) c.getString(0).toLongOrNull() ?: 0 else 0
            }
        } catch (t: Throwable) {
            Log.e("PuzzleRepo", "open failed", t)
            if (file == fullFile) { fullFile.delete(); open() }
        }
    }

    private fun ensureBundled() {
        val versionFile = File(dir, "bundled.version")
        val want = try {
            context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime.toString()
        } catch (_: Throwable) { "0" }
        if (bundledFile.exists() && versionFile.exists() && versionFile.readText() == want) return
        try {
            context.assets.open("puzzles.db").use { input ->
                val tmp = File(dir, "bundled.tmp")
                tmp.outputStream().use { input.copyTo(it, 1 shl 16) }
                tmp.renameTo(bundledFile)
            }
            versionFile.writeText(want)
        } catch (t: Throwable) {
            Log.w("PuzzleRepo", "no bundled puzzles", t)
        }
    }

    fun deleteFullPack() {
        db?.close(); db = null
        fullFile.delete()
        open()
    }

    @Synchronized
    fun themes(): List<ThemeCount> {
        val d = db ?: return emptyList()
        return d.rawQuery("SELECT theme, n FROM themes ORDER BY n DESC", null).use { c ->
            buildList { while (c.moveToNext()) add(ThemeCount(c.getString(0), c.getInt(1))) }
        }
    }

    /**
     * A random puzzle with rating in [min, max], optionally with a theme. [exclude] avoids repeats.
     */
    @Synchronized
    fun random(min: Int, max: Int, theme: String? = null, exclude: Set<Long> = emptySet()): Puzzle? {
        val d = db ?: return null
        val loBand = (min / 50).coerceAtLeast(0)
        val hiBand = (max / 50).coerceAtLeast(loBand)
        val bands = (loBand..hiBand).shuffled().toMutableList()
        // widen the search if the window is empty
        for (extra in 1..12) { bands.add(loBand - extra); bands.add(hiBand + extra) }
        for (band in bands) {
            if (band < 0) continue
            repeat(3) {
                val r = Random.nextLong(0, 1L shl 31)
                val p = query(d, band, r, theme) ?: query(d, band, 0, theme)
                if (p != null && p.id !in exclude) return p
            }
        }
        return null
    }

    private fun query(d: SQLiteDatabase, band: Int, r: Long, theme: String?): Puzzle? {
        val sql = StringBuilder("SELECT id,pid,fen,moves,rating,themes,opening,plays FROM puzzles WHERE band=? AND r>=?")
        val args = arrayListOf(band.toString(), r.toString())
        if (theme != null) { sql.append(" AND themes LIKE ?"); args.add("% $theme %") }
        sql.append(" ORDER BY r LIMIT 1")
        return d.rawQuery(sql.toString(), args.toTypedArray()).use { c ->
            if (!c.moveToFirst()) null else Puzzle(
                id = c.getLong(0),
                pid = c.getString(1),
                fen = c.getString(2),
                moves = c.getString(3).trim().split(' ').filter { it.isNotEmpty() },
                rating = c.getInt(4),
                themes = c.getString(5).trim().split(' ').filter { it.isNotEmpty() },
                opening = c.getString(6) ?: "",
                plays = c.getInt(7),
            )
        }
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
