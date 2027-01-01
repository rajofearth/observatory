#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>
#include <ws2tcpip.h>
#include <windows.h>
#include "nearby_socket_win.hpp"
#include <atomic>
#include <thread>
#include <mutex>
namespace obsnearby {
namespace {
using Clock=std::chrono::steady_clock;
struct Winsock{Winsock(){WSADATA data;require(WSAStartup(MAKEWORD(2,2),&data)==0,"Winsock unavailable");}~Winsock(){WSACleanup();}};
struct Sock{SOCKET s=INVALID_SOCKET;explicit Sock(SOCKET v=INVALID_SOCKET):s(v){}~Sock(){if(s!=INVALID_SOCKET)closesocket(s);}Sock(const Sock&)=delete;Sock& operator=(const Sock&)=delete;};
sockaddr_in address(uint32_t h,uint16_t port){sockaddr_in a{};a.sin_family=AF_INET;a.sin_port=htons(port);a.sin_addr.s_addr=htonl(h);return a;}
bool validLocal(const LocalLink& link){
#ifdef OBS_NEARBY_TEST_FIXTURE
 if(link.fixtureLoopback)return link.address==0x7f000001u;
#endif
 if(link.tailnet)return tailnetIPv4(link.address)&&link.prefix==32&&link.interfaceIndex;
 return privateIPv4(link.address)&&link.prefix>=1&&link.prefix<=30&&link.interfaceIndex;
}
bool validPeer(const LocalLink& link,uint32_t other){
#ifdef OBS_NEARBY_TEST_FIXTURE
 if(link.fixtureLoopback)return link.address==0x7f000001u&&other==0x7f000001u;
#endif
 if(link.tailnet)return validLocal(link)&&other!=link.address&&link.tailnet->contains(other);
 return localPeerIPv4(link.address,other,link.prefix);
}
void nonblocking(SOCKET s){u_long mode=1;require(ioctlsocket(s,FIONBIO,&mode)==0,"socket mode");}
void options(SOCKET s){BOOL yes=TRUE;require(setsockopt(s,SOL_SOCKET,SO_KEEPALIVE,reinterpret_cast<char*>(&yes),sizeof(yes))==0,"keepalive");require(setsockopt(s,IPPROTO_TCP,TCP_NODELAY,reinterpret_cast<char*>(&yes),sizeof(yes))==0,"socket latency");nonblocking(s);}
void waitFor(SOCKET s,bool writing,Clock::time_point deadline,const std::atomic<bool>& stopped){while(!stopped){auto left=std::chrono::duration_cast<std::chrono::milliseconds>(deadline-Clock::now()).count();require(left>0,"nearby frame timeout");long ms=long(std::min<int64_t>(left,200));timeval tv{ms/1000,(ms%1000)*1000};fd_set f,e;FD_ZERO(&f);FD_ZERO(&e);FD_SET(s,&f);FD_SET(s,&e);int n=select(0,writing?nullptr:&f,writing?&f:nullptr,&e,&tv);require(n!=SOCKET_ERROR&&!FD_ISSET(s,&e),"nearby socket error");if(n>0&&FD_ISSET(s,&f))return;}throw std::runtime_error("nearby stopped");}
Bytes readBytes(SOCKET s,size_t n,Clock::time_point end,const std::atomic<bool>& stopped){Bytes b(n);for(size_t i=0;i<n;){waitFor(s,false,end,stopped);int k=recv(s,reinterpret_cast<char*>(b.data()+i),int(n-i),0);if(k==SOCKET_ERROR&&WSAGetLastError()==WSAEWOULDBLOCK)continue;require(k>0,"nearby connection closed");i+=size_t(k);}return b;}
void writeBytes(SOCKET s,const Bytes& b,Clock::time_point end,const std::atomic<bool>& stopped){for(size_t i=0;i<b.size();){waitFor(s,true,end,stopped);int k=send(s,reinterpret_cast<const char*>(b.data()+i),int(b.size()-i),0);if(k==SOCKET_ERROR&&WSAGetLastError()==WSAEWOULDBLOCK)continue;require(k>0,"nearby send failed");i+=size_t(k);}}
J recvFrame(SOCKET s,const std::atomic<bool>& stopped){auto end=Clock::now()+std::chrono::seconds(12);return readFrame([&](size_t n){return readBytes(s,n,end,stopped);});}
void sendFrame(SOCKET s,const J& j,const std::atomic<bool>& stopped){auto end=Clock::now()+std::chrono::seconds(12);writeFrame(j,[&](const Bytes& b){writeBytes(s,b,end,stopped);});}
}
struct WindowsSocketClient::Impl{Winsock net;Sock socket;std::atomic<bool> stopped{false};std::mutex callLock;LocalLink link;Discovered peer;
 Impl(LocalLink l,Discovered p):link(l),peer(std::move(p)){require(validPeer(link,peer.address)&&peer.port&&(!link.tailnet||peer.port==TAILNET_PORT),"Authorized exact route required");socket.s=::socket(AF_INET,SOCK_STREAM,IPPROTO_TCP);require(socket.s!=INVALID_SOCKET,"socket unavailable");options(socket.s);if(link.tailnet){DWORD index=htonl(link.interfaceIndex);require(setsockopt(socket.s,IPPROTO_IP,IP_UNICAST_IF,reinterpret_cast<char*>(&index),sizeof(index))==0,"Tailnet interface bind");}auto local=address(link.address,0);require(bind(socket.s,reinterpret_cast<sockaddr*>(&local),sizeof(local))==0,"local bind");auto remote=address(peer.address,peer.port);int ret=connect(socket.s,reinterpret_cast<sockaddr*>(&remote),sizeof(remote));if(ret==SOCKET_ERROR){require(WSAGetLastError()==WSAEWOULDBLOCK,"nearby connect");waitFor(socket.s,true,Clock::now()+std::chrono::milliseconds(3500),stopped);int error=0,len=sizeof(error);require(getsockopt(socket.s,SOL_SOCKET,SO_ERROR,reinterpret_cast<char*>(&error),&len)==0&&error==0,"nearby connect failed");}}
 J call(const J& q){std::lock_guard<std::mutex> g(callLock);require(!stopped,"nearby stopped");try{sendFrame(socket.s,q,stopped);return recvFrame(socket.s,stopped);}catch(...){stop();throw;}}
 void stop()noexcept{if(!stopped.exchange(true)&&socket.s!=INVALID_SOCKET)shutdown(socket.s,SD_BOTH);}
};
WindowsSocketClient::WindowsSocketClient(const LocalLink& l,const Discovered& p):p(std::make_unique<Impl>(l,p)){}WindowsSocketClient::~WindowsSocketClient(){stop();}J WindowsSocketClient::call(const J& q){return p->call(q);}void WindowsSocketClient::stop()noexcept{if(p)p->stop();}
struct WindowsSocketServer::Impl {Winsock net;Sock listener;LocalLink link;FrameHandler handler;FrameSent sent;std::atomic<bool> stopped{false};std::thread accept;std::mutex workersLock;uint16_t assigned=0;
 struct Task{std::thread th;std::atomic<bool> done{false};};std::vector<std::unique_ptr<Task>> tasks;
 Impl(LocalLink l,FrameHandler f,FrameSent s,uint16_t fixedPort):link(l),handler(std::move(f)),sent(std::move(s)){require(validLocal(link)&&bool(handler)&&(link.tailnet?fixedPort==TAILNET_PORT:fixedPort==0),"exact private link required");listener.s=socket(AF_INET,SOCK_STREAM,IPPROTO_TCP);require(listener.s!=INVALID_SOCKET,"listener unavailable");BOOL yes=TRUE;require(setsockopt(listener.s,SOL_SOCKET,SO_EXCLUSIVEADDRUSE,reinterpret_cast<char*>(&yes),sizeof(yes))==0,"exclusive listener");nonblocking(listener.s);auto addr=address(link.address,fixedPort);require(bind(listener.s,reinterpret_cast<sockaddr*>(&addr),sizeof(addr))==0&&listen(listener.s,4)==0,"local listener refused");int n=sizeof(addr);require(getsockname(listener.s,reinterpret_cast<sockaddr*>(&addr),&n)==0,"listener address");assigned=ntohs(addr.sin_port);tasks.reserve(4);accept=std::thread([this]{loop();});}
 void loop()noexcept{while(!stopped){try{waitFor(listener.s,false,Clock::now()+std::chrono::seconds(1),stopped);}catch(...){continue;}sockaddr_in remote{};int n=sizeof(remote);Sock s(::accept(listener.s,reinterpret_cast<sockaddr*>(&remote),&n));if(s.s==INVALID_SOCKET||!validPeer(link,ntohl(remote.sin_addr.s_addr)))continue;try{std::lock_guard<std::mutex> g(workersLock);for(auto it=tasks.begin();it!=tasks.end();)if((*it)->done){(*it)->th.join();it=tasks.erase(it);}else ++it;if(tasks.size()>=4)continue;options(s.s);auto task=std::make_unique<Task>();auto raw=task.get();SOCKET fd=s.s;task->th=std::thread([this,raw,fd]{Sock c(fd);try{while(!stopped){J q=recvFrame(c.s,stopped);if(stopped)break;J a=handler(q);if(stopped)break;sendFrame(c.s,a,stopped);if(sent)sent(q,a);}}catch(...){}raw->done=true;});s.s=INVALID_SOCKET;tasks.push_back(std::move(task));}catch(...){}}}
 void stop()noexcept{stopped=true;if(accept.joinable())accept.join();std::lock_guard<std::mutex> g(workersLock);for(auto& t:tasks)if(t->th.joinable())t->th.join();tasks.clear();}
 ~Impl(){stop();}
};
WindowsSocketServer::WindowsSocketServer(const LocalLink& l,FrameHandler f,FrameSent s,uint16_t fixedPort):p(std::make_unique<Impl>(l,std::move(f),std::move(s),fixedPort)){}WindowsSocketServer::~WindowsSocketServer(){stop();}uint16_t WindowsSocketServer::port()const{return p->assigned;}void WindowsSocketServer::stop()noexcept{if(p)p->stop();}
}
