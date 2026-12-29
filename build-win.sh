#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ZIG:?set absolute path to isolated Zig executable}"
mkdir -p build/native-obj
export ZIG_GLOBAL_CACHE_DIR="$PWD/build/zig-global" ZIG_LOCAL_CACHE_DIR="$PWD/build/zig-local"
flags=(-target aarch64-windows-gnu -DNTDDI_VERSION=0x0A000005 -std=c++17 -O2 -Iinclude -Wall -Wextra)
sources=(encoding crypto_win wire client winhttp local_win)
for n in "${sources[@]}";do "$ZIG" c++ "${flags[@]}" -c "src/$n.cpp" -o "build/native-obj/$n.obj";done
"$ZIG" ar rcs build/ObservatoryRelay-arm64.lib build/native-obj/*.obj
"$ZIG" c++ "${flags[@]}" -DOBSRELAY_TEST_FIXTURE src/encoding.cpp src/crypto_win.cpp src/wire.cpp test/wire_test.cpp -lbcrypt -lncrypt -lcrypt32 -o build/Observatory-Relay-Native-WireQA-arm64.exe
"$ZIG" c++ "${flags[@]}" -DOBSRELAY_TEST_FIXTURE src/encoding.cpp src/crypto_win.cpp src/wire.cpp src/client.cpp src/local_win.cpp test/winhttp_loopback_fixture.cpp test/windows_loopback.cpp -lbcrypt -lncrypt -lcrypt32 -lwinhttp -o build/Observatory-Relay-Native-LoopbackQA-arm64.exe
file build/Observatory-Relay-Native-WireQA-arm64.exe build/Observatory-Relay-Native-LoopbackQA-arm64.exe build/native-obj/*.obj
sha256sum build/ObservatoryRelay-arm64.lib build/Observatory-Relay-Native-WireQA-arm64.exe build/Observatory-Relay-Native-LoopbackQA-arm64.exe
