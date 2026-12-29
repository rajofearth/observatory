# Paired device summaries — native cloud QA

**Scope:** This is a successor to v0.3.3, not installed on any real device. Native ARM64 desktop uses OS Win32 controls, OS ICU civil-day boundaries, and a pinned isolated native worker. No browser/Node runtime. The local explicit Blood journal is read-only; no collector startup/configuration is changed. Android producer source is the real Store-based signed summary projection. No real credentials, files, telemetry or route points in tests.

## Operation
Launch with `Observatory-Native.exe --collector-scope <explicit authorized directory> YYYY-MM-DD --native-relay`. On Your day, select Stats sources. In an owner-enrolled workspace with a phone peer authorized for stats, choose a signed exported summary file (Import signed file), or explicitly Review incoming then Receive selected. The native worker verifies the owner's signed registry, peer scope, sender identity, ECDSA envelope, exact MIME and civil-day bounds before DPAPI storage; a remote delivery is not acknowledged until durable verification. Refresh Local summaries, select exact phone/source/revision, Load selected. A new date or relevant relay action clears prior loaded summary. No live enrollment/receiver service is auto-started. Legacy fixture launch remains fictional and cannot access actual paired stats UI.

## Semantics
- PC foreground and phone screen use are distinct measures. Chart timeline includes only aligned, recorded intervals, not invented phone timeline.
- Unique recorded use and overlap are computed only from exact intervals from both sources under the same owner/device selection and civil-day bounds; unobserved periods are unknown. Android's current aggregate-only exporter cannot provide overlap; combined unique remains unknown, never sums 2+3 into 5h.
- Separate per-device application durations, optional sharing, truncated marker, typed movement steps and estimated distance, Android latest sampled battery/available memory/storage and day network totals. Unknown values use —. No precise route coordinates shared or faked map.
- Read-only local metadata refresh is explicit. Signed source metadata/identity/revision are rechecked on load. Worker receives only scoped stats; generic file path refuses the reserved MIME. Worker identity is pinned by SHA256 before execution. No raw stats spill to stdout beyond exact selected verified read. GUI intentionally receives chosen document in memory; credentials and DPAPI store stay in worker.
- Local journal read failure marks prior snapshot stale; combined headline withheld. Explicit source selection does not assert unknown local gaps as zero. Source labels are not identity proofs; owner registry, device and source UUIDs and signatures are.

## Verified synthetic evidence
`tests/paired_stats_test.cpp`: actual P-256 signed interval fixtures; PC 2h, phone 3h, union 4h, overlap 1h, co-observed 2h; aggregate unknown union, timezone mismatch, missing coverage, identity/tamper/revisions, strict v2 details and precise-route rejection.
`tests/stats_ui_model_test.cpp`: strict exact worker metadata/selected response identity, revision, local-only requests and dedicated inbox gate.
`tests/stats_java_cross.cpp`: exact signed projection from Android's actual Java producer (stored aggregate fixture). Native P-256 verifies signature, passes actual worker response shape through UI gate, Windows 2h/Android 3h, overlap & union unknown, 1900 steps, 88% battery, two app rows, app opt-out and missing coverage remain unknown. This is host/UI-model evidence, not Windows UI runtime measurement.
