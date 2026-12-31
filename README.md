# Observatory

Local-first, native Android telemetry and personal device insights. Observatory uses Java, Android Views and encrypted SQLite to turn owner-authorized measurements into an inspectable personal dashboard. It is intended for your own device and data, never covert monitoring of other people.

**Integrated source candidate:** 0.5.3-integration (not a production APK) · Android 10+ (min SDK 29, target SDK 30) · no account required for local collection.

## What it does

- Screen time and app usage; unlock, session and hourly rhythms; 7/30/90-day trends.
- Movement, steps, optional local GPS tracks and offline OpenStreetMap basemap.
- Notification metadata and a debounced generic WhatsApp activity signal, without reading message contents.
- Optional call-log aggregates, battery, network usage, media activity, storage, app inventory and sound/device measurements.
- Domain-specific dashboards, light/dark/system appearance, and accessible touch charts.
- Encrypted local history, password-encrypted portable backups and an optional authenticated aggregate-only sync service.
- Read-only MCP bridge for an independently authorized agent; no chat scraping, arbitrary request destinations or automatic replies.
- User-confirmed APK updates with package, digest and signing-certificate verification.

## Privacy and limits

Collection begins only after the owner chooses access and starts it. The motion foreground service is visible and pausable. Raw precise routes stay local; notification text, message bodies, photographs, recordings, SMS codes and passwords are not collected. Local encrypted records and backups are never included in this repository. Private aggregate summaries still deserve access controls. Android permissions, sensors and OEM background restrictions determine coverage; missing observations are not zero. Use only on devices you own or have informed permission to monitor.

## Build

The release build expects Bash on Linux/WSL, Java, Eclipse ECJ 3.38.0, Android SDK platform 30 and build tools 34.0.0 or 35.0.0 (use the pinned release toolchain when reproducing payload bytes). Set these local environment variables:

| Variable | Purpose |
| --- | --- |
| ANDROID_JAR | SDK platform 30 android.jar |
| BUILD_TOOLS | Android build-tools directory |
| ECJ_JAR | Eclipse compiler JAR |
| SIGNING_KEY | Owner-controlled private keystore outside the repository |
| SIGNING_ALIAS | Keystore alias |
| KS_PASS | Keystore password supplied securely in the environment |
| OBSERVATORY_SYNC_ORIGIN | Optional owner-controlled HTTPS origin, no path/port/query/credentials |

Run `./build.sh --unsigned-qa` to compile/package without a signer or live origins, or `./build.sh` with an authorized signer to produce `build/Observatory-v0.5.3-integration.apk`; signing alone does not qualify this branch for production. With no sync origin it builds a collector without telemetry upload; no private deployment is contacted by default. The configured origin is not a secret pairing token. Use a unique owner-controlled signing key, and **never** uninstall an earlier installation with history until a portable encrypted backup has been verified. [Migration and update details](references/UPDATE-RELEASE.md).

## Optional self-hosted sync

The backend/ directory contains a Vercel Node API; it is not a public data service. Create your own private backend using the [deployment instructions](backend/README.md). Read and write credentials must be distinct. The phone accepts a write-only pairing code in-app; the agent bridge uses the independent read-only environment secret. Neither is committed, transmitted to arbitrary origins, or returned by MCP. Local analytics need no backend.

See [agent bridge setup](agent-bridge/README.md). Cloud connection, long-running collection, installer behavior and actual handset measurements require real device verification.

## Verify

tools/verify-lab.sh runs source compilation, Java unit tests, backend contracts, bridge tests and host fixtures. Set ANDROID_JAR, ECJ_JAR and JSON_JAR (org.json runtime JAR), then run bash tools/verify-lab.sh. Individual test commands:

    node --test backend/lib/common.test.js
    node --test agent-bridge/test.mjs
    python3 tests/host/frame_stats_test.py
    python3 tests/host/bounded_report.py

Tests use fictional telemetry; no real account access. The separate offline lab APK uses permission-free synthetic data rather than real collection. See [verification and release checklist](references/RELEASE-CHECKLIST.md), [device coverage](references/DEVICE-COVERAGE.md), [design](DESIGN.md), [map-performance evidence](references/MAP-PERFORMANCE.md) and [historical notes](references/RELEASE-HISTORY.md).

## Repository and licensing

The public history preserves the recovered source commits, original version tags and research branch; deployment identifiers and identifying pilot anecdotes were anonymized before publication, so commit hashes differ from private recovery backups. No signing keys, pairing tokens, personal archives or live reports are included. A code license has not yet been selected; public visibility alone is not permission to redistribute the code. The separately bundled London basemap is derived from OpenStreetMap contributors and distributed under ODbL 1.0, as documented in [map data provenance](references/offline-map.md).

## Unified source preview
The current signed mobile release is the map-only version 0.5.2, from `fix/stable-0.5.2-maps`, with manual confirmation in Settings. This integration branch contains additional paired features that still require physical enrollment and safe release verification. See [INTEGRATION-QA.md](INTEGRATION-QA.md).

See [PUBLIC-BUILD.md](PUBLIC-BUILD.md) for fork-safe self-hosting and Windows native legacy QA build. The source build disables upstream update requests unless the builder explicitly specifies their own hostname using OBSERVATORY_UPDATE_HOST. This is a source integration, not a stable release.
