package app.checkmate.ui.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.scaleIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Lightbulb
import androidx.compose.material.icons.filled.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.checkmate.AppGraph
import app.checkmate.audio.Sfx
import app.checkmate.core.Fen
import app.checkmate.core.Flags
import app.checkmate.core.GameLine
import app.checkmate.core.GameResult
import app.checkmate.core.Material
import app.checkmate.core.Outcome
import app.checkmate.core.Rules
import app.checkmate.core.START_FEN
import app.checkmate.data.SavedGame
import app.checkmate.engine.Bot
import app.checkmate.engine.Bots
import app.checkmate.ui.BarAction
import app.checkmate.ui.BigButton
import app.checkmate.ui.Feedback
import app.checkmate.ui.MoveStrip
import app.checkmate.ui.NavControls
import app.checkmate.ui.Navigator
import app.checkmate.ui.PlayerBar
import app.checkmate.ui.Screen
import app.checkmate.ui.SecondaryButton
import app.checkmate.ui.TopBar
import app.checkmate.ui.board.Arrow
import app.checkmate.ui.board.ChessBoard
import app.checkmate.ui.theme.Palette
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class TimeControl(val label: String, val baseMs: Long?, val incMs: Long = 0)

val TimeControls = listOf(
    TimeControl("No clock", null),
    TimeControl("1 min", 60_000),
    TimeControl("3 | 2", 180_000, 2_000),
    TimeControl("5 min", 300_000),
    TimeControl("10 min", 600_000),
    TimeControl("15 | 10", 900_000, 10_000),
    TimeControl("30 min", 1_800_000),
)

data class PlayConfig(val bot: Bot, val userWhite: Boolean, val time: TimeControl, val startFen: String = START_FEN)

class PlayState(val cfg: PlayConfig) {
    val game = GameLine(cfg.startFen)
    var rev by mutableIntStateOf(0)
    var view by mutableIntStateOf(0)
    var outcome by mutableStateOf<Outcome?>(null)
    var thinking by mutableStateOf(false)
    var hint by mutableStateOf<Arrow?>(null)
    var flipped by mutableStateOf(false)
    var whiteMs by mutableLongStateOf(cfg.time.baseMs ?: 0)
    var blackMs by mutableLongStateOf(cfg.time.baseMs ?: 0)
    var showEnd by mutableStateOf(false)
    var confirmResign by mutableStateOf(false)
    var started = false
    var savedId = 0L

    val atLatest: Boolean get() = view == game.plies.size
    val userToMove: Boolean get() = Fen(game.fen).whiteToMove == cfg.userWhite
}

@Composable
fun PlaySetupScreen(nav: Navigator) {
    val s = AppGraph.settings
    var botIdx by remember { mutableIntStateOf(s.botIndex.coerceIn(0, Bots.all.size)) }
    var customElo by remember { mutableStateOf(1500f) }
    var color by remember { mutableIntStateOf(1) } // 0 white, 1 random, 2 black
    var tc by remember { mutableIntStateOf(0) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Play Computer", onBack = { nav.pop() })
        LazyColumn(Modifier.weight(1f).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            itemsIndexed(Bots.all) { i, b ->
                BotRow(b, selected = botIdx == i) { botIdx = i }
            }
            item {
                val sel = botIdx == Bots.all.size
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (sel) Palette.SurfaceHigher else Palette.Surface)
                        .border(2.dp, if (sel) Palette.Green else Color.Transparent, RoundedCornerShape(12.dp))
                        .clickable { botIdx = Bots.all.size }
                        .padding(14.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("Custom strength", fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("${customElo.toInt()}", fontWeight = FontWeight.ExtraBold, color = Palette.Green)
                    }
                    Slider(
                        value = customElo, onValueChange = { customElo = it; botIdx = Bots.all.size },
                        valueRange = 1320f..3190f, steps = 0,
                        colors = SliderDefaults.colors(thumbColor = Palette.Green, activeTrackColor = Palette.Green)
                    )
                    Text("Stockfish 19 limited by Elo (UCI_Elo 1320–3190)", color = Palette.TextDim, fontSize = 12.sp)
                }
            }
            item {
                Spacer(Modifier.height(8.dp))
                Text("I play as", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    listOf("White", "Random", "Black").forEachIndexed { i, label ->
                        Chip(label, color == i, Modifier.weight(1f)) { color = i }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Text("Time control", fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(TimeControls) { i, t -> Chip(t.label, tc == i) { tc = i } }
                }
                Spacer(Modifier.height(16.dp))
            }
        }
        BigButton("Play", Modifier.fillMaxWidth().padding(16.dp), height = 60.dp) {
            if (botIdx < Bots.all.size) s.botIndex = botIdx
            val bot = if (botIdx < Bots.all.size) Bots.all[botIdx] else Bots.custom(customElo.toInt())
            val white = when (color) { 0 -> true; 2 -> false; else -> kotlin.random.Random.nextBoolean() }
            nav.push(Screen.Play(PlayConfig(bot, white, TimeControls[tc])))
        }
    }
}

@Composable
fun Chip(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (selected) Palette.Green.copy(alpha = 0.22f) else Palette.Surface)
            .border(2.dp, if (selected) Palette.Green else Color.Transparent, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) { Text(text, fontWeight = FontWeight.Bold, color = if (selected) Palette.Text else Palette.TextDim) }
}

private val botColors = listOf(
    Color(0xFF8BC34A), Color(0xFF4FC3F7), Color(0xFFFFB74D), Color(0xFF9575CD), Color(0xFFE57373),
    Color(0xFF4DB6AC), Color(0xFFF06292), Color(0xFF90A4AE), Color(0xFF7FBF4D)
)

@Composable
private fun BotRow(b: Bot, selected: Boolean, onClick: () -> Unit) {
    val idx = Bots.all.indexOf(b).coerceAtLeast(0)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) Palette.SurfaceHigher else Palette.Surface)
            .border(2.dp, if (selected) Palette.Green else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(46.dp).clip(CircleShape).background(botColors[idx % botColors.size]),
            contentAlignment = Alignment.Center
        ) { Text(b.name.take(1), fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, color = Color.White) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(b.name, fontWeight = FontWeight.ExtraBold, fontSize = 16.sp)
                Spacer(Modifier.width(8.dp))
                Text(if (b.elo >= 3500) "MAX" else "${b.elo}", color = Palette.TextDim, fontWeight = FontWeight.Bold)
            }
            Text(b.blurb, color = Palette.TextDim, fontSize = 13.sp)
        }
    }
}

@Composable
fun PlayScreen(nav: Navigator, st: PlayState) {
    val view = LocalView.current
    val scope = rememberCoroutineScope()
    val engine = AppGraph.engine
    val sounds = AppGraph.sounds
    val cfg = st.cfg
    @Suppress("UNUSED_VARIABLE") val rev = st.rev // observe

    fun finish(o: Outcome) {
        if (st.outcome != null) return
        st.outcome = o
        st.thinking = false
        sounds.play(Sfx.GameEnd)
        val headers = linkedMapOf(
            "Event" to "Checkmate vs Computer",
            "Site" to "Checkmate Android",
            "Date" to SimpleDateFormat("yyyy.MM.dd", Locale.US).format(Date()),
            "White" to if (cfg.userWhite) "You" else "${cfg.bot.name} (${cfg.bot.elo})",
            "Black" to if (cfg.userWhite) "${cfg.bot.name} (${cfg.bot.elo})" else "You",
            "TimeControl" to (cfg.time.baseMs?.let { "${it / 1000}+${cfg.time.incMs / 1000}" } ?: "-"),
            "Termination" to o.reason,
        )
        val pgn = st.game.toPgn(headers, o.result)
        st.savedId = AppGraph.userDb.saveGame(
            SavedGame(
                0, System.currentTimeMillis(), "computer", headers.getValue("White"), headers.getValue("Black"),
                o.result.pgn, o.reason, pgn, cfg.userWhite, null, null
            )
        )
        scope.launch { delay(700); st.showEnd = true }
    }

    fun applyMove(uci: String, mine: Boolean) {
        val ply = Rules.play(st.game.fen, uci) ?: return
        val wasLatest = st.atLatest
        st.game.push(ply)
        if (cfg.time.baseMs != null && st.game.plies.size > 2) {
            if (Fen(ply.fenBefore).whiteToMove) st.whiteMs += cfg.time.incMs else st.blackMs += cfg.time.incMs
        }
        if (wasLatest || mine) st.view = st.game.plies.size
        st.hint = null
        st.rev++
        Feedback.move(view, ply, mine)
        st.game.outcome()?.let { finish(it) }
    }

    LaunchedEffect(Unit) {
        if (!st.started) {
            st.started = true
            st.view = st.game.plies.size
            sounds.play(Sfx.GameStart)
            engine.newGame()
        }
    }

    // computer's turn
    LaunchedEffect(st.rev, st.outcome) {
        if (st.outcome == null && !st.userToMove) {
            st.thinking = true
            val t0 = System.currentTimeMillis()
            val mv = engine.botMove(st.game.fen, cfg.bot)
            val minThink = if (cfg.bot.elo < 1200) 450L else 250L
            val spent = System.currentTimeMillis() - t0
            if (spent < minThink) delay(minThink - spent)
            st.thinking = false
            if (mv != null && st.outcome == null) applyMove(mv, mine = false)
        }
    }

    // clock
    LaunchedEffect(st.rev, st.outcome) {
        if (cfg.time.baseMs == null || st.outcome != null || st.game.plies.size < 2) return@LaunchedEffect
        var last = System.currentTimeMillis()
        var lastTick = -1L
        while (st.outcome == null) {
            delay(100)
            val now = System.currentTimeMillis()
            val dt = now - last
            last = now
            val whiteMove = Fen(st.game.fen).whiteToMove
            if (whiteMove) st.whiteMs -= dt else st.blackMs -= dt
            val left = if (whiteMove) st.whiteMs else st.blackMs
            if (whiteMove == cfg.userWhite && left in 1..10_000) {
                val sec = left / 1000
                if (sec != lastTick) { lastTick = sec; sounds.play(Sfx.Tick) }
            }
            if (left <= 0) {
                if (whiteMove) st.whiteMs = 0 else st.blackMs = 0
                finish(Outcome(if (whiteMove) GameResult.BlackWins else GameResult.WhiteWins, "timeout"))
            }
        }
    }

    val shownFen = st.game.fenAt(st.view)
    val shownPly = if (st.view > 0) st.game.plies[st.view - 1] else null
    val fenObj = Fen(shownFen)
    val whiteBottom = cfg.userWhite != st.flipped
    val capturedByWhite = Material.captured(fenObj, true)
    val capturedByBlack = Material.captured(fenObj, false)
    val bal = Material.balance(fenObj)
    val timed = cfg.time.baseMs != null
    val whiteToMove = Fen(st.game.fen).whiteToMove
    val botLabel = if (cfg.bot.elo >= 3500) "MAX" else "${cfg.bot.elo}"

    Column(Modifier.fillMaxSize()) {
        TopBar("vs ${cfg.bot.name}", onBack = { nav.pop() })
        Spacer(Modifier.weight(1f))
        val topWhite = !whiteBottom
        val topName = if (topWhite == cfg.userWhite) "You" else cfg.bot.name
        val topSub = if (topWhite == cfg.userWhite) null else botLabel
        PlayerBar(
            topName, topSub, topWhite,
            if (topWhite) capturedByWhite else capturedByBlack,
            if (topWhite) bal else -bal,
            if (timed) (if (topWhite) st.whiteMs else st.blackMs) else null,
            st.outcome == null && whiteToMove == topWhite && st.game.plies.size >= 2,
            thinking = st.thinking && topWhite != cfg.userWhite
        )
        Box {
            ChessBoard(
                fen = shownFen,
                modifier = Modifier.fillMaxWidth(),
                whiteBottom = whiteBottom,
                lastMove = shownPly?.let { it.from to it.to },
                inCheck = shownPly?.has(Flags.CHECK) == true,
                animationKey = st.view,
                interactive = st.outcome == null && st.atLatest,
                movable = cfg.userWhite,
                onMove = { u -> applyMove(u, mine = true) },
                arrows = listOfNotNull(st.hint),
            )
        }
        val bottomWhite = whiteBottom
        PlayerBar(
            if (bottomWhite == cfg.userWhite) "You" else cfg.bot.name,
            if (bottomWhite == cfg.userWhite) null else botLabel,
            bottomWhite,
            if (bottomWhite) capturedByWhite else capturedByBlack,
            if (bottomWhite) bal else -bal,
            if (timed) (if (bottomWhite) st.whiteMs else st.blackMs) else null,
            st.outcome == null && whiteToMove == bottomWhite && st.game.plies.size >= 2,
            thinking = st.thinking && bottomWhite != cfg.userWhite
        )
        Spacer(Modifier.weight(1f))
        MoveStrip(
            st.game.plies, st.view,
            startWhite = Fen(cfg.startFen).whiteToMove,
            startMoveNumber = Fen(cfg.startFen).fullmove
        ) { st.view = it }
        NavControls(
            canBack = st.view > 0, canForward = st.view < st.game.plies.size,
            onFirst = { st.view = 0 }, onBack = { st.view-- }, onForward = { st.view++ }, onLast = { st.view = st.game.plies.size },
        ) {
            if (st.outcome == null) {
                BarAction(Icons.Filled.Flag, if (st.game.plies.size < 2) "Abort" else "Resign") { st.confirmResign = true }
                BarAction(Icons.AutoMirrored.Filled.Undo, "Takeback", enabled = st.game.plies.size >= 1 && !st.thinking) {
                    // undo to the user's previous turn
                    var n = st.game.plies.size
                    n--
                    if (n >= 0 && Fen(st.game.fenAt(n)).whiteToMove != cfg.userWhite) n--
                    if (n >= 0) {
                        st.game.truncate(n); st.view = n; st.hint = null; st.rev++
                        sounds.play(Sfx.MoveOpponent)
                    }
                }
                BarAction(Icons.Filled.Lightbulb, "Hint", enabled = st.userToMove && st.atLatest && !st.thinking) {
                    scope.launch {
                        st.thinking = true
                        val r = engine.search(st.game.fen, 1, movetimeMs = 800)
                        st.thinking = false
                        r?.bestMove?.let { b ->
                            st.hint = Arrow(app.checkmate.core.Sq.parse(b.substring(0, 2)), app.checkmate.core.Sq.parse(b.substring(2, 4)))
                        }
                    }
                }
            } else {
                BarAction(Icons.Filled.EmojiEvents, "Review", tint = Palette.Green) {
                    nav.push(Screen.Analysis(AnalysisState.fromGame(st.game, mapOf("White" to (if (cfg.userWhite) "You" else cfg.bot.name), "Black" to (if (cfg.userWhite) cfg.bot.name else "You")), review = true, gameId = st.savedId, userWhite = cfg.userWhite)))
                }
            }
            BarAction(Icons.Filled.SwapVert, "Flip") { st.flipped = !st.flipped }
        }
    }

    if (st.confirmResign) {
        val abort = st.game.plies.size < 2
        AlertDialog(
            onDismissRequest = { st.confirmResign = false },
            title = { Text(if (abort) "Abort game?" else "Resign?") },
            text = { Text(if (abort) "The game will not be saved." else "This counts as a loss.") },
            confirmButton = {
                TextButton(onClick = {
                    st.confirmResign = false
                    if (abort) nav.pop()
                    else finish(Outcome(if (cfg.userWhite) GameResult.BlackWins else GameResult.WhiteWins, "resignation"))
                }) { Text(if (abort) "Abort" else "Resign", color = Palette.Red) }
            },
            dismissButton = { TextButton(onClick = { st.confirmResign = false }) { Text("Cancel") } },
            containerColor = Palette.SurfaceHigh
        )
    }

    val o = st.outcome
    if (st.showEnd && o != null) {
        GameOverDialog(
            o, cfg,
            onDismiss = { st.showEnd = false },
            onReview = {
                st.showEnd = false
                nav.push(
                    Screen.Analysis(
                        AnalysisState.fromGame(
                            st.game,
                            mapOf("White" to (if (cfg.userWhite) "You" else cfg.bot.name), "Black" to (if (cfg.userWhite) cfg.bot.name else "You")),
                            review = true, gameId = st.savedId, userWhite = cfg.userWhite
                        )
                    )
                )
            },
            onRematch = { nav.replace(Screen.Play(cfg.copy(userWhite = !cfg.userWhite))) },
            onNew = { nav.pop() }
        )
    }
}

@Composable
private fun GameOverDialog(o: Outcome, cfg: PlayConfig, onDismiss: () -> Unit, onReview: () -> Unit, onRematch: () -> Unit, onNew: () -> Unit) {
    val userWon = (o.result == GameResult.WhiteWins && cfg.userWhite) || (o.result == GameResult.BlackWins && !cfg.userWhite)
    val title = when {
        o.result == GameResult.Draw -> "Draw"
        userWon -> "You Won!"
        else -> "${cfg.bot.name} Won"
    }
    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0x99000000))
            .clickable(onClick = onDismiss),
        contentAlignment = Alignment.Center
    ) {
        AnimatedVisibility(true, enter = fadeIn() + scaleIn(initialScale = 0.85f)) {
            Column(
                Modifier
                    .padding(28.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Palette.SurfaceHigh)
                    .clickable(enabled = false) {}
                    .padding(22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Icon(
                    Icons.Filled.EmojiEvents, null,
                    tint = if (userWon) Palette.Gold else Palette.TextDim,
                    modifier = Modifier.size(56.dp)
                )
                Text(title, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                Text("by ${o.reason}", color = Palette.TextDim)
                Spacer(Modifier.height(18.dp))
                BigButton("Game Review", Modifier.fillMaxWidth(), onClick = onReview)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SecondaryButton("Rematch", Modifier.weight(1f), onClick = onRematch)
                    SecondaryButton("New Bot", Modifier.weight(1f), onClick = onNew)
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    "Saved to your games", color = Palette.TextDim, fontSize = 12.sp, textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}
