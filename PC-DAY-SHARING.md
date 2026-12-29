# Reciprocal PC day summary sharing (native ARM64)

This is a successor to v0.3.4. It adds a read-only, explicitly selected export of a local Windows collector day to an enrolled Android phone over the native authenticated worker. The Windows collector stays unchanged; no automatic transfer, cloud account, production credentials, or precise route access is added.

## Native desktop workflow
1. Launch with the explicitly approved local collector folder and civil date, plus native relay mode.
2. Open **Share PC day** on the native dashboard or Paired stats page. The displayed preview is the latest read-only local snapshot, not a promise that the journal cannot change. A fresh bounded reader call occurs in the native worker at the explicit send action.
3. Check enrolled phones (local owner-pinned registry only); choose one eligible phone that has both receive and stats capabilities. Unpaired/revoked/self/desktop targets are denied. A local status check is not a network verification.
4. App labels are off by default and reset on a new recipient/date or registry action. The selected PC civil day and local observed/unknown totals are explicit. This release shares aggregate-only foreground/idle/locked and coverage totals, latest battery sample when available and optional per-app totals; it does not expose absolute file paths, domains, raw activity intervals or exact movement routes. **Share selected PC day** is the explicit action, not a background sync.
5. A worker snapshot distinguishes queued/uploaded/awaiting recipient/offline, and only a verified signed recipient receipt can mark delivery. Outgoing summaries are local-only protected queue metadata; choose one queued summary to retry the same immutable encrypted transfer. No re-read or replacement of the original transfer on retry. Stop waiting does not promise cancellation of a remote commit.
6. Review the receiving phone's selected Windows PC summary separately from the phone's own metrics. Aggregate data does not establish simultaneous-device overlap.

## Safety and provenance
The worker accepts a narrow operation with exact approved local folder, day, recipient and app-label choice; it reads its own pinned, bounded DPAPI journal helper, not arbitrary raw summary JSON supplied by the native UI. Source identity and revisions are worker-owned. Exact selected date/time-zone, coverage and missing-value semantics are checked; unknown values remain unknown. Explicit queue/list/retry scopes, owner-signed registry, immutable encrypted transfer and signed receipt remain the boundary. Desktop and Android data types are distinct, Windows foreground vs Android screen use.

## Cloud QA
Physical Windows/OPPO runtime remains untested. Host tests exercise native UI enablement, stale source/device denial, opt-in apps, exact output response and receipt/coverage semantics, same-ID retry. Actual cross-language transport and aggregate projection verification are recorded in the native worker and Android source manifests. No personal data is used.
