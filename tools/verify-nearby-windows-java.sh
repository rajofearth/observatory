#!/usr/bin/env bash
set -euo pipefail
: "${ZIG:?Pinned Zig 0.14.1}" "${ECJ_JAR:?Pinned ECJ 3.38.0 JAR}" "${JSON_JAR:?Pinned org.json JAR}"
cd "$(dirname "$0")/.."
tmp=$(mktemp -d); trap 'rm -rf "$tmp"' EXIT
sources=(RelayCrypto NearbyTrust NearbyPairBroker NearbyFileExchange NearbyChunkCache NearbySocket NearbyProgress NearbyOutboundMeter RelayRegistry RelayPairing RelayEndpoint RelayFileQueue RelayHttp RelayIncoming MediaBrowseProtocol UnifiedStats StatsExportProtocol SignedStats AudioJournalProtocol)
files=(); for s in "${sources[@]}"; do files+=("src/dev/observatory/probe/$s.java"); done
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d "$tmp" "${files[@]}" tests/dev/observatory/probe/NearbyInteropVector.java
# On Windows Java uses ';' as classpath separator. cygpath avoids accidental
# Git Bash argument rewriting of the classpath string.
java -cp "$(cygpath -w "$tmp");$(cygpath -w "$JSON_JAR")" dev.observatory.probe.NearbyInteropVector > "$tmp/vector.json"
r=windows/native-worker
"$ZIG" c++ -target x86_64-windows-gnu -DNTDDI_VERSION=0x0A000005 -std=c++17 -O1 -DOBSRELAY_TEST_FIXTURE -I"$r/include" "$r/test/nearby_java_cross.cpp" "$r/src/encoding.cpp" "$r/src/wire.cpp" "$r/src/crypto_win.cpp" -lbcrypt -lncrypt -lcrypt32 -o "$tmp/nearby-cross.exe"
"$tmp/nearby-cross.exe" "$tmp/vector.json"
