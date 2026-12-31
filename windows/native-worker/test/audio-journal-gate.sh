#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ANDROID_SOURCE:?exact Android audio journal checkout}" "${JOURNAL_VECTOR:?actual Java synthetic AAC vector}" "${SYNTHETIC_M4A:?exact synthetic silence used in vector}" "${RELAY_FIXTURE:?exact localhost test server}" "${ECJ_JAR:?verified compiler}" "${JSON_JAR:?verified org.json}"
mkdir -p build/audio-java
base="$ANDROID_SOURCE/src/dev/observatory/probe"
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d build/audio-java "$base/"{RelayCrypto,NearbyTrust,NearbyFileExchange,NearbyChunkCache,NearbySocket,NearbyProgress,RelayRegistry,RelayPairing,RelayEndpoint,RelayFileQueue,RelayHttp,RelayIncoming,UnifiedStats,StatsExportProtocol,MediaBrowseProtocol,SignedStats,AudioJournalProtocol,JournalCipher}.java "$ANDROID_SOURCE/tests/dev/observatory/probe/RelayMobileTest.java" test/AudioJournalJavaInterop.java
g++ -O1 -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/client.cpp src/control.cpp src/stats_transport.cpp src/audio_journal.cpp src/worker_protocol.cpp test/audio_journal_interop.cpp -lcrypto -lcurl -ldl -o build/audio-journal-interop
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
  case "$phase" in malicious-*|revoke) :;; *) java -cp "build/audio-java:$JSON_JAR" dev.observatory.probe.AudioJournalJavaInterop "$phase" "$port" "$root" fixtures/relay-vector-v1.json "$JOURNAL_VECTOR" "$SYNTHETIC_M4A";; esac
  build/audio-journal-interop "$phase" "$port" "$root" fixtures/relay-vector-v1.json "$JOURNAL_VECTOR" "$SYNTHETIC_M4A"
 done
)
run_gate late early duplicate revoke conflict
run_gate late early overlap
run_gate container
for phase in malicious-recipient malicious-day malicious-sig malicious-hash malicious-kind; do run_gate "$phase"; done
