#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ZIG:?Absolute path to verified Zig 0.14.1}"
case "$("$ZIG" version)" in 0.14.1) ;; *) echo 'Wrong Zig version' >&2; exit 2;; esac
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
r=windows/native-worker
for arch in aarch64 x86_64; do
  "$ZIG" c++ -target "${arch}-windows-gnu" -DNTDDI_VERSION=0x0A000005 -std=c++17 -O1 -I"$r/include" "$r/test/nearby_win_compile.cpp" "$r/src/nearby_lan_win.cpp" "$r/src/nearby_socket_win.cpp" "$r/src/encoding.cpp" "$r/src/wire.cpp" -ldnsapi -liphlpapi -lws2_32 -o "$tmp/nearby-$arch.exe"
  file "$tmp/nearby-$arch.exe"
done
printf 'Windows cross-link only; no Windows runtime, WLAN, or GUI test.\n'
