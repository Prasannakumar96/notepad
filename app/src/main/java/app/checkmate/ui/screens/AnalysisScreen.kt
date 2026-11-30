package app.checkmate.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.checkmate.AppGraph
import app.checkmate.core.Fen
import app.checkmate.core.Flags
import app.checkmate.core.GameLine
import app.checkmate.core.NativeCore
import app.checkmate.core.Ply
import app.checkmate.core.Rules
import app.checkmate.core.START_FEN
import app.checkmate.core.Sq
import app.checkmate.data.SavedGame
import app.checkmate.engine.PvLine
import app.checkmate.engine.Score
import app.checkmate.ui.BarAction
import app.checkmate.ui.BigButton
import app.checkmate.ui.EvalBar
import app.checkmate.ui.Feedback
import app.checkmate.ui.MoveStrip
import app.checkmate.ui.NavControls
import app.checkmate.ui.Navigator
import app.checkmate.ui.Screen
import app.checkmate.ui.TopBar
import app.checkmate.ui.board.Arrow
import app.checkmate.ui.board.ChessBoard
import app.checkmate.ui.board.SquareBadge
import app.checkmate.ui.theme.ClassStyle
import app.checkmate.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class ReviewData(
    val classes: List<String>,
    val accWhite: Double,
    val accBlack: Double,
    val counts: Map<String, Pair<Int, Int>>,
    val best: List<String?>,
    val scores: List<Score>, // side-to-move scores per position
    val whiteWin: List<Float>, // White win% per position
)

class AnalysisState(
    val main: GameLine,
    val headers: Map<String, String>,
    val wantReview: Boolean,
    val gameId: Long?,
    val userWhite: Boolean?,
    val editableMain: Boolean,
) {
    var view by mutableIntStateOf(if (wantReview) 0 else main.plies.size)
    var rev by mutableIntStateOf(0)
    val branch = mutableStateListOf<Ply>()
    var branchView by mutableIntStateOf(0)
    var flipped by mutableStateOf(userWhite == false)
    var engineOn by mutableStateOf(!wantReview)
    var lines by mutableStateOf<List<PvLine>>(emptyList())
    var linesFen by mutableStateOf("")
    var reviewProgress by mutableStateOf<Float?>(null)
    var review by mutableStateOf<ReviewData?>(null)
    var reviewError by mutableStateOf<String?>(null)
    var showLoad by mutableStateOf(false)
    var showSummary by mutableStateOf(true)

    val inBranch: Boolean get() = branch.isNotEmpty()
    val fen: String get() = if (inBranch && branchView > 0) branch[branchView - 1].fenAfter else main.fenAt(view)
    val lastPly: Ply? get() = if (inBranch && branchView > 0) branch[branchView - 1] else if (view > 0) main.plies[view - 1] else null

    companion object {
        fun empty() = AnalysisState(GameLine(START_FEN), emptyMap(), false, null, null, true)

        fun fromGame(g: GameLine, headers: Map<String, String>, review: Boolean, gameId: Long?, userWhite: Boolean?): AnalysisState {
            val copy = GameLine(g.startFen)
            g.plies.forEach { copy.push(it) }
            return AnalysisState(copy, headers, review, gameId, userWhite, false)
        }

        fun fromSaved(s: SavedGame): AnalysisState {
            val (line, headers) = GameLine.fromPgn(s.pgn)
            return fromGame(line ?: GameLine(), headers, review = (line?.plies?.size ?: 0) > 0, gameId = s.id, userWhite = s.myColorWhite)
        }
    }
}

private fun article(c: String) = if (c == "inaccuracy" || c == "excellent") "an" else "a"

private fun describe(san: String, c: String): String = when (c) {
    "best" -> "$san is best"
    "brilliant" -> "$san is brilliant"
    "great" -> "$san is a great move"
    "miss" -> "$san is a miss"
    else -> "$san is ${article(c)} $c"
}

private suspend fun runReview(st: AnalysisState) {
    val engine = AppGraph.engine
    val n = st.main.plies.size
    val movetime = listOf(150L, 400L, 1000L)[AppGraph.settings.reviewDepth.coerceIn(0, 2)]
    val input = StringBuilder(st.main.startFen).append('\n')
    val bests = ArrayList<String?>()
    val scores = ArrayList<Score>()
    st.reviewError = null
    st.reviewProgress = 0f
    engine.newGame()
    for (i in 0..n) {
        val fen = st.main.fenAt(i)
        var best: String? = null
        var second: Score? = null
        val score: Score = when (Rules.status(fen)) {
            1 -> Score(null, 0)
            2, 3 -> Score(0, null)
            else -> {
                val r = engine.search(fen, multiPv = 2, movetimeMs = movetime)
                if (r == null) {
                    st.reviewError = "The engine is not available: ${engine.lastError ?: "unknown error"}"
                    st.reviewProgress = null
                    return
                }
                best = r.bestMove
                second = r.lines.firstOrNull { it.multipv == 2 }?.score
                r.top?.score ?: Score(0, null)
            }
        }
        bests.add(best)
        scores.add(score)
        val played = if (i < n) st.main.plies[i].uci else "-"
        input.append(played).append(' ').append(best ?: "-").append(' ').append(score.uciToken())
        if (second != null) input.append(' ').append(second.uciToken())
        input.append('\n')
        st.reviewProgress = (i + 1f) / (n + 1f)
    }
    val out = withContext(Dispatchers.Default) { NativeCore.review(input.toString()) }
    val classes = ArrayList<String>()
    var aw = 0.0
    var ab = 0.0
    val counts = HashMap<String, Pair<Int, Int>>()
    for (l in out.lines()) {
        val p = l.split('\t')
        when {
            p[0] == "E" -> { st.reviewError = p.getOrNull(1); st.reviewProgress = null; return }
            p[0] == "A" -> { aw = p[1].toDouble(); ab = p[2].toDouble() }
            p[0] == "C" -> {
                val cur = counts[p[2]] ?: (0 to 0)
                counts[p[2]] = if (p[1] == "w") cur.copy(first = p[3].toInt()) else cur.copy(second = p[3].toInt())
            }
            p.size >= 2 && p[0].toIntOrNull() != null -> classes.add(p[1])
        }
    }
    val whiteWin = scores.mapIndexed { i, s ->
        val w = Fen(st.main.fenAt(i)).whiteToMove
        val cp = s.forWhite(w).toCp().coerceIn(-1000, 1000)
        (1.0 / (1.0 + Math.exp(-0.00368208 * cp))).toFloat()
    }
    st.review = ReviewData(classes, aw, ab, counts, bests, scores, whiteWin)
    st.reviewProgress = null
    st.gameId?.let { id -> withContext(Dispatchers.IO) { AppGraph.userDb.setAccuracy(id, aw, ab) } }
    AppGraph.sounds.play(app.checkmate.audio.Sfx.Notify)
}

@Composable
fun AnalysisScreen(nav: Navigator, st: AnalysisState) {
    val view = LocalView.current
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    @Suppress("UNUSED_VARIABLE") val r = st.rev
    val fen = st.fen
    val fenObj = Fen(fen)
    val reviewing = st.reviewProgress != null

    LaunchedEffect(Unit) {
        if (st.wantReview && st.review == null && st.reviewProgress == null && st.main.plies.isNotEmpty()) runReview(st)
    }

    LaunchedEffect(fen, st.engineOn, reviewing) {
        st.lines = emptyList()
        if (st.engineOn && !reviewing && Rules.status(fen) == 0) {
            AppGraph.engine.search(fen, multiPv = 3, onUpdate = { l -> st.lines = l; st.linesFen = fen })
        }
    }

    fun onMove(uci: String) {
        val ply = Rules.play(fen, uci) ?: return
        if (!st.inBranch) {
            if (st.view < st.main.plies.size && st.main.plies[st.view].uci == uci) {
                st.view++
            } else if (st.editableMain && st.view == st.main.plies.size) {
                st.main.push(ply); st.view++; st.rev++
            } else if (st.editableMain && st.review == null) {
                st.main.truncate(st.view); st.main.push(ply); st.view++; st.rev++
            } else {
                st.branch.clear(); st.branch.add(ply); st.branchView = 1
            }
        } else {
            while (st.branch.size > st.branchView) st.branch.removeAt(st.branch.lastIndex)
            st.branch.add(ply); st.branchView++
        }
        Feedback.move(view, ply, true)
    }

    fun back() {
        if (st.inBranch) {
            if (st.branchView > 1) st.branchView-- else { st.branch.clear(); st.branchView = 0 }
        } else if (st.view > 0) st.view--
        st.lastPly?.let { AppGraph.sounds.move(it.flags, true) }
    }

    fun forward() {
        if (st.inBranch) {
            if (st.branchView < st.branch.size) st.branchView++
        } else if (st.view < st.main.plies.size) st.view++
        st.lastPly?.let { AppGraph.sounds.move(it.flags, true) }
    }

    val rv = st.review
    val ply = st.lastPly
    val cls = if (rv != null && !st.inBranch && st.view > 0) rv.classes.getOrNull(st.view - 1) else null
    val arrows = ArrayList<Arrow>()
    if (cls != null && cls !in setOf("best", "brilliant", "great") && rv != null) {
        rv.best.getOrNull(st.view - 1)?.let { b -> arrows.add(Arrow(Sq.parse(b.substring(0, 2)), Sq.parse(b.substring(2, 4)), Color(0xCC7FBF4D))) }
    }
    if (st.engineOn && st.linesFen == fen) {
        st.lines.firstOrNull()?.pv?.firstOrNull()?.let { b ->
            if (b.length >= 4) arrows.add(Arrow(Sq.parse(b.substring(0, 2)), Sq.parse(b.substring(2, 4)), Color(0xAA5BA7E0)))
        }
    }
    val whiteBottom = !st.flipped
    val evalScore: Score? = when {
        st.engineOn && st.linesFen == fen && st.lines.isNotEmpty() -> st.lines[0].score.forWhite(fenObj.whiteToMove)
        rv != null && !st.inBranch -> rv.scores.getOrNull(st.view)?.forWhite(fenObj.whiteToMove)
        else -> null
    }
    val showBar = st.engineOn || rv != null

    val title = when {
        st.wantReview || rv != null -> "Game Review"
        else -> "Analysis"
    }

    Column(Modifier.fillMaxSize()) {
        TopBar(title, onBack = { nav.pop() }) {
            IconButton(onClick = { st.showLoad = true }) { Icon(Icons.Filled.FileOpen, "Load", tint = Palette.Text) }
            IconButton(onClick = {
                val pgn = st.main.toPgn(st.headers.filterKeys { !it.startsWith("__") }, app.checkmate.core.GameResult.Ongoing)
                val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText("PGN", pgn))
                Toast.makeText(ctx, "PGN copied", Toast.LENGTH_SHORT).show()
            }) { Icon(Icons.Filled.ContentCopy, "Copy PGN", tint = Palette.Text) }
        }

        // headline area: review summary / coach / progress
        Box(Modifier.fillMaxWidth().heightIn(min = 0.dp)) {
            when {
                st.reviewProgress != null -> ReviewProgress(st.reviewProgress ?: 0f)
                st.reviewError != null -> Text(st.reviewError ?: "", color = Palette.Red, modifier = Modifier.padding(12.dp))
                rv != null && cls != null && ply != null -> CoachLine(ply.san, cls, rv, st.view, fenObj.whiteToMove)
            }
        }

        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val barW = if (showBar) 18.dp else 0.dp
            val boardSize = maxWidth - barW
            Row {
                if (showBar) EvalBar(evalScore, whiteBottom, Modifier.height(boardSize))
                ChessBoard(
                    fen = fen,
                    modifier = Modifier.size(boardSize),
                    whiteBottom = whiteBottom,
                    lastMove = ply?.let { it.from to it.to },
                    inCheck = ply?.has(Flags.CHECK) == true,
                    animationKey = fen,
                    interactive = !reviewing,
                    onMove = { onMove(it) },
                    arrows = arrows,
                    badge = if (cls != null && ply != null) SquareBadge(ply.to, ClassStyle.glyph(cls), ClassStyle.color(cls)) else null,
                )
            }
        }

        if (rv != null && rv.whiteWin.size > 1) {
            EvalGraph(rv, if (st.inBranch) st.view else st.view) { i -> st.branch.clear(); st.branchView = 0; st.view = i }
        }

        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (st.engineOn) EngineLines(st, fen) { u -> onMove(u) }
            if (rv != null && st.view == 0 && !st.inBranch && st.showSummary) {
                ReviewSummary(st, rv) { st.view = 1 }
            }
            if (rv == null && !reviewing && st.main.plies.size > 1 && !st.wantReview) {
                BigButton("Review this game", Modifier.fillMaxWidth().padding(12.dp), icon = Icons.Filled.EmojiEvents, height = 52.dp) {
                    scope.launch { runReview(st) }
                }
            }
            if (st.inBranch) {
                Row(
                    Modifier.fillMaxWidth().background(Palette.Surface).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Variation: ", color = Palette.TextDim, fontSize = 13.sp)
                    Text(
                        st.branch.take(st.branchView.coerceAtLeast(1)).joinToString(" ") { it.san },
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    IconButton(onClick = { st.branch.clear(); st.branchView = 0 }) { Icon(Icons.Filled.Close, "Exit variation", tint = Palette.TextDim) }
                }
            }
        }

        val start = Fen(st.main.startFen)
        MoveStrip(
            st.main.plies, if (st.inBranch) st.view else st.view,
            startWhite = start.whiteToMove, startMoveNumber = start.fullmove,
            classes = rv?.classes ?: emptyList()
        ) { st.branch.clear(); st.branchView = 0; st.view = it }
        NavControls(
            canBack = st.view > 0 || st.inBranch,
            canForward = if (st.inBranch) st.branchView < st.branch.size else st.view < st.main.plies.size,
            onFirst = { st.branch.clear(); st.branchView = 0; st.view = 0 },
            onBack = { back() }, onForward = { forward() },
            onLast = { st.branch.clear(); st.branchView = 0; st.view = st.main.plies.size },
        ) {
            BarAction(Icons.Filled.Memory, if (st.engineOn) "Engine on" else "Engine", tint = if (st.engineOn) Palette.Green else Palette.Text) {
                st.engineOn = !st.engineOn
            }
            BarAction(Icons.Filled.SwapVert, "Flip") { st.flipped = !st.flipped }
        }
    }

    if (st.showLoad) LoadDialog(onDismiss = { st.showLoad = false }) { newState ->
        st.showLoad = false
        nav.replace(Screen.Analysis(newState))
    }
}

@Composable
private fun ReviewProgress(p: Float) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Stockfish 19 is reviewing your game…", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text("${(p * 100).toInt()}%", color = Palette.Green, fontWeight = FontWeight.ExtraBold)
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { p }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = Palette.Green, trackColor = Palette.SurfaceHigher
        )
    }
}

@Composable
private fun CoachLine(san: String, cls: String, rv: ReviewData, view: Int, whiteToMoveNow: Boolean) {
    val color = ClassStyle.color(cls)
    val bestUci = rv.best.getOrNull(view - 1)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 8.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.Surface)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.size(34.dp).clip(CircleShape).background(color), contentAlignment = Alignment.Center) {
            Text(ClassStyle.glyph(cls), color = Color.White, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(describe(san, cls), fontWeight = FontWeight.ExtraBold, color = color, fontSize = 16.sp)
            if (cls !in setOf("best", "brilliant", "great") && bestUci != null) {
                Text("Best move shown with the green arrow", color = Palette.TextDim, fontSize = 13.sp)
            }
        }
        val s = rv.scores.getOrNull(view)?.forWhite(whiteToMoveNow)
        if (s != null) {
            val label = s.label()
            val white = (s.toCp()) >= 0
            Text(
                label,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (white) Color(0xFFF2F2F2) else Color(0xFF111111))
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                color = if (white) Color(0xFF222222) else Color(0xFFEEEEEE),
                fontWeight = FontWeight.Bold, fontSize = 13.sp
            )
        }
    }
}

@Composable
private fun ReviewSummary(st: AnalysisState, rv: ReviewData, onStart: () -> Unit) {
    val wName = st.headers["White"] ?: "White"
    val bName = st.headers["Black"] ?: "Black"
    Column(
        Modifier
            .fillMaxWidth()
            .padding(12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Surface)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Accuracy", color = Palette.TextDim, modifier = Modifier.weight(1f))
            AccuracyBox(wName, rv.accWhite, true)
            Spacer(Modifier.width(10.dp))
            AccuracyBox(bName, rv.accBlack, false)
        }
        Spacer(Modifier.height(12.dp))
        for (c in listOf("brilliant", "great", "best", "excellent", "good", "inaccuracy", "mistake", "miss", "blunder")) {
            val (w, b) = rv.counts[c] ?: (0 to 0)
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(ClassStyle.label(c), modifier = Modifier.weight(1f), fontWeight = FontWeight.SemiBold)
                Text("$w", color = ClassStyle.color(c), fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(36.dp))
                Box(Modifier.size(22.dp).clip(CircleShape).background(ClassStyle.color(c)), contentAlignment = Alignment.Center) {
                    Text(ClassStyle.glyph(c), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold)
                }
                Spacer(Modifier.width(14.dp))
                Text("$b", color = ClassStyle.color(c), fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(28.dp))
            }
        }
        Spacer(Modifier.height(12.dp))
        BigButton("Start Review", Modifier.fillMaxWidth(), height = 52.dp, onClick = onStart)
    }
}

@Composable
private fun AccuracyBox(name: String, acc: Double, white: Boolean) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(name, fontSize = 12.sp, color = Palette.TextDim, maxLines = 1)
        Text(
            "%.1f".format(acc),
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(if (white) Color(0xFFF2F2F2) else Color(0xFF111111))
                .padding(horizontal = 14.dp, vertical = 8.dp),
            color = if (white) Color(0xFF1C1C1C) else Color.White,
            fontSize = 22.sp, fontWeight = FontWeight.ExtraBold
        )
    }
}

@Composable
private fun EvalGraph(rv: ReviewData, current: Int, onSelect: (Int) -> Unit) {
    val pts = rv.whiteWin
    Canvas(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .background(Color(0xFF3A3835))
            .pointerInput(pts.size) {
                detectTapGestures { o ->
                    val i = ((o.x / size.width) * (pts.size - 1) + 0.5f).toInt().coerceIn(0, pts.size - 1)
                    onSelect(i)
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val n = pts.size - 1
        val path = Path().apply {
            moveTo(0f, h)
            pts.forEachIndexed { i, v -> lineTo(w * i / n, h * (1 - v)) }
            lineTo(w, h)
            close()
        }
        drawPath(path, Color(0xFFF2F2F2))
        drawLine(Color(0x55888888), Offset(0f, h / 2), Offset(w, h / 2), 2f)
        rv.classes.forEachIndexed { i, c ->
            if (c in setOf("blunder", "mistake", "brilliant", "great", "miss")) {
                val x = w * (i + 1) / n
                drawCircle(ClassStyle.color(c), 6f, Offset(x, h * (1 - pts[i + 1])))
            }
        }
        val cx = w * current / n
        drawRect(Color(0x885BA7E0), Offset(cx - 1.5f, 0f), Size(3f, h))
    }
}

@Composable
private fun EngineLines(st: AnalysisState, fen: String, onPlay: (String) -> Unit) {
    val white = Fen(fen).whiteToMove
    Column(Modifier.fillMaxWidth().background(Palette.Surface)) {
        val depth = st.lines.maxOfOrNull { it.depth } ?: 0
        Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(AppGraph.engine.engineName, fontSize = 12.sp, color = Palette.TextDim, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(if (Rules.status(fen) != 0) "Game over" else "depth $depth", fontSize = 12.sp, color = Palette.TextDim)
        }
        if (st.linesFen == fen) {
            for (l in st.lines.take(3)) {
                val s = l.score.forWhite(white)
                val san = remember(fen, l.pv.take(12)) { NativeCore.lineToSan(fen, l.pv.take(12).joinToString(" ")) }
                val pos = s.toCp() >= 0
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { l.pv.firstOrNull()?.let(onPlay) }
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        s.label(),
                        modifier = Modifier
                            .width(58.dp)
                            .clip(RoundedCornerShape(5.dp))
                            .background(if (pos) Color(0xFFF2F2F2) else Color(0xFF111111))
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        color = if (pos) Color(0xFF222222) else Color(0xFFEEEEEE),
                        fontWeight = FontWeight.Bold, fontSize = 13.sp, fontFamily = FontFamily.Monospace
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(san, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                }
            }
        }
        if (!AppGraph.engine.available) {
            Text("Stockfish is not packaged in this build.", color = Palette.Red, modifier = Modifier.padding(10.dp))
        }
    }
}

@Composable
private fun LoadDialog(onDismiss: () -> Unit, onLoaded: (AnalysisState) -> Unit) {
    val ctx = LocalContext.current
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) {
            text = try {
                ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8).take(2_000_000) } ?: ""
            } catch (t: Throwable) { error = t.message; "" }
        }
    }

    fun load() {
        val t = text.trim()
        if (t.isEmpty()) { error = "Paste a PGN or FEN first"; return }
        val looksFen = !t.contains("[") && !t.contains(".") && t.count { it == '/' } == 7
        if (looksFen) {
            val err = NativeCore.validateFen(t)
            if (err.isNotEmpty()) { error = err; return }
            onLoaded(AnalysisState(GameLine(t), emptyMap(), false, null, null, true))
        } else {
            val (line, headers) = GameLine.fromPgn(t)
            if (line == null) { error = headers["__error"] ?: "Could not read the PGN"; return }
            if (headers["__error"] != null && line.plies.isEmpty()) { error = headers["__error"]; return }
            onLoaded(AnalysisState.fromGame(line, headers, review = false, gameId = null, userWhite = null))
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Palette.SurfaceHigh,
        title = { Text("Load PGN or FEN") },
        text = {
            Column {
                OutlinedTextField(
                    value = text, onValueChange = { text = it; error = null },
                    modifier = Modifier.fillMaxWidth().height(180.dp),
                    placeholder = { Text("1. e4 e5 2. Nf3 …  or  a FEN string") },
                    textStyle = androidx.compose.ui.text.TextStyle(fontFamily = FontFamily.Monospace, fontSize = 13.sp)
                )
                error?.let { Text(it, color = Palette.Red, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                    TextButton(onClick = {
                        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        text = cm.primaryClip?.getItemAt(0)?.coerceToText(ctx)?.toString() ?: ""
                    }) { Text("Paste") }
                    TextButton(onClick = { picker.launch(arrayOf("*/*")) }) { Text("Open file") }
                }
            }
        },
        confirmButton = { TextButton(onClick = { load() }) { Text("Load", fontWeight = FontWeight.Bold) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}
