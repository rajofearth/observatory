#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_SOURCE:?exact Android exporter checkout}" "${STATS_VECTOR:?synthetic Java signed v2 vector}" "${RELAY_FIXTURE:?exact synthetic localhost relay}" "${ECJ_JAR:?verified compiler}" "${JSON_JAR:?verified org.json}"
mkdir -p build/stats-java
base="$ANDROID_SOURCE/src/dev/observatory/probe"
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d build/stats-java "$base/"{RelayCrypto,NearbyTrust,NearbyFileExchange,NearbyChunkCache,NearbySocket,NearbyProgress,RelayRegistry,RelayPairing,RelayEndpoint,RelayFileQueue,RelayHttp,RelayIncoming,UnifiedStats,StatsExportProtocol,MediaBrowseProtocol}.java "$ANDROID_SOURCE/tests/dev/observatory/probe/RelayMobileTest.java" test/StatsJavaInterop.java
g++ -O1 -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/client.cpp src/control.cpp src/stats_transport.cpp test/stats_interop.cpp -lcrypto -lcurl -ldl -o build/stats-interop
run_gate() (
 root=$(mktemp -d)
 OBS_RELAY_FIXTURE_PORT=0 node "$RELAY_FIXTURE" >"$root/server.log" 2>&1 & pid=$!
 trap 'kill "$pid" 2>/dev/null || true; rm -rf "$root"' EXIT
 for i in $(seq 1 30); do [ -f "$root/server.log" ] && grep -q '"ready":true' "$root/server.log" && break; sleep .2; done
 port=$(python - "$root/server.log" <<'PYPORT'
import json,sys,re
x=json.loads(open(sys.argv[1]).readline());assert x['ready'] and x['synthetic']
print(re.fullmatch(r'http://127\.0\.0\.1:(\d+)',x['origin']).group(1))
PYPORT
)
 for phase in "$@"; do
  if [ "$phase" != local ]; then java -cp "build/stats-java:$JSON_JAR" dev.observatory.probe.StatsJavaInterop "$phase" "$port" "$root" fixtures/relay-vector-v1.json "$STATS_VECTOR"; fi
  build/stats-interop "$phase" "$port" "$root" fixtures/relay-vector-v1.json "$STATS_VECTOR"
 done
)
run_gate normal duplicate newer stale conflict
run_gate tamper
run_gate wrong-owner
run_gate wrong-kind
run_gate local
