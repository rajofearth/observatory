#pragma once
#include "nearby_lan_win.hpp"
namespace obsnearby {
// Caller supplies only the signed file handler. Unauthenticated frames are never
// accepted by this layer as evidence of identity or authorization.
using FrameHandler=std::function<J(const J&)>;
using FrameSent=std::function<void(const J&,const J&)>;
class WindowsSocketClient {
 struct Impl;std::unique_ptr<Impl> p;
public:
 WindowsSocketClient(const LocalLink&,const Discovered&);~WindowsSocketClient();
 WindowsSocketClient(const WindowsSocketClient&)=delete;WindowsSocketClient& operator=(const WindowsSocketClient&)=delete;
 J call(const J&);void stop()noexcept;
};
class WindowsSocketServer {
 struct Impl;std::unique_ptr<Impl> p;
public:
 WindowsSocketServer(const LocalLink&,FrameHandler,FrameSent sent={},uint16_t fixedPort=0);~WindowsSocketServer();
 WindowsSocketServer(const WindowsSocketServer&)=delete;WindowsSocketServer& operator=(const WindowsSocketServer&)=delete;
 uint16_t port()const;void stop()noexcept;
};
}
