#ifndef UNICODE
#define UNICODE
#endif
#ifndef _UNICODE
#define _UNICODE
#endif
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>
#include <windows.h>
#include <windns.h>
#include <iphlpapi.h>
#include "nearby_lan_win.hpp"
#include "nearby_dns_name.hpp"
#include <mutex>
#include <atomic>
#include <cwchar>
#include <set>
namespace obsnearby {
namespace {
std::wstring wide(const string& s){if(s.empty())return {};int n=MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,s.data(),int(s.size()),nullptr,0);require(n>0,"UTF8 label");std::wstring w(n,L'\0');require(MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,s.data(),int(s.size()),w.data(),n)==n);return w;}
string narrow(const wchar_t* w,size_t limit=255){require(w);size_t len=0;while(len<=limit&&w[len])++len;require(len<=limit,"DNS text limit");if(!len)return {};int n=WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,w,int(len),nullptr,0,nullptr,nullptr);require(n>0&&n<=1024,"DNS text encoding");string s(n,'\0');require(WideCharToMultiByte(CP_UTF8,WC_ERR_INVALID_CHARS,w,int(len),s.data(),n,nullptr,nullptr)==n);return s;}
bool serviceName(const std::wstring& s){const std::wstring suffix=L"._observatory._tcp.local";return s.size()>suffix.size()&&s.size()<=255&&(_wcsicmp(s.substr(s.size()-suffix.size()).c_str(),suffix.c_str())==0);}
std::wstring localHost(const std::wstring& fallback){wchar_t name[256]{};DWORD n=256;if(GetComputerNameExW(ComputerNamePhysicalDnsHostname,name,&n)&&n<256)return dnsSdLocalHost(std::wstring(name,n),fallback);return dnsSdLocalHost({},fallback);}
std::wstring serviceKey(const wchar_t* w){if(!w)return {};size_t n=0;while(n<=255&&w[n])++n;if(n>255)return {};std::wstring s(w,n);if(!s.empty()&&s.back()==L'.')s.pop_back();return serviceName(s)?s:std::wstring();}
}
LocalLink selectLocalLink(){ULONG len=15000;Bytes mem(len);ULONG result;for(int i=0;i<3;i++){result=GetAdaptersAddresses(AF_INET,GAA_FLAG_SKIP_ANYCAST|GAA_FLAG_SKIP_MULTICAST|GAA_FLAG_SKIP_DNS_SERVER|GAA_FLAG_INCLUDE_GATEWAYS,nullptr,reinterpret_cast<PIP_ADAPTER_ADDRESSES>(mem.data()),&len);if(result!=ERROR_BUFFER_OVERFLOW)break;require(len<=1024*1024,"network adapter bound");mem.resize(len);}require(result==NO_ERROR,"network unavailable");std::vector<LocalLink> wifi,ethernet,defaultEthernet;
 for(auto* a=reinterpret_cast<PIP_ADAPTER_ADDRESSES>(mem.data());a;a=a->Next){if(a->OperStatus!=IfOperStatusUp||(a->IfType!=IF_TYPE_IEEE80211&&a->IfType!=IF_TYPE_ETHERNET_CSMACD)||!a->IfIndex)continue;for(auto* u=a->FirstUnicastAddress;u;u=u->Next){if(!u->Address.lpSockaddr||u->Address.lpSockaddr->sa_family!=AF_INET||u->OnLinkPrefixLength<1||u->OnLinkPrefixLength>30||u->DadState!=IpDadStatePreferred)continue;auto h=ntohl(reinterpret_cast<sockaddr_in*>(u->Address.lpSockaddr)->sin_addr.s_addr);if(privateIPv4(h)){LocalLink x{h,uint8_t(u->OnLinkPrefixLength),a->IfIndex};if(a->IfType==IF_TYPE_IEEE80211)wifi.push_back(x);else{ethernet.push_back(x);if(a->FirstGatewayAddress)defaultEthernet.push_back(x);}}}}
 const auto& links=!wifi.empty()?wifi:!defaultEthernet.empty()?defaultEthernet:ethernet;require(links.size()==1,"Connect to one Wi-Fi or Ethernet network");return links.front();}
struct WindowsLan::Impl:std::enable_shared_from_this<Impl>{
 struct Found{Discovered peer;std::chrono::steady_clock::time_point expiry;};
 LocalLink link;string own;std::wstring instance,host,label;IP4_ADDRESS ip{};PWSTR keys[3]{},values[3]{};std::wstring keyV=L"v",keyId=L"id",keyLabel=L"label",v=L"1",id;
 DNS_SERVICE_INSTANCE service{};DNS_SERVICE_CANCEL browseCancel{};DNS_SERVICE_BROWSE_REQUEST browseReq{};DNS_SERVICE_REGISTER_REQUEST regReq{};
 mutable std::mutex lock;std::map<std::wstring,Found> found;std::map<std::wstring,std::chrono::steady_clock::time_point> announced;std::set<std::wstring> resolving;std::map<std::wstring,uintptr_t> resolveTokens;bool open=true,registered=false,browsing=false,regPending=false;DWORD regStatus=DNS_REQUEST_PENDING;uintptr_t token=0;
 // OS callbacks use a numerical token, never a raw pointer. A callback obtains shared
 // ownership before touching state. Late callbacks after cancellation only free DNS data.
 static std::mutex contextsLock;static std::map<uintptr_t,std::shared_ptr<Impl>> contexts;static std::atomic<uintptr_t> next;
 static std::shared_ptr<Impl> lookup(PVOID c){std::lock_guard<std::mutex> g(contextsLock);auto it=contexts.find(reinterpret_cast<uintptr_t>(c));return it==contexts.end()?nullptr:it->second;}
 void unhook(){std::lock_guard<std::mutex> g(contextsLock);contexts.erase(token);}
 static VOID WINAPI deregistered(DWORD,PVOID ctx,PDNS_SERVICE_INSTANCE s){if(s)DnsServiceFreeInstance(s);if(auto self=lookup(ctx))self->unhook();}
 void deregister(){regReq.pRegisterCompletionCallback=deregistered;auto code=DnsServiceDeRegister(&regReq,nullptr);if(code!=DNS_REQUEST_PENDING)unhook();}
 static VOID WINAPI registeredCallback(DWORD status,PVOID ctx,PDNS_SERVICE_INSTANCE s){auto self=lookup(ctx);if(s)DnsServiceFreeInstance(s);if(!self)return;bool remove=false,drop=false;{std::lock_guard<std::mutex> g(self->lock);self->regPending=false;self->regStatus=status;self->registered=status==ERROR_SUCCESS;remove=!self->open&&self->registered;drop=!self->open&&!self->registered;}if(remove)self->deregister();else if(drop)self->unhook();}
 struct Resolve {std::shared_ptr<Impl> parent;std::wstring name;DNS_SERVICE_CANCEL cancel{};DNS_SERVICE_RESOLVE_REQUEST req{};std::mutex gate;bool started=false,cancelled=false;uintptr_t token=0;};
 static std::map<uintptr_t,std::shared_ptr<Resolve>> resolveContexts;
 static std::shared_ptr<Resolve> resolveLookup(uintptr_t token){std::lock_guard<std::mutex> g(contextsLock);auto it=resolveContexts.find(token);return it==resolveContexts.end()?nullptr:it->second;}
 static void dropResolve(uintptr_t token){std::lock_guard<std::mutex> g(contextsLock);resolveContexts.erase(token);}
 static void cancelResolve(uintptr_t token){auto r=resolveLookup(token);if(!r)return;{std::lock_guard<std::mutex> g(r->gate);r->cancelled=true;if(r->started)DnsServiceResolveCancel(&r->cancel);}dropResolve(token);}
 static VOID WINAPI resolved(DWORD status,PVOID ctx,PDNS_SERVICE_INSTANCE s){auto token=reinterpret_cast<uintptr_t>(ctx);auto r=resolveLookup(token);if(!r){if(s)DnsServiceFreeInstance(s);return;}auto self=r->parent;{std::lock_guard<std::mutex> g(self->lock);auto it=self->resolveTokens.find(r->name);if(it!=self->resolveTokens.end()&&it->second==token){self->resolveTokens.erase(it);self->resolving.erase(r->name);
  try{if(self->open&&status==ERROR_SUCCESS&&s&&s->ip4Address&&s->wPort&&s->dwPropertyCount==3&&s->keys&&s->values&&self->announced.count(r->name)){
      std::map<string,string> attrs;for(DWORD i=0;i<s->dwPropertyCount;i++)require(attrs.emplace(narrow(s->keys[i],16),narrow(s->values[i],160)).second,"duplicate TXT");auto peer=attrs.at("id"),label=attrs.at("label");auto h=ntohl(*s->ip4Address);require(attrs.at("v")=="1"&&uuid(peer)&&peer!=self->own&&safeName(label)&&label.size()<=80&&s->dwInterfaceIndex==self->link.interfaceIndex&&localPeerIPv4(self->link.address,h,self->link.prefix),"discovery hint rejected");self->found[r->name]={{peer,label,h,s->wPort},self->announced.at(r->name)};
  }}catch(...){} }}if(s)DnsServiceFreeInstance(s);dropResolve(token);}
 void resolve(const std::wstring& name){auto r=std::make_shared<Resolve>();r->parent=shared_from_this();r->name=name;r->token=++next;r->req.Version=DNS_QUERY_REQUEST_VERSION1;r->req.InterfaceIndex=link.interfaceIndex;r->req.QueryName=r->name.data();r->req.pResolveCompletionCallback=resolved;r->req.pQueryContext=reinterpret_cast<PVOID>(r->token);
  {std::lock_guard<std::mutex> g(lock);if(!open){resolving.erase(name);return;}std::lock_guard<std::mutex> cg(contextsLock);resolveContexts.emplace(r->token,r);resolveTokens[name]=r->token;}
  DWORD code=ERROR_CANCELLED;{std::lock_guard<std::mutex> g(r->gate);if(!r->cancelled){code=DnsServiceResolve(&r->req,&r->cancel);r->started=code==DNS_REQUEST_PENDING;}}
  if(code!=DNS_REQUEST_PENDING){dropResolve(r->token);std::lock_guard<std::mutex> g(lock);auto it=resolveTokens.find(name);if(it!=resolveTokens.end()&&it->second==r->token){resolveTokens.erase(it);resolving.erase(name);}}}
 static VOID WINAPI browsed(DWORD status,PVOID ctx,PDNS_RECORD records){auto self=lookup(ctx);std::vector<std::wstring> pending;if(self&&status==ERROR_SUCCESS){std::lock_guard<std::mutex> g(self->lock);if(self->open){for(auto* r=records;r;r=r->pNext){if(r->wType!=DNS_TYPE_PTR)continue;auto name=serviceKey(r->Data.PTR.pNameHost);if(name.empty())continue;if(!r->dwTtl){self->announced.erase(name);self->found.erase(name);continue;}if(!self->announced.count(name)&&self->announced.size()>=32)continue;self->announced[name]=std::chrono::steady_clock::now()+std::chrono::seconds(dnsSdPtrTtl(r->dwTtl));if(auto f=self->found.find(name);f!=self->found.end())f->second.expiry=self->announced[name];if(self->resolving.size()<8&&self->resolving.insert(name).second)pending.push_back(name);}}}if(records)DnsRecordListFree(records,DnsFreeRecordList);if(self)for(auto& name:pending)self->resolve(name);}
 void start(){token=++next;{std::lock_guard<std::mutex> g(contextsLock);contexts.emplace(token,shared_from_this());}browseReq.Version=DNS_QUERY_REQUEST_VERSION1;browseReq.InterfaceIndex=link.interfaceIndex;browseReq.QueryName=L"_observatory._tcp.local";browseReq.pBrowseCallback=browsed;browseReq.pQueryContext=reinterpret_cast<PVOID>(token);
  regReq.Version=DNS_QUERY_REQUEST_VERSION1;regReq.InterfaceIndex=link.interfaceIndex;regReq.pServiceInstance=&service;regReq.pRegisterCompletionCallback=registeredCallback;regReq.pQueryContext=reinterpret_cast<PVOID>(token);regReq.unicastEnabled=FALSE;regPending=true;
  if(DnsServiceRegister(&regReq,nullptr)!=DNS_REQUEST_PENDING){regPending=false;unhook();throw std::runtime_error("Nearby advertisement unavailable");}if(DnsServiceBrowse(&browseReq,&browseCancel)!=DNS_REQUEST_PENDING){stop();throw std::runtime_error("Nearby browsing unavailable");}browsing=true;}
 void stop()noexcept{bool de=false,drop=false,cancel=false;std::vector<uintptr_t> pending;{std::lock_guard<std::mutex> g(lock);if(!open)return;open=false;found.clear();announced.clear();de=registered;drop=!registered&&!regPending;cancel=browsing;browsing=false;for(auto& r:resolveTokens)pending.push_back(r.second);resolveTokens.clear();resolving.clear();}if(cancel)DnsServiceBrowseCancel(&browseCancel);for(auto t:pending)cancelResolve(t);if(de)deregister();else if(drop)unhook();}
};
std::map<uintptr_t,std::shared_ptr<WindowsLan::Impl::Resolve>> WindowsLan::Impl::resolveContexts;std::mutex WindowsLan::Impl::contextsLock;std::map<uintptr_t,std::shared_ptr<WindowsLan::Impl>> WindowsLan::Impl::contexts;std::atomic<uintptr_t> WindowsLan::Impl::next{0};
WindowsLan::WindowsLan(const LocalLink& link,const string& ownId,const string& label,uint16_t port){require(uuid(ownId)&&safeName(label)&&label.size()<=80&&privateIPv4(link.address)&&link.interfaceIndex&&link.prefix>=1&&link.prefix<=30&&port,"nearby private link");auto state=std::make_shared<Impl>();state->link=link;state->own=ownId;state->id=wide(ownId);state->label=wide(label);state->host=localHost(L"Observatory-"+state->id.substr(0,8));state->instance=L"Observatory-"+state->id.substr(0,8)+L"._observatory._tcp.local";state->ip=htonl(link.address);state->keys[0]=state->keyV.data();state->keys[1]=state->keyId.data();state->keys[2]=state->keyLabel.data();state->values[0]=state->v.data();state->values[1]=state->id.data();state->values[2]=state->label.data();state->service.pszInstanceName=state->instance.data();state->service.pszHostName=state->host.data();state->service.ip4Address=&state->ip;state->service.wPort=port;state->service.dwPropertyCount=3;state->service.keys=state->keys;state->service.values=state->values;state->service.dwInterfaceIndex=link.interfaceIndex;state->start();p=std::move(state);}
WindowsLan::~WindowsLan(){stop();}void WindowsLan::stop()noexcept{if(p)p->stop();}
uint32_t WindowsLan::registrationStatus()const{std::lock_guard<std::mutex> g(p->lock);return uint32_t(p->regStatus);}
bool WindowsLan::advertised()const{std::lock_guard<std::mutex> g(p->lock);return p->open&&p->registered;}
// An unreachable endpoint is only a failed discovery hint, never a trust change.
void WindowsLan::invalidateEndpoint(const Discovered& dead){std::lock_guard<std::mutex> g(p->lock);for(auto it=p->found.begin();it!=p->found.end();){const auto& peer=it->second.peer;if(peer.id==dead.id&&peer.address==dead.address&&peer.port==dead.port)it=p->found.erase(it);else ++it;}}
std::vector<Discovered> WindowsLan::peers()const{std::lock_guard<std::mutex> g(p->lock);std::vector<Discovered> out;auto now=std::chrono::steady_clock::now();for(auto it=p->announced.begin();it!=p->announced.end();){if(it->second<=now){p->found.erase(it->first);it=p->announced.erase(it);}else ++it;}for(auto& item:p->found)if(item.second.expiry>now)out.push_back(item.second.peer);return out;}
}
