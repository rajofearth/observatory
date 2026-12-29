# Native signed paired aggregate summary ingress

A summary is an owner-scoped device-signed envelope {doc,signature}, domain OBS1-STATS. The v1 interval/aggregate schema remains readable; v2 typed optional app/movement/health details use exact schema, no raw GPS routes. Only explicit paired import or encrypted relay receive, active owner-pinned sender relay:send+stats and local relay:receive+stats, and device kind/metric consistent with the validated registry. Civil day boundaries are independently derived using OS ICU timezone data. Unknown values remain null; aggregate-only reports do not invent intervals. Future days fail closed. Limit 192 KiB, exact reserved MIME application/vnd.observatory.stats-v1+json and kind stats, encrypted filename obs-stats-YYYY-MM-DD.json binds to signed date.

Dedicated worker IPC:
- stats_import {source}: explicit local signed JSON file, never arbitrary remote path; returns stored/duplicate/stale.
- stats_list {day}: local active-device metadata only, max 128 summaries; no network.
- stats_read {device_id,source_id,day}: reverify signature under current owner registry, return only selected signed summary and provenance.
- stats_inbox {after?}: explicit network read, reserved stats transfer metadata only.
- stats_receive {id}: explicit authenticated encrypted receipt into private stats store. Generic receive cannot output stats kind or MIME, and generic native send cannot upload unsigned stats.
No automatic upload, polling, or broad media access. Revoked devices hidden/denied locally based on most recent verified owner registry; remote operations refresh registry.

Private DPAPI storage is separate from ordinary file/media control queues. Key is device/source/day with owner and local device entropy. Revisions monotonic per key: same signed document duplicate, stale older revision not overwrite, same revision different document conflict (no ACK). Higher revision atomically replaces only this authorized summary record. Durable DPAPI save/readback before receipt/ACK; receipt replay checks current record >= accepted revision and matching hash when equal. Bounded 1024 records / 64 MiB, 128 per day; receipt separate 2048 / 8 MiB budget. No automatic data eviction; cap fails closed. Explicit local stats import does not contact backend. No raw source files, coordinates, audio, or media paths persist.

Actual host verification uses exact synthetic Android v2 export vector and Java RelayHttp → isolated localhost Node relay → native C++ StatsTransport. Test-only host spool fsync/atomic journal + OpenSSL/libcurl, not the Windows DPAPI store. Genuine ARM64 worker builds with native CNG/WinHTTP/DPAPI and OS ICU (dynamically from System32), no NodeJS or WebView2. Physical Windows/Android runtime and production ingestion remain unverified. Existing folder scope worker preserved.
