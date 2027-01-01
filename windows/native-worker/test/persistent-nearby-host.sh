#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")/.."
temp=$(mktemp -d)
trap 'rm -rf "$temp"' EXIT
c++ -std=c++17 -Iinclude test/nearby_presence_test.cpp -o "$temp/presence"
"$temp/presence"
c++ -std=c++17 -Iinclude test/nearby_ipc_test.cpp src/encoding.cpp src/wire.cpp -o "$temp/ipc"
"$temp/ipc"
c++ -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/wire.cpp src/crypto_openssl_test.cpp test/nearby_route_test.cpp -lcrypto -o "$temp/route"
"$temp/route"
c++ -std=c++17 -Iinclude test/nearby_transfer_summary_test.cpp -o "$temp/summary"
"$temp/summary"
c++ -std=c++17 -DOBSRELAY_TEST_FIXTURE -Iinclude src/encoding.cpp src/wire.cpp src/crypto_openssl_test.cpp test/nearby_engine_test.cpp -lcrypto -o "$temp/engine"
"$temp/engine"
c++ -std=c++17 -Iinclude -pthread -fsyntax-only src/nearby_agent_win.cpp
echo "Persistent agent portable source checks PASS; Win32 tray/pipe/storage runtime still requires target build and test."
