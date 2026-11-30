package app.checkmate.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.checkmate.AppGraph
import app.checkmate.audio.Sfx
import app.checkmate.core.NativeCore
import app.checkmate.data.BoardThemes
import app.checkmate.data.PieceSets
import app.checkmate.data.SavedGame
import app.checkmate.ui.BigButton
import app.checkmate.ui.Navigator
import app.checkmate.ui.Screen
import app.checkmate.ui.SecondaryButton
import app.checkmate.ui.TopBar
import app.checkmate.ui.board.PieceDrawables
import app.checkmate.ui.theme.Palette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// ---------------------------------------------------------------- History

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(nav: Navigator) {
    var games by remember { mutableStateOf<List<SavedGame>>(emptyList()) }
    var toDelete by remember { mutableStateOf<SavedGame?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(Unit) { games = withContext(Dispatchers.IO) { AppGraph.userDb.games() } }

    Column(Modifier.fillMaxSize()) {
        TopBar("Games", onBack = { nav.pop() }) {
            IconButton(onClick = {
                nav.push(Screen.Analysis(AnalysisState.empty().also { it.showLoad = true }))
            }) { Icon(Icons.Filled.Add, "Import PGN", tint = Palette.Text) }
        }
        if (games.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No games yet. Play the computer or import a PGN.", color = Palette.TextDim)
            }
        } else {
            LazyColumn(Modifier.padding(horizontal = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(games, key = { it.id }) { g ->
                    GameRow(g, onLongClick = { toDelete = g }) { nav.push(Screen.Analysis(AnalysisState.fromSaved(g))) }
                }
                item { Text("Long-press a game to delete it.", color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(8.dp)) }
            }
        }
    }
    toDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { toDelete = null },
            containerColor = Palette.SurfaceHigh,
            title = { Text("Delete game?") },
            text = { Text("${g.white} vs ${g.black}") },
            confirmButton = {
                TextButton(onClick = {
                    toDelete = null
                    scope.launch {
                        games = withContext(Dispatchers.IO) { AppGraph.userDb.deleteGame(g.id); AppGraph.userDb.games() }
                    }
                }) { Text("Delete", color = Palette.Red) }
            },
            dismissButton = { TextButton(onClick = { toDelete = null }) { Text("Cancel") } }
        )
    }
}

// ---------------------------------------------------------------- Settings

@Composable
private fun Section(title: String) {
    Text(title, fontWeight = FontWeight.ExtraBold, fontSize = 15.sp, color = Palette.Green, modifier = Modifier.padding(top = 20.dp, bottom = 8.dp))
}

@Composable
private fun Toggle(label: String, sub: String? = null, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable { onChange(!value) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.SemiBold)
            if (sub != null) Text(sub, color = Palette.TextDim, fontSize = 12.sp)
        }
        Switch(
            checked = value, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green, checkedThumbColor = Color.White)
        )
    }
}

@Composable
fun SettingsScreen(nav: Navigator) {
    val s = AppGraph.settings
    val e = AppGraph.engine
    val cores = Runtime.getRuntime().availableProcessors()
    Column(Modifier.fillMaxSize()) {
        TopBar("Settings", onBack = { nav.pop() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Section("Board")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                itemsIndexed(BoardThemes.all) { i, t ->
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Column(
                            Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .border(3.dp, if (s.boardIndex == i) Palette.Green else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable { s.boardIndex = i; AppGraph.sounds.play(Sfx.Move) }
                        ) {
                            Row(Modifier.weight(1f)) {
                                Box(Modifier.weight(1f).fillMaxSize().background(t.light))
                                Box(Modifier.weight(1f).fillMaxSize().background(t.dark))
                            }
                            Row(Modifier.weight(1f)) {
                                Box(Modifier.weight(1f).fillMaxSize().background(t.dark))
                                Box(Modifier.weight(1f).fillMaxSize().background(t.light))
                            }
                        }
                        Text(t.name, fontSize = 11.sp, color = Palette.TextDim)
                    }
                }
            }
            Section("Pieces")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(PieceSets.all) { p ->
                    val ids = PieceDrawables.of(p.id)
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(
                            Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(s.boardTheme.light)
                                .border(3.dp, if (s.pieceSet == p.id) Palette.Green else Color.Transparent, RoundedCornerShape(8.dp))
                                .clickable { s.pieceSet = p.id; AppGraph.sounds.play(Sfx.Move) }
                                .padding(4.dp)
                        ) {
                            Image(ImageBitmap.imageResource(ids.getValue('N')), null, Modifier.size(38.dp))
                            Image(ImageBitmap.imageResource(ids.getValue('q')), null, Modifier.size(38.dp))
                        }
                        Text(p.label, fontSize = 11.sp, color = Palette.TextDim)
                    }
                }
            }

            Section("Gameplay")
            Toggle("Sound effects", value = s.sound) { s.sound = it; AppGraph.sounds.enabled = it; if (it) AppGraph.sounds.play(Sfx.Capture) }
            Toggle("Haptic feedback", value = s.haptics) { s.haptics = it }
            Toggle("Piece animations", value = s.animations) { s.animations = it }
            Toggle("Show legal moves", value = s.showLegal) { s.showLegal = it }
            Toggle("Board coordinates", value = s.coordinates) { s.coordinates = it }
            Toggle("Always promote to queen", value = s.autoQueen) { s.autoQueen = it }

            Section("Engine — ${e.engineName}")
            var threads by remember { mutableStateOf(e.threads.toFloat()) }
            Text("Threads: ${threads.toInt()} of $cores cores", fontWeight = FontWeight.SemiBold)
            Slider(
                value = threads, onValueChange = { threads = it }, valueRange = 1f..cores.toFloat().coerceAtLeast(1.01f),
                steps = (cores - 2).coerceAtLeast(0),
                onValueChangeFinished = { s.engineThreads = threads.toInt(); e.configure(threads.toInt(), e.hashMb) },
                colors = SliderDefaults.colors(thumbColor = Palette.Green, activeTrackColor = Palette.Green)
            )
            Text("Hash table", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                for (h in listOf(32, 64, 128, 256, 512)) {
                    Chip("$h MB", e.hashMb == h && (s.engineHash == h || s.engineHash == 0)) {
                        s.engineHash = h; e.configure(e.threads, h)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("Game review depth", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Fast", "Standard", "Deep").forEachIndexed { i, l -> Chip(l, s.reviewDepth == i) { s.reviewDepth = i } }
            }
            Text(
                if (e.available) "Stockfish 19 runs fully offline on this device." else "Stockfish binary missing from this build.",
                color = Palette.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)
            )

            Section("About")
            Text(
                "Checkmate 1.0 — offline chess trainer.\n\n" +
                    "Engine: Stockfish 19 (GPLv3), stockfishchess.org.\n" +
                    "Puzzles: Lichess puzzle database (CC0), database.lichess.org.\n" +
                    "Pieces: " + PieceSets.all.joinToString("; ") { "${it.label}: ${it.credit}" } + ".\n" +
                    "Sounds are synthesized by the app.\n\n" +
                    "This app is free software under the GNU GPL v3.",
                color = Palette.TextDim, fontSize = 13.sp
            )
            Spacer(Modifier.height(32.dp))
        }
    }
}

// ---------------------------------------------------------------- Library

@Composable
fun LibraryScreen(nav: Navigator) {
    val ctx = LocalContext.current
    val repo = AppGraph.puzzles
    val scope = rememberCoroutineScope()
    var count by remember { mutableLongStateOf(0L) }
    var full by remember { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var progress by remember { mutableLongStateOf(0L) }
    var message by remember { mutableStateOf<String?>(null) }
    var popularOnly by remember { mutableStateOf(false) }

    suspend fun refresh() = withContext(Dispatchers.IO) {
        repo.ensureOpen(); count = repo.count; full = repo.usingFullPack
    }
    LaunchedEffect(Unit) { refresh() }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        importing = true; progress = 0; message = null
        scope.launch {
            val poll = launch {
                while (isActive) { progress = NativeCore.importProgress(); delay(300) }
            }
            val result = withContext(Dispatchers.IO) {
                try {
                    ctx.contentResolver.openFileDescriptor(uri, "r")?.use { pfd ->
                        val path = "/proc/self/fd/${pfd.fd}"
                        NativeCore.importPack(path, repo.fullFile.absolutePath, if (popularOnly) 80 else -100, false)
                    } ?: "E\tCould not open the file"
                } catch (t: Throwable) {
                    "E\t${t.message}"
                }
            }
            poll.cancel()
            importing = false
            val p = result.split('\t')
            message = if (p[0] == "OK") {
                AppGraph.sounds.play(Sfx.Correct)
                "Imported %,d puzzles. They are now used everywhere in the app.".format(p.getOrNull(1)?.toLongOrNull() ?: 0)
            } else "Import failed: ${p.getOrNull(1)}"
            withContext(Dispatchers.IO) { repo.open() }
            refresh()
        }
    }

    Column(Modifier.fillMaxSize()) {
        TopBar("Puzzle library", onBack = { if (!importing) nav.pop() })
        Column(Modifier.verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            Card {
                Column {
                    Text(if (full) "Full Lichess pack" else "Built-in pack", color = Palette.TextDim)
                    Text("%,d puzzles".format(count), fontSize = 30.sp, fontWeight = FontWeight.ExtraBold)
                    Text("Works offline. Ratings from 400 to 3000+, 60+ themes.", color = Palette.TextDim, fontSize = 13.sp)
                }
            }
            Spacer(Modifier.height(18.dp))
            Text("Get every Lichess puzzle (≈5.6 million)", fontWeight = FontWeight.ExtraBold, fontSize = 17.sp)
            Spacer(Modifier.height(6.dp))
            Text(
                "1. Download lichess_db_puzzle.csv.zst (≈280 MB) once.\n" +
                    "2. Import it here. The app builds an indexed offline database (about 1 GB; ≈600 MB with “popular only”).\n" +
                    "3. After that, no internet is ever needed.",
                color = Palette.TextDim, fontSize = 14.sp
            )
            Spacer(Modifier.height(12.dp))
            SecondaryButton("Open download page", Modifier.fillMaxWidth(), icon = Icons.Filled.Download, enabled = !importing) {
                ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://database.lichess.org/#puzzles")))
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Popular puzzles only", fontWeight = FontWeight.SemiBold)
                    Text("Skips low-rated puzzles; smaller database", color = Palette.TextDim, fontSize = 12.sp)
                }
                Switch(
                    checked = popularOnly, onCheckedChange = { popularOnly = it }, enabled = !importing,
                    colors = SwitchDefaults.colors(checkedTrackColor = Palette.Green, checkedThumbColor = Color.White)
                )
            }
            Spacer(Modifier.height(10.dp))
            BigButton("Import puzzle file", Modifier.fillMaxWidth(), icon = Icons.Filled.UploadFile, enabled = !importing) {
                picker.launch(arrayOf("*/*"))
            }
            if (importing) {
                Spacer(Modifier.height(16.dp))
                Text("Importing… %,d puzzles read".format(progress), fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { (progress / 5_600_000f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
                    color = Palette.Green, trackColor = Palette.SurfaceHigher
                )
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = { NativeCore.cancelImport() }) { Text("Cancel", color = Palette.Red) }
                Text("Keep the app open. This takes a few minutes on most phones.", color = Palette.TextDim, fontSize = 12.sp)
            }
            message?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = if (it.startsWith("Import failed")) Palette.Red else Palette.Green, fontWeight = FontWeight.Bold)
            }
            if (full && !importing) {
                Spacer(Modifier.height(20.dp))
                TextButton(onClick = {
                    scope.launch { withContext(Dispatchers.IO) { repo.deleteFullPack() }; refresh() }
                }) { Text("Remove full pack and use built-in puzzles", color = Palette.Red) }
            }
            Spacer(Modifier.height(24.dp))
            Text(
                "Also accepts the uncompressed .csv, or any CSV with the Lichess columns (PuzzleId, FEN, Moves, Rating, Themes…).",
                color = Palette.TextDim, fontSize = 12.sp
            )
            Spacer(Modifier.height(24.dp))
        }
    }
}
