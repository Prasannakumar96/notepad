package app.checkmate.engine

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import app.checkmate.core.Fen
import app.checkmate.core.Rules
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.BufferedWriter
import java.io.File
import kotlin.concurrent.thread
import kotlin.random.Random

/** Score from the side to move. */
data class Score(val cp: Int?, val mate: Int?) {
    /** Centipawns from the side to move, mates mapped to large values. */
    fun toCp(): Int = when {
        mate == null -> cp ?: 0
        mate == 0 -> -100_000
        mate > 0 -> 100_000 - mate
        else -> -100_000 - mate
    }

    fun forWhite(whiteToMove: Boolean): Score =
        if (whiteToMove) this else Score(cp?.let { -it }, mate?.let { -it })

    /** "+1.25", "-0.40", "M3", "-M2" (from this score's point of view). */
    fun label(): String = when {
        mate != null -> if (mate >= 0) "M${mate}" else "-M${-mate}"
        else -> {
            val v = (cp ?: 0) / 100.0
            (if (v > 0) "+" else "") + String.format("%.2f", v)
        }
    }

    fun uciToken(): String = if (mate != null) "mate $mate" else "cp ${cp ?: 0}"
}

data class PvLine(val multipv: Int, val depth: Int, val score: Score, val pv: List<String>)

data class SearchResult(val bestMove: String?, val lines: List<PvLine>) {
    val top: PvLine? get() = lines.minByOrNull { it.multipv }
}

/** Computer opponent definition. */
data class Bot(
    val name: String,
    val elo: Int,
    val blurb: String,
    val skill: Int = 20,
    val limitElo: Int? = null,
    val depth: Int? = null,
    val movetimeMs: Long = 600,
    val randomness: Double = 0.0,
)

object Bots {
    val all = listOf(
        Bot("Pip", 400, "Just learned how the horsey moves.", skill = 0, depth = 1, movetimeMs = 60, randomness = 0.35),
        Bot("Nova", 700, "Likes to attack, forgets to defend.", skill = 0, depth = 2, movetimeMs = 100, randomness = 0.15),
        Bot("Juno", 1000, "Solid club beginner.", skill = 2, depth = 4, movetimeMs = 200, randomness = 0.05),
        Bot("Atlas", 1350, "Knows the openings, punishes hung pieces.", limitElo = 1350, movetimeMs = 400),
        Bot("Vega", 1600, "Tactical and tricky.", limitElo = 1600, movetimeMs = 500),
        Bot("Orion", 2000, "Expert-level play.", limitElo = 2000, movetimeMs = 600),
        Bot("Lyra", 2400, "Master strength. Good luck.", limitElo = 2400, movetimeMs = 800),
        Bot("Titan", 2850, "World-class engine play.", limitElo = 2850, movetimeMs = 1000),
        Bot("Stockfish 19", 3500, "Full strength. No limits.", movetimeMs = 1500),
    )

    fun custom(elo: Int) = Bot("Custom", elo, "Stockfish limited to $elo Elo.", limitElo = elo.coerceIn(1320, 3190), movetimeMs = 600)
}

/**
 * A single Stockfish 19 process speaking UCI. All searches are serialized by a mutex; cancelling the
 * calling coroutine stops the search cleanly.
 */
class Engine(private val context: Context) {
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private var lines = Channel<String>(Channel.UNLIMITED)
    private val mutex = Mutex()

    var engineName: String = "Stockfish 19"; private set
    var threads: Int = defaultThreads(); private set
    var hashMb: Int = defaultHash(); private set
    var lastError: String? = null; private set

    private fun libDir() = File(context.applicationInfo.nativeLibraryDir)

    fun binary(): File? {
        val dotprod = File(libDir(), "libstockfish_dotprod.so")
        val plain = File(libDir(), "libstockfish.so")
        return when {
            dotprod.exists() && cpuHasDotProd() -> dotprod
            plain.exists() -> plain
            dotprod.exists() -> dotprod
            else -> null
        }
    }

    val available: Boolean get() = binary() != null

    private fun cpuHasDotProd(): Boolean = try {
        File("/proc/cpuinfo").readText().split('\n')
            .any { it.startsWith("Features") && it.split(' ', '\t').contains("asimddp") }
    } catch (_: Throwable) { false }

    private fun defaultThreads(): Int = (Runtime.getRuntime().availableProcessors() - 1).coerceIn(1, 8)

    private fun defaultHash(): Int {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        val mi = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        val totalMb = mi.totalMem / (1024 * 1024)
        return when {
            totalMb >= 7000 -> 256
            totalMb >= 3500 -> 128
            else -> 64
        }
    }

    fun configure(threads: Int, hashMb: Int) {
        this.threads = threads
        this.hashMb = hashMb
        writer?.let {
            send("setoption name Threads value $threads")
            send("setoption name Hash value $hashMb")
        }
    }

    private fun send(cmd: String) {
        val w = writer ?: return
        try {
            w.write(cmd); w.write("\n"); w.flush()
        } catch (t: Throwable) {
            Log.w("Engine", "write failed: $cmd", t)
            process = null
        }
    }

    private suspend fun waitFor(timeoutMs: Long, pred: (String) -> Boolean): Boolean =
        withTimeoutOrNull(timeoutMs) {
            var found = false
            while (!found) {
                val l = lines.receiveCatching().getOrNull() ?: break
                found = pred(l)
            }
            found
        } ?: false

    private suspend fun ensureStarted(): Boolean = withContext(Dispatchers.IO) {
        if (process?.isAlive == true) return@withContext true
        val bin = binary() ?: run { lastError = "Stockfish binary missing"; return@withContext false }
        try {
            lines = Channel(Channel.UNLIMITED)
            val p = ProcessBuilder(bin.absolutePath).redirectErrorStream(true).start()
            process = p
            writer = p.outputStream.bufferedWriter()
            val ch = lines
            thread(isDaemon = true, name = "stockfish-out") {
                try {
                    p.inputStream.bufferedReader().forEachLine { ch.trySend(it) }
                } catch (_: Throwable) {
                }
                ch.close()
            }
            send("uci")
            val ok = waitFor(10_000) { l ->
                if (l.startsWith("id name ")) engineName = l.removePrefix("id name ").trim()
                l == "uciok"
            }
            if (!ok) { lastError = "Engine did not answer"; return@withContext false }
            File(libDir(), "libnnue_big.so").takeIf { it.exists() }?.let { send("setoption name EvalFile value ${it.absolutePath}") }
            File(libDir(), "libnnue_small.so").takeIf { it.exists() }?.let { send("setoption name EvalFileSmall value ${it.absolutePath}") }
            send("setoption name Threads value $threads")
            send("setoption name Hash value $hashMb")
            send("isready")
            waitFor(10_000) { it == "readyok" }
        } catch (t: Throwable) {
            lastError = t.message
            Log.e("Engine", "start failed", t)
            process = null
            false
        }
    }

    private fun drain() {
        while (lines.tryReceive().isSuccess) { /* discard */ }
    }

    suspend fun newGame() {
        mutex.withLock {
            if (ensureStarted()) {
                withContext(Dispatchers.IO) {
                    drain(); send("ucinewgame"); send("isready"); waitFor(5000) { it == "readyok" }
                }
            }
        }
    }

    /**
     * Runs a search. [movetimeMs] null with [depth] null means infinite (until cancelled).
     * [onUpdate] receives the current lines (sorted by multipv) at most every ~120 ms.
     */
    suspend fun search(
        fen: String,
        multiPv: Int = 1,
        movetimeMs: Long? = null,
        depth: Int? = null,
        skill: Int = 20,
        limitElo: Int? = null,
        onUpdate: ((List<PvLine>) -> Unit)? = null,
    ): SearchResult? = mutex.withLock {
        if (!ensureStarted()) return@withLock null
        withContext(Dispatchers.IO) {
            drain()
            send("setoption name MultiPV value $multiPv")
            if (limitElo != null) {
                send("setoption name Skill Level value 20")
                send("setoption name UCI_LimitStrength value true")
                send("setoption name UCI_Elo value $limitElo")
            } else {
                send("setoption name UCI_LimitStrength value false")
                send("setoption name Skill Level value $skill")
            }
            send("position fen $fen")
            val go = buildString {
                append("go")
                if (depth != null) append(" depth ").append(depth)
                if (movetimeMs != null) append(" movetime ").append(movetimeMs)
                if (depth == null && movetimeMs == null) append(" infinite")
            }
            send(go)
            val current = HashMap<Int, PvLine>()
            var lastEmit = 0L
            var best: String? = null
            var finished = false
            try {
                while (true) {
                    val l = lines.receiveCatching().getOrNull() ?: break
                    if (l.startsWith("bestmove")) {
                        best = l.split(' ').getOrNull(1)?.takeIf { it != "(none)" }
                        finished = true
                        break
                    }
                    if (l.startsWith("info") && l.contains(" pv ")) {
                        parseInfo(l)?.let { current[it.multipv] = it }
                        val now = System.currentTimeMillis()
                        if (onUpdate != null && now - lastEmit > 120) {
                            lastEmit = now
                            onUpdate(current.values.sortedBy { it.multipv })
                        }
                    }
                }
            } finally {
                if (!finished) {
                    withContext(NonCancellable) {
                        send("stop")
                        waitFor(3000) { it.startsWith("bestmove") }
                    }
                }
            }
            val sorted = current.values.sortedBy { it.multipv }
            onUpdate?.invoke(sorted)
            SearchResult(best ?: sorted.firstOrNull()?.pv?.firstOrNull(), sorted)
        }
    }

    /** Picks a move for a computer opponent. */
    suspend fun botMove(fen: String, bot: Bot): String? {
        val legal = Rules.legal(fen)
        if (legal.isEmpty()) return null
        if (bot.randomness > 0 && Random.nextDouble() < bot.randomness) {
            // Weak bots occasionally prefer captures/checks, otherwise anything.
            return legal.random()
        }
        val r = search(fen, 1, movetimeMs = bot.movetimeMs, depth = bot.depth, skill = bot.skill, limitElo = bot.limitElo)
        return r?.bestMove ?: legal.random()
    }

    fun shutdown() {
        try { send("quit") } catch (_: Throwable) {}
        process?.destroy()
        process = null
    }

    companion object {
        fun parseInfo(l: String): PvLine? {
            val t = l.split(' ')
            var depth = 0
            var multipv = 1
            var cp: Int? = null
            var mate: Int? = null
            var pv: List<String> = emptyList()
            var i = 1
            while (i < t.size) {
                when (t[i]) {
                    "depth" -> { depth = t.getOrNull(i + 1)?.toIntOrNull() ?: 0; i++ }
                    "multipv" -> { multipv = t.getOrNull(i + 1)?.toIntOrNull() ?: 1; i++ }
                    "score" -> {
                        when (t.getOrNull(i + 1)) {
                            "cp" -> cp = t.getOrNull(i + 2)?.toIntOrNull()
                            "mate" -> mate = t.getOrNull(i + 2)?.toIntOrNull()
                        }
                        i += 2
                    }
                    "pv" -> { pv = t.subList(i + 1, t.size); i = t.size }
                }
                i++
            }
            if (cp == null && mate == null) return null
            return PvLine(multipv, depth, Score(cp, mate), pv)
        }

        /** Whether the side to move in [fen] is white. */
        fun whiteToMove(fen: String) = Fen(fen).whiteToMove
    }
}
