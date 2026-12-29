# Android paired day summary (lab, source only)

Entry point: Devices → Share day summary with desktop → choose the date → choose
an owner-approved desktop → optionally include app names → Send selected summary.
Opening the screen, changing dates, or selecting a device does not upload anything.
There is no automatic export or new collection permission. If offline or an endpoint
is not installed, the encrypted queue retains the explicit action; the Transfers
screen allows a retry or receipt check. Uploaded is not delivered.

## Protocol and scope

Existing owner-pinned signed registry, current enrolled local key, send + stats scopes
and recipient receive + stats scopes; recipient must be a non-revoked desktop.
Recheck exact registry at staging and the existing session verifies current registry and
endpoint throughout transport. No new URL, credential, public data or backend contract.
Manifest kind stats, encrypted metadata MIME application/vnd.observatory.stats-v1+json,
filename obs-stats-YYYY-MM-DD.json. The signed object {doc,signature} is bounded to
192 KiB and uses P-256 OBS1-STATS over canonical UTF-8 JSON. Dedicated per-device
deterministic collector source UUID, monotonic revision persisted before staging.
Encrypted original report is not changed; ECDH/HKDF/AES-GCM ciphertext queued by
existing RelayFileQueue. Server commit is not delivery; signed recipient receipt
required. User retention policy remains independent; no data automatically deleted.

## Authoritative data projection

Read Store.dashboardStrict for the user-selected date. Reject damaged/marked-incomplete
cache, missing date, timezone mismatch, non-civil-day start, invalid period,
future data. Dates are looked up in the current local date-key convention, then the
cached report's original timezone validates the exact civil bounds (incl. DST).
Missing measurement is null, never substituted with zero. No reconstructing screen
intervals from hourly buckets: source_kind aggregate, intervals[]. Screen on time
requires authoritative usage access, positive observed event count and bounded observed
screen-state coverage; known coverage and unknown remainder use the whole civil day.
Foreground app labels/durations optional, default off, no package names or paths;
dedup same label, 128 UTF-8 bytes max label and 128 rows max; omissions marked
apps_truncated. App durations are foreground estimates, not exact per-screen intervals.
Steps must be positive observations (zero may mean sensor unavailable); step distance
derived from existing estimate. GPS fixes/coordinates are never projected; route always
null, route_truncated false. This v2 schema does not carry GPS count/coverage or
location history; maps remain local. Health carries recent observed RAM/storage
and battery sample within same civil report interval; inconsistent sample timestamps
are not combined, and network totals are aggregate for report period when available.
No raw routes, call contact names, notifications, package IDs, file paths or raw
telemetry; no new capture, no automatic sharing or device-owner permission escalation.

## Verification

API30 source compilation using official Android SDK platform-30_r03 and ECJ 3.38
passed. Host new StatsExportProtocolTest: 20 checks passed, including typed projection,
unknown/partial-day, scope denial, report damage/day mismatch, app cap/omission,
privacy allowlist, P-256 signature, ECDH encrypted stats staging, exact decrypt and
signed receipt. Java signed synthetic vector interoperates with the native worker
test contract; native C++ and actual relay checks are separately reported by those
component owners. Native Android11 Robolectric tests are added (actual encrypted
SQLite cache, explicit selection and click, revision, no endpoint offline queue,
privacy and unpaired state). Runtime test not completed in this cloud session:
Java Maven direct resolver DNS failure, proxy refusal; restricted official-artifact
loopback mirror successfully retrieved initial POM but serial artifact retrieval
too slow for this checkpoint, stopped without claiming pass. Maven command:
from tests/native/media resolve pom dependencies, extract official AndroidX
monitor and Espresso AAR classes per README, then run
mvn -Dmaven.repo.local="$PWD/repo" -Dtest=StatsExportNativeTest test.
No physical OPPO, real user data, production server or original release changed.
