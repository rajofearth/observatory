#!/usr/bin/env bash
# Reproducible non-phone checks. No API calls or live data.
set -euo pipefail
: "${ANDROID_JAR:?API 30 SDK android.jar}"
: "${ECJ_JAR:?ECJ 3.38.0 jar}"
: "${JSON_JAR:?org.json:json Java runtime jar for host projection test}"
cd "$(dirname "$0")/.."
temp="$(mktemp -d)"
trap 'rm -rf "$temp"' EXIT
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$ANDROID_JAR" -d "$temp/android" $(find src -name '*.java')
echo "API 30 source compilation passed."
base=src/dev/observatory/probe
sources=(BackupFormat BatteryAccessPolicy JournalCipher JournalPolicy RelayCrypto NearbyAutoReceive NearbyResolveQueue NearbyTrust NearbyPairBroker NearbyFileExchange NearbyChunkCache NearbySocket NearbyProgress NearbyOutboundMeter RelayRegistry RelayPairing RelayEndpoint RelayFileQueue RelayHttp RelayIncoming MediaBrowseProtocol UnifiedStats StatsExportProtocol SignedStats AudioJournalProtocol AudioAutoGrant BatchPolicy CaptureEpoch CaptureWindows HourBuckets IntervalMath OfflineMapData MapTiles MapTileCachePolicy MapTileHttp RouteViewport OutboxRecovery ReportProjection StepDelta SyncRetryPolicy UpdatePolicy)
files=()
for f in "${sources[@]}"; do files+=("$base/$f.java"); done
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d "$temp/host" "${files[@]}" tests/dev/observatory/probe/*Test.java
for f in tests/dev/observatory/probe/*Test.java; do
    java -ea -cp "$temp/host:$JSON_JAR" "dev.observatory.probe.$(basename "$f" .java)"
done
node --test backend/lib/common.test.js backend/lib/signal-relay.test.js backend/relay/relay.test.js
(cd agent-bridge && npm test)
python3 tests/host/frame_stats_test.py
python3 tests/host/bounded_report.py
echo "Host checks passed. Not a hardware, device UI, or background reliability benchmark."
