#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
: "${ZIG:?Path to verified Zig 0.14.1}"
arch=${1:-aarch64}; case "$arch" in aarch64|x86_64) ;; *) exit 2;; esac
out=${2:?Directory containing exact compiled Observatory-Nearby.exe}; [[ -f "$out/Observatory-Nearby.exe" ]]
sha=$(sha256sum "$out/Observatory-Nearby.exe" | cut -d' ' -f1); tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
printf '#define OBSERVATORY_NEARBY_SHA256 "%s"\n' "$sha" > "$tmp/nearby-pin.h"
"$ZIG" c++ -target "$arch-windows-gnu" -O1 -std=c++17 -municode -Wl,--subsystem,windows -DOBSERVATORY_NEARBY_CANDIDATE -include "$tmp/nearby-pin.h" observatory.cpp native.rc -o "$out/Observatory-Native.exe" -lgdiplus -lcomctl32 -lshell32 -luser32 -lgdi32 -ldwmapi -ldwrite -luxtheme -lbcrypt -lole32 -luuid
if command -v file >/dev/null; then file "$out/Observatory-Native.exe"; fi
sha256sum "$out/Observatory-Native.exe"
