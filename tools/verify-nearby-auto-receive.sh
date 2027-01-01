#!/usr/bin/env bash
set -euo pipefail
: "${ECJ_JAR:?Pinned ECJ JAR}" "${JSON_JAR:?Pinned JSON JAR}"
cd "$(dirname "$0")/.."
temp="$(mktemp -d)"; trap 'rm -rf "$temp"' EXIT
sources=(RelayCrypto NearbyAutoReceive NearbyResolveQueue NearbyTrust NearbyPairBroker NearbyFileExchange NearbyChunkCache NearbySocket NearbyProgress NearbyOutboundMeter RelayRegistry RelayPairing RelayEndpoint RelayFileQueue RelayHttp RelayIncoming MediaBrowseProtocol UnifiedStats StatsExportProtocol SignedStats AudioJournalProtocol)
files=();for s in "${sources[@]}";do files+=("src/dev/observatory/probe/$s.java");done
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d "$temp" "${files[@]}" tests/dev/observatory/probe/NearbyAutoReceiveTest.java
java -cp "$temp:$JSON_JAR" dev.observatory.probe.NearbyAutoReceiveTest
