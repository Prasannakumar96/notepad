package app.checkmate.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.LibraryBooks
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.checkmate.AppGraph
import app.checkmate.data.SavedGame
import app.checkmate.ui.BigButton
import app.checkmate.ui.Navigator
import app.checkmate.ui.Screen
import app.checkmate.ui.board.PieceDrawables
import app.checkmate.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun HomeScreen(nav: Navigator) {
    val s = AppGraph.settings
    var recent by remember { mutableStateOf<List<SavedGame>>(emptyList()) }
    var history by remember { mutableStateOf<List<Int>>(emptyList()) }
    var puzzleCount by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        withContext(Dispatchers.IO) {
            recent = AppGraph.userDb.games(4)
            history = AppGraph.userDb.ratingHistory(40)
            AppGraph.puzzles.ensureOpen()
            puzzleCount = AppGraph.puzzles.count
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            val king = ImageBitmap.imageResource(PieceDrawables.of(s.pieceSet).getValue('N'))
            Image(king, null, Modifier.size(40.dp))
            Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f)) {
                Text("Checkmate", fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                Text("Offline chess • Stockfish 19", color = Palette.TextDim, fontSize = 13.sp)
            }
            IconButton(onClick = { nav.push(Screen.Settings()) }) {
                Icon(Icons.Filled.Settings, "Settings", tint = Palette.Text)
            }
        }
        Spacer(Modifier.height(18.dp))

        BigButton("Play Computer", Modifier.fillMaxWidth(), icon = Icons.Filled.SmartToy, height = 64.dp) {
            nav.push(Screen.PlaySetup())
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeTile(
                "Puzzles", "Rating ${s.puzzleRating}", Icons.Filled.Extension, Color(0xFFE8963C),
                Modifier.weight(1f)
            ) { nav.push(Screen.Puzzles(null)) }
            HomeTile(
                "Puzzle Rush", if (s.rush5Best > 0) "Best ${s.rush5Best}" else "Beat the clock", Icons.Filled.Bolt, Color(0xFFE5574B),
                Modifier.weight(1f)
            ) { nav.push(Screen.RushMenu()) }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeTile("Analysis", "Board + engine", Icons.Filled.Search, Color(0xFF5BA7E0), Modifier.weight(1f)) {
                nav.push(Screen.Analysis(AnalysisState.empty()))
            }
            HomeTile("Themes", "Train a motif", Icons.Filled.Category, Color(0xFFB07CE0), Modifier.weight(1f)) {
                nav.push(Screen.Themes())
            }
        }
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            HomeTile("Games", "History & review", Icons.Filled.History, Color(0xFF7FBF4D), Modifier.weight(1f)) {
                nav.push(Screen.History())
            }
            HomeTile(
                "Library", if (puzzleCount > 0) "%,d puzzles".format(puzzleCount) else "Puzzle packs", Icons.Filled.LibraryBooks, Color(0xFF3FB6A8),
                Modifier.weight(1f)
            ) { nav.push(Screen.Library()) }
        }

        if (history.size >= 2) {
            Spacer(Modifier.height(20.dp))
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Puzzle rating", color = Palette.TextDim, fontSize = 13.sp)
                        Text("${s.puzzleRating}", fontSize = 28.sp, fontWeight = FontWeight.ExtraBold)
                        if (s.puzzleStreak > 1) Text("🔥 ${s.puzzleStreak} streak", color = Palette.Gold, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    }
                    Sparkline(history, Modifier.width(150.dp).height(56.dp))
                }
            }
        }

        if (recent.isNotEmpty()) {
            Spacer(Modifier.height(20.dp))
            Text("Recent games", fontWeight = FontWeight.Bold, fontSize = 17.sp)
            Spacer(Modifier.height(8.dp))
            for (g in recent) {
                GameRow(g) { nav.push(Screen.Analysis(AnalysisState.fromSaved(g))) }
                Spacer(Modifier.height(8.dp))
            }
        }

        Spacer(Modifier.height(20.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Filled.Memory, null, tint = Palette.TextDim, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            val e = AppGraph.engine
            Text(
                if (e.available) "Engine ready • ${e.threads} threads • ${e.hashMb} MB hash" else "Engine not found in this build",
                color = Palette.TextDim, fontSize = 12.sp
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
fun Card(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Surface)
            .padding(16.dp)
    ) { content() }
}

@Composable
private fun HomeTile(title: String, subtitle: String, icon: ImageVector, accent: Color, modifier: Modifier, onClick: () -> Unit) {
    Column(
        modifier
            .height(112.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(Palette.Surface)
            .clickable(onClick = onClick)
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Box(
            Modifier
                .size(40.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(accent.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) { Icon(icon, null, tint = accent, modifier = Modifier.size(24.dp)) }
        Column {
            Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            Text(subtitle, color = Palette.TextDim, fontSize = 13.sp, maxLines = 1)
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun GameRow(g: SavedGame, onLongClick: (() -> Unit)? = null, onClick: () -> Unit) {
    val won = when {
        g.myColorWhite == null -> null
        g.result == "1-0" -> g.myColorWhite
        g.result == "0-1" -> !g.myColorWhite
        else -> null
    }
    val badge = when {
        g.result == "1/2-1/2" -> "=" to Palette.TextDim
        won == true -> "W" to Palette.Green
        won == false -> "L" to Palette.Red
        else -> g.result to Palette.TextDim
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Palette.Surface)
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(34.dp).clip(RoundedCornerShape(8.dp)).background(badge.second.copy(alpha = 0.2f)),
            contentAlignment = Alignment.Center
        ) { Text(badge.first, color = badge.second, fontWeight = FontWeight.ExtraBold) }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("${g.white} vs ${g.black}", fontWeight = FontWeight.Bold, maxLines = 1)
            Text(
                SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(Date(g.date)) +
                    (if (g.reason.isNotEmpty()) " • ${g.reason}" else ""),
                color = Palette.TextDim, fontSize = 12.sp, maxLines = 1
            )
        }
        if (g.accuracyWhite != null && g.accuracyBlack != null) {
            Column(horizontalAlignment = Alignment.End) {
                Text("%.1f".format(g.accuracyWhite), fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Text("%.1f".format(g.accuracyBlack), color = Palette.TextDim, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
fun Sparkline(values: List<Int>, modifier: Modifier) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val min = values.min().toFloat() - 10
        val max = values.max().toFloat() + 10
        val path = Path()
        values.forEachIndexed { i, v ->
            val x = size.width * i / (values.size - 1)
            val y = size.height * (1 - (v - min) / (max - min))
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        drawPath(path, Palette.Green, style = Stroke(5f, cap = StrokeCap.Round))
        val last = values.last()
        drawCircle(Palette.Green, 7f, Offset(size.width, size.height * (1 - (last - min) / (max - min))))
    }
}
