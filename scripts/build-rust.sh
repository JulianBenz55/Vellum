#!/usr/bin/env bash
# Builds rust/vellumfetch into app/src/main/jniLibs. Needs rustup and an Android NDK.
set -euo pipefail
cd "$(dirname "$0")/../rust/vellumfetch"

export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:?Android NDK not found}}"
# 16 KB page size, required by Google Play.
export RUSTFLAGS="-C link-arg=-Wl,-z,max-page-size=16384"

rustup target add aarch64-linux-android armv7-linux-androideabi
command -v cargo-ndk >/dev/null || cargo install cargo-ndk --version 3.5.4 --locked
cargo ndk -t arm64-v8a -t armeabi-v7a --platform 26 -o ../../app/src/main/jniLibs build --release
