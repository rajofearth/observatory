# Observatory | native Windows exploratory concept

> **Not an approved UI direction.** These layouts were an initial exploration and are retained for reference only. Do not inherit their sidebar, tabs, palette, typography, card arrangement, navigation or interaction model merely because they exist. The owner requested an independent design process from the full functional brief. Follow [the design brief](../DESIGN_BRIEF.md) and [the canonical product vision](../PRODUCT_VISION.md).
**Purpose:** one private place to reconstruct the day across personal devices, inspect evidence and make decisions. These eleven editable SVG boards use fictional data only. They describe the target UI; they are not a working application, measurement, private record or production build.

**Authoritative requirements:** [PRODUCT_VISION.md](https://github.com/rajofearth/observatory/blob/661f0735/docs/PRODUCT_VISION.md) (repository canonical product vision). This visual blueprint is subordinate to that document.

## Information architecture
- **Today**: date/range navigation, shared time axis, aligned Windows/phone lanes; app, travel, media, journal and resource events. Unique device-use time is union of observed intervals; overlap and missing coverage independently shown. Click a selected interval/event to open its exact date, source and detail screen.
- **Devices**: paired identities, per-source availability and local capture state, last verified observation vs relay freshness, scoped grants, outbox. Pairing does not imply access to every source.
- **Activity & resources**: separate live and historical modes. Overview shows whole-system resource history, Processes shows selected time interval with CPU average/peak, memory working set/private bytes, GPU if supported, disk/network bytes. Windows & apps tracks foreground duration and optional local titles; Websites reports domains only by default, not full URLs/page contents. Row selection opens inline details, graph interval selection changes table. Clearly distinguish not sampled/unavailable from zero.
- **Places**: automatically loaded actual basemap (online with cached/bundled offline fallback) with encrypted private route points, visit labels and time range; gaps stay gaps rather than interpolation. Click visit or select interval to inspect exact observed points.
- **Spending**: authorized notification-derived transaction records and imported sources; category totals, uncategorized review, duplicates, source coverage. No account credentials, OTPs or bank balance inference.
- **Media**: actual observed playback and reading contexts, session lists and duration; titles only if available. Foreground vs background is not measured attention.
- **Journal**: user explicitly starts/stops visible recording. Session list, verified audio, playback, time-coded transcript, notes, retention; separate per-session consent for transfer and explicit selection of local or user-authorized transcription. No continuous recording or inferred psychological diagnosis.
- **Files**: explicit folder grant/expiry, grid/list + breadcrumb, bounded thumbnails, selection, choose destination before transfer; verify checksum and receipt; no silent gallery traversal or copying.
- **Settings**: pause collection, per-source permissions, paired identity and grants, encryption/export/retention. Suggested actions are proposals, not automatic changes.
- **Intelligence inspector**: context-specific evidence alongside Today or an inspected event. Show exact time range, source, missing samples and confidence/provenance; unsupported signals stay unknown; suggested action links to the owning screen rather than a generic chat panel.

## Visual and native behavior
Use Windows 11 system-following light/dark colors and Segoe UI Variable. The supplied dark design system uses #121416 background, #1b1d20 sidebar, #1e2225 surfaces, #292e31 selected state, #373d40 lines, #eef1f2 primary type, #a6b0b5 secondary type, #85cabe accent; blue CPU/PC, violet recording/media, amber missing/stale and red failure. Labels/patterns distinguish states without color alone. Title 28px, section 19px, body 14px, metadata 12–13px; never shrink to fit. Spacing 8/12/16/24px; 7–8px surface corners. Standard OS window chrome and accessible controls; icon family coherent.
 
Expanded rail 222px at 1440×900 logical size; at ≥1280 show main + contextual inspector, 1101–1279 reduced expanded rail and collapsed/replacing detail pane, 641–1100 compact icon rail with accessible names and one active detail pane, ≤640 flyout nav. Use responsive constraints, not scaled pictures. Tables support horizontal scroll, hide low-priority columns only when details keep them accessible. Minimum review 800×600 and 1440×900 at 125/150/200% DPI. Date/filter selection follows the screen, back restores scroll and selected row. Tab/Shift-Tab, arrow list navigation, Enter, Esc and Ctrl+K; status announcements, screen-reader textual chart summaries, visible focus, high contrast; no decorative motion. Stable 120–160ms detail transitions if motion allowed. Paint diffs only, coalesce samples and avoid full redraw/flicker.

Use Argus's native Rust/GPUI architecture idea: source collection, scheduler/query orchestration and UI render separate. No production WebView2/Node. Keep verified native C++ relay worker as independent bounded operation subprocess if compatible. Host adapters never start unsolicited collection. Stable keyboard-focused table rows, sort/filter states; real status names rather than card clutter.

## Local-first model and uncertainty
Versioned event envelope with source pseudonymous ID, type, UTC time/interval, local timezone, provenance, revision, coverage, permissions; query derived summaries and persist local encrypted records. Signed peer identities, independent scoped grants, authenticated protected relay; credentials and private raw records never in public repo. Transfer states: queued, active, verifying, receipt, complete; interrupted means uncertain until confirmed. Revocation blocks future access, not magically remote deletion.

Historical process identity is PID plus start timestamp (avoid PID reuse); CPU percentage denominator explicitly normalized, sampled utilization not instantaneous. Sample interval and coverage persisted, time-weighted averages and max distinct. GPU engine/adapter capabilities, process disk/network counters measured only where supported. Pause/idle/sleep/gaps separated. Never sum simultaneous device intervals as unique usage. App foreground duration and background resource consumption separate. No keylogging, screenshot scraping or unrestricted file paths.

## Non-happy states
First-run: local-only disabled capture, explain permissions and scope, skip pairing. Empty data: explain source/range missing, no false zero. Offline: last verified cache labelled stale, explicit retry. Permission denied: exact missing category, user-controlled settings link, no repeated dialog. Loading: keep verified last data/stable layout and scoped progress. Transfer failure: bounded retry, uncertain status until verified, no claim of success. Source unsupported: dash with tooltip and explanation. User-controlled journal: stopped means no mic; stop and cancel transfer independent. Intelligence must cite evidence and handle insufficient coverage.

## Build checkpoints
1. Native shell, source navigation/date state, focus/high DPI/no flicker during repeated samples.
2. Event store, per-source coverage adapters, query cache, Today/Devices and historical process evidence.
3. Places/media/window/domain histories; measure idle CPU, memory, disk, query latency and missed samples on Windows ARM64.
4. Journal & Files with exact identity/grant/receipt/offline resumption tests using safe fixtures and explicit physical-device consent.
5. Spending records and intelligence with evidence and suggestion controls. Real native dark/light checks, keyboard, DPI, empty/denied/offline, no performance claims from this static design.

## References
- [Argus native architecture](https://github.com/Ray-lea/Argus/blob/main/docs-en/architecture/README.md): separated sampling, orchestration and native GPUI rendering.
- [Argus comparison with Task Manager](https://github.com/Ray-lea/Argus/blob/main/docs-en/start/comparison.md): resource and process coverage.
- [Windows NavigationView](https://learn.microsoft.com/en-us/windows/apps/develop/ui/controls/navigationview): adaptable left navigation, back and compact variants.
- [Windows CommandBar](https://learn.microsoft.com/en-us/windows/apps/develop/ui/controls/command-bar): stable commands and overflow.
- [Microsoft Task Manager accessibility](https://support.microsoft.com/en-us/accessibility/windows/use-a-screen-reader-to-navigate-windows-support-tools): process and performance structure.
- Product Design Playbook and Batu toolkit: focused hierarchy, date-craft, data-formatting, chart-motion, table-behaviors, focus-flow, responsive-strategy and interaction-states.

## Authorized native alarms and device actions
Add Actions as a destination for reviewed actions, scheduled requests and receipts, linked from intelligence or agent proposals. No redundant clock app: a signed scoped action contains explicit peer, target local time/date, timezone, label, action ID and expiry. Android validates owner, scope, fresh expiry and duplicate replay; invokes the Android Clock alarm intent (`AlarmClock.ACTION_SET_ALARM`) with permitted fields; respects OS/app requirements and foreground user confirmation. `SET_ALARM` permission and handler availability must be verified, and skip-UI is not assumed across OEMs. Clock opening or request dispatch is distinct from confirmed scheduling; if OS confirmation cannot be read, report request handed to Clock, confirm on phone. An offline or stale request expires rather than silently setting a late alarm. Only explicit owner authorization permits adding or changing alarms. A separate log shows exact result and timestamp, never fabricated confirmation. This design does not implement alarm handling.

Reference: [Android common intents — alarm clock](https://developer.android.com/guide/components/intents-common#Clock).
