#!/usr/bin/env bash
set -euo pipefail
: "${ECJ_JAR:?ECJ compiler}"
: "${JSON_JAR:?org.json runtime}"
cd "$(dirname "$0")/.."
RELAY_PROTOTYPE="${RELAY_PROTOTYPE:-$PWD/relay-prototype}"
tmp="$(mktemp -d)";pid=""
cleanup(){ if [[ -n "$pid" ]];then kill "$pid" 2>/dev/null || true;wait "$pid" 2>/dev/null || true;fi;rm -rf "$tmp"; };trap cleanup EXIT
OBS_RELAY_FIXTURE_PORT=0 node "$RELAY_PROTOTYPE/fixtures/local-server.mjs" > "$tmp/server.log" 2>&1 & pid=$!
for _ in $(seq 1 80);do grep -q '"ready":true' "$tmp/server.log" && break;kill -0 "$pid" || { cat "$tmp/server.log";exit 1; };sleep .25;done
port=$(python3 - "$tmp/server.log" <<'PY'
import json,sys
from urllib.parse import urlparse
for line in open(sys.argv[1]):
 try:
  d=json.loads(line)
  if d.get('ready') is True and d.get('synthetic') is True:
   u=urlparse(d['origin'])
   if u.hostname=='127.0.0.1' and u.scheme=='http': print(u.port);break
 except (ValueError,KeyError): pass
else: raise SystemExit('No synthetic loopback server')
PY
)
base=src/dev/observatory/probe
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -cp "$JSON_JAR" -d "$tmp/classes" "$base/"{RelayCrypto,NearbyTrust,NearbyFileExchange,NearbyChunkCache,NearbySocket,NearbyProgress,RelayRegistry,RelayPairing,RelayEndpoint,RelayFileQueue,RelayHttp,RelayIncoming,MediaBrowseProtocol,UnifiedStats,StatsExportProtocol,SignedStats,AudioJournalProtocol}.java tests/dev/observatory/probe/{RelayMobileTest,RelayHttpIntegration,MediaBrowseHttpIntegration}.java
java -ea -cp "$tmp/classes:$JSON_JAR" dev.observatory.probe.RelayHttpIntegration "$port"
java -ea -cp "$tmp/classes:$JSON_JAR" dev.observatory.probe.MediaBrowseHttpIntegration "$port"
