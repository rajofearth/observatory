#!/usr/bin/env bash
set -euo pipefail
: "${ECJ_JAR:?Pinned ECJ JAR}" "${JSON_JAR:?Pinned JSON JAR}"
cd "$(dirname "$0")/.."
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
sources=(RelayCrypto NearbyTrust NearbyPairBroker NearbyFileExchange NearbyChunkCache NearbySocket NearbyProgress NearbyOutboundMeter RelayRegistry RelayPairing RelayEndpoint RelayFileQueue RelayHttp RelayIncoming MediaBrowseProtocol UnifiedStats StatsExportProtocol SignedStats AudioJournalProtocol)
files=();for s in "${sources[@]}";do files+=("src/dev/observatory/probe/$s.java");done
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d "$temp" "${files[@]}" tests/dev/observatory/probe/NearbyInteropVector.java
java -cp "$temp:$JSON_JAR" dev.observatory.probe.NearbyInteropVector > "$temp/vector.json"
r=windows/native-worker
g++ -std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -I"$r/include" "$r/test/nearby_java_cross.cpp" "$r/src/encoding.cpp" "$r/src/wire.cpp" "$r/src/crypto_openssl_test.cpp" -lcrypto -o "$temp/nearby-cross"
"$temp/nearby-cross" "$temp/vector.json"

for test in nearby_frame_test nearby_engine_test nearby_meter_test; do
  g++ -std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -I"$r/include" "$r/test/$test.cpp" "$r/src/encoding.cpp" "$r/src/wire.cpp" "$r/src/crypto_openssl_test.cpp" -lcrypto -o "$temp/$test"
  "$temp/$test"
done

# Pure UI-state gate: no Windows hardware, file transfers or network required.
g++ -std=c++17 -O2 -Wall -Wextra -Werror -I"$r/include" "$r/test/nearby_presentation_test.cpp" -o "$temp/nearby-presentation"
"$temp/nearby-presentation"
