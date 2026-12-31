#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
: "${ECJ_JAR:?Eclipse compiler jar}" "${JSON_RUNTIME:?host org.json jar or compatible Android-all jar}" "${ANDROID_JAR:?Android API30 SDK jar}" "${BUILD_TOOLS:?Android build tools directory}"
mkdir -p build/map-host build/map-api30 build/map-res
java -jar "$ECJ_JAR" -source 8 -target 8 -warn:none -cp "$JSON_RUNTIME" -d build/map-host src/dev/observatory/probe/{MapTiles,MapTileCachePolicy,MapTileHttp,OfflineMapData,RouteViewport}.java tests/dev/observatory/probe/{AutomaticMapTest,OfflineMapDataTest,RouteViewportTest}.java
java -cp "build/map-host:$JSON_RUNTIME" dev.observatory.probe.AutomaticMapTest
java -cp "build/map-host:$JSON_RUNTIME" dev.observatory.probe.RouteViewportTest
java -cp "build/map-host:$JSON_RUNTIME" dev.observatory.probe.OfflineMapDataTest
java -jar "$ECJ_JAR" -source 8 -target 8 -warn:none -classpath "$ANDROID_JAR" -d build/map-api30 $(find src -name '*.java')
"$BUILD_TOOLS/aapt2" compile --dir res -o build/map-res/resources.zip
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml -o build/map-res/resource-only.apk build/map-res/resources.zip
test "$(unzip -p build/map-res/resource-only.apk res/raw/sambhajinagar_map.gz | sha256sum | cut -d' ' -f1)" = 46e299d5f3398af47a461f83ad53bc42918c11bafbb977517630f301d7253fd1
echo 'PASS API30 Java source and exact embedded city AAPT2 resource bytes'
