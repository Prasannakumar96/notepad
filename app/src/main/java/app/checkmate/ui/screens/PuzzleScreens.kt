package app.checkmate.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.checkmate.AppGraph
import app.checkmate.audio.Sfx
import app.checkmate.core.Fen
import app.checkmate.core.Flags
import app.checkmate.core.GameLine
import app.checkmate.core.Ply
import app.checkmate.core.Rules
import app.checkmate.core.START_FEN
import app.checkmate.core.Sq
import app.checkmate.data.Puzzle
import app.checkmate.data.PuzzleAttempt
import app.checkmate.data.PuzzleRepo
import app.checkmate.data.ThemeCount
import app.checkmate.ui.BarAction
import app.checkmate.ui.BigButton
import app.checkmate.ui.Feedback
import app.checkmate.ui.Navigator
import app.checkmate.ui.Pill
import app.checkmate.ui.Screen
import app.checkmate.ui.SecondaryButton
import app.checkmate.ui.TopBar
import app.checkmate.ui.board.ChessBoard
import app.checkmate.ui.theme.Palette
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.pow
import kotlin.math.roundToInt

enum class PStatus { Loading, Intro, Playing, Correct, Wrong, Solved, Revealed, Empty }

/** One puzzle being solved: Lichess format (first move is the opponent's setup move). */
class PuzzleSession {
    var puzzle by mutableStateOf<Puzzle?>(null)
    val line = mutableStateListOf<Ply>()
    var startFen by mutableStateOf(START_FEN)
    var idx by mutableIntStateOf(0)
    var status by mutableStateOf(PStatus.Loading)
    var wrongSquare by mutableStateOf<Int?>(null)
    var hint by mutableStateOf<Int?>(null)
    var failed = false
    var hinted = false
    var recorded = false

    val fen: String get() = if (line.isEmpty()) startFen else line[line.lastIndex].fenAfter
    val userWhite: Boolean get() = !Fen(startFen).whiteToMove
    val last: Ply? get() = if (line.isEmpty()) null else line[line.lastIndex]

    fun load(p: Puzzle) {
        puzzle = p; startFen = p.fen; line.clear(); idx = 0
        status = PStatus.Intro; failed = false; hinted = false; recorded = false
        wrongSquare = null; hint = null
    }

    fun playExpected(): Ply? {
        val p = puzzle ?: return null
        val u = p.moves.getOrNull(idx) ?: return null
        val ply = Rules.play(fen, u) ?: return null
        line.add(ply); idx++
        return ply
    }

    /** 0 wrong, 1 correct and continues, 2 solved. */
    fun userMove(uci: String): Pair<Int, Ply?> {
        val p = puzzle ?: return 0 to null
        val expected = p.moves.getOrNull(idx) ?: return 0 to null
        val ply = Rules.play(fen, uci) ?: return 0 to null
        line.add(ply)
        val ok = uci == expected || ply.has(Flags.CHECKMATE)
        if (!ok) { failed = true; return 0 to ply }
        idx++
        hint = null
        return (if (idx >= p.moves.size || ply.has(Flags.CHECKMATE)) 2 else 1) to ply
    }

    fun undoLast() { if (line.isNotEmpty()) line.removeAt(line.lastIndex) }

    fun showHint() {
        val u = puzzle?.moves?.getOrNull(idx) ?: return
        hint = Sq.parse(u.substring(0, 2)); hinted = true
    }
}

/** Loads a puzzle off the main thread and plays the setup move. */
private suspend fun startPuzzle(s: PuzzleSession, min: Int, max: Int, theme: String?, exclude: MutableSet<Long>): Boolean {
    s.status = PStatus.Loading
    val p = withContext(Dispatchers.IO) {
        AppGraph.puzzles.ensureOpen()
        if (exclude.isEmpty()) exclude.addAll(AppGraph.userDb.recentPuzzleIds(800))
        AppGraph.puzzles.random(min, max, theme, exclude)
    }
    if (p == null) { s.status = PStatus.Empty; return false }
    exclude.add(p.id)
    s.load(p)
    delay(450)
    s.playExpected()?.let { AppGraph.sounds.move(it.flags, false) }
    s.status = PStatus.Playing
    return true
}

private fun expectedScore(user: Int, puzzle: Int) = 1.0 / (1.0 + 10.0.pow((puzzle - user) / 400.0))

class PuzzleState(val theme: String?) {
    val session = PuzzleSession()
    val seen = HashSet<Long>()
    var delta by mutableIntStateOf(0)
    var started = false
}

@Composable
fun PuzzleScreen(nav: Navigator, st: PuzzleState) {
    val s = st.session
    val settings = AppGraph.settings
    val view = LocalView.current
    val scope = rememberCoroutineScope()

    fun record(solved: Boolean) {
        if (s.recorded) return
        s.recorded = true
        val p = s.puzzle ?: return
        val user = settings.puzzleRating
        val k = if (settings.puzzleCount < 30) 40.0 else 20.0
        val score = if (solved && !s.hinted) 1.0 else 0.0
        val d = (k * (score - expectedScore(user, p.rating))).roundToInt()
        settings.puzzleRating = (user + d).coerceIn(100, 3500)
        settings.puzzleCount = settings.puzzleCount + 1
        settings.puzzleStreak = if (score > 0) settings.puzzleStreak + 1 else 0
        st.delta = d
        val after = settings.puzzleRating
        scope.launch(Dispatchers.IO) {
            AppGraph.userDb.addAttempt(PuzzleAttempt(p.id, p.pid, p.rating, score > 0, System.currentTimeMillis(), after))
        }
    }

    fun next() {
        st.delta = 0
        scope.launch {
            val r = settings.puzzleRating
            startPuzzle(s, r - 125, r + 125, st.theme, st.seen)
        }
    }

    LaunchedEffect(Unit) { if (!st.started) { st.started = true; next() } }

    fun onMove(u: String) {
        if (s.status != PStatus.Playing && s.status != PStatus.Correct && s.status != PStatus.Wrong) return
        if (s.status == PStatus.Wrong) s.status = PStatus.Playing
        val (res, ply) = s.userMove(u)
        if (ply != null) Feedback.move(view, ply, true)
        when (res) {
            0 -> {
                AppGraph.sounds.play(Sfx.Wrong)
                Feedback.error(view)
                s.wrongSquare = ply?.to
                s.status = PStatus.Wrong
                record(false)
                scope.launch {
                    delay(650)
                    s.undoLast(); s.wrongSquare = null
                }
            }
            1 -> {
                s.status = PStatus.Correct
                scope.launch {
                    delay(380)
                    s.playExpected()?.let { AppGraph.sounds.move(it.flags, false) }
                    if (s.status == PStatus.Correct) s.status = PStatus.Playing
                }
            }
            2 -> {
                s.status = PStatus.Solved
                AppGraph.sounds.play(Sfx.Correct)
                record(true)
            }
        }
    }

    fun reveal() {
        record(false)
        s.status = PStatus.Revealed
        scope.launch {
            val p = s.puzzle ?: return@launch
            while (s.idx < p.moves.size) {
                delay(650)
                s.playExpected()?.let { AppGraph.sounds.move(it.flags, false) } ?: break
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(st.theme?.let { PuzzleRepo.themeName(it) } ?: "Puzzles", onBack = { nav.pop() }) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 12.dp)) {
                Text("${settings.puzzleRating}", fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
                if (st.delta != 0) {
                    Spacer(Modifier.width(6.dp))
                    Text(
                        (if (st.delta > 0) "+" else "") + st.delta,
                        color = if (st.delta > 0) Palette.Green else Palette.Red, fontWeight = FontWeight.Bold
                    )
                }
            }
        }
        PuzzleHeader(s)
        Spacer(Modifier.weight(1f))
        PuzzleBoard(s) { onMove(it) }
        Spacer(Modifier.weight(1f))
        val p = s.puzzle
        if (p != null && (s.status == PStatus.Solved || s.status == PStatus.Revealed)) {
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Pill("Rated ${p.rating}", Palette.Gold)
                for (t in p.themes.filter { it !in setOf("short", "long", "veryLong", "oneMove") }.take(3)) Pill(PuzzleRepo.themeName(t), Palette.Blue)
            }
        }
        Row(
            Modifier.fillMaxWidth().background(Palette.Surface).padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BarAction(Icons.Filled.Lightbulb, "Hint", enabled = s.status == PStatus.Playing) { s.showHint() }
            BarAction(Icons.Filled.Visibility, "Solution", enabled = s.status == PStatus.Playing || s.status == PStatus.Wrong) { reveal() }
            BarAction(Icons.Filled.Search, "Analyze", enabled = s.puzzle != null) {
                val g = GameLine(s.startFen)
                s.line.forEach { g.push(it) }
                nav.push(Screen.Analysis(AnalysisState(g, mapOf("Event" to "Puzzle ${s.puzzle?.pid}"), false, null, s.userWhite, false).also { it.view = g.plies.size }))
            }
            Spacer(Modifier.weight(1f))
            val done = s.status == PStatus.Solved || s.status == PStatus.Revealed || s.status == PStatus.Wrong || s.status == PStatus.Empty
            if (done) {
                BigButton("Next", Modifier.width(140.dp), icon = Icons.AutoMirrored.Filled.ArrowForward, height = 48.dp) { next() }
            }
        }
    }
}

@Composable
private fun PuzzleHeader(s: PuzzleSession) {
    val (text, color, icon) = when (s.status) {
        PStatus.Loading, PStatus.Intro -> Triple("Loading…", Palette.TextDim, null)
        PStatus.Playing -> Triple(if (s.userWhite) "White to move" else "Black to move", Palette.Text, null)
        PStatus.Correct -> Triple("Best move! Keep going…", Palette.Green, Icons.Filled.Check)
        PStatus.Wrong -> Triple("That's not it — try again", Palette.Red, Icons.Filled.Close)
        PStatus.Solved -> Triple(if (s.failed || s.hinted) "Solved (not rated)" else "Solved!", Palette.Green, Icons.Filled.Check)
        PStatus.Revealed -> Triple("Solution", Palette.Gold, null)
        PStatus.Empty -> Triple("No puzzles found for this filter", Palette.TextDim, null)
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.Surface)
            .padding(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (s.status == PStatus.Playing) {
            Box(
                Modifier.size(26.dp).clip(RoundedCornerShape(5.dp))
                    .background(if (s.userWhite) Color(0xFFF2F2F2) else Color(0xFF111111))
            )
            Spacer(Modifier.width(12.dp))
        }
        if (icon != null) {
            Box(Modifier.size(28.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
                Icon(icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
            }
            Spacer(Modifier.width(12.dp))
        }
        if (s.status == PStatus.Loading) {
            CircularProgressIndicator(Modifier.size(22.dp), color = Palette.Green, strokeWidth = 3.dp)
            Spacer(Modifier.width(12.dp))
        }
        AnimatedContent(text, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "hdr") { t ->
            Text(t, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp, color = color)
        }
    }
}

@Composable
private fun PuzzleBoard(s: PuzzleSession, onMove: (String) -> Unit) {
    val last = s.last
    ChessBoard(
        fen = s.fen,
        modifier = Modifier.fillMaxWidth(),
        whiteBottom = s.userWhite,
        lastMove = last?.let { it.from to it.to },
        inCheck = last?.has(Flags.CHECK) == true,
        animationKey = s.line.size,
        interactive = s.status == PStatus.Playing || s.status == PStatus.Wrong || s.status == PStatus.Correct,
        movable = s.userWhite,
        onMove = onMove,
        hintSquare = s.hint,
        wrongSquare = s.wrongSquare,
    )
}

// ---------------------------------------------------------------- Themes

@Composable
fun ThemesScreen(nav: Navigator) {
    var themes by remember { mutableStateOf<List<ThemeCount>?>(null) }
    LaunchedEffect(Unit) {
        themes = withContext(Dispatchers.IO) { AppGraph.puzzles.ensureOpen(); AppGraph.puzzles.themes() }
    }
    Column(Modifier.fillMaxSize()) {
        TopBar("Puzzle themes", onBack = { nav.pop() })
        val list = themes
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = Palette.Green) }
        } else {
            LazyColumn(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(list.filter { it.theme !in setOf("short", "long", "veryLong", "oneMove", "master", "masterVsMaster", "superGM") }) { t ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(Palette.Surface)
                            .clickable { nav.push(Screen.Puzzles(t.theme)) }
                            .padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(PuzzleRepo.themeName(t.theme), fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("%,d".format(t.count), color = Palette.TextDim)
                    }
                }
                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }
}

// ---------------------------------------------------------------- Puzzle Rush

private val rushModes = listOf("3 Minutes", "5 Minutes", "Survival")

@Composable
fun RushMenuScreen(nav: Navigator) {
    val s = AppGraph.settings
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        TopBar("Puzzle Rush", onBack = { nav.pop() })
        Text("Solve as many puzzles as you can. Three mistakes and you're out. Puzzles get harder as you go.", color = Palette.TextDim)
        Spacer(Modifier.height(20.dp))
        val bests = listOf(s.rush3Best, s.rush5Best, s.rushSurvivalBest)
        rushModes.forEachIndexed { i, m ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Palette.Surface)
                    .clickable { nav.push(Screen.Rush(i)) }
                    .padding(18.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(if (i < 2) Icons.Filled.Timer else Icons.Filled.Refresh, null, tint = Palette.Red, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(14.dp))
                Text(m, fontWeight = FontWeight.ExtraBold, fontSize = 19.sp, modifier = Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text("Best", color = Palette.TextDim, fontSize = 12.sp)
                    Text("${bests[i]}", fontWeight = FontWeight.ExtraBold, fontSize = 20.sp)
                }
            }
        }
    }
}

class RushState(val mode: Int) {
    val session = PuzzleSession()
    val seen = HashSet<Long>()
    var score by mutableIntStateOf(0)
    var strikes by mutableIntStateOf(0)
    var timeLeft by mutableLongStateOf(if (mode == 0) 180_000 else 300_000)
    var over by mutableStateOf(false)
    var started by mutableStateOf(false)
    var newBest by mutableStateOf(false)
    val results = mutableStateListOf<Boolean>()

    fun targetRating(): Int = (450 + score * 55).coerceAtMost(2900)
}

@Composable
fun RushScreen(nav: Navigator, st: RushState) {
    val s = st.session
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val settings = AppGraph.settings

    fun end() {
        if (st.over) return
        st.over = true
        AppGraph.sounds.play(Sfx.GameEnd)
        val best = when (st.mode) { 0 -> settings.rush3Best; 1 -> settings.rush5Best; else -> settings.rushSurvivalBest }
        if (st.score > best) {
            st.newBest = true
            when (st.mode) { 0 -> settings.rush3Best = st.score; 1 -> settings.rush5Best = st.score; else -> settings.rushSurvivalBest = st.score }
        }
    }

    fun nextPuzzle(scope: CoroutineScope) {
        scope.launch {
            if (st.over) return@launch
            val t = st.targetRating()
            if (!startPuzzle(s, t - 60, t + 60, null, st.seen)) end()
        }
    }

    LaunchedEffect(Unit) {
        if (!st.started) { st.started = true; AppGraph.sounds.play(Sfx.GameStart); nextPuzzle(scope) }
    }
    if (st.mode < 2) {
        LaunchedEffect(st.over) {
            var last = System.currentTimeMillis()
            var lastSec = -1L
            while (!st.over) {
                delay(100)
                val now = System.currentTimeMillis()
                if (s.status != PStatus.Loading) st.timeLeft -= (now - last)
                last = now
                val sec = st.timeLeft / 1000
                if (st.timeLeft in 1..10_000 && sec != lastSec) { lastSec = sec; AppGraph.sounds.play(Sfx.Tick) }
                if (st.timeLeft <= 0) { st.timeLeft = 0; end() }
            }
        }
    }

    fun onMove(u: String) {
        if (st.over || s.status != PStatus.Playing) return
        val (res, ply) = s.userMove(u)
        if (ply != null) Feedback.move(view, ply, true)
        when (res) {
            0 -> {
                AppGraph.sounds.play(Sfx.Wrong); Feedback.error(view)
                s.wrongSquare = ply?.to
                s.status = PStatus.Wrong
                st.strikes++; st.results.add(false)
                scope.launch {
                    delay(600)
                    if (st.strikes >= 3) end() else nextPuzzle(this)
                }
            }
            1 -> {
                s.status = PStatus.Correct
                scope.launch {
                    delay(300)
                    s.playExpected()?.let { AppGraph.sounds.move(it.flags, false) }
                    s.status = PStatus.Playing
                }
            }
            2 -> {
                s.status = PStatus.Solved
                AppGraph.sounds.play(Sfx.Correct)
                st.score++; st.results.add(true)
                scope.launch { delay(350); nextPuzzle(this) }
            }
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Puzzle Rush • ${rushModes[st.mode]}", onBack = { nav.pop() })
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text("Score", color = Palette.TextDim, fontSize = 13.sp)
                Text("${st.score}", fontSize = 40.sp, fontWeight = FontWeight.ExtraBold)
            }
            if (st.mode < 2) {
                val t = (st.timeLeft.coerceAtLeast(0) + 999) / 1000
                Text(
                    String.format("%d:%02d", t / 60, t % 60),
                    fontSize = 30.sp, fontWeight = FontWeight.ExtraBold,
                    color = if (st.timeLeft < 15_000) Palette.Red else Palette.Text
                )
                Spacer(Modifier.width(16.dp))
            }
            Row {
                repeat(3) { i ->
                    Box(
                        Modifier.padding(2.dp).size(26.dp).clip(CircleShape)
                            .background(if (i < st.strikes) Palette.Red else Palette.SurfaceHigher),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Filled.Close, null, tint = Color.White, modifier = Modifier.size(18.dp)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(10.dp), horizontalArrangement = Arrangement.spacedBy(3.dp)) {
            for (r in st.results.takeLast(30)) {
                Box(Modifier.size(10.dp).clip(RoundedCornerShape(2.dp)).background(if (r) Palette.Green else Palette.Red))
            }
        }
        Spacer(Modifier.weight(1f))
        Box {
            PuzzleBoard(s) { onMove(it) }
            if (st.over) {
                Box(Modifier.matchParentSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
                    Column(
                        Modifier.clip(RoundedCornerShape(18.dp)).background(Palette.SurfaceHigh).padding(24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(if (st.newBest) "New best!" else "Run over", color = if (st.newBest) Palette.Gold else Palette.TextDim, fontWeight = FontWeight.Bold)
                        Text("${st.score}", fontSize = 56.sp, fontWeight = FontWeight.ExtraBold)
                        Text("puzzles solved", color = Palette.TextDim)
                        Spacer(Modifier.height(16.dp))
                        BigButton("Play Again", Modifier.width(220.dp)) { nav.replace(Screen.Rush(st.mode)) }
                        Spacer(Modifier.height(8.dp))
                        SecondaryButton("Done", Modifier.width(220.dp)) { nav.pop() }
                    }
                }
            }
        }
        Spacer(Modifier.weight(1f))
        Text(
            "Current difficulty ≈ ${st.targetRating()}",
            color = Palette.TextDim, fontSize = 12.sp,
            modifier = Modifier.fillMaxWidth().padding(12.dp)
        )
    }
}

