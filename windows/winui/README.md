# Observatory — official WinUI 3 rebuild (review)

New Windows UI using Microsoft's supported Windows App SDK 2.7.2 and native
C++/WinRT. The product uses a native NavigationView, standard XamlControlsResources,
lists, buttons, toggles, flyouts, ContentDialog, InfoBar and ProgressBar.
It does not force light/dark, use hand-drawn Win32 controls, a WebView or Node.
Windows theme/accent resources are inherited by default.

The app is framework-dependent. Install the matching official Windows App
Runtime 2.7.2 or later compatible 2.x (Microsoft-authenticated runtime).
For hosted build use WinApp CLI v0.9.0, the pinned winapp.yaml and MSVC v143;
build both x64 and ARM64. No user device build required. Real-data package must
include matching hash-pinned worker and journal reader siblings; existing 057
ARM64 worker/reader can be staged for the user's ARM64 Windows machine.

- Your day, Timeline, Apps, Device health, Movement, Devices and Paired stats
  use the real typed data provider with canonical read-only local collector
  scope, separated per-device totals, cached signed phone data, source
  availability and explicit source/date choices. Missing data is not a fixture.
- Nearby share is an integrated page with app-scoped controller, state-driven
  peer rows keyed by device ID, explicit file picker, device-tap send, actual
  pairing code confirmation, trusted revoke, receiving pause/resume and saved
  folder. Existing 057 transport functions are reused without wire or crypto
  changes. The app-session background controller remains alive during route changes. The UI posts commands to a bounded queue and receives deduplicated immutable snapshots; it never blocks on radio, file-transfer or trust operations.
  The separate persistent service/IPC migration is a follow-on, not complete
  in this review candidate.
- Active transfer progress only appears when active. Signed receipt success
  is one in-app notification and best-effort Windows app notification;
  no notifications from fixture mode. The UI checks immutable snapshots and
  changes only differing rows/properties, not rebuilding or painting pages.
- Native journal listing and verified metadata, encrypted inbox receive,
  scoped media catalog/folder navigation and verified range-based downloads,
  enrolled relay file queue/send/resume/receive, and PC-day sharing use explicit
  user actions and existing typed worker request gates. Enrollment start, save
  candidate, import signed approvals, registry/endpoint updates and cancel use
  the native file picker. Worker calls are bounded off the UI thread and receipts
  are shown only when validated. These action surfaces are source-complete for
  the listed flows but not yet compiled or physically verified; verified selected-item thumbnail preview, local media pagination and journal clip pagination
  are wired. More advanced interaction refinements and the persistent Nearby IPC host remain
  subsequent migration work. The previous UI remains available in Git for
  rollback. No public release.

## Build
Run winapp restore from this directory then
cmake -S . -B build -G "Visual Studio 17 2022" -A x64 or -A ARM64, then
cmake --build build --config Release. Hosted workflow is artifact-only.
Observatory-WinUI.exe --ui-smoke C:\Temp\result.txt is explicit fixture-only
control verification; never accesses real user data, nearby network or starts
a collector. Production default uses real sources only and does not start the
collector. Explicit date option --date YYYY-MM-DD; explicit override
--collector-scope ABSOLUTE_DIRECTORY. Verify physical theme transitions,
keyboard, pairing, transfer and notifications before any real release.

## Reference / licence
Microsoft WinUI repository (MIT), official programmatic C++/WinRT sample from
[microsoft/winappCli @ 35ff4521](https://github.com/microsoft/winappCli/tree/35ff4521c74961e2594006de57bbf87acafc5c36/samples/cpp-app-winui)
(MIT). The initialization and toolchain pattern is adapted; no copied product
UI assets. See THIRD-PARTY-MIT.txt. Windows App SDK runtime is Microsoft's
redistributable; retain its included notices and licensing.
Design review drew on [Unslop](https://github.com/heydamir/unslop) (Damir
Sokolovsky, CC BY 4.0), [Batu's design skills](https://github.com/batuhankarasakal/Skills),
Windows Fluent controls, and LocalSend's direct file-select/device-select flow.
