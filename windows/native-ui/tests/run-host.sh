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
"$CXX" -std=c++17 -O2 tests/relay_ui_model_test.cpp -o "$T/relay-ui"
"$T/relay-ui"
"$CXX" -std=c++17 -O2 tests/media_scope_test.cpp -o "$T/media"
"$T/media"
"$CXX" -std=c++17 -O2 tests/media_ui_model_test.cpp -o "$T/media-ui"
"$T/media-ui"
"$CXX" -std=c++17 -O2 tests/media_download_ui_test.cpp -o "$T/download-ui"
"$T/download-ui"
"$CXX" -std=c++17 -O2 tests/media_folder_ui_test.cpp -o "$T/folder-ui"
"$CXX" -std=c++17 -O2 tests/stats_ui_model_test.cpp -o "$T/stats-ui" -ldl
"$T/stats-ui"
"$T/folder-ui"
"$CXX" -std=c++17 -O2 tests/pc_share_ui_test.cpp -o "$T/pc-share-ui"
"$T/pc-share-ui"
"$CXX" -std=c++17 -O2 tests/pc_share_response_test.cpp -o "$T/pc-share-response"
"$T/pc-share-response"
"$CXX" -std=c++17 -O2 tests/journal_ui_model_test.cpp -ldl -o "$T/journal-ui-model"
"$T/journal-ui-model"
"$CXX" -std=c++17 -O2 tests/journal_ui_response_test.cpp -ldl -o "$T/journal-ui-response"
"$T/journal-ui-response"
if [ -f tests/fixtures/journal-actual-ui-metadata.json ]; then
 "$CXX" -std=c++17 -O2 tests/journal_actual_response_test.cpp -ldl -o "$T/journal-actual-response"
 "$T/journal-actual-response" tests/fixtures/journal-actual-ui-metadata.json
fi
if [ -n "${OBS_NATIVE_RELAY_ROOT:-}" ]; then
 R="$OBS_NATIVE_RELAY_ROOT"
 "$CXX" -std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -I"$R/include" tests/media_java_cross.cpp "$R/src/encoding.cpp" "$R/src/crypto_openssl_test.cpp" -lcrypto -o "$T/media-cross"
 "$T/media-cross"
 for test in media_engine_test media_engine_dynamic media_download_test media_folder_test media_folder_java_cross; do
  "$CXX" -std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -I"$R/include" "tests/$test.cpp" "$R/src/encoding.cpp" "$R/src/crypto_openssl_test.cpp" -lcrypto -o "$T/$test"
  "$T/$test"
 done
 "$CXX" -std=c++17 -O2 tests/ui_request_vectors.cpp -o "$T/request-vectors"
 "$CXX" -std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -I"$R/include" tests/worker_accept_requests.cpp "$R/src/worker_protocol.cpp" "$R/src/wire.cpp" "$R/src/encoding.cpp" "$R/src/crypto_openssl_test.cpp" -lcrypto -o "$T/worker-accept"
 "$T/request-vectors" | "$T/worker-accept"
 "$CXX" -std=c++17 -O2 tests/media_ui_request_vectors.cpp -o "$T/media-request-vectors"
 "$T/media-request-vectors" | "$T/worker-accept" 10
 "$CXX" -std=c++17 -O2 tests/media_download_request_vectors.cpp -o "$T/download-request-vectors"
 "$T/download-request-vectors" | "$T/worker-accept" 6
 "$CXX" -std=c++17 -O2 tests/media_folder_request_vectors.cpp -o "$T/folder-request-vectors"
 "$T/folder-request-vectors" | "$T/worker-accept" 4
 "$CXX" -std=c++17 -O2 tests/stats_ui_request_vectors.cpp -o "$T/stats-request-vectors"
 "$T/stats-request-vectors" | "$T/worker-accept" 6
 "$CXX" -std=c++17 -O2 tests/pc_share_request_vectors.cpp -o "$T/pc-share-request-vectors"
 "$T/pc-share-request-vectors" | "$T/worker-accept" 4
 "$CXX" -std=c++17 -O2 tests/journal_ui_request_vectors.cpp -ldl -o "$T/journal-ui-vectors"
 "$T/journal-ui-vectors" | "$T/worker-accept" 6
 for test in paired_stats_test stats_java_cross; do
  "$CXX" -std=c++17 -O2 -DOBSRELAY_TEST_FIXTURE -I"$R/include" "tests/$test.cpp" "$R/src/encoding.cpp" "$R/src/crypto_openssl_test.cpp" -lcrypto -ldl -o "$T/$test"
 done
 "$T/paired_stats_test"
 "$T/stats_java_cross" tests/fixtures/stats-java-vector.json
else
 echo 'Cross-module checks skipped: set OBS_NATIVE_RELAY_ROOT to exact dependency source checkout.'
fi
