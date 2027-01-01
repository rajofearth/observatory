#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <shlobj.h>
#include <shellapi.h>
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <deque>
#include <mutex>
#include <set>
#include <thread>
#include "nearby_ipc_session.hpp"
#include "nearby_session.hpp" // pure snapshot equivalence
#include "../native-ui/core/windows_worker_ipc.hpp"
#include "nearby_ipc_client_win.hpp"
#include "nearby-host-pin.hpp"
namespace obswinui {
namespace {
using obs::J;
using obs::need;
J req(const char* op){return J::obj({{"op",J::st(op)}});}
J flag(const char* op,bool value){auto j=req(op);j.o["value"]=J::bl(value);return j;}
J peer(const char* op,const std::string& id){auto j=req(op);j.o["peer"]=J::st(id);return j;}
std::wstring safeText(const J& j,size_t max=240){return obsui::utf16(obsui::label(j,max));}
std::wstring sizeText(uint64_t n){if(n<1024)return std::to_wstring(n)+L" B";if(n<1024*1024)return std::to_wstring(n/1024)+L" KiB";return std::to_wstring(n/(1024*1024))+L" MiB";}
std::filesystem::path hostPath(){return obs::siblingTool(L"Observatory-Nearby-Agent.exe");}
void checkPin(const std::filesystem::path& path,obs::Handle& pin){
 pin.v=CreateFileW(path.c_str(),GENERIC_READ,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr);
 BY_HANDLE_FILE_INFORMATION info{};
 need(pin.v!=INVALID_HANDLE_VALUE&&GetFileInformationByHandle(pin,&info)&&!(info.dwFileAttributes&(FILE_ATTRIBUTE_REPARSE_POINT|FILE_ATTRIBUTE_DIRECTORY)),"Nearby agent missing or unsafe");
 need(obsui::digestFile(pin,16*1024*1024)==OBSERVATORY_PERSISTENT_HOST_SHA256,"Nearby agent hash mismatch");
}
void startHost(const std::filesystem::path& path){
 auto cmd=obs::quoteArg(path.wstring());std::vector<wchar_t> input(cmd.begin(),cmd.end());input.push_back(0);
 STARTUPINFOW si{};si.cb=sizeof(si);PROCESS_INFORMATION pi{};
 need(CreateProcessW(path.c_str(),input.data(),nullptr,nullptr,FALSE,0,nullptr,path.parent_path().c_str(),&si,&pi),"Nearby agent launch failed");
 CloseHandle(pi.hThread);CloseHandle(pi.hProcess); // persistent host owns its lifetime
}
}
struct PersistentNearbySession::Shared : std::enable_shared_from_this<Shared> {
 mutable std::mutex lock;std::condition_variable wake;
 Event event;std::atomic_bool stopping{false},connected{false};
 std::deque<J> commands;std::vector<std::filesystem::path> chosen;
 std::shared_ptr<const NearbySnapshot> current=std::make_shared<NearbySnapshot>();
 NearbySnapshot host;std::filesystem::path path;std::set<std::string> delivered;bool baseline=false,seenSnapshot=false;std::string incomingReceipt;
 uint64_t receiptSequence=0;int64_t revision=-1;bool queued=false;
 explicit Shared(Event e):event(std::move(e)){}
 void publish(){
  Event callback;{std::lock_guard<std::mutex> g(lock);NearbySnapshot next=host;for(auto& f:chosen)next.files.push_back(f.filename().wstring());
   if(queued){next.busy=true;next.phase=NearbyPhase::Working;next.status=L"Request queued to background sharing";}
   if(equivalent(*current,next))return;current=std::make_shared<NearbySnapshot>(std::move(next));callback=event;}
  if(callback&&!stopping)try{callback();}catch(...){}
 }
 void fail(const std::wstring& message){
  {std::lock_guard<std::mutex>g(lock);host={};host.status=message;host.phase=NearbyPhase::Notice;queued=false;connected=false;}publish();
 }
 void ingest(const J& reply){
  need(reply.keys({"ok","revision","snapshot"})&&reply.at("ok").boolean(),"Snapshot reply shape");auto rev=reply.at("revision").integer();need(rev>=0,"Snapshot revision");
  auto& j=reply.at("snapshot");need(j.keys({"enabled","paused","available","tailnet_enabled","tailnet_available","status","peers","outgoing","pending_pair","transfer"}),"Nearby snapshot shape");
  NearbySnapshot n;n.hostConnected=true;n.enabled=j.at("enabled").boolean();n.paused=j.at("paused").boolean();n.available=j.at("available").boolean();n.tailnetEnabled=j.at("tailnet_enabled").boolean();n.tailnetAvailable=j.at("tailnet_available").boolean();n.status=safeText(j.at("status"),160);
  auto& peers=j.at("peers");need(peers.type==J::Array&&peers.a.size()<=128,"Peer cap");std::set<std::string> ids;
  for(auto& p:peers.a){need(p.keys({"id","label","route","trusted","online"}),"Peer shape");auto id=obsui::id(p.at("id"));auto name=safeText(p.at("label"),128);auto route=p.at("route").str();bool trusted=p.at("trusted").boolean(),online=p.at("online").boolean();
   need(ids.insert(id).second&&obsui::allowed(route,{"LAN","Tailnet","none","LAN hint"})&&(!online||(trusted&&(route=="LAN"||route=="Tailnet"))),"Peer presence or identity");n.peers.push_back({id,name,trusted,online,obsui::utf16(route)});if(trusted)n.trusted.push_back({id,name});}
  auto& pair=j.at("pending_pair");if(!pair.null()){need(pair.keys({"transcript","label","sas","outgoing"}),"Pair prompt shape");auto token=obsui::hash(pair.at("transcript"));auto sas=pair.at("sas").str();need(sas.size()==6&&sas.find_first_not_of("0123456789")==std::string::npos,"Pair code");n.prompt=NearbyPrompt{token,safeText(pair.at("label"),128),obsui::utf16(sas),!pair.at("outgoing").boolean()};}
  auto&t=j.at("transfer");need(t.keys({"id","peer","file","phase","verified","total","index","count","receipt"}),"Transfer shape");
  auto phase=t.at("phase").str();need(obsui::allowed(phase,{"","Preparing","Receiving","Saved"}),"Transfer phase");
  auto id=t.at("id").str();if(!id.empty())need(obsui::uuid(id),"Transfer identity");
  auto total=obsui::number(t.at("total"),256LL*1024*1024);auto verified=obsui::number(t.at("verified"),total);auto index=obsui::number(t.at("index"),16),count=obsui::number(t.at("count"),16);bool receipt=t.at("receipt").boolean();need(index<=count&&(!receipt||(phase=="Saved"&&!id.empty()&&verified==total)),"Transfer bounds");
  auto name=safeText(t.at("file"),240);auto from=safeText(t.at("peer"),128);
  // The host reports local encryption separately from actual remote receiving.
  // Idle/stale preparing counters, queued files and unsigned status are not delivery.
  if((phase=="Receiving"||phase=="Preparing")&&verified<total&&n.enabled&&!n.paused&&n.status.find(L"interrupted")==std::wstring::npos){n.phase=NearbyPhase::Transfer;n.busy=true;n.title=(phase=="Preparing"?L"Preparing ":L"Receiving ")+name;n.file=verified;n.fileTotal=total;
   n.detail=sizeText(verified)+L" / "+sizeText(total);if(index&&count)n.detail+=L" · File "+std::to_wstring(index)+L" of "+std::to_wstring(count);}
  auto& out=j.at("outgoing");need(out.type==J::Array&&out.a.size()<=256,"Outgoing cap");std::set<std::string> newDelivered;std::wstring completed;
  size_t pending=0;for(auto& item:out.a){need(item.keys({"id","name","recipient","size","delivered"}),"Outgoing shape");auto key=obsui::id(item.at("id"));auto file=safeText(item.at("name"),240);safeText(item.at("recipient"),128);obsui::number(item.at("size"),256LL*1024*1024);if(item.at("delivered").boolean()){newDelivered.insert(key);if(baseline&&!delivered.count(key))completed=file;}else ++pending;}
  if(pending&&!n.busy){n.phase=NearbyPhase::Waiting;n.detail=std::to_wstring(pending)+L" encrypted files queued";n.status=n.detail+L" · waiting for signed receipt";}
  {std::lock_guard<std::mutex>g(lock);
   if(rev<revision)return;
   if(rev==revision&&connected)return;
   if(n.enabled&&n.available){if(baseline&&!completed.empty()){n.phase=NearbyPhase::Receipt;n.title=L"Delivered: "+completed;n.detail=L"Signed receipt verified.";n.receiptId=++receiptSequence;}
    if(!baseline)baseline=true;delivered=std::move(newDelivered);}
   if(receipt&&n.enabled){if(seenSnapshot&&incomingReceipt!=id){n.phase=NearbyPhase::Receipt;n.title=L"Saved: "+name;n.detail=L"Saved file verified.";n.receiptId=++receiptSequence;}incomingReceipt=id;}
   if(host.receiptId&&n.phase!=NearbyPhase::Transfer&&n.phase!=NearbyPhase::Receipt){n.receiptId=host.receiptId;}
   seenSnapshot=true;rev=std::max<int64_t>(rev,0);revision=rev;connected=true;host=std::move(n);queued=false;
  }publish();
 }
 void watchLoop(){
  obs::Handle pinned;try{path=hostPath();checkPin(path,pinned);}catch(...){fail(L"Nearby agent missing or did not match this build.");return;}
  unsigned launches=0;
  while(!stopping){
   try{
    if(!connected){
     try{ingest(obsnearby::nearbyControl(path,req("snapshot")));}
     catch(...){if(launches<2){++launches;startHost(path);}std::this_thread::sleep_for(std::chrono::milliseconds(500));ingest(obsnearby::nearbyControl(path,req("snapshot")));}
    }
    int64_t after;{std::lock_guard<std::mutex>g(lock);after=revision;}ingest(obsnearby::nearbyWatch(path,after));
   }catch(...){fail(L"Nearby background agent unavailable.");{std::lock_guard<std::mutex>g(lock);revision=-1;baseline=false;seenSnapshot=false;incomingReceipt.clear();}for(int i=0;i<10&&!stopping;i++)std::this_thread::sleep_for(std::chrono::milliseconds(200));}
  }
 }
 void commandLoop(){
  while(!stopping){J j;{
    std::unique_lock<std::mutex>g(lock);wake.wait(g,[&]{return stopping||!commands.empty();});if(stopping)break;j=std::move(commands.front());commands.pop_front();}
   try{
    need(connected,"Background agent offline");auto r=obsnearby::nearbyControl(path,j);need(r.keys({"ok","queued"})&&r.at("ok").boolean()&&r.at("queued").boolean(),"Command acknowledgement");
    {std::lock_guard<std::mutex>g(lock);queued=false;if(j.at("op").str()=="send")chosen.clear();}
   }catch(...){std::lock_guard<std::mutex>g(lock);queued=false;host.status=L"Request not confirmed. Check the background agent."; }
   publish();
  }
 }
 void post(J j,bool busy=false){bool rejected=false;{std::lock_guard<std::mutex>g(lock);if(stopping||commands.size()>=32||!connected){host.status=L"Nearby background agent unavailable.";rejected=true;}else{commands.push_back(std::move(j));if(busy)queued=true;}}publish();if(!rejected)wake.notify_one();}
 void stop(){// Best effort detach on the command executor before process teardown.
  if(connected)try{obsnearby::nearbyControl(path,flag("pair_ui",false));}catch(...){}
  stopping=true;wake.notify_all();
 }
};
PersistentNearbySession::PersistentNearbySession(Event e):state(std::make_shared<Shared>(std::move(e))){
 auto s=state;std::thread([s]{s->watchLoop();}).detach();std::thread([s]{s->commandLoop();}).detach();
}
PersistentNearbySession::~PersistentNearbySession(){auto s=std::move(state);if(s){std::thread([s]{s->stop();}).detach();}}
std::shared_ptr<const NearbySnapshot> PersistentNearbySession::latest()const{std::lock_guard<std::mutex>g(state->lock);return state->current;}
void PersistentNearbySession::attachPairUi(bool enabled){state->post(flag("pair_ui",enabled));}
void PersistentNearbySession::setEnabled(bool b){state->post(flag("enable",b));}
void PersistentNearbySession::setPaused(bool p){state->post(flag("pause",p));}
void PersistentNearbySession::setTailnet(bool b){state->post(flag("tailnet",b));}
void PersistentNearbySession::choose(std::vector<std::filesystem::path> f){need(!f.empty()&&f.size()<=16,"File count");{std::lock_guard<std::mutex>g(state->lock);state->chosen=std::move(f);}state->publish();}
void PersistentNearbySession::send(std::string id){auto j=peer("send",id);std::vector<J> paths;{std::lock_guard<std::mutex>g(state->lock);for(auto&f:state->chosen)paths.push_back(J::st(obsui::utf8(f.wstring())));}need(!paths.empty(),"No selected files");j.o["files"]=J::arr(paths);state->post(std::move(j),true);}
void PersistentNearbySession::confirm(std::string id,bool yes){auto j=req("confirm");j.o["transcript"]=J::st(id);j.o["matches"]=J::bl(yes);state->post(std::move(j),true);}
void PersistentNearbySession::forget(std::string id){state->post(peer("forget",id));}
void PersistentNearbySession::openSavedFolder(){PWSTR raw=nullptr;need(SUCCEEDED(SHGetKnownFolderPath(FOLDERID_Downloads,KF_FLAG_DONT_VERIFY,nullptr,&raw))&&raw,"Downloads unavailable");std::filesystem::path path(raw);CoTaskMemFree(raw);path/=L"Observatory-saves";need(std::filesystem::is_directory(path),"No saved files yet");ShellExecuteW(nullptr,L"open",path.c_str(),nullptr,nullptr,SW_SHOWNORMAL);}
}
