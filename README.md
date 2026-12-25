# Observatory v0.2.0 (Android 11 reference handset pilot)

Native Android 11, local-first telemetry collector. This APK updates Device Probe in place using the same application ID and development signing certificate. Android should retain grants already given. It has an Internet permission for authenticated aggregate synchronization, not for browsing or third-party analytics. The APK contains **no server or user credentials**. One-time pairing is required; an unpaired app can collect locally.

## Installation and setup

1. Install over Device Probe, do not uninstall first. Enter the write-only pairing code provided privately and press **Pair and start collecting**. If a permission was revoked, the app presents its missing access controls. Enable global Location to obtain GPS fixes (optional: toggle route tracking).
2. The app starts periodic collection and a visible, pausable motion service; an initial snapshot is queued and uploaded automatically. Last confirmed sync is displayed on the home screen. Daily summaries are queued after 21:00 local as partial reports, finalized after midnight; weekly notification and usage summaries on Sunday evening, finalized after the day closes. Jobs are deferrable and survive normal process death and reboot on supported Android/OEM configurations, but cannot guarantee timing after force-stop or harsh OEM restrictions.
3. Pause collection from the app or its visible service notification. Disconnect removes the local upload credential. Normal app updates preserve encrypted SQLite history; uninstall/clear storage or device loss can destroy the local history. The private backend holds minimized summaries, not raw archives. Full encrypted portable backup/restore is not yet implemented.

## Features

- UsageStats events: per-app estimated foreground time/open transitions, screen sessions, unlocks, app switches, hourly distribution; replay from overlapping cursor into durable encrypted event store.
- NetworkStats UID-level Wi-Fi/mobile byte counts with app attribution; OS bucket/shared-UID limitations apply.
- Inventory: package names, install/update times, granted/requested permission names stored encrypted locally; daily cloud reports include app identities and granted permission counts. Package-change broadcast events when service is alive and snapshot reconciliation; no privileged live per-app permission surveillance.
- Camera-folder photo/video additions counts (MediaStore metadata only), storage/RAM/collector health snapshots.
- Battery and plug/unplug observations; charge duration and equivalent full discharge cycle estimates (not hardware cycle count on API 30).
- Audio volume index snapshots/changes and ring mode; MediaSessionManager observation of playback intervals when available. No title, track, artist or audio recording.
- Cellular call counts/durations/labels from ethically authorized CallLog; actual numbers stored only in encrypted local records, exported caller IDs are salted pseudonyms and cached names; labels suspected to be numbers are masked. WhatsApp calls may not appear in Android call log.
- Step-counter deltas with reboot/reset handling, wake-up significant motion; short accelerometer/pseudo-gyro windows; optional adaptive GPS every ~20 minutes at rest / ~2 minutes after movement, with timeout and accuracy thresholds. Precise points encrypted locally; server receives only distance/elevation/activity estimates, never coordinates. Walking versus vehicle-or-cycle versus uncertain estimates are not definitive classifications; route gaps are reported. No barometer on this device. No always-on high-rate raw IMU recording.
- Notification metadata only (package, timestamp and counts); no message contents. SMS default package and heuristic private/security/finance exclusions before inspecting any notification; configurable additional exact package/label exclusions. WhatsApp batches debounce ~3 minutes, with max hold ~15 minutes and 30-minute cooldown, subject to OS scheduling. The backend receives a generic signal. No native WhatsApp webhook; lightweight polling with occasional browser fallback, not guaranteed real-time.
- Durable encrypted SQLite/WAL events and outbox. Per-report IDs, authenticated ack matching, retries on transient failures; permanent rejected payloads retained locally; no automatic history deletion. Critical storage guard. Background diagnostics and recent own process death reasons where available.

## Sync and security

Deploy the user-owned Vercel backend at your own HTTPS origin, for example https://observatory-sync.example.invalid. `/api/health` returns a static availability indicator. `/api/sync` requires a distinct write-only bearer token; `/api/read` requires a separate read-only token. Only hashed token values are configured in Vercel. Reports use a private Vercel Blob store. The backend rejects unauthorized requests, malformed fields and known raw-sensitive field names. TLS and no redirects on the client; tokens encrypted with Android Keystore before saving in private preferences. The user supplies the upload token once through the app's password-style field. `private-sync/`, signing keys, `.env` files, real device reports and local build artifacts are excluded from source.

Do not publish the real upload pairing code or report contents. Anyone with read access to the deployment's Vercel project may have access to the private environment/storage; restrict its team membership. Device records are encrypted with Android Keystore AES-GCM; on-device history is not automatically backed up if the keystore is lost.

## Build and tests

Build as the probe: SDK platform 30 / build-tools 35.0.0, Eclipse ECJ 3.38.0/JRE, `build.sh`. Supply paths and signing credentials through local env, never source. Release APK uses target SDK 30 and min SDK 29. `backend/` is independently deployable Node API source with pinned `@vercel/blob` 3.0.1. Project-specific token hashes and Blob credentials live only in project configuration.

Verified: compilation, D8 packaging, signature matching installed probe, zip integrity, manifest, JVM burst tests, live authenticated synthetic backend round-trip and denied anonymous read/write, denied write-only-token read and forbidden precise-coordinate field. Actual full collector launch, prolonged battery usage, background survival, and first real sync still require the Android 11 pilot. No connected Android hardware or emulator in this build environment.

## 0.2.1: startup-speed fix

The v0.2.0 pilot successfully delivered the first aggregate test summary on the actual handset, but its historical import was very slow and the status display did not refresh during collection. Version 0.2.1 uses a random 256-bit AES data key protected by the existing Android Keystore master key, unwrapped once per process, instead of one hardware-key operation per row. Legacy encrypted data and the upload credential remain readable, and legacy rows are rewrapped lazily when read plus in small background batches. No schema or permission changes; update in place with the same signing certificate. Also sends the first connection handshake before importing history, coalesces overlapping manual/periodic sync requests and displays live collection stages. JVM envelope tests verify wrapping, legacy-to-new conversion and wrong-key rejection; actual handset speed improvement awaits device measurement.
