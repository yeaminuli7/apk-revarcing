#!/usr/bin/env bash
# Build the tinyasr (dkaraush/tinyasr, Apache-2.0) speech-recognition engine for
# Android and wrap it in a JNI shared object.
#
#   scripts/build-tinyasr-android.sh                 # default ABIs
#   ABIS="arm64-v8a x86_64" scripts/build-tinyasr-android.sh
#
# Output: app/src/main/jniLibs/<abi>/libtinyasr_jni.so (generated, git-ignored).
# Requires: rustup/cargo, an Android NDK (ANDROID_NDK_HOME, ANDROID_NDK_LATEST_HOME
# or the sdk's ndk/ folder). Nothing else — tinyasr has no crate dependencies and
# the per-target std comes from rustup, so no NDK is needed for the Rust step.
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REF="${TINYASR_REF:-82df8aaa266baacd80f54f80459028dd24e55b31}"
ABIS="${ABIS:-arm64-v8a armeabi-v7a x86_64}"
WORK="${WORK:-$ROOT/.tinyasr-build}"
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
  say "fetching tinyasr @ $REF"
  rm -rf "$WORK"
  mkdir -p "$WORK"
  curl -fsSL "https://codeload.github.com/dkaraush/tinyasr/tar.gz/$REF" -o /tmp/tinyasr-src.tgz
  tar xzf /tmp/tinyasr-src.tgz -C "$WORK" --strip-components=1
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
  ( cd "$WORK" && cargo build --release --target "$TRIPLE" --features c-api )

  LIB="$WORK/target/$TRIPLE/release/libtinyasr.a"
  [ -f "$LIB" ] || { echo "error: $LIB missing" >&2; exit 1; }

  say "link: $ABI -> libtinyasr_jni.so"
  OUT_DIR="$ROOT/app/src/main/jniLibs/$ABI"
  mkdir -p "$OUT_DIR"
  OUT="$OUT_DIR/libtinyasr_jni.so"
  EXTRA=""
  if [ "$ABI" = "armeabi-v7a" ]; then
    EXTRA="-lunwind"
  fi
  "$CLANG" --target="$TARGET" -shared -fPIC -O2 -s \
    -I"$WORK/include" \
    -o "$OUT" \
    "$ROOT/app/src/main/cpp/tinyasr_jni.c" \
    -Wl,--exclude-libs,ALL -Wl,--gc-sections -Wl,--no-undefined \
    "$LIB" -llog -lm -ldl $EXTRA
  "$STRIP" --strip-unneeded "$OUT" || true
  ls -lh "$OUT"
done

say "done"
ls -lh "$ROOT/app/src/main/jniLibs/"*/libtinyasr_jni.so
