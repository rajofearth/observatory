#!/usr/bin/env bash
set -euo pipefail
: "${ECJ_JAR:?Pinned ECJ JAR}"
cd "$(dirname "$0")/.."
tmp=$(mktemp -d);trap 'rm -rf "$tmp"' EXIT
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -d "$tmp" src/dev/observatory/probe/NearbyResolveQueue.java tests/dev/observatory/probe/NearbyResolveQueueTest.java
java -cp "$tmp" dev.observatory.probe.NearbyResolveQueueTest
g++ -std=c++17 -Iwindows/native-worker/include windows/native-worker/test/nearby_dns_name_test.cpp -o "$tmp/nearby-dns-name"
"$tmp/nearby-dns-name"
echo 'Windows DNS-SD hostname validation passed (host logic only)'
