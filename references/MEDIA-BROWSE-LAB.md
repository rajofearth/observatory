# Scoped media browser: Android lab, 2026-12-29

This branch starts at the exact tested unified mobile product commit `5b35531`, not the synthetic physical QA overlay. It adds a native opt-in media capability and uses the existing signed and encrypted relay file protocol. No public API, backend v1 registry scopes, production origin, broad permission, private dataset or original app has changed. No handset/PC access during implementation.

## Owner flow

Explore → Devices and media → Media → **Share folder with desktop**.

1. Pick an already owner-enrolled desktop which has send/receive scopes. Choose **one** local folder through Android's own read-only Storage Access Framework picker. Thumbnail access and file download ranges are off by default; list-only is the minimum. The grant is bound to one desktop, expires after 24 hours, and continuously checks the persisted read grant and current signed owner registry.
2. Publish a signed grant. Only the opaque capability UUID, generic label, scope and limits are sent. No names or media are included at this stage.
3. The desktop sends an authenticated encrypted request. Press **Respond to media requests** to process a bounded batch (five messages). Catalog listing is read-only, thumbnails are generated only when individually requested, byte ranges are read only when explicitly enabled. The owner can revoke locally immediately. No periodic background gallery upload, broad media index, location, microphone, or file deletion/rename/trash is added.
4. Delivery remains queued/committed/verified per the actual relay receipt. Local revocation is applied first, then a signed opaque revoke notification is submitted if connected; if offline or expired, the desktop may retain its stale display until the previously signed grant expires, but the phone refuses new requests. Revoking or expiring the grant blocks subsequent media reads and pending uploads, including checks before each missing-chunk upload and commit. In-flight/previously received bytes cannot be recalled. Existing source files never modified.

## Transport and data

Existing relay `kind:file`, encrypted metadata MIME `application/vnd.observatory.media-v1+json`, name `obs-media-<message UUID>.json`. Inner document signed with ECDSA domain `OBS1-MEDIA\n` followed by canonical UTF-8 JSON, and verified against the already-paired manifest sender. Outer body exactly `{doc,signature}`. Inner common fields `{v:1,type,id,scope,from,to,issued_ms,expires_ms}`; grant type adds label, ops and negotiated caps. A request adds `op,args` (list cursor/limit, thumbnail item/revision, or range item/revision/offset/length). Response repeats the request ID, scope and peer direction, adds op, status, data; errors contain no extra metadata. Full executable schema in MediaBrowseProtocol.java and independent Java signed vector in tests/MediaBrowseVector.java. The desktop must independently verify peer, scope, signature, expiry, request correlation, bounds and payload SHA before use.

Grant exact scope/peer, 24-hour lifetime; requests and responses ≤5 minutes. Opaque HMAC-derived UUID per local document URI and scope-specific secret; revision binds safe metadata. The cursor authenticates snapshot+offset with a private HMAC key. Catalog IDs and cursors never disclose raw URI/path or allow arbitrary provider query. A cached snapshot uses one direct-child provider query for ≤1,000 media rows/5,000 scanned rows, sorted by display name and opaque ID, 50 entries per page. If bounds exceeded, report unsupported and select smaller folder; never silent truncation. A 30-second in-memory snapshot avoids repeated scans for page/range requests, refreshes first page, and rejects stale cursor or changed revision.

Thumbnail maximum 256×256, JPEG ≤64KiB, generated on demand via platform thumbnail API, no source EXIF copied. Range max 1MiB and known seekable size + last-modified metadata; verify descendant, exact revision, actual descriptor size before read and after metadata check. No fallback to reading/discarding whole files. Range JSON Base64 overhead ~33%, deliberately capped. Per-range SHA validates response bytes; a metadata revision is not a cryptographic full-file source snapshot, so source mutation that preserves both size/time cannot be detected perfectly. Native receiver must assemble a new file only, verify contiguous ranges and checksums, and not overwrite the original or an existing copy.

A locally encrypted durable control file is saved and checked before relay receipt. Claim records exact signed request hash before any media provider read; replay or conflicting ID never causes duplicate read. Request must be renewed if interrupted after claim. Every encrypted media response has an atomic private scope/expiry marker in its spool; user revocation or grant expiry prevents retry/send. Existing ordinary file queue behavior stays intact.

## Actual sources / design

Official Android API 30-compatible references:
- https://developer.android.com/training/data-storage/shared/documents-files (system picker, directory restrictions, persisted URI grant).
- https://developer.android.com/reference/android/provider/DocumentsContract (tree descendants/direct children, isChildDocument).
- https://developer.android.com/reference/android/content/ContentResolver (loadThumbnail and descriptor APIs).

Read product design playbook and Batu's gallery/media controls/interaction states/responsive strategy. This is a normal goal-directed list, not an infinite decorative gallery: owner needs clarity about exactly which device, permission, expiration and pending state. Native 20dp gutters, existing green/neutral dark/light tokens, 48dp targets, one column accessible controls. No fake progress or background work.

## Test boundary

API30 compilation and full offline suite passed; 1,070 synthetic media assertions including wrong peer, expiry, replay/hash conflict, opaque IDs, 50-item pages, cursor tampering/stale snapshot, bounded ranges, actual ciphertext control envelope. On one populated cloud host, constructing a 1,000-row synthetic catalog took 22.3ms; twenty cached 50-row pages took 107.8ms total. These are **host measurements only**, not handset timing or battery benchmarks.

Actual isolated Node HTTP relay grant/list response/request/range response + byte-exact no-overwrite synthetic recipient copy and verified receipts passed; a revoked outbound response stayed encrypted locally and never uploaded. Independent native C++ desktop verified the exact Java-signed synthetic vector using real OpenSSL P-256 ECDSA, request correlation, 4,096-byte range, tamper and revoke. Native Android11 Robolectric tests passed 2/2: unpaired UI/read-only local picker, actual synthetic DocumentsProvider with 60 direct image rows and excluded non-media/subfolder, 50+10 pages from one enumeration/zero source file reads, exact 100-byte seekable range, permission denial, real generated JPEG platform thumbnail decode/re-encode/hash under native graphics, and revocation. The simulator injects a software AES test key, not hardware Keystore; actual OPPO and live product-to-product browsing remain untested. No new broad permission declared.

## Limits / next gate

One read-only local folder, direct image/video children only (subfolders, arbitrary all-file browsing and broad gallery permission intentionally excluded in this slice). A desktop may request a selection after grant publication, but Android must explicitly process pending media requests; no background worker. Native desktop catalog/thumbnail/range UI integration is separate and must use exact signed contract. Production enrollment/endpoint testing remains separate. Expired queued controls remain encrypted; no automatic deletion. Local owner may explicitly remove acknowledged encrypted copies through existing receipt-gated retention. User's real data never involved in lab.
