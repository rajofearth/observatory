#ifndef OBSRELAY_TEST_FIXTURE
#error Isolated test-only literal loopback transport
#endif
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <winhttp.h>
#include "client.hpp"
namespace obsrelay {
namespace {
struct H{HINTERNET p{};~H(){if(p)WinHttpCloseHandle(p);}};
struct Loopback final:Transport{
 H session,connection;Loopback(){session.p=WinHttpOpen(L"Observatory-Synthetic-QA",WINHTTP_ACCESS_TYPE_NO_PROXY,WINHTTP_NO_PROXY_NAME,WINHTTP_NO_PROXY_BYPASS,0);require(session.p);require(WinHttpSetTimeouts(session.p,5000,5000,10000,15000));connection.p=WinHttpConnect(session.p,L"127.0.0.1",18081,0);require(connection.p);}
 Response post(const Request&r)override{try{H q;q.p=WinHttpOpenRequest(connection.p,L"POST",L"/api/relay",nullptr,WINHTTP_NO_REFERER,WINHTTP_DEFAULT_ACCEPT_TYPES,0);require(q.p);DWORD policy=WINHTTP_OPTION_REDIRECT_POLICY_NEVER,disabled=WINHTTP_DISABLE_REDIRECTS|WINHTTP_DISABLE_COOKIES|WINHTTP_DISABLE_AUTHENTICATION;require(WinHttpSetOption(q.p,WINHTTP_OPTION_REDIRECT_POLICY,&policy,sizeof(policy)));require(WinHttpSetOption(q.p,WINHTTP_OPTION_DISABLE_FEATURE,&disabled,sizeof(disabled)));std::wstring h=L"Content-Type: application/json\r\n";require(r.headers.size()==4&&r.body.size()<=MAX_BODY);for(auto&[k,v]:r.headers){for(char x:k+": "+v){require(x>=32&&x<=126);h+=(wchar_t)x;}h+=L"\r\n";}DWORD n=(DWORD)r.body.size();require(WinHttpSendRequest(q.p,h.c_str(),(DWORD)h.size(),(LPVOID)r.body.data(),n,n,0));require(WinHttpReceiveResponse(q.p,nullptr));DWORD status=0,z=sizeof(status);require(WinHttpQueryHeaders(q.p,WINHTTP_QUERY_STATUS_CODE|WINHTTP_QUERY_FLAG_NUMBER,WINHTTP_HEADER_NAME_BY_INDEX,&status,&z,WINHTTP_NO_HEADER_INDEX));if(status>=300&&status<400)return {(int)status,J{}};string body;char buf[32768];for(;;){DWORD got=0;require(WinHttpReadData(q.p,buf,sizeof(buf),&got));if(!got)break;require(body.size()+got<=MAX_BODY);body.append(buf,got);}return {(int)status,obs::Parser(body,MAX_BODY).parse()};}catch(...){return {0,J{}};}}
};
}
std::unique_ptr<Transport> loopbackFixtureTransport(){return std::make_unique<Loopback>();}
}
