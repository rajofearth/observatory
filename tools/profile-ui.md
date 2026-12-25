# On-device UI timing (developer test)
The native host renderer is valuable for layout/interaction and relative
Java allocation tests; it cannot measure handset display deadlines. When a
real device or booted emulator is available, use the isolated offline preview
package, not the personal collector. No production data or additional
application permissions are required.

```sh
adb devices
# Use the serial of your deliberately selected test emulator/device.
adb -s TEST_SERIAL shell dumpsys gfxinfo dev.observatory.probe.lab reset
# Interact with the preview: switch modules, scrub the route, open trends,
# change dates and filters. Avoid screenshot recording during timing.
adb -s TEST_SERIAL shell dumpsys gfxinfo dev.observatory.probe.lab framestats > /tmp/observatory-lab-frames.txt
python tools/frame-stats.py /tmp/observatory-lab-frames.txt --refresh-hz 60
```

Use the actual display refresh rate. Repeat baseline and candidate on the
same device, OS, fixture and refresh rate, with a cold run and several warmed
runs. The framestats ring buffer limits which frames are retained; distinguish
first layout/flagged frames from steady-state interaction and do not equate the
count over the nominal period with a true display-jank rate. Report p50/p95/p99,
sample counts, omitted flags, and conditions. Do not upload raw timestamps or
any personal application data. For deeper investigations use an Android Studio
system trace or GPU rendering profiler.

Primary Android references:
- https://developer.android.com/topic/performance/rendering/inspect-gpu-rendering
- https://developer.android.com/reference/android/view/FrameMetrics
- https://developer.android.com/studio/profile/jank-detection
