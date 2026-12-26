# Observatory lab / release handoff

The overnight research branch is a candidate, not an update for the installed
collector. All example observations are fictional. Do not install an APK
signed with an unrelated certificate over the real package.

## Safe visual review

- The offline Lab APK uses `dev.observatory.probe.lab` and intentionally has
  no manifest permissions, receivers, services or network collection. It does
  not share storage, keys or settings with the installed personal app.
- The lab asset is an invented fourteen-day dataset. It seeds encrypted SQLite
  once, opens the latest sample date (even if opened later), and supports
  theme changes and date/history interaction. It does not request pairing.
- Build it with `tools/build-preview.sh <synthetic-fixture.json> <output.apk>`
  and the documented Android SDK, ECJ and test-only signing environment.
  Verify the manifest and signature with `aapt2 dump permissions` and
  `apksigner verify --verbose`. The disposable lab signer is not the real
  release signer.

## Reproducible host validation

`tools/verify-lab.sh` compiles Android API 30 source and runs pure JVM,
backend/agent-bridge and Python tests without touching live services. Set
ANDROID_JAR, ECJ_JAR and JSON_JAR (org.json:json Java runtime, 20240303).
The separately delivered native-host QA harness covers Android Views,
gestures, native graphics rendering, synthetic encrypted SQLite and staging
tests. It uses a software master key only for tests. It cannot validate
physical-device security hardware or OEM job scheduling.

Full Android emulator boot could not be completed without hardware
virtualization in the cloud. Do not present native-host graphics captures as
an instrumented emulator run or Android 11 handset screenshots. Record final app and
source hashes, exact test results, fixture and settings.

## Production recovery and next device test

The original development app-signing key was not recoverable after a cloud
computer reset. Android requires the matching signing certificate to install
an update of the same package. Main and prior source release tags are retained;
a source bundle does not contain signing material. The user's existing
installation is unchanged by the overnight work.

1. Do not uninstall, clear app storage, rotate the device encryption key,
   or overwrite the original application.
2. If original signing material is recovered from an authorized backup,
   verify its certificate against the installed APK and last delivered
   release before signing an in-place update. If not, don't attempt to
   bypass Android signature checks.
3. If the installed version supports portable encrypted backup (0.4.0),
   export a password-protected local archive, verify it by restoring to a
   separate new package with a separate key, compare counts and representative
   dates, and only discuss migration when the owner's private data is safely
   preserved. Earlier app versions may lack export; retain them until a viable
   authorized recovery exists. Never put archives, passwords or keys in Git.
4. Test on the actual Android 11/ColorOS phone: build launch, scrolling/filter
   flow, real permission grants, overnight battery and background service,
   pause/resume, offline outbox retry and a confirmed aggregate receipt.
   Use `tools/profile-ui.md` to measure device frame timings with the user's
   permission. Sensor availability and step/route accuracy require actual
   observations, not inferred data.
5. Keep a user-controlled, encrypted offline backup of the real signing
   material and establish a separate repeatable test-release process. Restore
   authenticated backend read access separately: neither a signing key nor
   a source bundle substitutes for a scoped read credential.

References:
- https://developer.android.com/studio/publish/app-signing
- https://developer.android.com/training/testing/local-tests/robolectric
- https://developer.android.com/training/testing/fundamentals
- https://developer.android.com/codelabs/android-macrobenchmark-inspect
- https://developer.android.com/topic/performance/vitals/render
