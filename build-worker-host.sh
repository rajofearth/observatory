#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
mkdir -p build
flags=(-std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -Iinclude -Wall -Wextra)
base=(src/encoding.cpp src/crypto_openssl_test.cpp src/wire.cpp src/worker_protocol.cpp)
g++ "${flags[@]}" "${base[@]}" test/worker_protocol_test.cpp -lcrypto -o build/worker-protocol-test
build/worker-protocol-test
g++ "${flags[@]}" "${base[@]}" test/worker_protocol_cli.cpp -lcrypto -o build/worker-protocol-cli
python test/worker_cli_test.py
