#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${OBS_NATIVE_RELAY_ROOT:?path to exact native relay source for host-only OpenSSL adapter}"
T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
ffmpeg -hide_banner -loglevel error -y -f lavfi -i testsrc2=size=640x360:rate=24 -t 3 -an -c:v libx264 -preset veryfast -crf 15 -movflags +faststart "$T/synthetic.mp4"
R="$OBS_NATIVE_RELAY_ROOT"
"${CXX:-g++}" -std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -I"$R/include" tests/media_playback_cache_test.cpp "$R/src/encoding.cpp" "$R/src/crypto_openssl_test.cpp" -lcrypto -o "$T/cache"
"$T/cache" "$T/synthetic.mp4" | tee "$T/reassembled.mp4" | ffmpeg -hide_banner -loglevel error -i pipe:0 -f null -
cmp "$T/synthetic.mp4" "$T/reassembled.mp4"
ffprobe -v error -select_streams v:0 -show_entries stream=codec_name,nb_frames,width,height -of json "$T/reassembled.mp4"
