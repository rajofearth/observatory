#!/usr/bin/env bash
# Separate synthetic QA branch. No release signer, credentials, network origin or device access.
set -euo pipefail
: "${ANDROID_JAR:?Verified official Android 30 android.jar}"
: "${BUILD_TOOLS:?Verified official Android build tools 35}"
: "${ECJ_JAR:?Verified ECJ 3.38.0 jar}"
cd "$(dirname "$0")/.."
grep -q 'package="dev.observatory.probe.unified.physicalqa"' AndroidManifest.xml || { echo 'Refusing to build anything except physical QA package'; exit 2; }
test -f assets/relay-v1-synthetic.json
grep -q 'SYNTHETIC TEST KEYS ONLY' assets/relay-v1-synthetic.json
mkdir -p build
# Only remove our generated outputs inside this branch's checkout.
rm -rf build/qa-classes build/qa-dex build/qa-res
mkdir -p build/qa-classes build/qa-dex build/qa-res
java -jar "$ECJ_JAR" -warn:none -source 8 -target 8 -classpath "$ANDROID_JAR" -d build/qa-classes $(find src -name '*.java')
rm -f build/qa-classes.jar
(cd build/qa-classes && zip -q -r ../qa-classes.jar .)
"$BUILD_TOOLS/d8" --min-api 29 --lib "$ANDROID_JAR" --output build/qa-dex build/qa-classes.jar
"$BUILD_TOOLS/aapt2" compile --dir res -o build/qa-res/resources.zip
"$BUILD_TOOLS/aapt2" link -I "$ANDROID_JAR" --manifest AndroidManifest.xml -A assets -o build/qa-unsigned.apk build/qa-res/resources.zip
(cd build/qa-dex && zip -q -j ../qa-unsigned.apk classes.dex)
"$BUILD_TOOLS/zipalign" -f 4 build/qa-unsigned.apk build/qa-aligned.apk
# Disposable synthetic signer. This known test password is deliberately NOT a release credential.
if [[ ! -f build/relay-physical-test-only.p12 ]]; then
 keytool -genkeypair -keyalg EC -groupname secp256r1 -alias relay-qa -keystore build/relay-physical-test-only.p12 -storetype PKCS12 -storepass test-only-2026 -keypass test-only-2026 -dname 'CN=Observatory Relay Synthetic QA' -validity 365 -noprompt >/dev/null
fi
"$BUILD_TOOLS/apksigner" sign --ks build/relay-physical-test-only.p12 --ks-key-alias relay-qa --ks-pass pass:test-only-2026 --out build/Observatory-Relay-PhysicalQA.apk build/qa-aligned.apk
"$BUILD_TOOLS/apksigner" verify --verbose --print-certs build/Observatory-Relay-PhysicalQA.apk
"$BUILD_TOOLS/zipalign" -c 4 build/Observatory-Relay-PhysicalQA.apk
"$BUILD_TOOLS/aapt2" dump badging build/Observatory-Relay-PhysicalQA.apk | grep -E "^package:|^minSdkVersion:|^targetSdkVersion:|^uses-permission:"
sha256sum build/Observatory-Relay-PhysicalQA.apk
