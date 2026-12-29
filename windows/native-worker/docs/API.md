# Observatory native relay module (Windows ARM64 candidate)

## Scope
- Native C++17 production library, uses only Windows in-box CNG BCrypt/NCrypt, WinHTTP, DPAPI and Windows filesystem APIs. No Node.js, WebView, external crypto runtime, HTTP package or browser in Windows product.
- Exact OBS1 v1 protocol from the previously verified Java/Node clients. Canonical JSON, domain-separated signatures, P-256 ECDSA DER, distinct P-256 ECDH keys, HKDF-SHA256, AES-256-GCM authenticated chunks and encrypted metadata, SHA256, owner-signed registry/endpoint/pair offer and receiver-signed durable receipt. CNG APIs perform crypto; code only implements wire encoding, ASN.1 DER/SPKI format and protocol framing. Native HKDF uses OS KDF API, never substitute a custom crypto implementation. NCrypt raw ECDH secret is little-endian per Microsoft; reverse to network big-endian before HKDF. Current-user persistent keys default no plaintext export, no shared token.
- Explicit cloud owner-signed HTTPS endpoint /api/v1/relay; sign logical path /api/relay unchanged. WinHTTP exact endpoint only, normal OS TLS chain/hostname verification, TLS 1.2+, reject redirects/cookies/implicit HTTP auth. Do not create endpoint from discovered or user pasted untrusted URL. LAN/mesh direct adapter and signed peer hello remain deferred; no downgrade/automatic public peer exposure.
- No live service, production token, user device or real file touched in this task. Existing UI, mobile, live backend unchanged.

## Worker-only interface
Include `relay_ui.hpp`, `wire.hpp`, `client.hpp`, `local_win.hpp`.
```cpp
auto crypto=obsrelay::platformCrypto();
// Only after explicit owner-approved local enrollment:
// crypto->generate(Purpose::signing, "ObservatoryRelay-"+deviceId+"-sign");
// crypto->generate(Purpose::encryption, "ObservatoryRelay-"+deviceId+"-enc");
// Reopen existing exact named keys, never silently recreate missing ones.
auto registry=obsrelay::loadProtectedRegistry(*crypto, ownerPin, registryPath, obsrelay::nowMs());
auto transport=obsrelay::winHttpTransport(*crypto, ownerPin, signedEndpointDoc, obsrelay::nowMs());
obsrelay::Client client(*crypto,*transport,device,registry);
client.refresh(); // signed active device registry; fail closed on rollback or bad signature
obsrelay::storeProtectedRegistry(*crypto,client.registry(), registryPath, obsrelay::nowMs());
// Source explicitly selected by owner; privateQueueRoot already user-private existing directory.
auto queue=obsrelay::stageWindowsQueue(*crypto,client.registry(),device,recipientId,"file",mime,source,privateQueueRoot,progress);
auto result=client.send(*queue,progress);
```
Retry queue by exact transfer UUID using `loadWindowsQueue` (same manifest/cipher bytes). Fresh signed request nonce per RPC; retries reserve return present indices and upload only absent. `send` returns waiting until exact peer receipt verified, never deletes source. Server 429/507/unavailable => offline_keep_local. No automatic repeated tight loop; UI/worker chooses bounded exponential retry, on network/power transitions. Keep UI responsive; calls are synchronous and should execute off UI thread. Local worker serializes client access (not thread-safe). `client.inbox()` returns first page of signed visible manifests; caller may page with last UUID, no implicit all-files download. Owner explicitly selects destination folder; use `windowsDestination(crypto,selectedFolder,privateReceiptRoot)` then `receive(manifest,destination,progress)`. Current version accepts cloud <=64MiB/64 chunks, 1MiB plaintext staging, cap256MiB private local staged queue; larger stays original/local. Source opened read-only, no write/delete sharing, explicit source path, rejects reparse file/path, streaming 1MiB buffers and SHA; ciphertext staged with write-through/flush exclusive create, manifest DPAPI-protected. Local staging cap counts known queue files with cross-process lock; orphan encrypted staging on crash retained rather than silently removed. Queue receipt DPAPI-recorded before deleting only exact verified chunk handles; original file untouched. Receipt journal current-user protected before ACK; receiver destination uses explicit folder, safe filename, exclusive temp, write-through/no-overwrite atomic move, readback SHA, exact signed receipt. Lost ACK resumes from journal without rewriting. Conflict never overwrites a preexisting destination; if crash occurs after move but before receipt journal, retry fails closed instead of automatically claiming delivery. Physical Windows persistence edge cases and filesystem reparse/race handling need actual native QA.
- `RelaySnapshot {state,byte_count,verified_sha256,receipt_verified,error_kind}`; byte_count on sender progress is ciphertext bytes, receiver progress plaintext bytes. Mark delivered only after receipt_verified. For offline fixture show explicit test-only label, not real delivery.

## Offline Windows fixture UI gate
The distinct QA executable includes synthetic-only private key import under OBSRELAY_TEST_FIXTURE; the production static library is built without this macro, no fixture files bundled or key material compiled into it. Run only with supplied synthetic vector:
```
Observatory-Relay-Native-WireQA-arm64.exe --relay-fixture C:\\path\\relay-vector-v1.json
```
One bounded JSON line on stdout, exit 0 iff all tests pass:
```json
{"scope":"synthetic_offline_only","state":"ready","byte_count":83,"verified_sha256":"fd609de53fa90626e8917f751181dc5231f7d0d51e9eeff5bf176b2f12f43b20","receipt_verified":true,"error_kind":""}
```
Windows CNG fixture includes exact vector decrypt and signature, fresh pairing, own native encryption/empty chunk, hostile inputs and DPAPI roundtrip. On failure exit 1, JSON scope synthetic_offline_only,state error. This gate has no network. No actual Windows runtime executed in cloud; UI must label physical runtime unverified until user-approved Snapdragon run succeeds. Host test uses OpenSSL oracle and libcurl fixture transport only, never linked into Windows product. Cloud host actual HTTP Node server is only synthetic test infrastructure; Windows product has no Node runtime dependency.

## Build
Host: `./build-host.sh` (g++ + system OpenSSL and libcurl dev headers; host QA only). Actual loopback crossgate optional `OBS_TRANSPORT_ROOT=/path/to/verified/observatory-unified-transport ./build-host.sh`; Node runs recovered backend in cloud, never in Windows app process.
Cross Windows: `ZIG=/absolute/path/to/zig ./build-win.sh` (Zig 0.14.0-dev.2456 pinned available lab toolchain). Compile Windows 10 RS4+ SDK declarations for BCrypt HKDF, actual target user's Windows 11 ARM64. Link static library with bcrypt.lib, ncrypt.lib, crypt32.lib, winhttp.lib; build UI with same C++ ABI/toolchain or add native C ABI shim (not yet provided). Native C++ runtime static link depends build toolchain, no node/browser runtime.
- Owner private authority key creation/export/backup remains owner-controlled separate flow. This module supports signed enrollment candidate and registry import, not full owner UI. Missing nonexportable device key requires re-pair; do not silently regenerate.
- Tailscale/local direct route not enabled; cloud preview was proven by prior Java/Node integration, this native backend has not connected to live preview or production. Actual Windows WinHTTP TLS, CNG KSP, file handles/ACL, DPAPI reboot and UI integration still need physical proof. No production credentials or defaults.

Official APIs: Microsoft [NCryptCreatePersistedKey](https://learn.microsoft.com/en-us/windows/win32/api/ncrypt/nf-ncrypt-ncryptcreatepersistedkey), [NCryptDeriveKey](https://learn.microsoft.com/en-us/windows/win32/api/ncrypt/nf-ncrypt-ncryptderivekey), [BCryptKeyDerivation](https://learn.microsoft.com/en-us/windows/win32/api/bcrypt/nf-bcrypt-bcryptkeyderivation), [DPAPI](https://learn.microsoft.com/en-us/windows/win32/api/dpapi/nf-dpapi-cryptprotectdata), [WinHTTP options](https://learn.microsoft.com/en-us/windows/win32/winhttp/option-flags).

## Future physical Windows loopback gate (not run yet)
A distinct `Observatory-Relay-Native-LoopbackQA-arm64.exe` is test-only and hardcodes literal `http://127.0.0.1:18081/api/relay`, no redirect/proxy. It is not part of production library; its fixture private-key import and plaintext loopback transport exist only in this executable. It calls the actual Windows CNG/NCrypt, WinHTTP, DPAPI-protected registry, bounded native encrypted spool, native no-overwrite destination and durable signed receipt journal. Future test runs on owner-approved isolated Windows ARM64 host with no real files/credentials; choose one of:
- Run an existing synthetic Node relay server on loopback as **test infrastructure only**, not app runtime; if user does not want Node present on Windows at all, run physical tests in an isolated disposable Windows lab with the test infrastructure. No Node install or service is required or initiated for product.
- From a test-only Node execution environment on that isolated Windows host, `OBS_NATIVE_WINDOWS_QA_EXE=<absolute QA exe> OBS_TRANSPORT_ROOT=<exact recovered backend> node test/windows-crossgate.mjs`. The coordinator binds fixed 127.0.0.1:18081 only, refuses occupied port, uses synthetic registry/vector and 2,097,249-byte deterministic fixture, drives the same Node counterpart used for host test. It verifies interrupted native sender, resume only missing indices, recipient exact plaintext SHA and signed ACK, native source retained and acknowledged cipher spool pruned; reverse transfer tests same-name conflict, lost ACK persisted receipt and no rewrite. It only cleans its path-guarded temporary synthetic directory afterwards. The offline QA executable is simpler and networkless; start there on actual Snapdragon before the physical loopback.
- Manual phases `LoopbackQA.exe send-first|send-resume|send-ack|recv-conflict|recv-lost|recv-ack <absolute existing dedicated ObservatoryRelaySyntheticQA-* folder> <absolute synthetic vector JSON>`. Node counterpart must be same synthetic registry and exact fixture/filename; no production URL/token permitted. Full coordinator script retained for future authorized hardware QA.

For currently pinned offline/loopback QA CLI, use an ASCII absolute fixture/root path: Windows narrow argv path conversion has not been tested for Unicode or long path forms. Production Windows file/destination API uses wide WinAPI paths via std::filesystem; that physical behavior is still unverified.
