# Unified Android manual audio journal (lab source)

Recovered existing journal source is in historical commit 02e9da6 (integrated manual
Stream QA source). The unified product keeps its actual MediaRecorder + local
JournalCipher, not a new microphone stack. Dashboard/Settings and Devices open
the same native journal screen.

## Record then explicitly share

Recording requires visible foreground screen, unchecked-by-default consent box,
permission to record all participants, explicit start tap and a one-use expiring
in-memory start permit. Android microphone permission + call-state permission,
visible notification channel and no active calls are mandatory. Permission callback
never starts recording. Foreground microphone notification has Stop action; stop
on user action, call, lost permissions, notification disabled, low battery/storage,
dismissed task or two-hour limit. No boot/job-triggered recording, speaker/call
recording, transcript or automatic analysis.

MediaRecorder requests mono AAC/M4A 24kHz, 32kbps. It records one-minute local
segments (30–120s policy, configured here to 60s), finalizes and encrypts each
under a per-clip key wrapped with Android Keystore. Raw staging is app-private
while a segment is being captured/finalized; it is not directly uploaded. Existing
JournalCipher uses independently authenticated 128KiB chunks, authenticated end,
and file sync; archive and metadata are synced before plaintext staging is removed.
On interruption or failure, retain the local material for recovery; never claim
encrypted or transferred if that step failed. Rollover stops/reopens MediaRecorder,
so **not gapless**. Session total sums finalized audio durations, not inferred
continuous timeline or proof that all segments exist. Old unsegmented recordings
remain local/exportable; too-long/incompatible or old queued items are not silently
converted.

After stopping, choose one approved paired desktop, independently check permission
to share this selected session, then tap Send / retry this session. No selected
device or sharing consent by default. The old R2 audio job is not registered or
scheduled by the unified branch; old code/preferences/archive history retained,
no production backend/credentials changed. Existing legacy pending recordings
remain intact and can be explicitly kept local before paired sharing. No real audio
was accessed for development.

Android decrypts a compatible finalized archive only in bounded transient memory,
checks actual AAC track sample rate/channel and duration using in-memory MediaExtractor
before framing; no plaintext export file for paired delivery. Source audio is
retained even after a recipient's signed ACK. Queue encrypted copy is retained
unless user explicitly removes it after verified receipt. Existing generic Transfers
screen can pause/resume pending journal delivery (cannot recall previously uploaded
or delivered bytes). No background retry or auto upload; each explicit send action
stages at most 240 compatible session segments and attempts at most eight transfers
or ~45 seconds between attempts, with durable ciphertext remainder and idempotent
same clip/recipient transfer ID. Existing 128MiB queue cap and 512MiB local journal
space limit remain; no silent purge. Per-clip source file size and frame bounded
to 1MiB audio + 4KiB header, old recordings outside this contract kept local.

## Paired audio wire protocol

Existing owner-pinned signed registry + relay endpoint. Current phone send and
selected desktop receive scopes, not revoked; exact current registry before staging
and each network step. No arbitrary external recipient, public endpoint or new
credential. Relay kind audio, encrypted metadata MIME
application/vnd.observatory.journal-v1, filename obs-journal-CLIP_ID.ojr.
Generic file queue and ordinary receive fence reserved MIME/kind.

Payload: ASCII OJR1 (0x4f4a5231), big-endian uint32 envelope byte size (1..4096),
canonical UTF-8 JSON {doc,signature}, finalized AAC/M4A bytes (1..1048576).
P-256 DER Base64 signature over domain OBS1-AUDIO-JOURNAL + newline + canonical doc.
Exact doc keys: v, owner_id, device_id, recipient_id, clip_id, session_id,
segment_index, started_ms, duration_ms, day, timezone, codec, sample_rate_hz,
channels, content_bytes, content_sha256. v=1; clip and session
13-digit millis-32 lowercase hex; clip timestamp equals started_ms, session no
later than clip; day derived from stored timezone and start; IANA timezone.
Duration 1..120000ms, index 0..4095, codec aac-m4a, 24000Hz, mono.
Owner, sender and recipient all signed inside additionally to outer signed relay
manifest. Actual ciphertext/hash and receipted delivery use existing ECDH,
HKDF-SHA256, AES-GCM queue and signed recipient receipt. Native PC validates dedicated
audio kind/header and does not treat as normal file; separate native evidence.

## Verification

Official API30 all-source compile PASS. 24 synthetic host checks include actual Java
frame and signature, identity/recipient, day and bound rejection, altered/truncated
payload rejection, exact encrypted roundtrip, stable queued ID, pause/resume,
reserved MIME denial, signed receipt, no silent payload removal, local encrypted
JournalCipher roundtrip. Fixture is 1 second of generated digital silence, ffprobe
AAC 24000Hz mono, 1023 bytes, SHA256
492daf9859547fa4e8e7038c76cd65954e9aaa7a6fa6b687b43bc51f65e0bbe3.
Exact Java vector generated on prior matching frame implementation, semantic contract
unchanged. Native Android API30 no-mic consent/service tests authored but not run:
prior runtime dependencies remain unavailable. Actual ColorOS mic behavior,
encoder selection, rollover gaps, Android Keystore and battery behavior not tested
on any physical phone. No claims of live capture or real-world recording latency.
No user records, real audio, production, phone or signing keys touched.
