# Observatory — official WinUI 3 rebuild (review)

New Windows UI using Microsoft's supported Windows App SDK 2.7.2 and native
C++/WinRT. The product uses a native NavigationView, standard XamlControlsResources,
lists, buttons, toggles, flyouts, ContentDialog, InfoBar and ProgressBar.
It does not force light/dark, use hand-drawn Win32 controls, a WebView or Node.
Windows theme/accent resources are inherited by default. Main window uses the official MicaBackdrop; the transient More flyout uses DesktopAcrylicBackdrop. WinUI controls fallback on unsupported hardware, high contrast or disabled transparency. No manual blur or hard-coded color.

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
- Nearby share is a native page backed by an independent current-user tray
  process. The frontend verifies the exact source-built sibling SHA-256 before
  launch, then uses its SID/session-bound control and revision event pipes.
  No sockets, discovery, trust or storage ownership lives in the UI. Chosen
  paths remain in the local view until an explicit recipient tap. Verified
  route and online state are separate; unavailable hosts do not become fake
  devices. Startup is off by default; Privacy and access exposes an explicit current-user Start with Windows shortcut to the exact SHA-verified Nearby agent only, with no arguments or privilege change. Windows Startup apps can override the registered shortcut; keep the extracted folder in place. Disable removes only the exact owned shortcut. No registration occurs until a user changes the toggle. The temporary COM shortcut fixture never accesses the real Startup folder. Enabling sharing or
  existing Tailscale is explicit; saved preferences survive closing the app.
- Native controls are updated only when immutable content changes. Real
  receiving/preparing progress is distinguished from queued encrypted files;
  completed delivery requires a signed receipt. The background host owns
  system notifications. Per-file and aggregate progress distinguish prepared, sent and verified bytes;
  observed rate and ETA are shown only when measured. Outbound pause/resume
  targets the exact queued file; stop preparing preserves already queued files.
  Pairing is limited to an attached UI client PID and a 30-second renewable lease. The exact independent host/IPC disposable
  fixture is mandatory alongside the full WinUI fixture; it also observes the actual disabled host through the production view adapter and checks immutable quiet-state identity.
- Native journal listing and verified metadata, encrypted inbox receive,
  scoped media catalog/folder navigation and verified range-based downloads,
  enrolled relay file queue/send/resume/receive, and PC-day sharing use explicit
  user actions and existing typed worker request gates. Enrollment start, save
  candidate, import signed approvals, registry/endpoint updates and cancel use
  the native file picker. Worker calls are bounded off the UI thread and receipts
  are shown only when validated. These action surfaces are source-complete for
  the listed flows but not yet compiled or physically verified; verified selected-item thumbnail preview, local media pagination and journal clip pagination
  are wired. More advanced interaction refinements and the advanced interaction refinements remain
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
