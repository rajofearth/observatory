#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ZIG:?Path to pinned Zig 0.14.0-dev.2456 binary}"
mkdir -p build
"$ZIG" c++ -target aarch64-windows-gnu -O2 -std=c++17 -municode -Wl,--subsystem,windows observatory.cpp native.rc -o build/Observatory-Native.exe -lgdiplus -lcomctl32 -lshell32 -luser32 -lgdi32 -ldwmapi -ldwrite -luxtheme -lbcrypt -lole32 -luuid
"$ZIG" cc -target aarch64-windows-gnu -O2 -municode reader/journal_reader.c reader/journal_codec.c -o build/obs-journal-read.exe -lcrypt32
"$ZIG" c++ -target aarch64-windows-gnu -O2 -std=c++17 -municode tests/windows_reader_qa.cpp -o build/obs-reader-qa.exe
"$ZIG" c++ -target aarch64-windows-gnu -O2 -std=c++17 tests/stats_test.cpp -o build/obs-stats-qa.exe
file build/*.exe
