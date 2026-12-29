#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ZIG:?absolute path to verified Zig executable}"
mkdir -p build
export ZIG_GLOBAL_CACHE_DIR="$PWD/build/zig-global" ZIG_LOCAL_CACHE_DIR="$PWD/build/zig-local"
"$ZIG" c++ -target aarch64-windows-gnu -DNTDDI_VERSION=0x0A000005 -std=c++17 -O2 -Iinclude -Wall -Wextra src/encoding.cpp src/crypto_win.cpp src/wire.cpp src/client.cpp src/control.cpp src/stats_transport.cpp src/audio_journal.cpp src/media_range_win.cpp src/winhttp.cpp src/local_win.cpp src/worker_protocol.cpp src/worker_win.cpp -lbcrypt -lncrypt -lcrypt32 -lwinhttp -lshell32 -lole32 -luuid -o build/Observatory-Relay-Worker-arm64.exe
file build/Observatory-Relay-Worker-arm64.exe
sha256sum build/Observatory-Relay-Worker-arm64.exe
python test/inspect_pe.py build/Observatory-Relay-Worker-arm64.exe
