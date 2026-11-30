# Checkmate — offline chess for Android

A fully offline chess trainer: play Stockfish 19, review your games with accuracy and move-quality badges, solve rated puzzles, train themes, and race Puzzle Rush. No account, no network.

**Stack:** Kotlin + Jetpack Compose (UI) · Rust (`native/`, chess rules, review math, puzzle importer via JNI) · Stockfish 19 (UCI, bundled as `libstockfish.so`) · SQLite.

## Features

| Area | What you get |
|---|---|
| Play computer | 9 bots from ~400 to full-strength Stockfish 19, custom Elo slider (1320–3190), clocks (bullet to classical, increments), takebacks, hints, resign, auto-saved games |
| Game review | Accuracy for both sides, Brilliant / Great / Best / Excellent / Good / Inaccuracy / Mistake / Miss / Blunder, badges on the board, best-move arrows, eval graph, coach line |
| Analysis | Eval bar, Stockfish MultiPV 3 with infinite search, variations, PGN/FEN import (paste or file), copy PGN |
| Puzzles | Rated puzzles (your own Elo), hints, solution, 60+ themes, ~50k bundled puzzles; import the full Lichess database (~5.6M) on device |
| Puzzle Rush | 3 min, 5 min, Survival; 3 strikes; difficulty ramps up |
| Feel | Drag or tap to move, slide animations, legal-move dots, check glow, promotion picker, 12 boards, 8 piece sets, original synthesized sounds, haptics |

## Build

CI builds everything: push to `main` and download the APK from **Actions → Android APK → Artifacts** or from **Releases**.

Local build (Linux):

```bash
export ANDROID_NDK_HOME=$ANDROID_HOME/ndk/27.2.12479018
rustup target add aarch64-linux-android
bash tools/build-native.sh          # Rust .so, Stockfish 19, bundled puzzles.db
gradle :app:assembleRelease          # app/build/outputs/apk/release/app-release.apk
```

`build-native.sh` uses the official Stockfish 19 Android binaries when available and otherwise compiles `sf_19` with the NDK (`SF_FROM_SOURCE=1` to force it).

### Full puzzle database

The bundled pack is a rating-stratified sample of popular Lichess puzzles. For all of them: download `lichess_db_puzzle.csv.zst` from database.lichess.org on the phone, then **Library → Import puzzle file**. The Rust importer streams the zstd file and builds an indexed SQLite pack (`(band, r)` index for O(log n) random lookup by rating).

## Project layout

```
native/                Rust crate checkmate_core (rules.rs, review.rs, pack.rs, jni_api.rs, bin/puzzle-pack.rs)
app/src/main/java/app/checkmate/
  core/                NativeCore (JNI), Chess model (FEN, plies, game line, PGN export)
  engine/              Stockfish UCI process, bots
  audio/               Synthesized sound effects
  data/                Settings, puzzle repository, user database
  ui/board/            ChessBoard composable (drag/tap, animation, arrows, badges)
  ui/screens/          Home, Play, Analysis/Review, Puzzles, Rush, History, Settings, Library
tools/build-native.sh  Native + data build
```

## Licenses

GPL-3.0 (see `LICENSE`), required by Stockfish. Puzzles: Lichess, CC0. Piece sets: cburnett & merida (GPLv2+), chessnut (Apache-2.0), mpchess (GPLv3+), fantasy / spatial / celtic (MIT), rhosgfx (CC0). Sounds are generated in code.
