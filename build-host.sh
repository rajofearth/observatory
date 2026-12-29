#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build
flags=(-std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -Iinclude -Wall -Wextra)
g++ "${flags[@]}" src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp test/wire_test.cpp -lcrypto -o build/wire-test
build/wire-test fixtures/relay-vector-v1.json
build/wire-test --relay-fixture fixtures/relay-vector-v1.json
g++ "${flags[@]}" src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/client.cpp test/client_loopback.cpp -lcrypto -lcurl -o build/client-loopback
if [[ -n "${OBS_TRANSPORT_ROOT:-}" ]]; then node test/crossgate.mjs; fi
