#!/bin/sh
set -eu
cd "$(dirname "$0")/.."
T="$(mktemp -d)"
trap 'rm -rf "$T"' EXIT
CXX="${CXX:-g++}"
"$CXX" -std=c++17 -O2 -Wall -Wextra tests/json_test.cpp -o "$T/json"
"$T/json"
"$CXX" -std=c++17 -O2 -Wall -Wextra tests/model_test.cpp -o "$T/model"
"$T/model"
"$CXX" -std=c++17 -O2 -Wall -Wextra tests/stats_test.cpp -o "$T/stats" -ldl
"$T/stats"
"$CXX" -std=c++17 -O2 -Wall -Wextra tests/wire_result_test.cpp -o "$T/wire-result"
"$T/wire-result"
