package app.checkmate.core

/** JNI bridge to the Rust core (native/src/jni_api.rs). */
object NativeCore {
    val loaded: Boolean = try {
        System.loadLibrary("checkmate_core"); true
    } catch (t: Throwable) {
        false
    }

    external fun legalMoves(fen: String): String
    /** "newFen\tsan\tflags" or "" when illegal. */
    external fun play(fen: String, uci: String): String
    external fun sanToUci(fen: String, san: String): String
    external fun lineToSan(fen: String, line: String): String
    external fun validateFen(fen: String): String
    external fun parsePgn(pgn: String): String
    external fun review(input: String): String
    /** 0 ongoing, 1 checkmate, 2 stalemate, 3 insufficient material, -1 invalid. */
    external fun status(fen: String): Int
    external fun importPack(src: String, dst: String, minPopularity: Int, validate: Boolean): String
    external fun importProgress(): Long
    external fun cancelImport()
}
