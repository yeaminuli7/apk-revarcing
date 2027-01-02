#!/usr/bin/env bash
# Build the tinytranslate (dkaraush/tinytranslate, Apache-2.0) translation engine
# for Android and wrap it in a JNI shared object.
#
#   scripts/build-tinytranslate-android.sh                 # default ABIs
#   ABIS="arm64-v8a x86_64" scripts/build-tinytranslate-android.sh
#
# Output: app/src/main/jniLibs/<abi>/libtinytranslate_jni.so (generated, git-ignored).
# Requires: rustup/cargo, an Android NDK (ANDROID_NDK_HOME, ANDROID_NDK_LATEST_HOME
# or the sdk's ndk/ folder). Nothing else — tinytranslate has no crate dependencies and
# the per-target std comes from rustup, so no NDK is needed for the Rust step.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REF="${TINYTRANSLATE_REF:-7a5531ca12c0712394664dd7dc9f94d888c9a6c5}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
WORK="${WORK:-$ROOT/.tinytranslate-build}"
API=23                     # minSdk of the app

say() { printf '\n\033[1m== %s\033[0m\n' "$*"; }

# --- NDK -------------------------------------------------------------------
NDK="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:-}}"
if [ -z "$NDK" ] || [ ! -d "$NDK" ]; then
  for candidate in "${ANDROID_HOME:-/usr/local/lib/android/sdk}/ndk/"* \
                   "${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}/ndk/"*; do
    [ -d "$candidate" ] && NDK="$candidate"
  done
fi
if [ -z "$NDK" ] || [ ! -d "$NDK" ]; then
  echo "error: Android NDK not found (set ANDROID_NDK_HOME)" >&2
  exit 1
fi
HOST_TAG=linux-x86_64
CLANG="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin/clang"
STRIP="$NDK/toolchains/llvm/prebuilt/$HOST_TAG/bin/llvm-strip"
say "NDK: $NDK"

# --- engine source ---------------------------------------------------------
if [ ! -f "$WORK/Cargo.toml" ]; then
  say "fetching tinytranslate @ $REF"
  rm -rf "$WORK"
  mkdir -p "$WORK"
  curl -fsSL "https://codeload.github.com/dkaraush/tinytranslate/tar.gz/$REF" -o /tmp/tinytranslate-src.tgz
  tar xzf /tmp/tinytranslate-src.tgz -C "$WORK" --strip-components=1
fi

abi_triple() {
  case "$1" in
    arm64-v8a)   echo "aarch64-linux-android" ;;
    armeabi-v7a) echo "armv7-linux-androideabi" ;;
    x86_64)      echo "x86_64-linux-android" ;;
    x86)         echo "i686-linux-android" ;;
    *) echo "" ;;
  esac
}

abi_clang_target() {
  case "$1" in
    arm64-v8a)   echo "aarch64-linux-android$API" ;;
    armeabi-v7a) echo "armv7a-linux-androideabi$API" ;;
    x86_64)      echo "x86_64-linux-android$API" ;;
    x86)         echo "i686-linux-android$API" ;;
    *) echo "" ;;
  esac
}

mkdir -p "$ROOT/app/src/main/jniLibs"

for ABI in $ABIS; do
  TRIPLE="$(abi_triple "$ABI")"
  TARGET="$(abi_clang_target "$ABI")"
  if [ -z "$TRIPLE" ] || [ -z "$TARGET" ]; then
    echo "skipping unknown ABI: $ABI" >&2
    continue
  fi

  say "rust: $ABI ($TRIPLE)"
  rustup target add "$TRIPLE" >/dev/null 2>&1 || true
  # The kernels use NEON on arm; rust's armv7 baseline (no NEON) cannot assemble
  # them, so 32-bit ARM is built with NEON turned on. A failure there is not
  # fatal: those devices simply keep the Google language packs.
  RUSTFLAGS_ABI=""
  if [ "$ABI" = "armeabi-v7a" ]; then
    RUSTFLAGS_ABI="-C target-feature=+neon,+vfp4"
  fi
  # The crate also declares a cdylib; building that for Android would make cargo
  # link a .so with the host `cc` (it fails on -llog/-lunwind). We only need the
  # static library, so ask rustc for exactly that.
  if ! ( cd "$WORK" && RUSTFLAGS="${RUSTFLAGS:-} $RUSTFLAGS_ABI" \
           cargo rustc --release --lib --target "$TRIPLE" --features c-api \
             --crate-type staticlib ); then
    echo "warning: no engine for $ABI (skipping; tinytranslate stays hidden there)" >&2
    continue
  fi

  LIB="$WORK/target/$TRIPLE/release/libtinytranslate.a"
  [ -f "$LIB" ] || { echo "error: $LIB missing" >&2; exit 1; }

  say "link: $ABI -> libtinytranslate_jni.so"
  OUT_DIR="$ROOT/app/src/main/jniLibs/$ABI"
  mkdir -p "$OUT_DIR"
  OUT="$OUT_DIR/libtinytranslate_jni.so"
  EXTRA=""
  if [ "$ABI" = "armeabi-v7a" ]; then
    EXTRA="-lunwind"
  fi
  "$CLANG" --target="$TARGET" -shared -fPIC -O2 -s \
    -I"$WORK/include" \
    -o "$OUT" \
    "$ROOT/app/src/main/cpp/tinytranslate_jni.c" \
    -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,--no-undefined \
    "$LIB" -llog -lm -ldl $EXTRA
  "$STRIP" --strip-unneeded "$OUT" || true
  ls -lh "$OUT"
done

say "done"
ls -lh "$ROOT/app/src/main/jniLibs/"*/libtinytranslate_jni.so
