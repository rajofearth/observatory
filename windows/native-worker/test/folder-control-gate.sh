#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_SOURCE:?exact folder fa70ceb source checkout}" "${RELAY_FIXTURE:?exact synthetic relay fixture local-server.mjs}" "${ECJ_JAR:?verified ECJ3.39}" "${JSON_JAR:?verified org.json20240303}"
mkdir -p build/folder-java
base="$ANDROID_SOURCE/src/dev/observatory/probe"
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d build/folder-java "$base/"{RelayCrypto,NearbyTrust,NearbyFileExchange,NearbyChunkCache,NearbySocket,NearbyProgress,RelayRegistry,RelayPairing,RelayEndpoint,RelayFileQueue,RelayHttp,RelayIncoming,MediaBrowseProtocol,UnifiedStats}.java "$ANDROID_SOURCE/tests/dev/observatory/probe/RelayMobileTest.java" test/MediaFolderInterop.java
g++ -O1 -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/client.cpp src/control.cpp test/folder_interop.cpp -lcrypto -lcurl -o build/folder-interop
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
for phase in grant root child grand back revoke; do
 java_phase=page; [ "$phase" != grant ] || java_phase=grant; [ "$phase" != revoke ] || java_phase=revoke
 java -cp "build/folder-java:$JSON_JAR" dev.observatory.probe.MediaFolderInterop "$java_phase" "$port" "$root" fixtures/relay-vector-v1.json
 build/folder-interop "$phase" "$port" "$root" fixtures/relay-vector-v1.json
done
