#!/usr/bin/env bash
# Builds everything native the APK needs:
#   app/src/main/jniLibs/arm64-v8a/libcheckmate_core.so    (Rust core, JNI)
#   app/src/main/jniLibs/arm64-v8a/libstockfish.so         (Stockfish 19, armv8)
#   app/src/main/jniLibs/arm64-v8a/libstockfish_dotprod.so (Stockfish 19, armv8.2 dotprod)
#   app/src/main/assets/puzzles.db                         (bundled puzzle pack)
# Requires: ANDROID_NDK_HOME, Rust (with aarch64-linux-android target), curl, zstd, gh (optional).
set -euo pipefail
ROOT="$(cd "$(dirname "$0")/.." && pwd)"
API=26
SF_TAG="${SF_TAG:-sf_19}"
PER_BAND="${PER_BAND:-1200}"
JNI="$ROOT/app/src/main/jniLibs/arm64-v8a"
ASSETS="$ROOT/app/src/main/assets"
WORK="${WORK:-$ROOT/build-native}"
mkdir -p "$JNI" "$ASSETS" "$WORK"

: "${ANDROID_NDK_HOME:?set ANDROID_NDK_HOME}"
TC="$ANDROID_NDK_HOME/toolchains/llvm/prebuilt/linux-x86_64"
CLANG="$TC/bin/aarch64-linux-android${API}-clang"

echo "==> Rust core (aarch64-linux-android)"
(
  cd "$ROOT/native"
  export CC_aarch64_linux_android="$CLANG"
  export AR_aarch64_linux_android="$TC/bin/llvm-ar"
  export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CLANG"
  cargo build --release --lib --target aarch64-linux-android
  cp target/aarch64-linux-android/release/libcheckmate_core.so "$JNI/"
)

echo "==> Stockfish ($SF_TAG)"
get_release() {
  command -v gh >/dev/null || return 1
  local d="$WORK/sf-release"; rm -rf "$d"; mkdir -p "$d"
  gh release download "$SF_TAG" -R official-stockfish/Stockfish -p '*android-armv8*' -D "$d" || return 1
  ls -la "$d"
  for f in "$d"/*.tar; do tar -xf "$f" -C "$d"; done
  local plain dot
  plain=$(find "$d" -type f -name 'stockfish-android-armv8' | head -1)
  dot=$(find "$d" -type f -name 'stockfish-android-armv8-dotprod' | head -1)
  [ -n "$plain" ] || return 1
  cp "$plain" "$JNI/libstockfish.so"
  if [ -n "$dot" ]; then cp "$dot" "$JNI/libstockfish_dotprod.so"; fi
}
build_source() {
  local d="$WORK/Stockfish"
  rm -rf "$d"
  git clone --depth 1 --branch "$SF_TAG" https://github.com/official-stockfish/Stockfish.git "$d"
  export PATH="$TC/bin:$PATH"
  ( cd "$d/src" && make -j"$(nproc)" build ARCH=armv8 COMP=ndk && "$TC/bin/llvm-strip" stockfish && cp stockfish "$JNI/libstockfish.so" && make clean >/dev/null )
  ( cd "$d/src" && make -j"$(nproc)" build ARCH=armv8-dotprod COMP=ndk && "$TC/bin/llvm-strip" stockfish && cp stockfish "$JNI/libstockfish_dotprod.so" )
}
if [ "${SF_FROM_SOURCE:-0}" = "1" ] || ! get_release; then
  echo "release binaries unavailable -> building from source with the NDK"
  build_source
fi
chmod 755 "$JNI"/libstockfish*.so
file "$JNI"/*.so || true
ls -la "$JNI"

echo "==> Puzzle pack"
if [ ! -s "$ASSETS/puzzles.db" ] || [ "${REBUILD_PUZZLES:-0}" = "1" ]; then
  SRC="$WORK/lichess_db_puzzle.csv.zst"
  if [ ! -s "$SRC" ]; then
    curl -fL --retry 3 -o "$SRC" https://database.lichess.org/lichess_db_puzzle.csv.zst
  fi
  ( cd "$ROOT/native" && cargo build --release --bin puzzle-pack )
  rm -f "$ASSETS/puzzles.db"
  "$ROOT/native/target/release/puzzle-pack" "$SRC" "$ASSETS/puzzles.db" \
     --per-band "$PER_BAND" --min-popularity 80 --min-plays 200 --validate
fi
ls -la "$ASSETS"
echo "done"
