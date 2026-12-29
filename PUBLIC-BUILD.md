# Observatory unified public preview (source only)

This integration branch combines the Android lab/optional self-hosted backend and native Windows ARM64 desktop and relay worker source. It retains component histories under namespaced history branches and tags; the existing public Android main ancestry is untouched. This is an **engineering preview**, not a signed production release. The Windows native UI is the legacy QA candidate (reported display flicker on the real device); replacement frontend work is separate. No install or real collection is started by the build steps.

## Source tree

- Repository root: Android Java collector and opt-in paired audio session delivery; Android API 30 build, no root.
- `backend/`: optional owner-operated API. See its README for setup and separate read/write credentials.
- `agent-bridge/`: optional read-only owner-supplied backend integration.
- `windows/native-ui/`: native ARM64 C++ Windows desktop QA frontend and bounded journal reader.
- `windows/native-worker/`: native C++ relay worker using Windows CNG/DPAPI/WinHTTP, with synthetic protocol fixtures.
- `windows/build-native-qa.sh`: staged build of the exact local worker source and UI for Windows ARM64 from Linux/WSL.

## Android local-only build

Install Java, Eclipse ECJ 3.38.0, Android SDK platform 30 and build tools 35.0.0, plus Bash and zip. Supply your **own** signing keystore and alias, stored outside the checkout. Keep its password in your local protected environment (never commit it). Use the variables specified in the root README/build.sh. Both `OBSERVATORY_SYNC_ORIGIN` and `OBSERVATORY_UPDATE_HOST` are optional and empty for a local-only build; do not set either to someone else's service. Your build contacts no configured sync or update service by default. You can choose the app's explicit permissions and start/stop recorder sessions with visible status; only start when you have permission to record. Pair and authorize each recipient explicitly. Automatic audio delivery is opt-in for the particular recording session, not continuous monitoring.

For a self-hosted service, deploy your own backend using `backend/README.md`; set your own independent read/write secrets in its private configuration. Prefer development with fictional test data and localhost or a separately controlled relay. Never use the known synthetic wire fixture test keys for a genuine paired identity. An update host, if configured, serves code artifacts only; downloads require the installed signing certificate and user interaction. Forks require their own signing key.

## Windows ARM64 legacy QA build

Requires genuine pinned Zig 0.14.0-dev.2456+a68119f8f (see component README), Bash, standard coreutils and Python 3. Run from checkout root:

```sh
ZIG=/absolute/path/to/zig bash windows/build-native-qa.sh
```

The wrapper builds the reviewed worker source in a temporary staging tree, computes its exact SHA-256, embeds the build-specific worker pin in the staged UI, and places the matching worker, UI and bounded reader together in `windows/build-native-qa/`. No network permissions, keys, machine journal, or production endpoint are needed to compile. The runtime's worker integrity check remains enabled; the build-specific pin is for the locally built binary, not an arbitrary runtime override. The Windows binary is not executed by the Linux build. This wrapper is new source packaging; the previously tested native component builds and protocol QA do not prove this packaging path on every host.

By default the native desktop shows synthetic sample data. The legacy UI and worker are QA components, not the intended final frontend. Explicit native relay mode requires owner-approved enrollment, an independently verified fingerprint and signed owner registry/endpoint; see `windows/native-ui/NATIVE-RELAY-DEPENDENCY.md` and `windows/native-worker/docs/WORKER-CONTRACT.md`. A local build cannot use the original owner's private connection. Do not run tests against genuine private journals or media.

## Verification and release boundaries

The component source retains synthetic host tests, Android API30 compile guidance, native ARM64 cross-build guidance, test fixtures, public OSM geometry and historical QA notes. The newer Android session-scoped automatic audio candidate passed prior API30/host checks, not a complete real-device background/recording test. Windows v0.3.6 was physically smoke-tested but the user reported subsequent display flicker; treat this UI as legacy QA.

Historical worker/test-path examples, synthetic phone labels and private release-evidence identifiers were replaced with generic values across the unpublished histories. No historical source commits were dropped; affected hashes necessarily changed. The original private bundles are not included. Existing public main's commit is unchanged. The integration branch and sanitized provenance refs are separate; review them before merging to main or making a production build.

## Licensing

Source ownership/redistribution permission must be confirmed before a permissive software license is added. Public code visibility alone is not a redistribution license. Existing third-party terms remain intact: bundled London map data © OpenStreetMap contributors, ODbL 1.0 (`references/offline-map.md`, `windows/native-ui/public-map/SOURCE.md`); LLVM component notices in `windows/native-ui/licenses/`. Any later Argus-derived frontend has its own AGPL-3.0 obligations and must retain its notices. Do not relicense third-party materials under MIT.
