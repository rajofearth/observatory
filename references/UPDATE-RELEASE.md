# Observatory 0.5 release and update channel

## Install without deleting existing data

0.5.0 is a real collector, package dev.observatory.probe.release (versionCode 6). It has a new permanent signing certificate because the original package signing key was not recoverable. Android treats it as a separate app; **do not uninstall the old Observatory**. It cannot access the old app's files, settings, Keystore, or pairing token automatically.

1. Open old Observatory and pause collection so two collectors do not report concurrently. Leave it installed.
2. If that installed version offers encrypted portable backup (introduced by v0.4), create a local password-protected backup, then install the new APK normally. In new Observatory, Settings → Restore backup, choose the file and enter its password. The portable archive format and SAF entry points are unchanged from stable v0.4; restore merges unique IDs. If the old version lacks export, preserve its app/data; automatic migration is unavailable.
3. In the new app, explicitly grant the data permissions you want and start collecting. To use cloud sync, pair again using the user's existing authorized write code. No old token or private data is copied or uploaded automatically.

The release has no fictional seed, lab data or hidden install. Existing collection and privacy safeguards are unchanged. Android requires visible motion service status and the normal permission dialogs.

## Update channel

Fixed HTTPS manifest: https://observatory-updates.vercel.app/latest.json

Manifest schema 1: package, versionCode, versionName, apkUrl, sha256 (lowercase hex), sizeBytes, releasedAt (UTC ISO instant), and optionally available=false to indicate no release. The only allowed APK path is https://observatory-updates.vercel.app/releases/<safe-name>.apk. No redirects, alternate hosts, query parameters or credentials. Manifest capped at 16 KiB; APK capped at 25 MiB. This endpoint contains public code-release metadata and APKs only, not personal telemetry or signing secrets.

- Daily OS-scheduled metadata check and once-per-day check when the application comes to foreground. No APK download until the user explicitly selects Download & install update. A manual check is available in Settings.
- If Android has not allowed installs from this app, the explicit tap opens its system install-source settings. The user may return and tap again after choosing whether to allow it.
- Downloads go to private temporary storage, are bounded by exact declared length and SHA256, and are accepted only when PackageManager parses the expected package/version and the certificate exactly matches the installed app's current signing certificate. No certificate rotation or downgrades accepted. The verified artifact is atomically moved to private cache.
- A non-exported read-only provider shares one exact APK URI with the Android system installer via a temporary URI grant. The system installer asks the user to confirm. No silent installation, permission elevation, automatic APK download, or forced restart. If the user leaves the settings screen during verification, no installer is launched in the background; they may tap again.
- Updates replace only dev.observatory.probe.release with the same signing key and increasing versionCode. They do not overwrite the original package.

## Release signing and verification

Keep the encrypted release PKCS12 and its recovery password separately in owner-controlled offline storage. Never commit either or publish them to the update host. The initial release must be signed using the same permanent key as subsequent releases. Verify certificate fingerprint, APK package/version, SHA256 and zip alignment; upload only the code APK and public manifest. Increment versionCode and versionName on each release; publish artifact and manifest atomically.

Host tests cover allowlisted URL/manifest, no-release/downgrade, size and package/version identity, certificate equality/mismatch and cadence. API30 compilation and APK aapt2/apksigner inspections are not proof of Android installer behavior on a particular phone.
