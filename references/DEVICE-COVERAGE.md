# Observatory: Android 11 device coverage and evidence
Target: Android 11 (API 30); OEM variants including ColorOS, no root or bootloader unlock.
This is the lab branch's source contract, not a claim that the reference handset has granted
every permission or that its hardware exposes every sensor.

| Area | What the collector / UI supports | Meaning and limits |
| --- | --- | --- |
| Screen and apps | Estimated screen interactive time, unlocks, completed session extrema, foreground app time and opens, daily hourly rhythm and 7/30/90 day trends | Usage Events require owner-granted Usage Access. The database cannot reconstruct missing events; foreground durations and opens are estimates, not all touch activity. |
| Notifications / WhatsApp | Allowed package-level callbacks by hour/source, local exclusions, debounced generic WhatsApp activity signal | No notification text, OTP, SMS or message content. A callback isn't a message count. Muted/foreground chats may not generate callbacks; browser checks remain best-effort. |
| Calls | Permitted call-log direction, duration, time, local names/history, pseudonymous summary | Optional Call Log grant. No recording, SMS, or access to other apps' private stores; precise raw metadata stays encrypted on the device. |
| Network | Mobile and Wi-Fi received/sent bytes, per-UID rankings | Android may group apps under one UID; no packet sniffing, fake live throughput or per-app destination URLs. Usage Access is required. Paused intervals may make a report unavailable. |
| Battery | Sampled level, temperature, plug/unplug changes, estimated plugged time and equivalent discharge | Equivalent discharge is not hardware battery cycle count, battery health or capacity. Explicit tracking gaps are not connected. |
| Location / steps | Optional precise local route, scale, segment breaks, altitude/speed fixes, observed counter deltas and distance estimates, movement-classification estimates | Background location permission and visible tracking service required. Public offline OSM basemap where a locally loaded map region covers the complete track; no map server or raw route uploads. Sparse/inaccurate fixes, inactive sensors, force-stop and missed steps break coverage. GPS speed/steps cannot reliably distinguish every auto, walk, public transport or vehicle; classify uncertainty rather than invent it. |
| Motion sensors | Short accelerometer / gyro intensity windows, counts | Not continuous raw waveforms or proof of step-counter coverage; some hardware may lack a sensor. |
| Playback / camera | Media-session active intervals, screen-off/on playback estimate and camera-folder additions count | Supported exposed media sessions only; no track titles, audio, photographs, content inspection. Camera additions don't prove shutter presses. |
| App inventory | Visible installed/system apps, install/replace/remove observations, local search, recorded permission grants; inactivity candidates only after adequate coverage | Grant does not equal current permission use. Per-app live camera/mic/location access history and complete system logs aren't accessible through ordinary Android 11 APIs; no privileged bypass. |
| Sound | Observed index/max for media, ring, notification, alarm, voice call and system, discrete time history | Read-only observations, not continuous sound-pressure or recording. Unknown maximum marked unknown. |
| Device / collector | Storage available, RAM available, own PSS, low-memory/power-saver flags, listener/service state, local diagnostics | Public app-visible signals and own app diagnostics, not a complete OS audit/logcat of other apps. |
| Sync and backup | Encrypted retained device records; authenticated aggregate outbox, network-constrained retry, explicit size-limited transport projection; local encrypted backup and restore; portable read-only MCP | Raw routes, raw call metadata, secrets and backups never sent to public repos. A projected report explicitly marks incomplete detail. Android jobs can defer or be killed; real signal/receipt health requires device and server verification. |

## What remains intentionally unavailable
- Continuous systemwide activity/permission-use logs, unrestricted access to
  private app data, SMS/OTP content, and hidden background tracking. An app
  cannot bypass Android's permission and foreground visibility safeguards.
- Guaranteed every-minute collection or exact location/step/transport estimates
  on ColorOS while the system sleeps, reboots, revokes grants, or force-stops
  the app. Android and OEM scheduling can defer tasks.
- Physical device battery cycles, true energy impact, actual frame deadlines,
  and exact step/location hardware capability until measured on a supported handset.
- A street map outside the bundled or user-imported offline region. A trace-only
  fallback is used outside map coverage. Region downloading is not automatic; see
  [offline map packs](offline-map.md).

## Primary Android documentation
- [UsageStatsManager](https://developer.android.com/reference/android/app/usage/UsageStatsManager)
- [NetworkStatsManager](https://developer.android.com/reference/android/app/usage/NetworkStatsManager)
- [Motion sensors and step counter](https://developer.android.com/develop/sensors-and-location/sensors/sensors_motion)
- [Background tasks](https://developer.android.com/develop/background-work/background-tasks)
- [Doze and app standby](https://developer.android.com/training/monitoring-device-state/doze-standby)

Testing scope: the overnight native View harness uses fictional telemetry and
host Android API 30 graphics, with real gesture/selection/layout callbacks.
It is not a booted Android guest or a physical ColorOS device. The isolated lab
APK has no runtime permissions, network access, receiver or background service.
