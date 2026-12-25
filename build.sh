#!/usr/bin/env bash
set -euo pipefail
: "${ANDROID_JAR:?set ANDROID_JAR to Android SDK platform 30 android.jar}"
: "${BUILD_TOOLS:?set BUILD_TOOLS to Android SDK build-tools directory}"
: "${ECJ_JAR:?set ECJ_JAR to Eclipse compiler jar (3.38.0)}"
: "${SIGNING_KEY:?set SIGNING_KEY to an existing private Android signing keystore outside the source archive}"
: "${SIGNING_ALIAS:?set SIGNING_ALIAS}"
# Keystore credentials are supplied by apksigner from env variables, not checked into source.
: "${KS_PASS:?provide keystore password via local environment variable}"
cd "$(dirname "$0")"
mkdir -p build/classes build/dex build/res
rm -rf build/classes build/dex build/res; mkdir -p build/classes build/dex build/res
java -jar "$ECJ_JAR" -source 8 -target 8 -classpath "$ANDROID_JAR" -d build/classes $(find src -name '*.java')
rm -f build/classes.jar
(cd build/classes && zip -q -r ../classes.jar .)
"$BUILD_TOOLS/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/dex build/classes.jar
"$BUILD_TOOLS/aapt2" compile --dir res -o build/res/resources.zip
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml -o build/unsigned.apk build/res/resources.zip
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$BUILD_TOOLS/apksigner" sign --ks "$SIGNING_KEY" --ks-key-alias "$SIGNING_ALIAS" --ks-pass env:KS_PASS --out build/Device-Probe-v0.1.0.apk build/aligned.apk
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs build/Device-Probe-v0.1.0.apk
"$BUILD_TOOLS/zipalign" -c 4 build/Device-Probe-v0.1.0.apk
