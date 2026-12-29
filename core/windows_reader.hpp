#pragma once
#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <string>
#include <vector>
#include "model.hpp"
namespace obs {
struct Handle{HANDLE v=nullptr;Handle()=default;explicit Handle(HANDLE h):v(h){}~Handle(){if(v&&v!=INVALID_HANDLE_VALUE)CloseHandle(v);}Handle(const Handle&)=delete;Handle&operator=(const Handle&)=delete;void close(){if(v&&v!=INVALID_HANDLE_VALUE)CloseHandle(v);v=nullptr;}operator HANDLE() const{return v;}};
inline std::wstring quoteArg(const std::wstring&s){need(s.size()<4096,"argument length");std::wstring out=L"\"";size_t slash=0;for(auto c:s){if(c==L'\\'){slash++;continue;}if(c==L'"'){out.append(slash*2+1,L'\\');out+=c;}else{out.append(slash,L'\\');out+=c;}slash=0;}out.append(slash*2,L'\\');return out+L'"';}
inline std::wstring siblingTool(const wchar_t*name){wchar_t p[4096];DWORD n=GetModuleFileNameW(nullptr,p,4096);need(n&&n<4096,"module path");std::wstring s(p,n);auto k=s.find_last_of(L"\\/");need(k!=std::wstring::npos,"module directory");return s.substr(0,k+1)+name;}
struct ToolResult{DWORD code;std::string output;};
inline ToolResult runSiblingTool(const wchar_t*name,const std::vector<std::wstring>&args,size_t maxBytes,DWORD timeoutMs){
 std::wstring exe=siblingTool(name);DWORD attrs=GetFileAttributesW(exe.c_str());need(attrs!=INVALID_FILE_ATTRIBUTES&&!(attrs&(FILE_ATTRIBUTE_DIRECTORY|FILE_ATTRIBUTE_REPARSE_POINT)),"verified helper missing");
 SECURITY_ATTRIBUTES sa{sizeof(sa),nullptr,TRUE};HANDLE r,w;need(CreatePipe(&r,&w,&sa,65536)!=0,"pipe create");Handle readEnd(r),writeEnd(w);need(SetHandleInformation(r,HANDLE_FLAG_INHERIT,0)!=0,"pipe inheritance");
 Handle nullIn(CreateFileW(L"NUL",GENERIC_READ|GENERIC_WRITE,FILE_SHARE_READ|FILE_SHARE_WRITE,&sa,OPEN_EXISTING,0,nullptr));need(nullIn.v!=INVALID_HANDLE_VALUE,"null handle");
 size_t bytes=0;InitializeProcThreadAttributeList(nullptr,1,0,&bytes);std::vector<unsigned char> attr(bytes);auto*a=reinterpret_cast<LPPROC_THREAD_ATTRIBUTE_LIST>(attr.data());need(InitializeProcThreadAttributeList(a,1,0,&bytes)!=0,"attribute list");
 HANDLE inherit[]={w,nullIn.v};if(!UpdateProcThreadAttribute(a,0,PROC_THREAD_ATTRIBUTE_HANDLE_LIST,inherit,sizeof(inherit),nullptr,nullptr)){DeleteProcThreadAttributeList(a);throw std::runtime_error("handle list");}
 STARTUPINFOEXW si{};si.StartupInfo.cb=sizeof(si);si.StartupInfo.dwFlags=STARTF_USESTDHANDLES;si.StartupInfo.hStdInput=nullIn;si.StartupInfo.hStdOutput=w;si.StartupInfo.hStdError=nullIn;si.lpAttributeList=a;PROCESS_INFORMATION pi{};
 std::wstring cmd=quoteArg(exe);for(auto&a:args)cmd+=L" "+quoteArg(a);std::vector<wchar_t> mutableCmd(cmd.begin(),cmd.end());mutableCmd.push_back(0);
 Handle job(CreateJobObjectW(nullptr,nullptr));if(!job.v){DeleteProcThreadAttributeList(a);throw std::runtime_error("reader job unavailable");}JOBOBJECT_EXTENDED_LIMIT_INFORMATION ji{};ji.BasicLimitInformation.LimitFlags=JOB_OBJECT_LIMIT_KILL_ON_JOB_CLOSE;if(!SetInformationJobObject(job,JobObjectExtendedLimitInformation,&ji,sizeof(ji))){DeleteProcThreadAttributeList(a);throw std::runtime_error("reader job limit");}
 BOOL ok=CreateProcessW(exe.c_str(),mutableCmd.data(),nullptr,nullptr,TRUE,CREATE_NO_WINDOW|CREATE_SUSPENDED|EXTENDED_STARTUPINFO_PRESENT,nullptr,nullptr,&si.StartupInfo,&pi);DeleteProcThreadAttributeList(a);writeEnd.close();nullIn.close();need(ok!=0,"journal reader launch");Handle proc(pi.hProcess),thread(pi.hThread);if(!AssignProcessToJobObject(job,proc)||ResumeThread(thread)==(DWORD)-1){TerminateProcess(proc,70);WaitForSingleObject(proc,1000);throw std::runtime_error("reader bounded job");}thread.close();
 std::string output;const auto start=GetTickCount64();bool complete=false;char buf[8192];try{while(!complete){DWORD available=0;if(!PeekNamedPipe(readEnd,nullptr,0,nullptr,&available,nullptr)){if(GetLastError()==ERROR_BROKEN_PIPE)break;throw std::runtime_error("reader pipe failed");}if(available){DWORD got=0;need(ReadFile(readEnd,buf,std::min<DWORD>(available,sizeof(buf)),&got,nullptr)!=0,"reader pipe read");output.append(buf,got);need(output.size()<=maxBytes,"reader output limit");}else if(WaitForSingleObject(proc,0)==WAIT_OBJECT_0)complete=true;else Sleep(5);need(GetTickCount64()-start<=timeoutMs,"reader timeout");}need(WaitForSingleObject(proc,1000)==WAIT_OBJECT_0,"reader did not exit");
 DWORD code=0;need(GetExitCodeProcess(proc,&code)!=0,"reader exit");SecureZeroMemory(buf,sizeof(buf));return {code,std::move(output)};
 }catch(...){SecureZeroMemory(buf,sizeof(buf));if(!output.empty())SecureZeroMemory(output.data(),output.size());if(WaitForSingleObject(proc,0)!=WAIT_OBJECT_0){TerminateProcess(proc,70);WaitForSingleObject(proc,1000);}throw;}
}
inline Frames readWindows(const std::wstring&scope,const Day&day,bool isHealth){
 need(scope.size()>3&&scope[1]==L':'&&scope[2]==L'\\'&&scope.find(L'"')==std::wstring::npos,"explicit absolute scope required");
 auto r=runSiblingTool(L"obs-journal-read.exe",{isHealth?L"health":L"timeline",std::wstring(day.date.begin(),day.date.end()),scope},8*1024*1024+4096,8000);
 try{if(r.code==2){need(r.output.empty(),"missing reader unexpected output");Frames f;f.missing=true;return f;}need(r.code==0,"collector read failed");auto f=readerFrames(r.output);SecureZeroMemory(r.output.data(),r.output.size());return f;}catch(...){if(!r.output.empty())SecureZeroMemory(r.output.data(),r.output.size());throw;}
}
inline Source readSourceWindows(const std::wstring&scope,const Day&d){return source(d,readWindows(scope,d,false),readWindows(scope,d,true));}
}
