#!/bin/sh
# 编译 kantodo-sense 和 kantodo-wake 到 ../build/，需要 Android NDK
set -e
cd "$(dirname "$0")"
SDK=${ANDROID_HOME:-$HOME/Library/Android/sdk}
NDK=${ANDROID_NDK_HOME:-$(ls -d "$SDK"/ndk/* | sort -V | tail -n 1)}
BIN=$(ls -d "$NDK"/toolchains/llvm/prebuilt/*/bin | head -n 1)
mkdir -p ../build
"$BIN/aarch64-linux-android31-clang" -O2 -Wall -Wextra -Werror -fPIE -pie -o ../build/kantodo-sense sense.c -landroid -lm
"$BIN/aarch64-linux-android31-clang" -O2 -Wall -Wextra -Werror -fPIE -pie -o ../build/kantodo-wake wake.c
"$BIN/llvm-strip" ../build/kantodo-sense ../build/kantodo-wake
ls -l ../build/kantodo-sense ../build/kantodo-wake
