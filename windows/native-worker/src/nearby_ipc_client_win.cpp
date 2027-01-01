#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <sddl.h>
#include "nearby_ipc_client_win.hpp"
namespace obsnearby {
namespace {
struct Handle{HANDLE h=INVALID_HANDLE_VALUE;~Handle(){if(h!=INVALID_HANDLE_VALUE&&h)CloseHandle(h);}};
std::wstring sid(){Handle token;require(OpenProcessToken(GetCurrentProcess(),TOKEN_QUERY,&token.h));DWORD n=0;GetTokenInformation(token.h,TokenUser,nullptr,0,&n);require(n>0&&n<65536);std::vector<unsigned char> b(n);require(GetTokenInformation(token.h,TokenUser,b.data(),n,&n));LPWSTR raw=nullptr;require(ConvertSidToStringSidW(reinterpret_cast<TOKEN_USER*>(b.data())->User.Sid,&raw));std::wstring out=raw;LocalFree(raw);return out;}
void verifyHost(HANDLE pipe,const std::filesystem::path& expected){require(expected.is_absolute(),"Expected exact host path");ULONG pid=0;require(GetNamedPipeServerProcessId(pipe,&pid)&&pid,"Local host unavailable");Handle process{OpenProcess(PROCESS_QUERY_LIMITED_INFORMATION,FALSE,pid)};require(process.h!=nullptr,"Cannot verify local host");std::wstring path(32768,L'\0');DWORD size=(DWORD)path.size();require(QueryFullProcessImageNameW(process.h,0,path.data(),&size));path.resize(size);require(_wcsicmp(path.c_str(),expected.c_str())==0,"Unexpected Nearby host executable");DWORD a=0,b=0;require(ProcessIdToSessionId(pid,&a)&&ProcessIdToSessionId(GetCurrentProcessId(),&b)&&a==b,"Different Windows session");}
J invoke(const std::filesystem::path& expected,const wchar_t* suffix,const J& request){
 auto name=L"\\\\.\\pipe\\Observatory-Nearby-"+sid()+suffix;require(WaitNamedPipeW(name.c_str(),1500),"Nearby host not available");
 Handle pipe{CreateFileW(name.c_str(),GENERIC_READ|GENERIC_WRITE,0,nullptr,OPEN_EXISTING,SECURITY_SQOS_PRESENT|SECURITY_IDENTIFICATION,nullptr)};require(pipe.h!=INVALID_HANDLE_VALUE,"Nearby host not available");verifyHost(pipe.h,expected);
 DWORD mode=PIPE_READMODE_MESSAGE;require(SetNamedPipeHandleState(pipe.h,&mode,nullptr,nullptr));auto text=obs::canonical(request);require(text.size()<=65536);std::vector<char> out(262144);DWORD received=0;require(TransactNamedPipe(pipe.h,text.data(),(DWORD)text.size(),out.data(),(DWORD)out.size(),&received,nullptr)&&received>0,"Nearby host response unavailable");auto response=obs::Parser(string(out.data(),received),262144,20000).parse();require(response.has("ok")&&response.at("ok").type==J::Bool,"Invalid Nearby response");return response;
}
}
J nearbyControl(const std::filesystem::path& expected,const J& request){parseNearbyCommand(request);return invoke(expected,L"-control",request);}
J nearbyWatch(const std::filesystem::path& expected,int64_t after){require(after>=-1);return invoke(expected,L"-events",J::obj({{"op",J::st("watch")},{"after",J::n(after)}}));}
}
