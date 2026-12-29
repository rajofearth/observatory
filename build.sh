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
# Optional origin: intentionally disabled if absent. Never put credentials here.
sync_origin="${OBSERVATORY_SYNC_ORIGIN:-}"
if [[ -n "$sync_origin" && ! "$sync_origin" =~ ^https://[A-Za-z0-9]([A-Za-z0-9.-]*[A-Za-z0-9])?\.[A-Za-z]{2,}$ ]]; then
    echo 'OBSERVATORY_SYNC_ORIGIN must be one HTTPS DNS origin without a port, path, query or credentials.' >&2
    exit 2
fi
mkdir -p build
rm -rf build/classes build/dex build/res build/source
mkdir -p build/classes build/dex build/res build/source
cp -R src/. build/source/
# Fork-safe default: no contact with the upstream public release service.
update_host="${OBSERVATORY_UPDATE_HOST:-}"
if [[ -n "$update_host" && ! "$update_host" =~ ^([A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?\.)+[A-Za-z0-9]([A-Za-z0-9-]*[A-Za-z0-9])?$ ]]; then
    echo 'OBSERVATORY_UPDATE_HOST must be a DNS hostname (no scheme, path, port or credentials).' >&2
    exit 2
fi
update_file=build/source/dev/observatory/probe/UpdatePolicy.java
sed "s|static final String HOST=\"observatory-updates.vercel.app\";|static final String HOST=\"$update_host\";|" "$update_file" > "$update_file.tmp"
mv "$update_file.tmp" "$update_file"
if [[ -n "$sync_origin" ]]; then
    sync_file=build/source/dev/observatory/probe/Sync.java
    sed "s|static final String BASE=\"\";|static final String BASE=\"$sync_origin/api/\";|" "$sync_file" > "$sync_file.tmp"
    mv "$sync_file.tmp" "$sync_file"
fi
java -jar "$ECJ_JAR" -source 8 -target 8 -classpath "$ANDROID_JAR" -d build/classes $(find build/source -name '*.java')
rm -f build/classes.jar
(cd build/classes && zip -q -r ../classes.jar .)
"$BUILD_TOOLS/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/dex build/classes.jar
"$BUILD_TOOLS/aapt2" compile --dir res -o build/res/resources.zip
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml -o build/unsigned.apk build/res/resources.zip
(cd build/dex && zip -q -j ../unsigned.apk classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 build/unsigned.apk build/aligned.apk
"$BUILD_TOOLS/apksigner" sign --ks "$SIGNING_KEY" --ks-key-alias "$SIGNING_ALIAS" --ks-pass env:KS_PASS --out build/Observatory-v0.5.1.apk build/aligned.apk
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs build/Observatory-v0.5.1.apk
"$BUILD_TOOLS/zipalign" -c 4 build/Observatory-v0.5.1.apk
