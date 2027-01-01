# Observatory real dashboard source adapter — review 059

## Root cause and data boundaries
Baseline `b1aab73315f276911998b142cad7fd086a2049a6` legacy executable treats no arguments the same as `--fixture`. It seeds `pcBase`, `phoneBase`, `seedModel()` and labels fictional data. Only `--collector-scope <absolute path> <civil day> [--native-relay]` reads actual reports. GPUI prior UI documented the ordinary collector location `%LOCALAPPDATA%\ObservatoryPC` but required explicit manual path confirmation. The user chose actual-data default: new WinUI should instantiate `makeWindowsProvider` without `--fixture`; explicit fixture switch alone calls the separate fixture provider constructor. Never silently switch to fixture when the real scope, reader, pairing, source or worker cannot be verified.

No user telemetry was accessed during development. The Android stable Nearby backport's ordinary-file SAS pairing is **not** authorization for stats, audio, control, photos, device history, cloud telemetry or a new enrollment. The existing owner-authorized relay worker has an independent signed registry and `relay:stats` scope. Its local `status`, `stats_list`, `stats_read`, `list_queue` operations validate exact identity/revision and DPAPI data; no network is performed by this adapter. If no locally verified phone summary exists, state is unavailable. The existing explicit enrollment/import/receive actions may be invoked by a separate user-approved UI control using the existing worker contracts in `../native-worker/docs/WORKER-CONTRACT.md` and `../native-ui/PAIRED-STATS.md`; do not infer consent from Nearby or invent a new credential path. Persistent connection agent can populate the existing verified store only under authorized scope. No collector startup/permission/enrollment change, no exported backups, no live endpoint fetch.

## C++17 consumer (WinUI C++/WinRT)

```cpp
#include "../data-provider/dashboard_windows.hpp"
obsdash::WindowsConfig cfg;
cfg.readerSha256 = PACKAGE_READER_SHA256;  // exact packaged obs-journal-read.exe, generated at build time, NOT computed/trusted at runtime
// Empty collectorScope selects the known current-user LocalAppData/ObservatoryPC convention.
// An explicit owner-approved absolute collector folder can override it.
auto provider = obsdash::makeWindowsProvider(cfg);
// Use worker/background thread, serialize refresh calls. Marshal shared pointer to UI dispatcher.
auto snapshot = provider->refresh("2027-01-01", obsdash::nowMs());
// Set persistent layout and replace only changed data collections by each source revision.
if (snapshot->windowsTimeline.state == obsdash::State::Ready && snapshot->local) {
   auto& spans = snapshot->local->spans;  // exact recorded intervals, UTC milliseconds
}
```

Build links native Windows shell/COM/crypto as existing reader/worker does (`Shell32`, `Ole32`, `Bcrypt`). The included native worker IPC uses the existing compiled `../native-ui/core/worker_pin.hpp` SHA pin. Keep packaged worker and reader binaries matched; missing/mismatch is an explicit error. Never substitute an arbitrary binary or disable pin verification. Windows adapter holds reader handle without write/delete sharing across the executable check and isolated bounded read. The reader opens only exact `timeline-YYYY-MM-DD.journal` and `health-YYYY-MM-DD.journal` under authorized folder, validates DPAPI and safe paths, does not enumerate private files, rejects malformed records. Metadata stamp (file ID, size, mtime) reuses last verified unchanged records; when append occurs, next read checks exact bounded initial snapshot. Old-day snapshots never leak into new selection. No disk-side cache created by this adapter.

`refresh` is synchronous by design, call it OFF UI thread. Each native reader can take up to 8s and worker op up to 4s. Never overlap or block UI; schedule next poll after prior completes, not on every animation frame. Local journal metadata avoids re-decrypting unchanged inputs; WinUI should sample no more frequently than ~2–5 seconds or on date/scope change, and maintain stable object identity/scroll positions. `revision` monotonic in a provider's lifetime; each source revision increments only when source data or availability changes, not when timestamp/progress polling alone is unchanged. Immutable `shared_ptr<const DashboardSnapshot>` can leave previously displayed values present while a refresh is pending, with scoped loading indication. Date changes create a separate snapshot; discard stale async results from older date selection. `latest()` returns last published shared pointer, `selectPhoneSource(device,source)` changes explicit phone selection (UUID pair; empty clears). One locally verified source may auto select; multiple remain a real selection choice, never merge implicitly.

## Field mapping and truthfulness

| WinUI route | Snapshot/data | Source/availability rule |
|---|---|---|
| Today/overview | `combined.local`, `combined.remote`, `windowsTimeline`, `phoneSummary` | Windows foreground and Android screen metrics kept separate; exact interval coverage; union and overlap withheld — no explicit journal↔enrolled desktop identity binding; never sum as unique use. Null is unknown, measured zero only from verified recorded data. |
| Timeline | `combined.spans`, `local.spans`, optional `remote.base.spans` | UTC ms clipped to selected India civil day; phone aggregate has no invented timestamps; only aligned exact interval data appear in combined timeline. |
| Apps | `combined.apps` (`slot`, `app`, `basis`, `usedMs`), `phoneApps` | Separate desktop foreground and authorized signed phone aggregate; truncated phone flag in remote details; never infer app names. |
| Device health | `local.samples` (`cpu,battery,memory,rx,tx` optional), `windowsHealth`, `liveHealth`, `remote.details.health` | Historical encrypted Windows samples; current CPU delta via GetSystemTimes (first sample null), RAM via GlobalMemoryStatusEx; power via GetSystemPowerStatus, optional battery/AC. Live shown only on today's date. Phone latest sample timestamp real and stale after five minutes for current day. No unsupported GPU/disk metrics or arbitrary numbers. |
| Movement | `phoneMovement`, optional `remote.details.movement` | Verified signed steps/distance; raw precise route not part of summary, show unavailable rather than fictional map. |
| Devices/privacy | `pairing` + `phoneSources` | Local registry status, never assert network verified/live device. Revoked or no `relay:stats` blocks phone. Worker failure clears remote data (fail closed). Ordinary Nearby file pairing distinct. |
| Journal/media | `journal`, `media` | Unsupported/not requested by dashboard default; action requires separate existing grant and user choice. No mic/camera/gallery read. |
| Transfers | `transfer`, `outgoing` | Only local relay queue with verified receipt status; never call cloud inbox, auto send/resume or access file contents. Nearby native sidecar own transfer UI can provide real status while open. |

States: `NotConfigured`, `NoData`, `Ready`, `Stale`, `Error`, `Denied`, `Unsupported`, `Fixture`. `asOfMs` is actual reported/sampled timestamp when known; never manufacture. Phone aggregate schema does not provide an exact report generation timestamp; `verifiedAtMs` means **locally verified at**, not source/device sample time. `phoneHealth.asOfMs` is actual source sample timestamp. Same-day local verification error retains last verified source flagged stale, dates do not cross; remote permission revoked or current worker verification failure removes its projection. No data logs, raw exceptions, path display, credentials, background network request or public release. This is a source adapter, not a new collector or new protocol.

## Tests
`g++ -std=c++17 -O2 windows/data-provider/tests/provider_test.cpp -ldl -o /tmp/obsdash-provider-test && /tmp/obsdash-provider-test windows/native-ui/tests/fixtures/stats-java-vector.json`

Portable source gate passes explicit fixture vs production, no invented zero, existing typed signed Java response shape (worker trust boundary synthetic), 2h PC/3h phone counted separately, source revision updates independently, same-day stale preservation, date reset, malformed/identity wrong, revoked or missing scope clear phone, worker failure fail closed, multiple sources explicit choice, and only read-only IPC allowlist. Actual native collector/worker DPAPI runtime still requires future owner-approved exact build test with synthetic journal first. Tests use existing known synthetic Java vector, not actual user's data or network. No new permissions.
