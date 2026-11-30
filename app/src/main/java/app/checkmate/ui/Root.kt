package app.checkmate.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import app.checkmate.ui.screens.AnalysisScreen
import app.checkmate.ui.screens.AnalysisState
import app.checkmate.ui.screens.HistoryScreen
import app.checkmate.ui.screens.HomeScreen
import app.checkmate.ui.screens.LibraryScreen
import app.checkmate.ui.screens.PlayConfig
import app.checkmate.ui.screens.PlayScreen
import app.checkmate.ui.screens.PlaySetupScreen
import app.checkmate.ui.screens.PlayState
import app.checkmate.ui.screens.PuzzleScreen
import app.checkmate.ui.screens.PuzzleState
import app.checkmate.ui.screens.RushMenuScreen
import app.checkmate.ui.screens.RushScreen
import app.checkmate.ui.screens.RushState
import app.checkmate.ui.screens.SettingsScreen
import app.checkmate.ui.screens.ThemesScreen
import app.checkmate.ui.theme.Palette

/** Screens own their state holders so state survives navigating to a child screen and back. */
sealed class Screen {
    class Home : Screen()
    class PlaySetup : Screen()
    class Play(cfg: PlayConfig) : Screen() { val state = PlayState(cfg) }
    class Puzzles(theme: String?) : Screen() { val state = PuzzleState(theme) }
    class Themes : Screen()
    class RushMenu : Screen()
    class Rush(mode: Int) : Screen() { val state = RushState(mode) }
    class Analysis(val state: AnalysisState) : Screen()
    class History : Screen()
    class Settings : Screen()
    class Library : Screen()
}

class Navigator {
    val stack = mutableStateListOf<Screen>(Screen.Home())
    var forward = true
        private set

    fun push(s: Screen) { forward = true; stack.add(s) }
    fun pop() { if (stack.size > 1) { forward = false; stack.removeAt(stack.lastIndex) } }
    fun replace(s: Screen) { forward = true; stack.removeAt(stack.lastIndex); stack.add(s) }
    fun popTo(predicate: (Screen) -> Boolean) {
        forward = false
        while (stack.size > 1 && !predicate(stack[stack.lastIndex])) stack.removeAt(stack.lastIndex)
    }
}

@Composable
fun CheckmateRoot() {
    val nav = remember { Navigator() }
    BackHandler(enabled = nav.stack.size > 1) { nav.pop() }
    Box(
        Modifier
            .fillMaxSize()
            .background(Palette.Bg)
            .systemBarsPadding()
    ) {
        AnimatedContent(
            targetState = nav.stack[nav.stack.lastIndex],
            transitionSpec = {
                val dir = if (nav.forward) 1 else -1
                (slideInHorizontally(tween(260)) { it / 5 * dir } + fadeIn(tween(260)))
                    .togetherWith(slideOutHorizontally(tween(220)) { -it / 6 * dir } + fadeOut(tween(180)))
            },
            label = "nav"
        ) { screen ->
            when (screen) {
                is Screen.Home -> HomeScreen(nav)
                is Screen.PlaySetup -> PlaySetupScreen(nav)
                is Screen.Play -> PlayScreen(nav, screen.state)
                is Screen.Puzzles -> PuzzleScreen(nav, screen.state)
                is Screen.Themes -> ThemesScreen(nav)
                is Screen.RushMenu -> RushMenuScreen(nav)
                is Screen.Rush -> RushScreen(nav, screen.state)
                is Screen.Analysis -> AnalysisScreen(nav, screen.state)
                is Screen.History -> HistoryScreen(nav)
                is Screen.Settings -> SettingsScreen(nav)
                is Screen.Library -> LibraryScreen(nav)
            }
        }
    }
}
