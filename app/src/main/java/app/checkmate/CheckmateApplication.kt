package app.checkmate

import android.app.Application
import app.checkmate.audio.Sounds
import app.checkmate.data.PuzzleRepo
import app.checkmate.data.Settings
import app.checkmate.data.UserDb
import app.checkmate.engine.Engine
import kotlin.concurrent.thread

/** Process-wide singletons. */
object AppGraph {
    lateinit var settings: Settings
    lateinit var engine: Engine
    lateinit var sounds: Sounds
    lateinit var puzzles: PuzzleRepo
    lateinit var userDb: UserDb
}

class CheckmateApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        AppGraph.settings = Settings(this)
        AppGraph.engine = Engine(this)
        AppGraph.sounds = Sounds(this)
        AppGraph.puzzles = PuzzleRepo(this)
        AppGraph.userDb = UserDb(this)
        val s = AppGraph.settings
        AppGraph.sounds.enabled = s.sound
        if (s.engineThreads > 0 || s.engineHash > 0) {
            AppGraph.engine.configure(
                if (s.engineThreads > 0) s.engineThreads else AppGraph.engine.threads,
                if (s.engineHash > 0) s.engineHash else AppGraph.engine.hashMb,
            )
        }
        thread(name = "warmup") {
            AppGraph.sounds.load()
            AppGraph.puzzles.open()
        }
    }
}
