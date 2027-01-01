#!/usr/bin/env bash
# Tests blood/vfblood and builds it for arm64 Android into app/src/main/jniLibs.
# Needs the `blood` command (Linux) and an Android NDK.
set -euo pipefail
cd "$(dirname "$0")/../blood/vfblood"
export ANDROID_NDK_HOME="${ANDROID_NDK_HOME:-${ANDROID_NDK_LATEST_HOME:?Android NDK not found}}"
blood test
mkdir -p ../../app/src/main/jniLibs/arm64-v8a
blood build vfblood --target android-arm64 --emit cdylib -o ../../app/src/main/jniLibs/arm64-v8a/libvfblood.so
