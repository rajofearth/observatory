#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>
#include <windows.h>
#include <iphlpapi.h>
#include <shlobj.h>
#include "nearby_tailnet_win.hpp"
namespace obsnearby {
namespace {
struct Handle {HANDLE h=INVALID_HANDLE_VALUE;~Handle(){if(h&&h!=INVALID_HANDLE_VALUE)CloseHandle(h);}void close(){if(h&&h!=INVALID_HANDLE_VALUE)CloseHandle(h);h=INVALID_HANDLE_VALUE;}};
std::wstring installed(){PWSTR raw=nullptr;require(SUCCEEDED(SHGetKnownFolderPath(FOLDERID_ProgramFiles,0,nullptr,&raw))&&raw);std::wstring dir=raw;CoTaskMemFree(raw);dir+=L"\\Tailscale";auto attr=GetFileAttributesW(dir.c_str());require(attr!=INVALID_FILE_ATTRIBUTES&&(attr&FILE_ATTRIBUTE_DIRECTORY)&&!(attr&FILE_ATTRIBUTE_REPARSE_POINT),"Tailscale install folder unavailable");auto exe=dir+L"\\tailscale.exe";attr=GetFileAttributesW(exe.c_str());require(attr!=INVALID_FILE_ATTRIBUTES&&!(attr&(FILE_ATTRIBUTE_DIRECTORY|FILE_ATTRIBUTE_REPARSE_POINT)),"Tailscale CLI unavailable");return exe;}
J status(){auto exe=installed();SECURITY_ATTRIBUTES inherit{sizeof(inherit),nullptr,TRUE};Handle read,write,sink;require(CreatePipe(&read.h,&write.h,&inherit,0));require(SetHandleInformation(read.h,HANDLE_FLAG_INHERIT,0));sink.h=CreateFileW(L"NUL",GENERIC_READ|GENERIC_WRITE,FILE_SHARE_READ|FILE_SHARE_WRITE,&inherit,OPEN_EXISTING,0,nullptr);require(sink.h!=INVALID_HANDLE_VALUE);
 STARTUPINFOW si{};si.cb=sizeof(si);si.dwFlags=STARTF_USESTDHANDLES;si.hStdOutput=write.h;si.hStdError=sink.h;si.hStdInput=sink.h;PROCESS_INFORMATION pi{};std::wstring args=L"\""+exe+L"\" status --json";
 require(CreateProcessW(exe.c_str(),args.data(),nullptr,nullptr,TRUE,CREATE_NO_WINDOW,nullptr,nullptr,&si,&pi),"Tailscale CLI status unavailable");Handle process{pi.hProcess},thread{pi.hThread};write.close();string output;uint64_t end=GetTickCount64()+3000;
 try{while(GetTickCount64()<end){DWORD available=0;if(!PeekNamedPipe(read.h,nullptr,0,nullptr,&available,nullptr)){if(GetLastError()==ERROR_BROKEN_PIPE)break;throw std::runtime_error("Tailscale status pipe");}if(available){char buf[4096];DWORD n=0;require(ReadFile(read.h,buf,std::min<DWORD>(available,sizeof(buf)),&n,nullptr));require(output.size()+n<=1024*1024,"Tailscale status bound");output.append(buf,n);}else if(WaitForSingleObject(process.h,0)==WAIT_OBJECT_0)break;else Sleep(20);}require(WaitForSingleObject(process.h,0)==WAIT_OBJECT_0,"Tailscale status timeout");DWORD code=1;require(GetExitCodeProcess(process.h,&code)&&code==0);return obs::Parser(output,1024*1024,50000).parse();}
 catch(...){if(WaitForSingleObject(process.h,0)==WAIT_TIMEOUT){TerminateProcess(process.h,1);WaitForSingleObject(process.h,1000);}throw;}
}
LocalLink interfaceFor(uint32_t exact){ULONG len=15000;Bytes mem(len);ULONG result;for(int i=0;i<3;i++){result=GetAdaptersAddresses(AF_INET,GAA_FLAG_SKIP_ANYCAST|GAA_FLAG_SKIP_MULTICAST|GAA_FLAG_SKIP_DNS_SERVER,nullptr,reinterpret_cast<PIP_ADAPTER_ADDRESSES>(mem.data()),&len);if(result!=ERROR_BUFFER_OVERFLOW)break;require(len<=1024*1024);mem.resize(len);}require(result==NO_ERROR);std::vector<LocalLink> links;
 for(auto* a=reinterpret_cast<PIP_ADAPTER_ADDRESSES>(mem.data());a;a=a->Next){if(a->OperStatus!=IfOperStatusUp||!a->IfIndex)continue;std::wstring friendly=a->FriendlyName?a->FriendlyName:L"";std::transform(friendly.begin(),friendly.end(),friendly.begin(),::towlower);if(friendly.find(L"tailscale")==std::wstring::npos)continue;for(auto* u=a->FirstUnicastAddress;u;u=u->Next){if(!u->Address.lpSockaddr||u->Address.lpSockaddr->sa_family!=AF_INET||u->DadState!=IpDadStatePreferred)continue;auto h=ntohl(reinterpret_cast<sockaddr_in*>(u->Address.lpSockaddr)->sin_addr.s_addr);if(h==exact){LocalLink link{};link.address=exact;link.prefix=32;link.interfaceIndex=a->IfIndex;link.tailnet=std::make_shared<ExactTailnetPeers>();links.push_back(link);}}}
 require(links.size()==1,"No unique Tailscale interface");return links.front();}
}
std::optional<TailnetStatus> readExistingTailnet(const std::set<uint32_t>& selected){try{require(selected.size()<=32);auto s=status();auto self=tailSelf(s);auto link=interfaceFor(self.first);std::map<uint32_t,string> allowed;for(auto a:selected)if(auto name=tailPeer(s,a))allowed.emplace(a,*name);
 std::set<uint32_t> addresses;for(auto& x:allowed)addresses.insert(x.first);link.tailnet->replace(addresses);return TailnetStatus{link,self.second,allowed};}catch(...){return {};}}
}
