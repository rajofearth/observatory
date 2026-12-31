#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_SOURCE:?exact Android dedicated receiver checkout}" "${RELAY_FIXTURE:?synthetic localhost relay}" "${ECJ_JAR:?verified compiler}" "${JSON_JAR:?verified org.json}"
mkdir -p build/stats-send-java
base="$ANDROID_SOURCE/src/dev/observatory/probe"
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d build/stats-send-java "$base/"{RelayCrypto,NearbyTrust,NearbyFileExchange,NearbyChunkCache,NearbySocket,NearbyProgress,RelayRegistry,RelayPairing,RelayEndpoint,RelayFileQueue,RelayHttp,RelayIncoming,UnifiedStats,StatsExportProtocol,MediaBrowseProtocol,SignedStats}.java "$ANDROID_SOURCE/tests/dev/observatory/probe/RelayMobileTest.java" test/StatsReceiveJavaInterop.java
g++ -O1 -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/client.cpp src/control.cpp src/stats_transport.cpp test/stats_send_interop.cpp -lcrypto -lcurl -ldl -o build/stats-send-interop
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
  build/stats-send-interop "$phase" "$port" "$root" fixtures/relay-vector-v1.json
  if [ "$phase" != scope ]; then java -cp "build/stats-send-java:$JSON_JAR" dev.observatory.probe.StatsReceiveJavaInterop "$phase" "$port" "$root" fixtures/relay-vector-v1.json; fi
  case "$phase" in off|on|stale) build/stats-send-interop poll "$port" "$root" fixtures/relay-vector-v1.json;; esac
 done
)
run_gate off on stale conflict
run_gate bad
run_gate scope
