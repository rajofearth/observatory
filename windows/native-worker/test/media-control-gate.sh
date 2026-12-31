#!/usr/bin/env bash
# Synthetic-only C++/Java HTTP exchange. Dependencies are test-only.
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_SOURCE:?path to exact Android f300ba9 checkout}"
: "${RELAY_FIXTURE:?path to exact unified transport fixtures/local-server.mjs}"
: "${ECJ_JAR:?path to verified ECJ 3.39.0}"
: "${JSON_JAR:?path to verified org.json 20240303}"
mkdir -p build/control-java
base="$ANDROID_SOURCE/src/dev/observatory/probe"
g++ -O1 -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/client.cpp src/control.cpp test/control_interop.cpp -lcrypto -lcurl -o build/control-interop
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d build/control-java "$base/"{RelayCrypto,NearbyTrust,NearbyFileExchange,NearbyChunkCache,NearbySocket,NearbyProgress,RelayRegistry,RelayPairing,RelayEndpoint,RelayFileQueue,RelayHttp,RelayIncoming,MediaBrowseProtocol,UnifiedStats}.java "$ANDROID_SOURCE/tests/dev/observatory/probe/RelayMobileTest.java" test/MediaControlInterop.java
g++ -O1 -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/client.cpp src/control.cpp test/download_interop.cpp -lcrypto -lcurl -o build/download-interop
run_gate() (
 root=$(mktemp -d)
 OBS_RELAY_FIXTURE_PORT=0 node "$RELAY_FIXTURE" >"$root/server.log" 2>&1 & pid=$!
 trap 'kill "$pid" 2>/dev/null || true; rm -rf "$root"' EXIT
 for i in $(seq 1 30); do grep -q '"ready":true' "$root/server.log" && break; sleep .2; done
 port=$(python - "$root/server.log" <<'PYPORT'
import json,sys,re
x=json.loads(open(sys.argv[1]).readline());assert x['ready'] and x['synthetic']
print(re.fullmatch(r'http://127\.0\.0\.1:(\d+)',x['origin']).group(1))
PYPORT
)
 native="$1"; shift
 for stage in "$@"; do
  java_stage=$stage; native_stage=$stage
  [ "$stage" != grant ] || native_stage=grant-request
  case "$stage" in range*) java_stage=range;; revoke-partial) java_stage=revoke;; esac
  java -cp "build/control-java:$JSON_JAR" dev.observatory.probe.MediaControlInterop "$java_stage" "$port" "$root" fixtures/relay-vector-v1.json
  "$native" "$native_stage" "$port" "$root" fixtures/relay-vector-v1.json
 done
)
run_gate build/control-interop grant response tamper
run_gate build/download-interop grant response range1 range2 range3 revoke
run_gate build/download-interop grant response range1 revoke-partial
