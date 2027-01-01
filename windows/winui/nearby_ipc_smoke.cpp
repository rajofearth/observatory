// Disposable hosted runner only. Never starts discovery or enables networking.
#include <windows.h>
#include <filesystem>
#include <iostream>
#include <thread>
#include "nearby_ipc_client_win.hpp"
#include "nearby_ipc_session.hpp"
#include <atomic>
#include <memory>
#include "../native-ui/core/windows_worker_ipc.hpp"
#include "nearby-host-pin.hpp"
using obs::J;
int wmain(int argc,wchar_t** argv){
 if(argc!=2||wcscmp(argv[1],L"--explicit-empty-host-fixture")!=0)return 2;
 obs::Handle process;
 try{
  auto path=std::filesystem::path(obs::siblingTool(L"Observatory-Nearby-Agent.exe"));
  obs::Handle pin(CreateFileW(path.c_str(),GENERIC_READ,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr));
  BY_HANDLE_FILE_INFORMATION info{};
  obs::need(pin.v!=INVALID_HANDLE_VALUE&&GetFileInformationByHandle(pin,&info)&&!(info.dwFileAttributes&(FILE_ATTRIBUTE_REPARSE_POINT|FILE_ATTRIBUTE_DIRECTORY))&&obsui::digestFile(pin,16*1024*1024)==OBSERVATORY_PERSISTENT_HOST_SHA256,"Pinned host");
  auto snapshot=J::obj({{"op",J::st("snapshot")}});
  bool prior=false;try{auto r=obsnearby::nearbyControl(path,snapshot);prior=r.at("ok").boolean();}catch(...){}
  obs::need(!prior,"Fixture requires a fresh isolated runner without existing host");
  auto cmd=obs::quoteArg(path.wstring());std::vector<wchar_t> c(cmd.begin(),cmd.end());c.push_back(0);STARTUPINFOW si{};si.cb=sizeof(si);PROCESS_INFORMATION pi{};
  obs::need(CreateProcessW(path.c_str(),c.data(),nullptr,nullptr,FALSE,0,nullptr,nullptr,&si,&pi),"Host launch");process.v=pi.hProcess;CloseHandle(pi.hThread);
  J reply;bool ready=false;for(unsigned i=0;i<20&&!ready;i++){try{reply=obsnearby::nearbyControl(path,snapshot);ready=reply.at("ok").boolean();}catch(...){std::this_thread::sleep_for(std::chrono::milliseconds(250));}}
  obs::need(ready&&reply.keys({"ok","revision","snapshot"}),"Verified control pipe");
  auto s=reply.at("snapshot");obs::need(!s.at("enabled").boolean()&&!s.at("available").boolean()&&!s.at("tailnet_enabled").boolean()&&s.at("peers").a.empty()&&s.at("pending_pair").null(),"No implicit discovery or pairing");
  auto watched=obsnearby::nearbyWatch(path,-1);obs::need(watched.at("ok").boolean()&&watched.at("snapshot").at("enabled").boolean()==false,"Verified event pipe");
  auto detach=obsnearby::nearbyControl(path,J::obj({{"op",J::st("pair_ui")},{"value",J::bl(false)}}));obs::need(detach.at("ok").boolean()&&detach.at("queued").boolean(),"Detach acknowledged");
  bool rejected=false;try{obsnearby::nearbyControl(path,J::obj({{"op",J::st("read_files")}}));}catch(...){rejected=true;}obs::need(rejected,"Remote/broad command denied");
  // Exercise the real production adapter, not merely a separately hand-built
  // snapshot. It must observe the existing exact host without enabling it.
  auto events=std::make_shared<std::atomic<unsigned>>(0);
  {
   obswinui::PersistentNearbySession session([events]{++*events;});
   std::shared_ptr<const obswinui::NearbySnapshot> actual;
   for(unsigned i=0;i<40;i++){actual=session.latest();if(actual->hostConnected&&events->load()>0&&actual->status==L"Sharing disabled")break;std::this_thread::sleep_for(std::chrono::milliseconds(150));}
   obs::need(actual&&actual->hostConnected&&events->load()>0&&actual->status==L"Sharing disabled"&&!actual->enabled&&!actual->available&&!actual->tailnetEnabled&&!actual->tailnetAvailable&&actual->peers.empty()&&actual->outgoing.empty()&&actual->files.empty()&&!actual->prompt,"Live native-view adapter must observe actual disabled host");
   // A quiet revision must not replace the immutable view's snapshot.
   auto stable=session.latest();std::this_thread::sleep_for(std::chrono::milliseconds(500));obs::need(session.latest()==stable,"Quiet host caused view churn");
   session.attachPairUi(false);
  }
  TerminateProcess(process,0);WaitForSingleObject(process,5000);std::cout<<"PASS exact pinned persistent host; SID/session IPC control+event; real view adapter observes disabled host; quiet state stable; broad command denied; no discovery or network.\n";return 0;
 }catch(const std::exception& e){if(process.v){TerminateProcess(process,1);WaitForSingleObject(process,5000);}std::cerr<<"FAIL persistent IPC fixture: "<<e.what()<<"\n";return 1;}
}
