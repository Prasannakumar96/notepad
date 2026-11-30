package app.checkmate.ui

import android.view.HapticFeedbackConstants
import android.view.View
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.FirstPage
import androidx.compose.material.icons.filled.LastPage
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.checkmate.AppGraph
import app.checkmate.core.Flags
import app.checkmate.core.Ply
import app.checkmate.engine.Score
import app.checkmate.ui.board.PieceDrawables
import app.checkmate.ui.theme.ClassStyle
import app.checkmate.ui.theme.Palette
import androidx.compose.ui.graphics.ImageBitmap

/** Raised, chunky primary button. */
@Composable
fun BigButton(
    text: String,
    modifier: Modifier = Modifier,
    color: Color = Palette.Green,
    shade: Color = Palette.GreenDark,
    textColor: Color = Color.White,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    height: Dp = 56.dp,
    onClick: () -> Unit,
) {
    val c = if (enabled) color else Palette.SurfaceHigher
    val s = if (enabled) shade else Palette.SurfaceHigh
    Box(
        modifier
            .height(height)
            .clip(RoundedCornerShape(12.dp))
            .background(s)
            .clickable(enabled = enabled, onClick = onClick)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .height(height - 4.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(c)
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            if (icon != null) {
                Icon(icon, null, tint = textColor, modifier = Modifier.size(24.dp))
                Spacer(Modifier.width(10.dp))
            }
            Text(text, color = textColor, fontWeight = FontWeight.ExtraBold, fontSize = 18.sp)
        }
    }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, enabled: Boolean = true, onClick: () -> Unit) =
    BigButton(text, modifier, Palette.SurfaceHigher, Palette.SurfaceHigh, Palette.Text, icon, enabled, 48.dp, onClick)

@Composable
fun TopBar(title: String, onBack: (() -> Unit)?, actions: @Composable RowScope.() -> Unit = {}) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(56.dp)
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = Palette.Text) }
        } else Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        actions()
    }
}

/** Name, rating, captured material, and optional clock. */
@Composable
fun PlayerBar(
    name: String,
    subtitle: String?,
    white: Boolean,
    captured: List<Char>,
    materialAdvantage: Int,
    clockMs: Long? = null,
    clockActive: Boolean = false,
    thinking: Boolean = false,
    avatar: Color = if (white) Color(0xFFE9E9E9) else Color(0xFF3B3B3B),
) {
    val set = AppGraph.settings.pieceSet
    val ids = PieceDrawables.of(set)
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .size(38.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(avatar),
            contentAlignment = Alignment.Center
        ) {
            val img = ImageBitmap.imageResource(ids.getValue(if (white) 'K' else 'k'))
            Image(img, null, Modifier.size(32.dp))
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
                if (subtitle != null) {
                    Text(" ($subtitle)", color = Palette.TextDim, fontSize = 14.sp, maxLines = 1)
                }
                if (thinking) {
                    Spacer(Modifier.width(6.dp))
                    ThinkingDots()
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.height(20.dp)) {
                var last: Char? = null
                for (c in captured) {
                    val img = ImageBitmap.imageResource(ids.getValue(c))
                    val overlap = if (last == c) (-9).dp else 0.dp
                    Image(img, null, Modifier.offset(x = overlap).size(18.dp))
                    last = c
                }
                if (materialAdvantage > 0) {
                    Text(" +$materialAdvantage", color = Palette.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        if (clockMs != null) Clock(clockMs, clockActive, white)
    }
}

@Composable
fun ThinkingDots() {
    val t by rememberInfiniteTransition(label = "dots").animateFloat(
        initialValue = 0f,
        targetValue = 3f,
        animationSpec = infiniteRepeatable(tween(900)),
        label = "dots"
    )
    Text(".".repeat(t.toInt() + 1).padEnd(3), color = Palette.TextDim, fontWeight = FontWeight.Bold)
}

@Composable
fun Clock(ms: Long, active: Boolean, white: Boolean) {
    val total = (ms.coerceAtLeast(0) + 999) / 1000
    val text = if (ms < 10_000) String.format("%d.%d", ms / 1000, (ms % 1000) / 100)
    else String.format("%d:%02d", total / 60, total % 60)
    val bg = when {
        active && ms < 20_000 -> Color(0xFFB23A2E)
        active -> if (white) Color(0xFFF2F2F2) else Color(0xFF111111)
        else -> if (white) Color(0xFF9A9A9A) else Color(0xFF2A2A2A)
    }
    val fg = when {
        active && ms < 20_000 -> Color.White
        white -> Color(0xFF1A1A1A)
        else -> Color(0xFFDDDDDD)
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .padding(horizontal = 12.dp, vertical = 6.dp)
            .width(76.dp),
        contentAlignment = Alignment.CenterEnd
    ) {
        Text(text, color = fg, fontSize = 22.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace)
    }
}

/** Vertical evaluation bar; [score] is from White's point of view. */
@Composable
fun EvalBar(score: Score?, whiteBottom: Boolean, modifier: Modifier = Modifier) {
    val cp = score?.toCp() ?: 0
    val win = if (score == null) 0.5f else (1f / (1f + Math.exp(-0.00368208 * cp.coerceIn(-1500, 1500)).toFloat()))
    val frac by animateFloatAsState(win, tween(350), label = "eval")
    Box(modifier.width(18.dp).fillMaxHeight().background(Color(0xFF403D39))) {
        Box(
            Modifier
                .fillMaxWidth()
                .fillMaxHeight(frac)
                .align(if (whiteBottom) Alignment.BottomCenter else Alignment.TopCenter)
                .background(Color(0xFFF4F4F4))
        )
        val label = score?.let { s ->
            if (s.mate != null) "M${kotlin.math.abs(s.mate)}" else String.format("%.1f", kotlin.math.abs((s.cp ?: 0) / 100.0))
        } ?: ""
        val whiteWinning = cp >= 0
        val atBottom = whiteWinning == whiteBottom
        Text(
            label,
            fontSize = 9.sp,
            fontWeight = FontWeight.Bold,
            color = if (whiteWinning) Color(0xFF403D39) else Color(0xFFF4F4F4),
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .align(if (atBottom) Alignment.BottomCenter else Alignment.TopCenter)
                .padding(vertical = 3.dp)
        )
    }
}

/** Horizontal move list ("1. e4 e5 2. Nf3 ..."). [current] is the number of plies shown (0 = start). */
@Composable
fun MoveStrip(
    plies: List<Ply>,
    current: Int,
    startWhite: Boolean = true,
    startMoveNumber: Int = 1,
    classes: List<String?> = emptyList(),
    onSelect: (Int) -> Unit,
) {
    val state = rememberLazyListState()
    LaunchedEffect(current, plies.size) {
        if (current > 0) state.animateScrollToItem((current - 1).coerceAtLeast(0))
    }
    LazyRow(
        state = state,
        modifier = Modifier
            .fillMaxWidth()
            .height(40.dp)
            .background(Palette.Surface),
        verticalAlignment = Alignment.CenterVertically,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp)
    ) {
        itemsIndexed(plies) { i, p ->
            val isWhite = if (startWhite) i % 2 == 0 else i % 2 == 1
            val number = startMoveNumber + (i + if (startWhite) 0 else 1) / 2
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (isWhite || i == 0) {
                    Text(
                        if (isWhite) "$number." else "$number...",
                        color = Palette.TextDim, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 6.dp, end = 2.dp)
                    )
                }
                val active = i + 1 == current
                val cls = classes.getOrNull(i)
                Row(
                    Modifier
                        .clip(RoundedCornerShape(5.dp))
                        .background(if (active) Palette.SurfaceHigher else Color.Transparent)
                        .clickable { onSelect(i + 1) }
                        .padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (cls != null && cls in setOf("brilliant", "great", "inaccuracy", "mistake", "miss", "blunder")) {
                        Box(
                            Modifier.size(14.dp).clip(CircleShape).background(ClassStyle.color(cls)),
                            contentAlignment = Alignment.Center
                        ) { Text(ClassStyle.glyph(cls), fontSize = 7.sp, color = Color.White, fontWeight = FontWeight.ExtraBold) }
                        Spacer(Modifier.width(3.dp))
                    }
                    Text(p.san, fontWeight = if (active) FontWeight.ExtraBold else FontWeight.SemiBold, fontSize = 15.sp)
                }
            }
        }
    }
}

@Composable
fun NavControls(
    canBack: Boolean,
    canForward: Boolean,
    onFirst: () -> Unit,
    onBack: () -> Unit,
    onForward: () -> Unit,
    onLast: () -> Unit,
    extra: @Composable RowScope.() -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Palette.Surface)
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        extra()
        Spacer(Modifier.weight(1f))
        IconButton(onClick = onFirst, enabled = canBack) { Icon(Icons.Filled.FirstPage, "First", tint = if (canBack) Palette.Text else Palette.SurfaceHigher) }
        IconButton(onClick = onBack, enabled = canBack) { Icon(Icons.Filled.ChevronLeft, "Back", Modifier.size(34.dp), tint = if (canBack) Palette.Text else Palette.SurfaceHigher) }
        IconButton(onClick = onForward, enabled = canForward) { Icon(Icons.Filled.ChevronRight, "Forward", Modifier.size(34.dp), tint = if (canForward) Palette.Text else Palette.SurfaceHigher) }
        IconButton(onClick = onLast, enabled = canForward) { Icon(Icons.Filled.LastPage, "Last", tint = if (canForward) Palette.Text else Palette.SurfaceHigher) }
    }
}

@Composable
fun BarAction(icon: ImageVector, label: String, enabled: Boolean = true, tint: Color = Palette.Text, onClick: () -> Unit) {
    Column(
        Modifier
            .clip(RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(icon, label, tint = if (enabled) tint else Palette.SurfaceHigher, modifier = Modifier.size(24.dp))
        Text(label, fontSize = 11.sp, color = if (enabled) Palette.TextDim else Palette.SurfaceHigher)
    }
}

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Text(
        text,
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(color.copy(alpha = 0.18f))
            .border(1.dp, color.copy(alpha = 0.5f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 3.dp),
        color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold
    )
}

/** Haptic + sound feedback for a move. */
object Feedback {
    fun move(view: View, ply: Ply, mine: Boolean) {
        AppGraph.sounds.move(ply.flags, mine)
        if (AppGraph.settings.haptics) {
            val c = if (ply.has(Flags.CAPTURE) || ply.has(Flags.CHECK)) HapticFeedbackConstants.VIRTUAL_KEY
            else HapticFeedbackConstants.CLOCK_TICK
            view.performHapticFeedback(c)
        }
    }

    fun error(view: View) {
        if (AppGraph.settings.haptics) view.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
    }
}
