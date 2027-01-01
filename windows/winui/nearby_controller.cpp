// Transport operations are extracted from the verified 057 Window controller;
// only UI ownership/presentation is replaced. No wire, storage or cryptographic changes.
#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <winsock2.h>
#include <windows.h>
#include <windns.h>
#include <shellapi.h>
#include "nearby_controller.hpp"
#include "nearby_storage_win.hpp"
#include "nearby_socket_win.hpp"
#include "nearby_meter.hpp"
#include "nearby_auto_receive.hpp"
#include <chrono>
#include <atomic>
#include <thread>
#include <condition_variable>
#include <iomanip>
#include <sstream>
namespace obswinui {
using namespace obsnearby;
namespace {
using Clock=std::chrono::steady_clock;
int64_t ticks(){return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now().time_since_epoch()).count();}
std::wstring wide(const string& s){if(s.empty())return {};int n=MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,s.data(),int(s.size()),nullptr,0);if(n<=0)return L"Invalid name";std::wstring w(n,L'\0');MultiByteToWideChar(CP_UTF8,MB_ERR_INVALID_CHARS,s.data(),int(s.size()),w.data(),n);return w;}
std::wstring sizeText(uint64_t n){const wchar_t* units[]={L"B",L"KiB",L"MiB",L"GiB"};double d=double(n);int k=0;while(d>=1024&&k<3){d/=1024;k++;}std::wostringstream out;out<<std::fixed<<std::setprecision(k?1:0)<<d<<L" "<<units[k];return out.str();}
std::wstring etaText(uint64_t s){return s<60?std::to_wstring(s)+L" sec":std::to_wstring(s/60)+L" min "+std::to_wstring(s%60)+L" sec";}
struct Listed{Manifest manifest;Meta meta;};
struct View {std::wstring status=L"Nearby is off.",title,detail;NearbyPhase phase=NearbyPhase::Idle;uint64_t file=0,fileTotal=0,total=0,totalBytes=0;};
}
struct NearbyController::Impl {
 bool enabled=false,closing=false;
 std::unique_ptr<Crypto> crypto;std::unique_ptr<WindowsNearbyStorage> storage;std::unique_ptr<PairBroker> broker;
 std::unique_ptr<FileServer> server;std::unique_ptr<WindowsSocketServer> socketServer;std::unique_ptr<WindowsLan> lan;LocalLink link{};OutboundMeter meter;
 std::vector<Discovered> peers;std::vector<std::filesystem::path> chosen;std::vector<OutgoingFile> outgoing;
 AutoReceive autoReceive;std::atomic<uint64_t> publication{0};std::atomic<bool> busy{false},cancelled{false},done{false};
 std::thread work;std::mutex lock;std::condition_variable pairingWait;std::shared_ptr<WindowsSocketClient> active;
 std::optional<Pair> pairPrompt,pendingInbound;std::optional<Discovered> unreachable;int pairAnswer=0;View view;
 uint64_t receiptSerial=0;std::vector<NearbyPeer> cachedPeers;std::vector<NearbyTrusted> cachedTrusted;std::vector<std::wstring> cachedFiles;
 bool stageDone=false;std::vector<string> stageIds,batchIds,completedReceives;int64_t lastPoll=0,lastDisplay=0,lastLinkCheck=0,networkStarted=0;
 void status(std::wstring s){std::lock_guard<std::mutex> g(lock);view.status=std::move(s);}
 void message(std::wstring s,NearbyPhase phase=NearbyPhase::Idle){View v;v.status=std::move(s);v.phase=phase;progress(v);}
 void progress(const View& v){std::lock_guard<std::mutex> g(lock);view=v;if(v.phase==NearbyPhase::Receipt)++receiptSerial;}
 bool checkCancel(){return cancelled.load();}void requireActive(){if(checkCancel())throw std::runtime_error("paused");}
 std::shared_ptr<WindowsSocketClient> connect(const Discovered& d){requireActive();std::shared_ptr<WindowsSocketClient> c;try{c=std::make_shared<WindowsSocketClient>(link,d);}catch(...){std::lock_guard<std::mutex> g(lock);if(!checkCancel())unreachable=d;throw;}{std::lock_guard<std::mutex> g(lock);active=c;}if(checkCancel()){c->stop();throw std::runtime_error("paused");}return c;}
 Pair getPair(const Discovered& d){auto local=storage->identity();if(auto pin=storage->known(d.id))return {local,*pin,"",""};auto deadline=Clock::now()+std::chrono::seconds(90);auto call=[&](const J& q){auto socket=connect(d);auto result=socket->call(q);socket->stop();return result;};auto pair=beginPair(*crypto,local,storage->label(),d.id,call);{std::lock_guard<std::mutex> g(lock);pairPrompt=pair;pairAnswer=0;}{std::unique_lock<std::mutex> g(lock);pairingWait.wait_until(g,deadline,[&]{return pairAnswer||checkCancel();});require(pairAnswer==1&&!checkCancel(),"pairing not confirmed");pairPrompt.reset();}
  status(L"Waiting for the other device to confirm…");while(Clock::now()<deadline){requireActive();if(completePair(*crypto,pair,*storage,true,call))return pair;std::this_thread::sleep_for(std::chrono::milliseconds(600));}throw std::runtime_error("pairing expired");}

 void start(std::function<void()> f){
  if(busy||closing||!enabled||!lan)return;
  if(work.joinable())work.join();
  done=false;cancelled=false;busy=true;
  work=std::thread([this,f=std::move(f)]{try{f();}catch(...){message(checkCancel()?L"Paused. Files already saved are kept.":autoReceive.paused()?L"Receiving paused. Resume when ready.":L"Could not finish. Keep both devices nearby and retry.",NearbyPhase::Notice);}
   {std::lock_guard<std::mutex> g(lock);active.reset();pairPrompt.reset();pairAnswer=0;}
   busy=false;done=true;
  });
 }
 void pause(){cancelled=true;std::shared_ptr<WindowsSocketClient> c;{std::lock_guard<std::mutex> g(lock);c=active;pairAnswer=-1;}if(c)c->stop();pairingWait.notify_all();}
 void stopNetwork(){pause();if(lan){lan->stop();lan.reset();}if(socketServer){socketServer->stop();socketServer.reset();}if(broker)broker->clear();peers.clear();pendingInbound.reset();}
 void startNetwork(){try{link=selectLocalLink();if(!storage)storage=std::make_unique<WindowsNearbyStorage>(*crypto);broker=std::make_unique<PairBroker>(*crypto,storage->identity(),storage->label(),*storage);server=std::make_unique<FileServer>(*crypto,storage->identity(),*storage,*broker,*storage,[this]{return publication.load();});socketServer=std::make_unique<WindowsSocketServer>(link,[this](const J&q){return server->process(q,nowMs());},[this](const J&q,const J&r){meter.sent(q,r,ticks());});lan=std::make_unique<WindowsLan>(link,storage->identity().id,storage->label(),socketServer->port());networkStarted=ticks();message(L"Looking for nearby devices…");}catch(...){stopNetwork();message(L"Connect to a local Wi-Fi or Ethernet network.",NearbyPhase::Notice);}}
 void doSend(Discovered peer){auto files=chosen;message(L"Preparing to share with "+wide(peer.label)+L"…",NearbyPhase::Working);start([this,peer,files]{auto pair=getPair(peer);auto s=connect(peer);auto call=[&](const J&q){requireActive();return s->call(q);};inbox(*crypto,pair,call);s->stop();struct Publication{std::atomic<uint64_t>& n;Publication(std::atomic<uint64_t>& v):n(v){++n;}~Publication(){++n;}} publishing(publication);uint64_t completed=0,all=0;for(auto& f:files){std::error_code ec;auto n=std::filesystem::file_size(f,ec);if(ec||n>FILE_LIMIT)throw std::runtime_error("file unavailable");all+=n;}for(size_t i=0;i<files.size();i++){requireActive();auto manifest=storage->stage(pair,files[i],[&](uint64_t n,uint64_t total){requireActive();View v;v.phase=NearbyPhase::Transfer;v.status=L"Preparing encrypted files…";v.title=files[i].filename().wstring()+L" · "+std::to_wstring(i+1)+L" of "+std::to_wstring(files.size());v.detail=sizeText(n)+L" / "+sizeText(total)+L" · local preparation";v.file=n;v.fileTotal=total;v.total=completed+n;v.totalBytes=all;progress(v);});completed+=manifest.bytes-manifest.chunks.size()*16;{std::lock_guard<std::mutex> g(lock);stageIds.push_back(manifest.id);}} {std::lock_guard<std::mutex> g(lock);stageDone=true;view=View{};view.phase=NearbyPhase::Waiting;view.status=L"Waiting for "+wide(peer.label)+L"…";}});}
 void requireReceiving(const Pair& pair){requireActive();require(!autoReceive.paused(),"receive paused");auto pin=storage->known(pair.remote.id);require(pin&&same(*pin,pair.remote),"file trust revoked");}
 void autoIncoming(Discovered peer,bool explicitAction){if(autoReceive.paused()||(!explicitAction&&!storage->known(peer.id)))return;start([this,peer,explicitAction]{try{auto pin=storage->known(peer.id);if(!explicitAction&&!pin)return;auto pair=pin?Pair{storage->identity(),*pin,"",""}:getPair(peer);auto s=connect(peer);auto req=[&](const J&q){requireReceiving(pair);return s->call(q);};auto items=inbox(*crypto,pair,req);if(items.empty())return;std::vector<Listed> files;for(auto& m:items){if(files.size()>=AutoReceive::maxBatch)break;files.push_back({m,fileMeta(*crypto,pair,m)});}try{uint64_t completed=0,total=0,network=0;for(auto& f:files)total+=f.meta.bytes;RateMeter rate;rate.update(0,ticks());auto call=[&](const J&q){requireReceiving(pair);return s->call(q);};for(size_t i=0;i<files.size();i++){requireReceiving(pair);auto& item=files[i];auto dest=storage->destination(pair,item.manifest);uint64_t lastNetwork=0;receive(*crypto,pair,item.manifest,*dest,*storage,call,[&](ReceiveProgress p){if(!p.receipt)requireReceiving(pair);network+=p.network-lastNetwork;lastNetwork=p.network;auto now=ticks();rate.update(network,now);auto bps=rate.rate(now);View v;v.phase=NearbyPhase::Transfer;v.status=L"Receiving from "+wide(peer.label);v.title=wide(item.meta.name)+L" · "+std::to_wstring(i+1)+L" of "+std::to_wstring(files.size());v.file=p.verified;v.fileTotal=p.total;v.total=completed+p.verified;v.totalBytes=total;v.detail=sizeText(p.verified)+L" / "+sizeText(p.total)+L"  ·  Total "+sizeText(v.total)+L" / "+sizeText(total);if(p.receipt)v.detail+=L"  ·  Receipt confirmed";else if(p.total==p.verified)v.detail+=L"  ·  Verifying saved file…";else if(bps){v.detail+=L"  ·  "+sizeText(bps)+L"/s  ·  ~"+etaText((total-v.total+bps-1)/bps)+L" left";}else v.detail+=L"  ·  Calculating speed…";progress(v);});completed+=item.meta.bytes;{std::lock_guard<std::mutex> g(lock);completedReceives.push_back(item.manifest.id);}}View receipt;receipt.phase=NearbyPhase::Receipt;receipt.status=L"Ready to share";receipt.title=files.size()==1?L"File saved":std::to_wstring(files.size())+L" files saved";receipt.detail=L"Downloads / Observatory-saves";progress(receipt);}catch(...){autoReceive.pause();throw;}}catch(...){if(explicitAction||autoReceive.paused())throw;/* An idle unreachable peer must not block others. */}});}
 void updateBatch(){if(busy||batchIds.empty()||!storage)return;auto rows=storage->outgoing();uint64_t total=0,sent=0,rate=0;bool complete=true;std::optional<OutgoingFile> first;MeterView currentMeter;unsigned position=1,index=0;for(const auto&id:batchIds){++index;auto i=std::find_if(rows.begin(),rows.end(),[&](const auto&r){return r.id==id;});if(i==rows.end()){complete=false;continue;}auto m=meter.view(id,i->size,ticks(),i->delivered);total+=m.total;sent+=m.bytes;rate+=m.rate;if(!m.receipt){complete=false;if(!first){first=*i;currentMeter=m;position=index;}}}View v;v.total=sent;v.totalBytes=total;if(complete){v.phase=NearbyPhase::Receipt;v.status=L"Ready to share";v.title=batchIds.size()==1?L"File delivered":std::to_wstring(batchIds.size())+L" files delivered";v.detail=sizeText(total)+L" · Signed receipt confirmed";v.file=v.fileTotal=total;batchIds.clear();}else if(first){v.phase=(rate||sent)?NearbyPhase::Transfer:NearbyPhase::Waiting;v.status=(rate||sent?L"Sending to ":L"Waiting for ")+wide(first->recipient);v.title=wide(first->name)+L" · "+std::to_wstring(position)+L" of "+std::to_wstring(batchIds.size());v.file=currentMeter.bytes;v.fileTotal=currentMeter.total;v.detail=sizeText(currentMeter.bytes)+L" / "+sizeText(currentMeter.total)+L" sent · Total "+sizeText(sent)+L" / "+sizeText(total);if(rate&&sent<total)v.detail+=L" · "+sizeText(rate)+L"/s · ~"+etaText((total-sent+rate-1)/rate)+L" left";else v.detail+=sent==total?L" · Waiting for signed receipts":L" · Waiting for receiver";}else return;progress(v);}

 void workDone(){
  if(work.joinable())work.join();done=false;
  std::lock_guard<std::mutex> g(lock);
  if(unreachable){if(lan)lan->invalidateEndpoint(*unreachable);unreachable.reset();}
  completedReceives.clear();
  if(!stageIds.empty()){auto prepared=std::min(stageIds.size(),chosen.size());batchIds=std::move(stageIds);stageIds.clear();chosen.erase(chosen.begin(),chosen.begin()+prepared);}
  if(stageDone){chosen.clear();stageDone=false;}
 }
 void tick(){
  if(done)workDone();if(closing)return;
  if(!enabled){if(!busy&&lan)stopNetwork();return;}
  try{
   if(!busy){
    auto now=ticks();
    if(now-lastLinkCheck>8000){lastLinkCheck=now;if(!lan)startNetwork();else try{auto next=selectLocalLink();if(next.address!=link.address||next.interfaceIndex!=link.interfaceIndex||next.prefix!=link.prefix){stopNetwork();startNetwork();}}catch(...){stopNetwork();message(L"Waiting for a local network.",NearbyPhase::Notice);}}
    if(!lan)return;
    peers=lan->peers();
    if(!pendingInbound&&broker){auto list=broker->requests(nowMs());if(!list.empty())pendingInbound=list.front();}
    if(chosen.empty()&&now-lastDisplay>1500){lastDisplay=now;updateBatch();}
    if(!pendingInbound&&!autoReceive.paused()&&now-lastPoll>3500){
     lastPoll=now;std::vector<string> ids;for(auto& p:peers)if(storage->known(p.id))ids.push_back(p.id);
     auto id=autoReceive.next(std::move(ids));if(id)for(auto& p:peers)if(p.id==*id){autoIncoming(p,false);break;}
    }
   }
  }catch(...){message(L"Nearby state unavailable. Retry from settings.",NearbyPhase::Notice);}
 }
 NearbySnapshot snapshot(){
  NearbySnapshot out;out.enabled=enabled;out.available=lan!=nullptr;
  out.busy=busy;out.paused=autoReceive.paused();
  View v;std::optional<Pair> prompt;{std::lock_guard<std::mutex> g(lock);v=view;prompt=pairPrompt;out.receiptId=receiptSerial;}
  if(lan&&!busy&&v.phase==NearbyPhase::Idle&&v.status==L"Looking for nearby devices…"){
   auto code=lan->registrationStatus();
   if(code!=0&&code!=DNS_REQUEST_PENDING)v.status=L"Discovery advertisement failed. Retry Nearby.";
   else if(code==0&&!peers.empty())v.status=L"Ready to share";
  }
  out.phase=v.phase;out.status=v.status;out.title=v.title;out.detail=v.detail;out.file=v.file;out.fileTotal=v.fileTotal;out.total=v.total;out.totalBytes=v.totalBytes;
  // Preserve stable rows while transfer work owns encrypted storage.
  if(!busy){
   cachedPeers.clear();cachedTrusted.clear();cachedFiles.clear();
   if(storage){
    for(auto& p:peers)cachedPeers.push_back({p.id,wide(p.label),storage->known(p.id).has_value()});
    for(auto& p:storage->trusted())cachedTrusted.push_back({p.id,wide(p.label)});
   }
   for(auto& p:chosen)cachedFiles.push_back(p.filename().wstring());
   if(chosen.empty()&&storage&&!batchIds.empty())for(auto& r:storage->outgoing())if(std::find(batchIds.begin(),batchIds.end(),r.id)!=batchIds.end())cachedFiles.push_back(wide(r.name));
  }
  out.peers=cachedPeers;out.trusted=cachedTrusted;out.files=cachedFiles;if(!chosen.empty()){out.files.clear();for(auto& p:chosen)out.files.push_back(p.filename().wstring());}
  if(enabled&&prompt)out.prompt=NearbyPrompt{prompt->transcript,wide(prompt->remote.label),wide(prompt->sas),false};
  else if(enabled&&pendingInbound)out.prompt=NearbyPrompt{pendingInbound->transcript,wide(pendingInbound->remote.label),wide(pendingInbound->sas),true};
  return out;
 }
 ~Impl(){closing=true;enabled=false;pause();if(work.joinable())work.join();stopNetwork();}
};
NearbyController::NearbyController():impl(std::make_unique<Impl>()){}
NearbyController::~NearbyController()=default;
void NearbyController::setEnabled(bool on){if(impl->enabled==on)return;impl->enabled=on;if(!on){impl->pause();impl->message(L"Nearby is off.");}else{if(!impl->crypto)impl->crypto=platformCrypto();impl->lastLinkCheck=0;impl->lastPoll=0;impl->message(L"Looking for nearby devices…");}}
void NearbyController::tick(){impl->tick();}
void NearbyController::choose(std::vector<std::filesystem::path> files){if(impl->busy||files.empty()||files.size()>16)return;impl->chosen=std::move(files);impl->message(L"Choose a nearby device");}
void NearbyController::send(const std::string& id){if(!impl->enabled||!impl->lan||impl->busy||impl->chosen.empty())return;auto i=std::find_if(impl->peers.begin(),impl->peers.end(),[&](auto& p){return p.id==id;});if(i!=impl->peers.end())impl->doSend(*i);}
void NearbyController::setPaused(bool on){if(on){impl->autoReceive.pause();impl->message(L"Receiving paused.",NearbyPhase::Notice);}else{impl->autoReceive.resume();impl->lastPoll=0;impl->message(L"Ready to receive trusted files.");}}
void NearbyController::pauseTransfer(){impl->autoReceive.pause();impl->pause();}
void NearbyController::confirm(const std::string& token,bool yes){
 if(impl->pendingInbound&&impl->pendingInbound->transcript==token){try{impl->broker->humanConfirm(token,yes,nowMs());}catch(...){}impl->pendingInbound.reset();return;}
 {std::lock_guard<std::mutex> g(impl->lock);if(!impl->pairPrompt||impl->pairPrompt->transcript!=token)return;impl->pairAnswer=yes?1:-1;}
 impl->pairingWait.notify_all();
}
void NearbyController::forget(const std::string& id){if(impl->busy||!impl->broker)return;try{impl->broker->forgetPeer(id);}catch(...){}}
void NearbyController::openSavedFolder(){if(impl->storage)ShellExecuteW(nullptr,L"open",impl->storage->saveFolder().c_str(),nullptr,nullptr,SW_SHOWNORMAL);}
NearbySnapshot NearbyController::snapshot(){return impl->snapshot();}
}
