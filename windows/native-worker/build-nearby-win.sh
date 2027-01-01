#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ZIG:?Absolute path to verified Zig 0.14.1}"
case "$("$ZIG" version)" in 0.14.1) ;; *) echo 'Wrong Zig version' >&2; exit 2;; esac
arch=${1:-aarch64}; case "$arch" in aarch64|x86_64) ;; *) exit 2;; esac
out="${2:-build/nearby-$arch}"; mkdir -p "$out"
flags=(-target "$arch-windows-gnu" -DNTDDI_VERSION=0x0A000005 -std=c++17 -O1 -Iinclude)
common=(src/encoding.cpp src/wire.cpp src/crypto_win.cpp src/client.cpp src/control.cpp src/stats_transport.cpp src/audio_journal.cpp src/media_range_win.cpp src/winhttp.cpp src/local_win.cpp src/worker_protocol.cpp src/nearby_lan_win.cpp src/nearby_socket_win.cpp)
libs=(-lbcrypt -lncrypt -lcrypt32 -lwinhttp -lshell32 -lole32 -luuid -ldnsapi -liphlpapi -lws2_32)
"$ZIG" c++ "${flags[@]}" "${common[@]}" src/nearby_window_win.cpp -municode -Wl,--subsystem,windows "${libs[@]}" -luser32 -lgdi32 -lcomctl32 -o "$out/Observatory-Nearby.exe"
"$ZIG" c++ "${flags[@]}" "${common[@]}" src/nearby_agent_win.cpp src/nearby_agent_host_win.cpp src/nearby_tailnet_win.cpp -municode -Wl,--subsystem,windows "${libs[@]}" -luser32 -ladvapi32 -o "$out/Observatory-Nearby-Agent.exe"
"$ZIG" c++ "${flags[@]}" -DOBS_NEARBY_TEST_FIXTURE "${common[@]}" test/nearby_storage_win_test.cpp "${libs[@]}" -o "$out/Observatory-Nearby-QA.exe"
if command -v file >/dev/null; then file "$out"/*.exe; fi
sha256sum "$out"/*.exe
