package app.checkmate.ui.board

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.imageResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.checkmate.AppGraph
import app.checkmate.core.Fen
import app.checkmate.core.Rules
import app.checkmate.core.Sq
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

data class Arrow(val from: Int, val to: Int, val color: Color = Color(0xCC9BC53D))
data class SquareBadge(val square: Int, val text: String, val color: Color)

private val LastMoveColor = Color(0x80F6E85A)
private val SelectedColor = Color(0x99F6E85A)
private val HintColor = Color(0xCC5BA7E0)

@Composable
fun pieceImages(set: String): Map<Char, ImageBitmap> {
    val ids = PieceDrawables.of(set)
    val out = HashMap<Char, ImageBitmap>()
    for ((c, id) in ids) out[c] = ImageBitmap.imageResource(id)
    return out
}

/**
 * Interactive chess board.
 *
 * @param movable which color the user may move: true white, false black, null side to move.
 * @param animationKey change this when a new move should animate (e.g. ply count).
 */
@Composable
fun ChessBoard(
    fen: String,
    modifier: Modifier = Modifier,
    whiteBottom: Boolean = true,
    lastMove: Pair<Int, Int>? = null,
    inCheck: Boolean = false,
    animationKey: Any? = null,
    animate: Boolean = true,
    interactive: Boolean = true,
    movable: Boolean? = null,
    onMove: (String) -> Unit = {},
    arrows: List<Arrow> = emptyList(),
    badge: SquareBadge? = null,
    hintSquare: Int? = null,
    wrongSquare: Int? = null,
) {
    val settings = AppGraph.settings
    val theme = settings.boardTheme
    val images = pieceImages(settings.pieceSet)
    val position = remember(fen) { Fen(fen) }
    val canMove = interactive && (movable == null || movable == position.whiteToMove)
    val legal = remember(fen, canMove) { if (canMove) Rules.legalByFrom(fen) else emptyMap() }
    val measurer = rememberTextMeasurer()

    var selected by remember(fen) { mutableStateOf<Int?>(null) }
    var dragFrom by remember(fen) { mutableStateOf<Int?>(null) }
    var dragging by remember(fen) { mutableStateOf(false) }
    var dragPos by remember { mutableStateOf(Offset.Zero) }
    var promotion by remember(fen) { mutableStateOf<Pair<Int, Int>?>(null) }

    val anim = remember { Animatable(1f) }
    var shownKey by remember { mutableStateOf(animationKey) }
    LaunchedEffect(animationKey) {
        if (animate && settings.animations && lastMove != null && shownKey != animationKey) {
            anim.snapTo(0f)
            shownKey = animationKey
            anim.animateTo(1f, tween(170, easing = FastOutSlowInEasing))
        } else {
            shownKey = animationKey
            anim.snapTo(1f)
        }
    }

    fun targets(from: Int): List<String> = legal[from] ?: emptyList()
    fun isTarget(from: Int, to: Int) = targets(from).any { Sq.parse(it.substring(2, 4)) == to }

    fun attempt(from: Int, to: Int) {
        val moves = targets(from).filter { Sq.parse(it.substring(2, 4)) == to }
        selected = null
        when {
            moves.isEmpty() -> {}
            moves.size > 1 -> {
                if (settings.autoQueen) onMove(moves.firstOrNull { it.endsWith("q") } ?: moves[0])
                else promotion = from to to
            }
            else -> onMove(moves[0])
        }
    }

    BoxWithConstraints(modifier.aspectRatio(1f)) {
        val boardPx = with(LocalDensity.current) { min(maxWidth.toPx(), maxHeight.toPx()) }
        val sq = boardPx / 8f

        fun squareAt(p: Offset): Int? {
            val c = (p.x / sq).toInt()
            val r = (p.y / sq).toInt()
            if (c !in 0..7 || r !in 0..7 || p.x < 0 || p.y < 0) return null
            return if (whiteBottom) Sq.of(c, 7 - r) else Sq.of(7 - c, r)
        }

        fun topLeft(s: Int): Offset {
            val f = Sq.file(s)
            val r = Sq.rank(s)
            val c = if (whiteBottom) f else 7 - f
            val row = if (whiteBottom) 7 - r else r
            return Offset(c * sq, row * sq)
        }

        fun center(s: Int) = topLeft(s) + Offset(sq / 2, sq / 2)

        Canvas(
            Modifier
                .fillMaxSize()
                .pointerInput(fen, whiteBottom, canMove, boardPx) {
                    if (!canMove) return@pointerInput
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val s = squareAt(down.position) ?: return@awaitEachGesture
                        if (promotion != null) { promotion = null; return@awaitEachGesture }
                        val before = selected
                        val tapMove = before != null && before != s && isTarget(before, s)
                        val canPick = !tapMove && legal.containsKey(s)
                        if (canPick) {
                            selected = s; dragFrom = s; dragPos = down.position; dragging = false
                        }
                        var pos = down.position
                        while (true) {
                            val ev = awaitPointerEvent()
                            val ch = ev.changes.firstOrNull { it.id == down.id } ?: break
                            pos = ch.position
                            if (!ch.pressed) break
                            if (dragFrom != null) {
                                if (!dragging && (pos - down.position).getDistance() > viewConfiguration.touchSlop) dragging = true
                                if (dragging) { dragPos = pos; ch.consume() }
                            }
                        }
                        val target = squareAt(pos)
                        val from = dragFrom
                        if (dragging && from != null) {
                            dragFrom = null; dragging = false
                            if (target != null && target != from && isTarget(from, target)) attempt(from, target)
                            else if (target != null && target != from) {
                                AppGraph.sounds.play(app.checkmate.audio.Sfx.Illegal)
                            }
                        } else {
                            dragFrom = null; dragging = false
                            when {
                                tapMove -> attempt(before!!, s)
                                canPick -> selected = if (before == s) null else s
                                else -> selected = null
                            }
                        }
                    }
                }
        ) {
            // squares
            for (s in 0 until 64) {
                val light = (Sq.file(s) + Sq.rank(s)) % 2 == 1
                drawRect(if (light) theme.light else theme.dark, topLeft(s), Size(sq, sq))
            }
            lastMove?.let { (a, b) ->
                drawRect(LastMoveColor, topLeft(a), Size(sq, sq))
                drawRect(LastMoveColor, topLeft(b), Size(sq, sq))
            }
            selected?.let { drawRect(SelectedColor, topLeft(it), Size(sq, sq)) }
            wrongSquare?.let { drawRect(Color(0x99E05A4F), topLeft(it), Size(sq, sq)) }
            if (inCheck) {
                val k = position.kingSquare(position.whiteToMove)
                if (k >= 0) {
                    val c = center(k)
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color(0xFFFF2A1A), Color(0xCCE0301E), Color(0x00E0301E)),
                            center = c, radius = sq * 0.62f
                        ), radius = sq * 0.62f, center = c
                    )
                }
            }
            hintSquare?.let {
                drawCircle(HintColor, sq * 0.46f, center(it), style = Stroke(sq * 0.08f))
            }

            // coordinates
            if (settings.coordinates) {
                val style = TextStyle(fontSize = (sq / 5.2f / density).sp, fontWeight = FontWeight.Bold)
                for (i in 0 until 8) {
                    val fileSq = if (whiteBottom) Sq.of(i, 0) else Sq.of(7 - i, 7)
                    val fileLight = (Sq.file(fileSq) + Sq.rank(fileSq)) % 2 == 1
                    val tl = topLeft(fileSq)
                    val ft = ('a' + Sq.file(fileSq)).toString()
                    val layout = measurer.measure(ft, style.copy(color = if (fileLight) theme.dark else theme.light))
                    drawText(layout, topLeft = Offset(tl.x + sq - layout.size.width - sq * 0.06f, tl.y + sq - layout.size.height - sq * 0.02f))

                    val rankSq = if (whiteBottom) Sq.of(0, 7 - i) else Sq.of(7, i)
                    val rankLight = (Sq.file(rankSq) + Sq.rank(rankSq)) % 2 == 1
                    val rl = topLeft(rankSq)
                    val rt = ('1' + Sq.rank(rankSq)).toString()
                    val l2 = measurer.measure(rt, style.copy(color = if (rankLight) theme.dark else theme.light))
                    drawText(l2, topLeft = Offset(rl.x + sq * 0.06f, rl.y + sq * 0.03f))
                }
            }

            // pieces
            val progress = if (shownKey != animationKey && animate && settings.animations && lastMove != null) 0f else anim.value
            val animTo = if (progress < 1f) lastMove?.second else null
            val pieceSize = IntSize(sq.toInt(), sq.toInt())
            for (s in 0 until 64) {
                val p = position.board[s] ?: continue
                if (dragging && s == dragFrom) continue
                val img = images[p] ?: continue
                var tl = topLeft(s)
                if (s == animTo) {
                    val from = topLeft(lastMove!!.first)
                    tl = from + (tl - from) * progress
                }
                drawImage(img, dstOffset = IntOffset(tl.x.toInt(), tl.y.toInt()), dstSize = pieceSize, filterQuality = FilterQuality.High)
            }

            // legal targets
            val sel = selected
            if (sel != null && settings.showLegal) {
                for (u in targets(sel)) {
                    val t = Sq.parse(u.substring(2, 4))
                    val c = center(t)
                    if (position.board[t] != null) {
                        drawCircle(Color(0x33000000), sq * 0.46f, c, style = Stroke(sq * 0.09f))
                    } else {
                        drawCircle(Color(0x33000000), sq * 0.16f, c)
                    }
                }
            }
            if (dragging) {
                squareAt(dragPos)?.let { h ->
                    drawRect(Color(0x66FFFFFF), topLeft(h), Size(sq, sq), style = Stroke(sq * 0.06f))
                }
            }

            for (a in arrows) drawArrow(center(a.from), center(a.to), sq, a.color)

            badge?.let { b ->
                val tl = topLeft(b.square)
                val r = sq * 0.2f
                val c = Offset(tl.x + sq - r * 0.6f, tl.y + r * 0.6f)
                drawCircle(Color(0x55000000), r * 1.08f, c + Offset(0f, r * 0.12f))
                drawCircle(b.color, r, c)
                val l = measurer.measure(b.text, TextStyle(color = Color.White, fontSize = (r * 1.05f / density).sp, fontWeight = FontWeight.ExtraBold))
                drawText(l, topLeft = Offset(c.x - l.size.width / 2f, c.y - l.size.height / 2f))
            }

            if (dragging) {
                val from = dragFrom
                val p = if (from != null) position.board[from] else null
                val img = p?.let { images[it] }
                if (img != null) {
                    val big = (sq * 1.25f).toInt()
                    drawImage(
                        img,
                        dstOffset = IntOffset((dragPos.x - big / 2f).toInt(), (dragPos.y - big * 0.75f).toInt()),
                        dstSize = IntSize(big, big),
                        filterQuality = FilterQuality.High
                    )
                }
            }
        }

        // promotion picker
        promotion?.let { (from, to) ->
            val white = position.board[from]?.isUpperCase() ?: true
            val tl = topLeft(to)
            val down = tl.y < boardPx / 2
            val pieces = listOf('q', 'n', 'r', 'b')
            val dens = LocalDensity.current
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x66000000))
                    .clickable(remember { MutableInteractionSource() }, null) { promotion = null }
            )
            Column(
                Modifier
                    .offset { IntOffset(tl.x.toInt(), if (down) tl.y.toInt() else (tl.y - 3 * sq).toInt()) }
                    .shadow(12.dp, RoundedCornerShape(6.dp))
                    .background(Color.White, RoundedCornerShape(6.dp))
            ) {
                val order = if (down) pieces else pieces.reversed()
                for (pc in order) {
                    val ch = if (white) pc.uppercaseChar() else pc
                    val img = images[ch]
                    Box(
                        Modifier
                            .size(with(dens) { sq.toDp() })
                            .clickable {
                                promotion = null
                                val u = Sq.name(from) + Sq.name(to) + pc
                                onMove(u)
                            }
                            .padding(2.dp)
                    ) {
                        if (img != null) Image(img, contentDescription = null, modifier = Modifier.fillMaxWidth())
                    }
                }
            }
        }
    }
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, sq: Float, color: Color) {
    val angle = atan2(to.y - from.y, to.x - from.x)
    val head = sq * 0.42f
    val width = sq * 0.17f
    val start = from + Offset(cos(angle), sin(angle)) * (sq * 0.25f)
    val end = to - Offset(cos(angle), sin(angle)) * head
    val nx = -sin(angle) * width / 2
    val ny = cos(angle) * width / 2
    val path = Path().apply {
        moveTo(start.x + nx, start.y + ny)
        lineTo(end.x + nx, end.y + ny)
        lineTo(end.x + nx * 2.4f, end.y + ny * 2.4f)
        lineTo(to.x - cos(angle) * sq * 0.08f, to.y - sin(angle) * sq * 0.08f)
        lineTo(end.x - nx * 2.4f, end.y - ny * 2.4f)
        lineTo(end.x - nx, end.y - ny)
        lineTo(start.x - nx, start.y - ny)
        close()
    }
    drawPath(path, color)
}
