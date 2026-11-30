package app.checkmate.data

import android.content.Context
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.graphics.Color

data class BoardTheme(val name: String, val light: Color, val dark: Color)

object BoardThemes {
    val all = listOf(
        BoardTheme("Meadow", Color(0xFFEBECD0), Color(0xFF739552)),
        BoardTheme("Walnut", Color(0xFFF0D9B5), Color(0xFFB58863)),
        BoardTheme("Ocean", Color(0xFFDEE3E6), Color(0xFF8CA2AD)),
        BoardTheme("Slate", Color(0xFFD9DDE3), Color(0xFF7D8796)),
        BoardTheme("Amethyst", Color(0xFFE8E0F0), Color(0xFF8B74A8)),
        BoardTheme("Coral", Color(0xFFF3E3D3), Color(0xFFD08A6E)),
        BoardTheme("Ice", Color(0xFFE6F0F7), Color(0xFF7FA6C2)),
        BoardTheme("Sand", Color(0xFFF4E9CF), Color(0xFFC9A66B)),
        BoardTheme("Rosewood", Color(0xFFEED9C4), Color(0xFF9E5E4B)),
        BoardTheme("Midnight", Color(0xFF9DA7B4), Color(0xFF4B5766)),
        BoardTheme("Mint", Color(0xFFE4F2E4), Color(0xFF6FA58B)),
        BoardTheme("Tournament", Color(0xFFF4F4F0), Color(0xFF5E8C61)),
    )
}

data class PieceSet(val id: String, val label: String, val credit: String)

object PieceSets {
    val all = listOf(
        PieceSet("cburnett", "Classic", "Colin M.L. Burnett — GPLv2+"),
        PieceSet("merida", "Merida", "Armando Hernandez Marroquin — GPLv2+"),
        PieceSet("chessnut", "Chessnut", "Alexis Luengas — Apache 2.0"),
        PieceSet("mpchess", "Modern", "Maxime Chupin — GPLv3+"),
        PieceSet("fantasy", "Fantasy", "Maurizio Monge — MIT"),
        PieceSet("spatial", "Spatial", "Maurizio Monge — MIT"),
        PieceSet("celtic", "Celtic", "Maurizio Monge — MIT"),
        PieceSet("rhosgfx", "Cartoon", "RhosGFX — CC0"),
    )
}

/** Persisted user settings, observable from Compose. */
class Settings(context: Context) {
    private val sp = context.getSharedPreferences("checkmate", Context.MODE_PRIVATE)

    private fun int(key: String, def: Int) = mutableStateOf(sp.getInt(key, def))
    private fun bool(key: String, def: Boolean) = mutableStateOf(sp.getBoolean(key, def))
    private fun str(key: String, def: String) = mutableStateOf(sp.getString(key, def) ?: def)

    private val _board = int("board", 0)
    private val _pieces = str("pieces", "cburnett")
    private val _sound = bool("sound", true)
    private val _haptics = bool("haptics", true)
    private val _coords = bool("coords", true)
    private val _legal = bool("legal", true)
    private val _anim = bool("anim", true)
    private val _autoQueen = bool("autoQueen", false)
    private val _puzzleRating = int("puzzleRating", 1200)
    private val _puzzleCount = int("puzzleCount", 0)
    private val _rush5 = int("rush5", 0)
    private val _rush3 = int("rush3", 0)
    private val _rushSurvival = int("rushSurvival", 0)
    private val _botIndex = int("bot", 3)
    private val _reviewDepth = int("reviewDepth", 1)
    private val _threads = int("threads", 0)
    private val _hash = int("hash", 0)
    private val _streak = int("streak", 0)

    var boardIndex: Int
        get() = _board.value
        set(v) { _board.value = v; sp.edit().putInt("board", v).apply() }
    val boardTheme: BoardTheme get() = BoardThemes.all[boardIndex.coerceIn(0, BoardThemes.all.lastIndex)]

    var pieceSet: String
        get() = _pieces.value
        set(v) { _pieces.value = v; sp.edit().putString("pieces", v).apply() }

    var sound: Boolean
        get() = _sound.value
        set(v) { _sound.value = v; sp.edit().putBoolean("sound", v).apply() }
    var haptics: Boolean
        get() = _haptics.value
        set(v) { _haptics.value = v; sp.edit().putBoolean("haptics", v).apply() }
    var coordinates: Boolean
        get() = _coords.value
        set(v) { _coords.value = v; sp.edit().putBoolean("coords", v).apply() }
    var showLegal: Boolean
        get() = _legal.value
        set(v) { _legal.value = v; sp.edit().putBoolean("legal", v).apply() }
    var animations: Boolean
        get() = _anim.value
        set(v) { _anim.value = v; sp.edit().putBoolean("anim", v).apply() }
    var autoQueen: Boolean
        get() = _autoQueen.value
        set(v) { _autoQueen.value = v; sp.edit().putBoolean("autoQueen", v).apply() }

    var puzzleRating: Int
        get() = _puzzleRating.value
        set(v) { _puzzleRating.value = v; sp.edit().putInt("puzzleRating", v).apply() }
    var puzzleCount: Int
        get() = _puzzleCount.value
        set(v) { _puzzleCount.value = v; sp.edit().putInt("puzzleCount", v).apply() }
    var puzzleStreak: Int
        get() = _streak.value
        set(v) { _streak.value = v; sp.edit().putInt("streak", v).apply() }
    var rush5Best: Int
        get() = _rush5.value
        set(v) { _rush5.value = v; sp.edit().putInt("rush5", v).apply() }
    var rush3Best: Int
        get() = _rush3.value
        set(v) { _rush3.value = v; sp.edit().putInt("rush3", v).apply() }
    var rushSurvivalBest: Int
        get() = _rushSurvival.value
        set(v) { _rushSurvival.value = v; sp.edit().putInt("rushSurvival", v).apply() }

    var botIndex: Int
        get() = _botIndex.value
        set(v) { _botIndex.value = v; sp.edit().putInt("bot", v).apply() }

    /** 0 fast, 1 standard, 2 deep */
    var reviewDepth: Int
        get() = _reviewDepth.value
        set(v) { _reviewDepth.value = v; sp.edit().putInt("reviewDepth", v).apply() }

    /** 0 = automatic */
    var engineThreads: Int
        get() = _threads.value
        set(v) { _threads.value = v; sp.edit().putInt("threads", v).apply() }
    var engineHash: Int
        get() = _hash.value
        set(v) { _hash.value = v; sp.edit().putInt("hash", v).apply() }
}
