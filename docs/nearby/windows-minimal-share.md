# Nearby share — Windows presentation

## The design

A compact native Windows share surface, not a transfer dashboard. The one
prominent idle action is Choose files. Discovery status and a contextual hint
are intentionally quiet. Do not show empty lists, progress tracks or percentage
labels merely to fill the window. Show the nearby devices when discovered, and
file rows only when chosen or queued. The same trusted-device and pairing
semantics remain.

State-gating:
- Idle/discovery: Choose files, More, discovery status, contextual hint when
  no peers. No transfer indicator.
- Selected/discovered: only actual file and peer rows, no empty panels.
- Preparing/verification: concise status and Pause when genuinely busy.
- Transfer: filename and actual byte progress, aggregate only for multi-file
  totals, existing measured speed and ETA; no idle progress.
- Waiting: status, queued files; no empty progress tracks.
- Receipt: concise file(s) delivered/saved confirmation, no progress bars.
- More: trusted devices/revoke, pause/resume receiving, open saved files.

The native HWND button and listbox controls remain keyboard-accessible, using
owner-drawn paint, existing Segoe UI type, focus outline, modest neutral borders
and one blue action accent. No browser/webview, framework, new dependencies,
transport or Android changes. Window is smaller and resizable. Native physical
DPI/keyboard and transfer tests are still required after the cross-build.

References reviewed (no code or visual assets copied):
- Damir Sokolovsky, [Unslop](https://github.com/heydamir/unslop), CC BY 4.0;
  product-derived direction, quiet chrome, intentional spacing and useful states.
- Batu, [interaction states, focus flow, typography and UX writing](https://github.com/batuhankarasakal/Skills).
- [LocalSend](https://localsend.org/): choose files, discover a peer, share;
  no configuration wall in the normal flow.
- [Windows nearby sharing](https://support.microsoft.com/en-us/windows/experience/connectivity-networking/share-things-with-nearby-devices-in-windows):
  choose actual files and then nearby recipients.
- [Windows Fluent controls](https://learn.microsoft.com/en-us/windows/apps/design/controls/index):
  native familiar file picker, primary/secondary buttons and interactive lists.

## Verification

The pure C++ presentation policy is tested in
`windows/native-worker/test/nearby_presentation_test.cpp`. It is also called
by the existing native contract gate. Tests cover 14 combinations including
idle polling, offline, files-only/peers-only, ready, one/multi-file progress,
waiting, receipt and notices.

Physical gates: compare idle screenshot, keyboard tab/space and More menus,
selected-file + discovered peer rows, pairing prompt, live progress plus
speed/ETA, pause/resume, completion receipt, delivery verification, minimized/
restored window and real Windows scaling. Do not report these as passed from
a Linux x64 PE cross-build.
