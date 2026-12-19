#!/bin/bash
# Build the game engine (libmain.so) for Android with Phantasy Star Nova's defaults built in.
# Usage: build_android.sh <toolchain folder> <output folder>      (the toolchain: runtime/platform/android/setup-toolchain.sh)
set -euo pipefail
here=$(cd "$(dirname "$0")" && pwd)
toolchain=$(cd "$1" && pwd); mkdir -p "$2"; out=$(cd "$2" && pwd)
# the runtime's build expects a game beside it: an empty one, the real game is built on the player's device
mkdir -p "$out/empty" "$out/split"
[ -f "$out/empty/out.c" ] || cp "$here/empty_game/out.c" "$here/empty_game/out.h" "$out/empty/"
# RECOMP_SRGB: the game's colours are sRGB. RECOMP_GPU_READBACK_MAX: the face pictures are read back by the game.
# RECOMP_TARGET_SCALE: the eyes are drawn to a 128x64 picture that has to keep its own size.
export RECOMP_RUN_ENV="RECOMP_SRGB=1 RECOMP_GPU_READBACK_MAX=300000 RECOMP_TARGET_SCALE=128x64:0 RECOMP_FRAME_RATES=30,60,120"
export TARGET=android-arm64 ATIV_ANDROID_TOOLCHAIN="$toolchain" VITANATIVE_SPLIT_DIR="$out/split" JOBS="${JOBS:-$(getconf _NPROCESSORS_ONLN)}"
cd "$here/runtime" && python3 -B build.py "$out/empty/out" "$out/split/libmain.so"
