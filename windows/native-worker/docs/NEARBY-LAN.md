# Nearby native Windows foundation

This candidate is **not the Windows release** and does not switch the existing Transfers UI to an unverified path. It introduces the native transport and file-only pairing bridge needed for a future foreground native interface. It does not touch the owner relay registry or collector data.

- `nearby_lan_win.*`: Windows DNS-SD browse, resolve, register, and deregister, constrained to a unique active local Ethernet/Wi-Fi IPv4 interface. TXT metadata is only an untrusted discovery hint. Resolve is bounded to eight pending operations and 32 records; TTL expiry hides stale results; service callbacks release DNS results and use retained contexts. No sweeping, WAN URLs, permissions or firewall modifications.
- `nearby_socket_win.*`: nonblocking same-link IPv4 sockets, ephemeral bound listener, four concurrent clients, 3.5 s connect and 12 s whole-frame deadlines, explicit foreground stop, no background service.
- `nearby_frame.hpp`: exact canonical, bounded length-prefixed JSON and signed-descriptor binary compatibility with Android NearbySocket. Host tests exercise malformed length, invalid canonical payload, partial binary, and off-link/self/broadcast denial.
- `nearby_engine.hpp`: transport-independent signed pairing broker, both explicit human confirmations, exact-key pinning interface, replay-guarded file-only list/read/ack, and verified encrypted chunk cache/durable destination interfaces. Host fixtures test unauthorized inbox refusal, interrupted transfer, no re-read of verified chunks, dropped receipt reply, exact final bytes and receipt retry.
- Compile/link gate only: `test/nearby_win_compile.cpp` is deliberately non-networking. A successful Zig ARM64 cross-build is not a live Windows discovery or transfer test.

Remaining before Windows production UI: concrete Windows DPAPI file-only trust store and protected separate encrypted staging/cache implementation, native progress+pairing screen, user-select destination collision handling, cancellation wiring and physical Windows/Android test. These modules intentionally do not connect to live app data or route through the owner's existing registry. Keep current stable release unchanged until tested.

Microsoft Win32 DNS-SD API documentation: https://learn.microsoft.com/windows/win32/api/windns/nf-windns-dnsservicebrowse , https://learn.microsoft.com/windows/win32/api/windns/nf-windns-dnsserviceresolve , https://learn.microsoft.com/windows/win32/api/windns/nf-windns-dnsserviceregister , https://learn.microsoft.com/windows/win32/api/windns/nf-windns-dnsservicederegister .
