# Device Probe 0.1.0

A native Android capability test for the Android 11 reference handset (Android 11, API 30). This is a diagnostic milestone, not the final always-on personal observatory. It starts no collection automatically except local capability inspection while its activity is open. No Internet permission; no accounts, uploads, message content, phone numbers, location coordinates, or other personal data records are collected by the notification listener. Optional usage, media and call-log probes expose aggregate counts only. The exported JSON also includes the phone model/build/security patch, hardware and current diagnostic values. Review it before sharing.

## Your phone test

1. Install `Device-Probe-v0.1.0.apk`. Open it, wait until the report says updated, and optionally save the initial JSON to Files.
2. Use the clearly labelled buttons to grant **Usage Access**, **Notification Access**, activity recognition (optional), foreground location, media inventory and call log (optional). For background location, use App info > Permissions > Location > Allow all the time if offered. If the OS refuses a permission, do not bypass it. The app records the limitation.
3. Tap Refresh. Tap **Sample motion sensors for 5 seconds** while holding/moving the phone. Tap **Test GPS fix** outdoors with Location enabled, and wait up to 45 seconds. GPS coordinates are never saved or exported; only quality/availability.
4. Tap **Start background job test**, then **Start 30-minute WhatsApp signal test**. Lock the screen and use the phone normally for 20–25 minutes. If convenient, arrange for one normal WhatsApp message to arrive; do not forward any message contents. The probe counts callbacks, not actual messages. Reopen and tap Refresh; save or share the JSON. On another run, repeat the job test across a reboot if comfortable. Report any permission or ColorOS setup problem; don't disable your phone's global security settings.
5. Use **Save JSON report to Files** to produce a document you can attach to Clanker. Or share the JSON text via Android's share sheet. The probe itself cannot send it out.

The notification listener ignores all packages except exactly `com.whatsapp`, never accesses notification extras or content, and only counts callbacks during a manually started 30-minute test. It can be disabled from Android Notification Access settings. The two OS jobs test delayed/reboot-persisted execution; timing is best effort. No ongoing location service, exact alarms, SMS permission, or root/ADB access.

## Build

- Java 8 language level, compile SDK/target 30, min SDK 29; no AndroidX dependencies, no Gradle required.
- Download official Android SDK platform 30 and Android SDK Build Tools 35.0.0 through SDK Manager or Google's Android repository. Verified build toolchain: platform-30_r03 and build-tools_r35_linux, Eclipse ECJ 3.38.0.
- `build.sh` takes `ANDROID_JAR`, `BUILD_TOOLS`, `ECJ_JAR`, `SIGNING_KEY`, `SIGNING_ALIAS`, `KS_PASS` from the build environment. Local signing keys and passwords must not enter the repository. The supplied APK is signed by a dedicated development key; rebuilding with a different key cannot install as an update to that exact build. Set your own release key for production.
- `tests/dev/observatory/probe/ProbePolicyTest.java` exercises the notification allowlist and test-window policy without Android dependencies.
- `build/` and `private-signing/` are excluded. No telemetry, account tokens or device-specific data belongs in GitHub.

## Verification scope

The code compiles using Android 11 SDK stubs; D8 creates classes.dex; AAPT2 processes the manifest/resources; zipalign and apksigner verify the signed package. Eight JVM scope tests check that SMS, other packages, disabled tests and expired windows are rejected. Actual Android launch and ColorOS device results remain to be tested on the reference handset. No emulator/hardware is available in the build environment.
