# Consent-scoped automatic paired audio delivery (Android lab)

The recorder is unchanged in principle: explicit Start, visible foreground mic
notification, permission and consent checks, per-session stop, call/storage/battery
guards, and one-minute finalized encrypted local M4A segments. This change only
automates delivery that the owner explicitly selects before Start; it never
starts, resumes or schedules microphone capture.

## Actual user flow

Default off. Choose an approved desktop in Audio journal, independently indicate
permission to share recordings with that device, and check the optional
"Automatically deliver this session's finalized clips…" control before manual
Start. A one-use visible start permit pins the selected recipient in-process;
the service validates the current owner registry and desktop on its worker before
recording. One active automatic session at a time. Other sessions can still be
recorded local-only. Permission prompts do not start recording.

A separate private ongoing low-priority "Approved journal delivery" notification
and Stop delivery button in the journal remain visible while delivery permission
is active. If delivery notifications are disabled, no automatic staging/upload.
Mic Stop ends recording and all new audio capture, but the authorized already
finalized clips may continue to deliver after stop, for up to 24 hours. Stop
delivery revokes the one-session automatic approval while leaving the microphone
state alone; original protected recordings and queued ciphertext remain on phone.
Individual queue items may be paused in Transfers as before. Revocation, changed
registry, expiry, recipient mismatch or notification disabled fail closed. A new
opt-in is necessary for a new recording session. Manual retries still require
explicit user action and current verified pairing.

## Scope and recovery

Encrypted app-private approval binds session ID, approved owner/device/recipient,
hash of exact pinned signed registry, random grant ID and 24h issuance/expiry.
Approval is saved before starting mic. Stop first blocks in-process, durably
clears sealed grant preferences and writes independent app-private stop marker;
new approval explicitly replaces the old marker. On storage failure, stop remains
blocked in process and UI discloses that persistent stop could not be saved.
A completed clip is marked for this exact grant only after local encrypted archive
commit and while authority is still active. Recovered/interrupted or later clips
without matching grant marker cannot inherit auto permission. No state from a
previous device/recipient or previous session authorizes a new one.

## Event-driven jobs and resource bounds

Recorder worker commits the existing local encrypted clip, then dispatches
bounded local staging on a separate coalesced worker. No upload on mic thread.
The existing OJR1 signed AAC frame, local 1 MiB clip cap and exact recipient
encryption are unchanged from a696fd83. Queue staging is idempotent on clip+recipient;
gate is checked before materializing, writing encrypted staged chunks and before
atomic rename. Scope is checked before actual HTTP operations, not only once.
Pause/revoke cannot recall a request already in flight, but block subsequent
queue/send operations. Existing no-silent-purge policy remains.

Android nonpersistent JobScheduler requires network and battery not low, uses
60-second exponential backoff; automatic runs attempt at most eight transfers
and check the 45s run budget between attempts. A single already-started HTTPS
operation can take its existing bounded connection/read timeout. No new
unmetered-data requirement; normal network will work once OS allows the job.
Offline protects clips/queue and waits for connectivity, without continuous polling.
Committed upload is not delivered until verified signed recipient receipt.
New finalized segment epoch prevents ending grant if final clip arrived during a
delivery run. Active job is not replaced per new clip. No boot receiver, no
persistent jobs across reboot; an explicitly active still-valid grant can resume
after opening journal again, never resume mic. Expired/invalid grant stops;
ColorOS scheduling delays, force-stop and hardware restrictions can defer work.
Manual explicit retries remain available. No actual recording or release made.

## Evidence

API30 source compile, synthetic owner-signed current/revoked registry, one-session
recipient scope, expiry and rollback, finalized-only grant, stale/other recipient
denial, gated atomic spool cancellation cleanup, literal localhost unavailable
server preserving ciphertext, no HTTP reserve when stopped, stable retry ID,
and final-segment epoch race policy. Prior exact signed audio frame and stats
host regressions retained. Native Android API30 synthetic sealed-state/notification
stop and default-off UI tests added but not run; earlier fresh Robolectric/Maven
dependency restoration remained blocked. Physical microphone, actual OPPO
JobScheduler behavior, radio/battery, hardware keystore and notification runtime
not tested. No data, production R2, phone, credentials, or release signer touched.
