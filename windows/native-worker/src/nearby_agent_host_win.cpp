#ifndef UNICODE
#define UNICODE
#endif
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <sddl.h>
#include <shellapi.h>
#include "nearby_ipc.hpp"
#include <atomic>
#include <thread>
#include <mutex>
#include <condition_variable>
#include <cstring>
namespace obsnearby {
namespace {
const UINT RECEIPT=WM_APP+80,TRAY=WM_APP+81;
struct Handle {HANDLE h=INVALID_HANDLE_VALUE;~Handle(){close();}void close(){if(h!=INVALID_HANDLE_VALUE&&h)CloseHandle(h);h=INVALID_HANDLE_VALUE;}};
struct Security {
 std::wstring sid;PSECURITY_DESCRIPTOR sd=nullptr;SECURITY_ATTRIBUTES sa{sizeof(sa),nullptr,FALSE};
 Security(){Handle token;require(OpenProcessToken(GetCurrentProcess(),TOKEN_QUERY,&token.h));DWORD n=0;GetTokenInformation(token.h,TokenUser,nullptr,0,&n);require(n>0&&n<65536);std::vector<unsigned char>b(n);require(GetTokenInformation(token.h,TokenUser,b.data(),n,&n));LPWSTR raw=nullptr;require(ConvertSidToStringSidW(reinterpret_cast<TOKEN_USER*>(b.data())->User.Sid,&raw));sid=raw;LocalFree(raw);std::wstring sddl=L"D:P(A;;GA;;;"+sid+L")";require(ConvertStringSecurityDescriptorToSecurityDescriptorW(sddl.c_str(),SDDL_REVISION_1,&sd,nullptr));sa.lpSecurityDescriptor=sd;}
 ~Security(){if(sd)LocalFree(sd);}
 std::wstring name(const wchar_t* suffix)const{return L"\\\\.\\pipe\\Observatory-Nearby-"+sid+suffix;}
};
class Host {
 HWND window=nullptr;std::atomic<bool> stop{false};Security security;Handle control,events;
 std::mutex mutex;std::condition_variable changed;J last=snapshotJson(NearbySnapshot{});string serialized=obs::canonical(last),receiptId;int64_t revision=0;
 std::unique_ptr<NearbyAgent> agent;std::thread rpc,watch;
 NOTIFYICONDATAW icon{};std::mutex pairMutex;Handle pairOwner;ULONG pairPid=0;uint64_t pairUntil=0;
 void event(const NearbySnapshot& snapshot){auto json=snapshotJson(snapshot);auto text=obs::canonical(json);bool notified=false;{std::lock_guard<std::mutex>g(mutex);if(text!=serialized){last=std::move(json);serialized=std::move(text);++revision;changed.notify_all();}auto&t=snapshot.transfer;if(t.receipt&&t.index==t.count&&!t.id.empty()&&t.id!=receiptId){receiptId=t.id;notified=true;}}if(notified&&!stop&&window)PostMessageW(window,RECEIPT,0,0);}
 J reply(){std::lock_guard<std::mutex> g(mutex);return J::obj({{"ok",J::bl(true)},{"revision",J::n(revision)},{"snapshot",last}});}
 void endPair(){pairOwner.close();pairPid=0;pairUntil=0;if(agent)agent->attachPairUi(false);}
 void pairAlive(){std::lock_guard<std::mutex>g(pairMutex);if(pairPid&&(WaitForSingleObject(pairOwner.h,0)!=WAIT_TIMEOUT||GetTickCount64()>=pairUntil))endPair();}
 bool pairClient(ULONG pid){std::lock_guard<std::mutex>g(pairMutex);return pairPid==pid&&pairOwner.h!=INVALID_HANDLE_VALUE&&WaitForSingleObject(pairOwner.h,0)==WAIT_TIMEOUT&&GetTickCount64()<pairUntil;}
 void pairControl(ULONG pid,bool active){std::lock_guard<std::mutex>g(pairMutex);if(!active){if(pairPid==pid)endPair();return;}if(pairPid==pid&&WaitForSingleObject(pairOwner.h,0)==WAIT_TIMEOUT&&GetTickCount64()<pairUntil){pairUntil=GetTickCount64()+30000;agent->attachPairUi(true);return;}if(pairPid&&pairPid!=pid&&WaitForSingleObject(pairOwner.h,0)==WAIT_TIMEOUT&&GetTickCount64()<pairUntil)throw std::runtime_error("Pair UI already attached");endPair();pairOwner.h=OpenProcess(SYNCHRONIZE,FALSE,pid);require(pairOwner.h!=nullptr,"Pair UI process unavailable");pairPid=pid;pairUntil=GetTickCount64()+30000;agent->attachPairUi(true);}
 J execute(const J& r,bool isWatch,ULONG pid){
  if(isWatch){{std::lock_guard<std::mutex>g(pairMutex);if(pairPid==pid&&WaitForSingleObject(pairOwner.h,0)==WAIT_TIMEOUT&&GetTickCount64()<pairUntil){pairUntil=GetTickCount64()+30000;agent->attachPairUi(true);}}require(r.keys({"op","after"})&&r.at("op").str()=="watch");auto after=r.at("after").integer();require(after>=-1);{std::unique_lock<std::mutex>g(mutex);changed.wait_for(g,std::chrono::seconds(10),[&]{return stop||revision!=after;});}return reply();}
  auto c=parseNearbyCommand(r);if(c.op=="snapshot")return reply();if(c.op=="enable")agent->enable(c.value);else if(c.op=="pause")agent->pause(c.value);else if(c.op=="tailnet")agent->tailnet(c.value);else if(c.op=="pause_send")agent->pauseSend(c.ids,c.value);else if(c.op=="stop_preparing")agent->stopPreparing();else if(c.op=="pair_ui")pairControl(pid,c.value);else if(c.op=="verify"){require(pairClient(pid),"Open pairing UI");agent->verify(c.id);}else if(c.op=="forget")agent->forget(c.id);else if(c.op=="confirm"){require(pairClient(pid),"Open pairing UI");agent->confirm(c.transcript,c.value);}else if(c.op=="send"){require(pairClient(pid),"Open Nearby UI");agent->send(c.id,c.files);}
  return J::obj({{"ok",J::bl(true)},{"queued",J::bl(true)}});
 }
 void loop(HANDLE p,bool isWatch){while(!stop){BOOL connected=ConnectNamedPipe(p,nullptr);if(!connected&&GetLastError()!=ERROR_PIPE_CONNECTED){if(stop)break;Sleep(100);continue;}if(stop){DisconnectNamedPipe(p);break;}try{ULONG pid=0;DWORD clientSession=0,ourSession=0;require(GetNamedPipeClientProcessId(p,&pid)&&ProcessIdToSessionId(pid,&clientSession)&&ProcessIdToSessionId(GetCurrentProcessId(),&ourSession)&&clientSession==ourSession,"Same logon session required");std::vector<char>b(65536);DWORD n=0;require(ReadFile(p,b.data(),(DWORD)b.size(),&n,nullptr)&&n>0,"Invalid IPC frame");string request(b.data(),n);auto parsed=obs::Parser(request,65536,2048).parse();auto out=obs::canonical(execute(parsed,isWatch,pid));require(out.size()<=262144);DWORD sent=0;WriteFile(p,out.data(),(DWORD)out.size(),&sent,nullptr);}catch(...){const char* err="{\"ok\":false,\"error\":\"invalid_or_unavailable\"}";DWORD sent=0;WriteFile(p,err,(DWORD)strlen(err),&sent,nullptr);}if(!stop)FlushFileBuffers(p);DisconnectNamedPipe(p);}}
 HANDLE pipe(const wchar_t* suffix){auto name=security.name(suffix);auto p=CreateNamedPipeW(name.c_str(),PIPE_ACCESS_DUPLEX|FILE_FLAG_FIRST_PIPE_INSTANCE,PIPE_TYPE_MESSAGE|PIPE_READMODE_MESSAGE|PIPE_WAIT|PIPE_REJECT_REMOTE_CLIENTS,1,262144,65536,0,&security.sa);require(p!=INVALID_HANDLE_VALUE,"Nearby local host already running or pipe unavailable");return p;}
 void showNotice(){icon.uFlags=NIF_INFO;wcscpy_s(icon.szInfoTitle,_countof(icon.szInfoTitle),L"Observatory: files received");wcscpy_s(icon.szInfo,_countof(icon.szInfo),L"Saved to Downloads / Observatory-saves. Receipt verified.");icon.dwInfoFlags=NIIF_INFO;Shell_NotifyIconW(NIM_MODIFY,&icon);}
 void menu(){HMENU m=CreatePopupMenu();auto p=agent->snapshot();AppendMenuW(m,MF_STRING,1,p.enabled?L"Disable sharing":L"Enable sharing");AppendMenuW(m,MF_STRING,2,p.paused?L"Resume receiving":L"Pause receiving");AppendMenuW(m,MF_STRING,4,p.tailnetEnabled?L"Disable Tailscale route":L"Use existing Tailscale");AppendMenuW(m,MF_SEPARATOR,0,nullptr);AppendMenuW(m,MF_STRING,3,L"Quit Observatory sharing");POINT at{};GetCursorPos(&at);SetForegroundWindow(window);auto cmd=TrackPopupMenu(m,TPM_RETURNCMD|TPM_NONOTIFY,at.x,at.y,0,window,nullptr);DestroyMenu(m);try{if(cmd==1)agent->enable(!p.enabled);if(cmd==2)agent->pause(!p.paused);if(cmd==3)DestroyWindow(window);if(cmd==4)agent->tailnet(!p.tailnetEnabled);}catch(...){}}
 static LRESULT CALLBACK proc(HWND h,UINT msg,WPARAM w,LPARAM l){auto* self=reinterpret_cast<Host*>(GetWindowLongPtrW(h,GWLP_USERDATA));if(msg==WM_NCCREATE){self=static_cast<Host*>(reinterpret_cast<CREATESTRUCTW*>(l)->lpCreateParams);SetWindowLongPtrW(h,GWLP_USERDATA,(LONG_PTR)self);}if(!self)return DefWindowProcW(h,msg,w,l);if(msg==WM_TIMER){self->pairAlive();return 0;}if(msg==RECEIPT){self->showNotice();return 0;}if(msg==TRAY&&(l==WM_RBUTTONUP||l==WM_LBUTTONUP)){self->menu();return 0;}if(msg==WM_DESTROY){KillTimer(h,1);self->stop=true;self->changed.notify_all();PostQuitMessage(0);return 0;}return DefWindowProcW(h,msg,w,l);}
public:
 int run(HINSTANCE instance){control.h=pipe(L"-control");events.h=pipe(L"-events");
  WNDCLASSW cls{};cls.lpfnWndProc=proc;cls.hInstance=instance;cls.lpszClassName=L"ObservatoryPersistentNearbyHost";require(RegisterClassW(&cls)!=0);window=CreateWindowExW(WS_EX_TOOLWINDOW,cls.lpszClassName,L"Observatory sharing",WS_POPUP,0,0,0,0,nullptr,nullptr,instance,this);require(window!=nullptr);icon.cbSize=sizeof(icon);icon.hWnd=window;icon.uID=1;icon.uFlags=NIF_MESSAGE|NIF_ICON|NIF_TIP;icon.uCallbackMessage=TRAY;icon.hIcon=LoadIconW(nullptr,IDI_APPLICATION);wcscpy_s(icon.szTip,_countof(icon.szTip),L"Observatory sharing");Shell_NotifyIconW(NIM_ADD,&icon);
  agent=std::make_unique<NearbyAgent>([this](const auto& s){event(s);});SetTimer(window,1,1000,nullptr);rpc=std::thread([this]{loop(control.h,false);});watch=std::thread([this]{loop(events.h,true);});MSG msg;while(GetMessageW(&msg,nullptr,0,0)>0){TranslateMessage(&msg);DispatchMessageW(&msg);}return 0;}
 ~Host(){stop=true;changed.notify_all();if(control.h!=INVALID_HANDLE_VALUE)CancelIoEx(control.h,nullptr);if(events.h!=INVALID_HANDLE_VALUE)CancelIoEx(events.h,nullptr);if(rpc.joinable()){CancelSynchronousIo(rpc.native_handle());rpc.join();}if(watch.joinable()){CancelSynchronousIo(watch.native_handle());watch.join();}agent.reset();if(window){Shell_NotifyIconW(NIM_DELETE,&icon);window=nullptr;}}
};
}}
int WINAPI wWinMain(HINSTANCE instance,HINSTANCE,LPWSTR,int){try{obsnearby::Host h;return h.run(instance);}catch(...){return 3;}}
