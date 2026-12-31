#!/usr/bin/env bash
# Builds the engine for Android and puts it where the app looks for it. Needs Rust and the Android NDK.
# With "x86_64" it is built for virtual devices on a computer instead of for phones.
set -euo pipefail
cd "$(dirname "$0")"
ndk="${ANDROID_NDK_LATEST_HOME:-${ANDROID_NDK_HOME:?The Android NDK is missing}}"
bin="$ndk/toolchains/llvm/prebuilt/linux-x86_64/bin"
arch="${1:-aarch64}"
target="$arch-linux-android"
abi=$([ "$arch" = aarch64 ] && echo arm64-v8a || echo "$arch")
low="${target//-/_}"
up="${low^^}"
rustup target add "$target"
export "CC_$low=$bin/${target}30-clang" "CXX_$low=$bin/${target}30-clang++" "AR_$low=$bin/llvm-ar"
export "CARGO_TARGET_${up}_LINKER=$bin/${target}30-clang"
# Phones with memory pages of 16 KB need it.
export "CARGO_TARGET_${up}_RUSTFLAGS=-C link-arg=-Wl,-z,max-page-size=16384"
cargo build --release --target "$target" -p foldo-bridge
out="../app/src/main/jniLibs/$abi"
mkdir -p "$out"
cp "target/$target/release/libfoldo.so" "$out/"
ls -la "$out"
