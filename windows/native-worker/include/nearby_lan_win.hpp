#pragma once
// Foreground Windows DNS-SD adapter. Only call from an explicitly opened nearby
// share session. Advertisements are discovery hints, never proof of trust.
#include "nearby_frame.hpp"
#include "nearby_route.hpp"
#include <memory>
namespace obsnearby {
struct LocalLink {uint32_t address;uint8_t prefix;uint32_t interfaceIndex;
#ifdef OBS_NEARBY_TEST_FIXTURE
 bool fixtureLoopback=false;
#endif
 std::shared_ptr<ExactTailnetPeers> tailnet;
}; // host-order IPv4
struct Discovered {string id,label;uint32_t address;uint16_t port;bool tailnet=false;};
// Prefer a unique active private Wi-Fi IPv4 interface, otherwise a unique default-gateway Ethernet interface. Ambiguity fails safely.
LocalLink selectLocalLink();
class WindowsLan {
 struct Impl;std::shared_ptr<Impl> p;
public:
 WindowsLan(const LocalLink&,const string& ownId,const string& label,uint16_t listeningPort);
 ~WindowsLan();WindowsLan(const WindowsLan&)=delete;WindowsLan& operator=(const WindowsLan&)=delete;
 std::vector<Discovered> peers()const;bool advertised()const;uint32_t registrationStatus()const;
 void invalidateEndpoint(const Discovered&);
 void stop()noexcept;
};
}
