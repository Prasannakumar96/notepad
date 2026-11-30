package app.checkmate.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

object Palette {
    val Bg = Color(0xFF1C1D21)
    val Surface = Color(0xFF26282D)
    val SurfaceHigh = Color(0xFF30333A)
    val SurfaceHigher = Color(0xFF3A3E46)
    val Text = Color(0xFFEDEEF0)
    val TextDim = Color(0xFFA4A8B0)
    val Green = Color(0xFF7FBF4D)
    val GreenDark = Color(0xFF5A9234)
    val Red = Color(0xFFE05A4F)
    val Gold = Color(0xFFF5C451)
    val Blue = Color(0xFF5BA7E0)
}

/** Move classification colors and glyphs. */
object ClassStyle {
    fun color(c: String): Color = when (c) {
        "brilliant" -> Color(0xFF1FBFA8)
        "great" -> Color(0xFF5B8FD9)
        "best" -> Color(0xFF7FBF4D)
        "excellent" -> Color(0xFF98C258)
        "good" -> Color(0xFF8FAE86)
        "inaccuracy" -> Color(0xFFF2C230)
        "mistake" -> Color(0xFFEB8B2E)
        "miss" -> Color(0xFFE8685A)
        "blunder" -> Color(0xFFD0392E)
        else -> Color.Gray
    }

    fun glyph(c: String): String = when (c) {
        "brilliant" -> "!!"
        "great" -> "!"
        "best" -> "★"
        "excellent" -> "✓"
        "good" -> "✓"
        "inaccuracy" -> "?!"
        "mistake" -> "?"
        "miss" -> "✕"
        "blunder" -> "??"
        else -> ""
    }

    fun label(c: String): String = c.replaceFirstChar { it.uppercase() }
}

private val scheme = darkColorScheme(
    primary = Palette.Green,
    onPrimary = Color.White,
    secondary = Palette.Blue,
    background = Palette.Bg,
    onBackground = Palette.Text,
    surface = Palette.Surface,
    onSurface = Palette.Text,
    surfaceVariant = Palette.SurfaceHigh,
    onSurfaceVariant = Palette.TextDim,
    surfaceContainer = Palette.Surface,
    surfaceContainerHigh = Palette.SurfaceHigh,
    surfaceContainerHighest = Palette.SurfaceHigher,
    error = Palette.Red,
)

private val typography = Typography(
    headlineLarge = TextStyle(fontSize = 30.sp, fontWeight = FontWeight.ExtraBold),
    headlineMedium = TextStyle(fontSize = 24.sp, fontWeight = FontWeight.Bold),
    titleLarge = TextStyle(fontSize = 20.sp, fontWeight = FontWeight.Bold),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
    bodyLarge = TextStyle(fontSize = 16.sp),
    bodyMedium = TextStyle(fontSize = 14.sp),
    labelLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Bold),
)

@Composable
fun CheckmateTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = scheme, typography = typography, content = content)
}
