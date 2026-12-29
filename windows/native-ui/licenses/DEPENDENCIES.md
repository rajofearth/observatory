# Dependency and provenance record
- App source: isolated owner's Observatory native QA branch. No third-party product code copied from Argus; design reference only (AGPL upstream not incorporated).
- Native OS APIs: Win32, Common Controls v6, Shell stock icon, UxTheme, DWM, installed system GDI+, DirectWrite, BCrypt, DPAPI, Windows ICU. No OS fonts or DLLs included. No WebView/Chromium/Electron/Node runtime included or used by the product.
- Build: Zig 0.14.0-dev.2456+a68119f8f; compiler runtime/MinGW and libc++ notices retained with output. Windows native LLVM-MinGW build path in build.ps1; not tested after source refactor. 
- OSM-derived map: ODbL data plus source attribution displayed in UI and provenance in public-map/SOURCE.md. Public fictional route, not a user-recorded path; reproducible from bundled projected JSON.
- Native signed relay source archive is separately pinned and included in QA deliverable as exact dependency: SHA256 5a5382f476dd0241dd5a4f8658144cac6a06301f6c0714fe2957ca5e9fe99608, Git 83ca9ac155f2c7a17617b98b1e935ad285976850. It uses OS CNG/NCrypt/WinHTTP/DPAPI. Its synthetic fixture private test keys are intentionally public, never production.
