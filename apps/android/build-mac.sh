#!/usr/bin/env bash
# The Rust core and its Kotlin bindings, built on a Mac with the NDK's own clang (Google ships
# it for darwin). build-jni-libs.sh is the Linux way. arm64 only: a Pixel, and the emulator on
# an Apple Silicon Mac.
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; REPO="$(cd "$HERE/../.." && pwd)"
export PATH="/opt/homebrew/opt/rustup/bin:/opt/homebrew/bin:$PATH"
NDK="$(ls -d "$HOME"/Library/Android/sdk/ndk/* | sort -V | tail -1)"
BIN="$NDK/toolchains/llvm/prebuilt/darwin-x86_64/bin"
T=aarch64-linux-android
export CC_aarch64_linux_android="$BIN/$T"28-clang AR_aarch64_linux_android="$BIN/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$BIN/$T"28-clang
# 16 KB pages: what Android 15 and later may run with.
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384 --remap-path-prefix=$HOME=/build"
cd "$REPO"
cargo build -q -p oura-core --lib --release --target "$T"
mkdir -p "$HERE/app/src/main/jniLibs/arm64-v8a"
cp "target/$T/release/liboura_core.so" "$HERE/app/src/main/jniLibs/arm64-v8a/"
# The bindings are read out of a host build that still has its symbols.
CARGO_PROFILE_RELEASE_STRIP=none cargo build -q -p oura-core --release
./target/release/uniffi-bindgen generate --library --language kotlin --no-format \
    --out-dir "$HERE/generated" target/release/liboura_core.dylib
ls -l "$HERE/app/src/main/jniLibs/arm64-v8a/liboura_core.so"
