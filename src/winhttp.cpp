#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <winhttp.h>
#include "client.hpp"
#include <limits>
#include <chrono>
namespace obsrelay {
namespace {
struct Http{HINTERNET h{};~Http(){if(h)WinHttpCloseHandle(h);}Http()=default;Http(const Http&)=delete;};
std::wstring wide(const string&s){std::wstring w;for(unsigned char c:s){require(c>=32&&c<127,"http_ascii");w+=(wchar_t)c;}return w;}
void checked(BOOL b){if(!b)throw std::runtime_error("winhttp_failure");}
struct WinTransport final:Transport{
 Endpoint endpoint;Http session,connection;
 WinTransport(Crypto&c,const OwnerPin&pin,const J&doc,int64_t now):endpoint(verifyEndpoint(c,doc,pin,now)){
  session.h=WinHttpOpen(L"ObservatoryRelay/1",WINHTTP_ACCESS_TYPE_AUTOMATIC_PROXY,WINHTTP_NO_PROXY_NAME,WINHTTP_NO_PROXY_BYPASS,0);require(session.h,"winhttp_session");
  checked(WinHttpSetTimeouts(session.h,8000,8000,15000,45000));
  DWORD tls=WINHTTP_FLAG_SECURE_PROTOCOL_TLS1_2;
  #ifdef WINHTTP_FLAG_SECURE_PROTOCOL_TLS1_3
  tls|=WINHTTP_FLAG_SECURE_PROTOCOL_TLS1_3;
  #endif
  checked(WinHttpSetOption(session.h,WINHTTP_OPTION_SECURE_PROTOCOLS,&tls,sizeof(tls)));
  auto host=wide(endpoint.origin.substr(8));connection.h=WinHttpConnect(session.h,host.c_str(),INTERNET_DEFAULT_HTTPS_PORT,0);require(connection.h,"winhttp_connect");
 }
 Response post(const Request&req)override{
  try{
   require(nowMs()<endpoint.expires_ms&&req.body.size()<=MAX_BODY,"endpoint_expired_or_body_bound");
   const auto path=wide(endpoint.path);Http request;request.h=WinHttpOpenRequest(connection.h,L"POST",path.c_str(),nullptr,WINHTTP_NO_REFERER,WINHTTP_DEFAULT_ACCEPT_TYPES,WINHTTP_FLAG_SECURE);require(request.h,"winhttp_request");
   DWORD redirect=WINHTTP_OPTION_REDIRECT_POLICY_NEVER;checked(WinHttpSetOption(request.h,WINHTTP_OPTION_REDIRECT_POLICY,&redirect,sizeof(redirect)));
   DWORD disable=WINHTTP_DISABLE_REDIRECTS|WINHTTP_DISABLE_COOKIES|WINHTTP_DISABLE_AUTHENTICATION;checked(WinHttpSetOption(request.h,WINHTTP_OPTION_DISABLE_FEATURE,&disable,sizeof(disable)));
   std::wstring headers=L"Content-Type: application/json\r\nAccept: application/json\r\n";
   require(req.headers.size()==4);for(auto key:{"x-obs-device","x-obs-time","x-obs-nonce","x-obs-signature"}){auto it=req.headers.find(key);require(it!=req.headers.end()&&it->second.size()<=256);headers+=wide(key)+L": "+wide(it->second)+L"\r\n";}
   auto n=static_cast<DWORD>(req.body.size());checked(WinHttpSendRequest(request.h,headers.c_str(),static_cast<DWORD>(headers.size()),(LPVOID)req.body.data(),n,n,0));checked(WinHttpReceiveResponse(request.h,nullptr));
   DWORD status=0,z=sizeof(status);checked(WinHttpQueryHeaders(request.h,WINHTTP_QUERY_STATUS_CODE|WINHTTP_QUERY_FLAG_NUMBER,WINHTTP_HEADER_NAME_BY_INDEX,&status,&z,WINHTTP_NO_HEADER_INDEX));require(status>=100&&status<=599);
   if(status>=300&&status<400)return {static_cast<int>(status),J{}};
   string response;response.reserve(4096);char buf[32768];auto deadline=std::chrono::steady_clock::now()+std::chrono::seconds(120);
   for(;;){require(std::chrono::steady_clock::now()<deadline,"response_timeout");DWORD got=0;checked(WinHttpReadData(request.h,buf,sizeof(buf),&got));if(!got)break;require(response.size()+got<=MAX_BODY,"response_bound");response.append(buf,got);}
   J body;try{body=obs::Parser(response,MAX_BODY,100000).parse();}catch(...){if(status==200)throw;return {static_cast<int>(status),J{}};}
   return {static_cast<int>(status),std::move(body)};
  }catch(...){return {0,J{}};} // transient/local validation failure is fail-closed; no redirect or other origin.
 }
};
}
std::unique_ptr<Transport> winHttpTransport(Crypto&c,const OwnerPin&p,const J&endpoint,int64_t now){return std::make_unique<WinTransport>(c,p,endpoint,now);}
}
