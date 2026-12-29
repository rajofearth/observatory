# Experimental Observatory native GPUI shell

This is the build recipe for our isolated adaptation of [Argus](https://github.com/Ray-lea/Argus), pinned at `f0cda7251b279cfd0b834b9e2bd7defce933efb6`. The source patches retain upstream GPUI Kit, vendor Windows platform and D3D11 renderer, original license and third-party notices, and only add Observatory's own Windows journal UI/bridge. AGPL-3.0-or-later applies to the adapted shell. Original Argus source and notices are preserved; exact source is assembled from the pinned repository and provided patch. The existing Observatory collectors are not modified, stopped or replaced.

Windows PowerShell using Git, Rustup, Visual Studio C++ tools and Windows SDK (fxc.exe required):

```powershell
.\windows\argus-gpui\Prepare-Source.ps1 -SourceDirectory .\argus-observatory-source
.\windows\argus-gpui\Build.ps1 -Architecture x64 -SourceDirectory .\argus-observatory-source -OutputDirectory .\argus-observatory-x64
# Alternatively -Architecture arm64, with ARM64 MSVC tools installed.
```

Launch `Observatory.exe` from the separate output folder. Choose only an authorized local journal directory, or specify an absolute journal directory and civil date as command-line arguments. Native visual verification and before/after performance comparison are still pending. The helper filename containing "arm64" is a temporary application-contract name; the build verifies that *all* packaged executable PE headers match the requested architecture. No auto startup, network upload, recorder controls or updates. The CI workflow runs on pushes touching these source/build files only on the exact `integration/argus-gpui-preview` branch (x64 by default), or manual dispatch. No deployment, no credentials. Builds on clean Windows and packages the complete corresponding source archive with native artifacts and provenance. A successful CI build is not physical runtime verification.

Scope: overview, application activity, recorded timeline, local source picker, day navigator, real missing/error states; the legacy Phone/Media/Audio/Relay views, recording and transcription UX are not ported. Keep the old frontend/collector working until these gates pass.

### Navigation and journal quality gate
The current shell has native GPUI Tabs with explicit selected state and distinct Overview, Applications and Timeline panels even before connecting a journal. The default `%LOCALAPPDATA%\ObservatoryPC` directory is checked only for existence; clicking "Use local journal" is required before data is read. "Choose another folder" works if the convention does not apply. The matching-architecture Windows build runs portable model tests, then generates a temporary DPAPI-encrypted synthetic journal (3 intervals, 2 apps, 1 health record) and a completely empty folder. The actual native bridge and reader decrypt this fixture, and the GPUI headless event test clicks each tab, validates its selected accessibility role and checks expected data or disconnected behavior. Artifacts are withheld on any failure. No real user journal is read, and the fixture is removed at test end. The manifest distinguishes headless journal workflow from physical Windows rendering; physical interaction and flicker remain unverified. Cross-target artifacts without matching host execution explicitly mark the journal workflow unverified.
