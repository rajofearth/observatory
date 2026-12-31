#pragma once
// Foreground Windows DNS-SD adapter. Only call from an explicitly opened nearby
// share session. Advertisements are discovery hints, never proof of trust.
#include "nearby_frame.hpp"
#include <memory>
namespace obsnearby {
struct LocalLink {uint32_t address;uint8_t prefix;uint32_t interfaceIndex;}; // host-order IPv4
struct Discovered {string id,label;uint32_t address;uint16_t port;};
// Select a unique active Wi-Fi/Ethernet private IPv4 interface; otherwise fail safely.
LocalLink selectLocalLink();
class WindowsLan {
 struct Impl;std::shared_ptr<Impl> p;
public:
 WindowsLan(const LocalLink&,const string& ownId,const string& label,uint16_t listeningPort);
 ~WindowsLan();WindowsLan(const WindowsLan&)=delete;WindowsLan& operator=(const WindowsLan&)=delete;
 std::vector<Discovered> peers()const;bool advertised()const;
 void stop()noexcept;
};
}
