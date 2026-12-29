#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
base="$PWD"
: "${ZIG:?set ZIG to the pinned Zig 0.14.0-dev.2456+a68119f8f executable}"
[[ "$ZIG" = /* && -x "$ZIG" ]] || { echo "ZIG must be an absolute executable path" >&2; exit 2; }
case "$("$ZIG" version)" in
  0.14.0-dev.2456+a68119f8f) ;;
  *) echo "Use the exact pinned toolchain for this QA build" >&2; exit 2;;
esac
stage=$(mktemp -d)
trap 'rm -rf -- "$stage"' EXIT
cp -a native-ui "$stage/ui"
cp -a native-worker "$stage/worker"
# Build only source in isolated staging. No runtime secrets or owner files.
(cd "$stage/worker" && bash build-worker.sh)
worker="$stage/worker/build/Observatory-Relay-Worker-arm64.exe"
test -f "$worker"
digest=$(sha256sum "$worker" | awk '{print $1}')
[[ "$digest" =~ ^[0-9a-f]{64}$ ]]
printf '#pragma once\nnamespace obsui { static constexpr char WORKER_SHA256[]="%s"; }\n' "$digest" > "$stage/ui/core/worker_pin.hpp"
(cd "$stage/ui" && bash build-cloud.sh)
mkdir -p "$base/build-native-qa"
cp "$worker" "$stage/ui/build/Observatory-Native.exe" "$stage/ui/build/obs-journal-read.exe" "$base/build-native-qa/"
(cd "$base/build-native-qa" && sha256sum *.exe > SHA256SUMS.txt)
echo "Built legacy native QA binaries at windows/build-native-qa; runtime not tested."
