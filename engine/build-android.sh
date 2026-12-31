#!/usr/bin/env bash
# Builds the engine for Android and puts it where the app looks for it. Needs Rust and the Android NDK.
set -euo pipefail
cd "$(dirname "$0")"
ndk="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:?The Android NDK is missing}}"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
rustup target add aarch64-linux-android
export CC_aarch64_linux_android="$bin/aarch64-linux-android30-clang"
export CXX_aarch64_linux_android="$bin/aarch64-linux-android30-clang++"
export AR_aarch64_linux_android="$bin/llvm-ar"
export CARGO_TARGET_AARCH64_LINUX_ANDROID_LINKER="$CC_aarch64_linux_android"
# Phones with memory pages of 16 KB need it.
export CARGO_TARGET_AARCH64_LINUX_ANDROID_RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"
cargo build --release --target aarch64-linux-android -p foldo-bridge
out=../app/src/main/jniLibs/arm64-v8a
mkdir -p "$out"
cp target/aarch64-linux-android/release/libfoldo.so "$out/"
ls -la "$out"
