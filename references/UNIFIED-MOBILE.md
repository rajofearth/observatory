# Unified mobile lab (not a production release)

This isolated build combines the existing Observatory Android 11 collector and the original manually started Audio Journal with an owner-approved multi-device UI. Existing database names, capture and encryption paths are unchanged. No production URL, secrets, personal device data or pairing tokens have been added.

## Entry points

- Explore → Connected tools → Audio journal: native per-session consent, manual start/stop, visible recording notification, stop on call, encrypted 60-second segments and existing durable receipt semantics. The production audio origin/key are intentionally unset in this source.
- Explore → Connected tools → Devices and media: explicit phone identity, export public device profile, import signed owner registry after separately verifying the owner's SHA-256 fingerprint. The owner must independently approve the exact public keys. Newer owner-signed revocation is retained; it must not leave an old registry active.
- Android share sheet → Send to devices: only text or user-selected content URI, maximum sixteen inputs, no raw path, no stream read until explicit destination and confirmation. Encrypted chunks staged privately on device; the share target will not pretend a transfer succeeded. Queue remains after interruptions.
- Media: system file picker grants scoped read access for selected photos/videos, thumbnail preview, share, remove shelf entry or explicit Android 11 MediaStore trash approval. No hidden scanning or broad storage access.
- Devices: phone daily stats from local report; other devices require a verified stats envelope. Aggregate-only data never fabricates intervals or combines screen time with overlapping PC foreground time.
- Transfers: distinguishes queued, committed (awaiting destination receipt), and verified destination receipt.

## Protocol foundation

P-256 separate ECDSA signing and ECDH keys; owner pinned signed registry with monotonic version, revocable scoped peers; immutable signed canonical manifest, ephemeral ECDH, HKDF-SHA256 and AES-256-GCM per chunk/metadata. File name, MIME and plaintext hash are encrypted. Each ciphertext chunk hashed; exact receiver plaintext hash and durable write required before receipt signing. 1 MiB chunks, current mobile limit 32 MiB/file, total encrypted spool 128 MiB. The injected mock transport supports resuming partial chunks and committing without repeating acknowledged chunks. A receipt is verified against the destination's public key and manifest hash. Original retained; no automatic deletion. Request signature matches the shared OBS1 POST /api/relay contract. Node-generated fixture contains test-only keys and synthetic text. No live relay is configured.

## Still required before release

- Owner enrollment/QR fingerprint verification and device registry service, real signed HTTP transport on approved origin, LAN/Tailscale handshake and fallback.
- Durable production background retry scheduling constrained by Android and ColorOS; receiver's incoming SAF destination and per-transfer progress/notification, conflict policy and explicit retention controls. Existing queue only supports synthetic receipt integration; not a functioning production network.
- Remote stats export/import pipeline and source-aware analytics, full media gallery/device browse, receiver download and photo/file management, richer queue error telemetry, actual paired-device network tests.
- Native physical-phone verification, particularly ColorOS permission, battery, audio, real media picker, share intent and transfer lifecycle. No actual phone or private data tested.
- Production audio origin/key configuration and release packaging/signing are separate owner-approved stages.

## Validation

Run tools/verify-lab.sh with API30 SDK android.jar, Eclipse compiler and org.json jar. It compiles every Java source and runs existing audio/collector/backup/map/update/bridge/backend tests plus synthetic relay cross-language tests. Node vector verifies canonical manifest bytes/signature/hash, ECDH/HKDF/AES-GCM Unicode plaintext and request/receipt signatures. Mock transfer tests use deterministic data >1MiB, interrupted and resumed, exact destination bytes, tamper/wrong receipt rejection, no overwrite and unknown stats coverage.

### Actual relay HTTP lab

`RelayHttp.loopbackForTests` performs real canonical v1 signed JSON HTTP requests against a literal 127.0.0.1 fixture port, with per-request fresh nonce, exact body hash, short timeouts, no proxy, no redirects, and bounded responses. No production URL or arbitrary endpoint setting. `RelayMobileSession` rechecks the currently owner-pinned registry before each call and binds Android's approved document-tree result to the receiver. When production enrollment/TLS transport is ready, the same worker-side session can be called from the native transfer screen; the UI does not pretend the lab is connected today.

`RelayIncoming` authenticates manifest and sender, verifies each ciphertext chunk and final plaintext hash, and will not issue any receipt until the destination has been fsynced, read back and matched. The SAF receiver only accepts a user-selected local external storage document tree and creates a unique transfer-derived filename. An exact existing name or document ID is rejected rather than overwritten. Failed write attempts delete only the newly created partial document where supported, otherwise report failure and retain no receipt. The signed local receipt is durably written before ACK; an ACK retry uses it without recreating the destination. Crash after durable destination but before receipt has a conservative conflict (owner can choose a new folder); no automatic overwrite or cloud deletion.

`tools/verify-relay-http.sh` starts the actual shared Node file-backed relay fixture on loopback (not a mock), compiles the Java protocol classes, and checks interrupted multi-chunk transfer, exact readback, existing file protection, lost ACK replay without duplicate write, and real signed receipt. The host uses a real filesystem destination with the same receipt contract. Android document provider behavior on ColorOS and UI connection/picker invocation remain unverified; no production endpoint, no phone, no real file. The fixture only supports local storage; other SAF providers must be reviewed before enabling them.

### Product gate: actual user-facing flow

- **Connect devices:** owner creates a five-minute signed invitation on its trusted device. The phone imports it through Android's file picker and compares the full fingerprint on both screens; explicit checkbox and confirmation precede a candidate request. The candidate proves possession of both keys using ECDSA and ECDH/HMAC. Export the public signed candidate, approve its full fingerprint on the owner device, and import the signed registry response before expiration. No key typing, untrusted deep links, or new-device network API. Registry updates must match the pinned owner.
- **Relay configuration:** import a separate owner-signed expiring HTTPS descriptor with logical /api/relay request signatures and externally routed /api/v1/relay. Only canonical public HTTPS origins, no URL credentials/port, no downgrade/private host or silent fallback; explicit user confirmation. No production default or credentials in source. Owner may refresh an expired descriptor without re-pairing; endpoint conflicts/rollback fail closed.
- **Sharesheet:** destination is explicitly selected from currently authorized receiving devices. Confirm encryption+send; if an approved descriptor exists the real HTTP adapter uploads, otherwise ciphertext remains queued. Distinguish queued, server committed, recipient receipt verified. Interrupted progress survives and can be retried. Original file remains untouched.
- **Transfers:** actual retry/check receipt and authenticated inbox refresh. Incoming metadata is authenticated and decrypted locally, file saving requires an explicit system local-folder picker; newly created document only, fsync+readback before signed receipt and ACK. If ACK is lost, retry signed receipt without opening another document. No automatic deletion or retention policy imposed. No existing file overwritten.
- **Stats validator:** strict civil-day timezone boundaries (including DST), sorted intervals, exact category totals, unknown coverage nullable, common mobile/desktop cap of 10k; applied agent's cross-language 24-vector parity overlay.

Validation: API30 compilation and all offline tests, real Node owner authority approval of actual Java candidate proof and endpoint signature rejection, actual Node HTTP loopback interrupted transfer and exact readback/receipt. Native UI tests use a host Android 11 simulator; final physical ColorOS tests and live TLS deployment remain separate. The actual approved public HTTPS URL is supplied only by an owner-signed descriptor at runtime; no network is contacted until explicit upload/inbox actions. Direct LAN/mesh transport remains separate. User-facing production session requires owner's configured relay to exist; this source is not a production release.
