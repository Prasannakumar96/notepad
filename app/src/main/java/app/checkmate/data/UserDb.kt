package app.checkmate.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class SavedGame(
    val id: Long,
    val date: Long,
    val mode: String,
    val white: String,
    val black: String,
    val result: String,
    val reason: String,
    val pgn: String,
    val myColorWhite: Boolean?,
    val accuracyWhite: Double?,
    val accuracyBlack: Double?,
)

data class PuzzleAttempt(val puzzleId: Long, val pid: String, val rating: Int, val solved: Boolean, val date: Long, val ratingAfter: Int)

class UserDb(context: Context) : SQLiteOpenHelper(context, "user.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE games(id INTEGER PRIMARY KEY, date INTEGER, mode TEXT, white TEXT, black TEXT,
               result TEXT, reason TEXT, pgn TEXT, mycolor INTEGER, accw REAL, accb REAL)"""
        )
        db.execSQL(
            """CREATE TABLE attempts(id INTEGER PRIMARY KEY, puzzle INTEGER, pid TEXT, rating INTEGER,
               solved INTEGER, date INTEGER, after INTEGER)"""
        )
        db.execSQL("CREATE INDEX idx_attempts_puzzle ON attempts(puzzle)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun saveGame(g: SavedGame): Long {
        val v = ContentValues().apply {
            put("date", g.date); put("mode", g.mode); put("white", g.white); put("black", g.black)
            put("result", g.result); put("reason", g.reason); put("pgn", g.pgn)
            put("mycolor", g.myColorWhite?.let { if (it) 1 else 0 })
            put("accw", g.accuracyWhite); put("accb", g.accuracyBlack)
        }
        return if (g.id > 0) {
            writableDatabase.update("games", v, "id=?", arrayOf(g.id.toString())); g.id
        } else writableDatabase.insert("games", null, v)
    }

    fun setAccuracy(id: Long, w: Double, b: Double) {
        writableDatabase.execSQL("UPDATE games SET accw=?, accb=? WHERE id=?", arrayOf(w, b, id))
    }

    fun deleteGame(id: Long) { writableDatabase.delete("games", "id=?", arrayOf(id.toString())) }

    fun games(limit: Int = 200): List<SavedGame> =
        readableDatabase.rawQuery("SELECT id,date,mode,white,black,result,reason,pgn,mycolor,accw,accb FROM games ORDER BY date DESC LIMIT $limit", null).use { c ->
            buildList {
                while (c.moveToNext()) add(
                    SavedGame(
                        c.getLong(0), c.getLong(1), c.getString(2), c.getString(3), c.getString(4),
                        c.getString(5), c.getString(6) ?: "", c.getString(7),
                        if (c.isNull(8)) null else c.getInt(8) == 1,
                        if (c.isNull(9)) null else c.getDouble(9),
                        if (c.isNull(10)) null else c.getDouble(10),
                    )
                )
            }
        }

    fun addAttempt(a: PuzzleAttempt) {
        writableDatabase.insert("attempts", null, ContentValues().apply {
            put("puzzle", a.puzzleId); put("pid", a.pid); put("rating", a.rating)
            put("solved", if (a.solved) 1 else 0); put("date", a.date); put("after", a.ratingAfter)
        })
    }

    fun recentPuzzleIds(limit: Int = 500): Set<Long> =
        readableDatabase.rawQuery("SELECT puzzle FROM attempts ORDER BY id DESC LIMIT $limit", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getLong(0)) }
        }

    /** Rating after each of the last [limit] rated attempts, oldest first. */
    fun ratingHistory(limit: Int = 60): List<Int> =
        readableDatabase.rawQuery("SELECT after FROM attempts WHERE after>0 ORDER BY id DESC LIMIT $limit", null).use { c ->
            buildList { while (c.moveToNext()) add(c.getInt(0)) }
        }.reversed()

    fun puzzleStats(): Pair<Int, Int> =
        readableDatabase.rawQuery("SELECT COUNT(*), COALESCE(SUM(solved),0) FROM attempts", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) to c.getInt(1) else 0 to 0
        }
}
