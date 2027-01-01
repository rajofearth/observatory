#include "nearby_agent.hpp"
#include "nearby_socket_win.hpp"
#include "nearby_presence.hpp"
#include "nearby_auto_receive.hpp"
#include <atomic>
#include <chrono>
#include <condition_variable>
#include <deque>
#include <thread>
namespace obsnearby {
namespace {
using Clock=std::chrono::steady_clock;
int64_t ms(){return std::chrono::duration_cast<std::chrono::milliseconds>(Clock::now().time_since_epoch()).count();}
string endpoint(const Discovered& d){return std::to_string(d.address)+":"+std::to_string(d.port);}
bool sameLink(const LocalLink&a,const LocalLink&b){return a.address==b.address&&a.prefix==b.prefix&&a.interfaceIndex==b.interfaceIndex;}
}
struct NearbyAgent::Impl {
 mutable std::mutex lock;std::condition_variable cv;std::deque<std::function<void()>> commands;
 NearbySnapshot view; Event event; std::atomic<bool> stopping{false},enabled{false},paused{false},pairUi{false};
 std::thread worker;std::shared_ptr<WindowsSocketClient> connection;
 std::unique_ptr<Crypto> crypto;std::unique_ptr<WindowsNearbyStorage> storage;std::unique_ptr<PairBroker> broker;
 std::unique_ptr<FileServer> server;std::unique_ptr<WindowsSocketServer> listener;std::unique_ptr<WindowsLan> lan;
 LocalLink link{};Presence presence;std::atomic<uint64_t> publication{0};size_t cursor=0;int64_t nextNetwork=0,lastLink=0;
 std::optional<Pair> pending;std::optional<Discovered> pendingDevice;std::vector<std::filesystem::path> pendingFiles;
 int64_t pairingUntil=0;bool localAccepted=false;std::set<string> revoked;
 Impl(Event e):event(std::move(e)){worker=std::thread([this]{run();});}
 ~Impl(){stopping=true;interrupt();cv.notify_all();if(worker.joinable())worker.join();}
 NearbySnapshot snapshot()const{std::lock_guard<std::mutex> g(lock);return view;}
 void update(std::function<void(NearbySnapshot&)> edit){NearbySnapshot next;{std::lock_guard<std::mutex> g(lock);edit(view);next=view;}if(event)try{event(next);}catch(...){}}
 void status(const string& s){update([&](auto& v){v.status=s;v.enabled=enabled;v.paused=paused;v.available=bool(lan);});}
 void enqueue(std::function<void()> f){std::lock_guard<std::mutex> g(lock);require(commands.size()<32,"Nearby command queue full");commands.push_back(std::move(f));cv.notify_one();}
 void interrupt(){std::shared_ptr<WindowsSocketClient> c;{std::lock_guard<std::mutex> g(lock);c=connection;}if(c)c->stop();}
 bool revokedPeer(const string& id){std::lock_guard<std::mutex> g(lock);return revoked.count(id)!=0;}
 void requireReceive(const Pair& p){require(!stopping&&enabled&&!paused&&!revokedPeer(p.remote.id),"Receive paused");auto pin=storage->known(p.remote.id);require(pin&&same(*pin,p.remote),"File trust revoked");}
 void closeNetwork(){interrupt();if(lan)lan->stop();lan.reset();if(listener)listener->stop();listener.reset();server.reset();broker.reset();presence.reset();pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;update([](auto& v){v.available=false;v.pendingPair.reset();for(auto& peer:v.peers)peer.online=false;});}
 void startNetwork(){link=selectLocalLink();broker=std::make_unique<PairBroker>(*crypto,storage->identity(),storage->label(),*storage);server=std::make_unique<FileServer>(*crypto,storage->identity(),*storage,*broker,*storage,[this]{return publication.load();});
  listener=std::make_unique<WindowsSocketServer>(link,[this](const J&q){require(enabled&&!stopping,"Sharing disabled");if(q.has("type"))require(pairUi,"Open Nearby to verify a device");return server->process(q,nowMs());});
  lan=std::make_unique<WindowsLan>(link,storage->identity().id,storage->label(),listener->port());status("Looking for nearby devices");}
 std::shared_ptr<WindowsSocketClient> connect(const Discovered& d){require(enabled&&!stopping,"Sharing disabled");auto c=std::make_shared<WindowsSocketClient>(link,d);{std::lock_guard<std::mutex> g(lock);connection=c;}if(!enabled||stopping){c->stop();throw std::runtime_error("Sharing disabled");}return c;}
 J pairCall(const Discovered& d,const J& q){auto c=connect(d);auto r=c->call(q);c->stop();return r;}
 void stage(const Pair& p,const std::vector<std::filesystem::path>& files){require(!files.empty()&&files.size()<=16,"Selected file count");++publication;try{for(auto& f:files){require(enabled&&!stopping&&!revokedPeer(p.remote.id),"Send interrupted");storage->stage(p,f,[&](uint64_t n,uint64_t total){require(enabled&&!stopping&&!revokedPeer(p.remote.id),"Send interrupted");update([&](auto&v){v.transfer={p.remote.label,f.filename().u8string(),"Preparing",n,total,0,(unsigned)files.size(),false};});});}}catch(...){++publication;throw;}++publication;status("Encrypted files queued; awaiting signed receipts");}
 void requestPair(const string& id,std::vector<std::filesystem::path> files){
  require(lan&&enabled&&pairUi,"Open Nearby to verify a device");auto ds=lan->peers();auto it=std::find_if(ds.begin(),ds.end(),[&](auto d){return d.id==id;});auto pin=storage->known(id);
  if(pin){if(!files.empty())stage(Pair{storage->identity(),*pin,"",""},files);return;}
  require(it!=ds.end()&&!pending,"Peer unavailable or another pairing active");auto d=*it;auto call=[&](const J&q){return pairCall(d,q);};pending=beginPair(*crypto,storage->identity(),storage->label(),id,call);pendingDevice=d;pendingFiles=std::move(files);localAccepted=false;pairingUntil=ms()+90000;
  update([&](auto&v){v.pendingPair=PairView{pending->transcript,pending->remote.label,pending->sas,true};});
 }
 void confirmPair(const string& transcript,bool yes){if(pending&&pending->transcript==transcript){if(!yes){pending.reset();pendingFiles.clear();pendingDevice.reset();localAccepted=false;update([](auto&v){v.pendingPair.reset();});return;}require(pairUi,"Pair UI closed");localAccepted=true;}else{require(pairUi&&broker,"Pair UI closed");broker->humanConfirm(transcript,yes,nowMs());update([](auto&v){v.pendingPair.reset();});}}
 void pairTick(){if(!pairUi){pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;if(broker)broker->clear();return;}if(pending){if(ms()>pairingUntil){pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;update([](auto&v){v.pendingPair.reset();});status("Verification expired");return;}if(localAccepted&&pendingDevice){auto call=[&](const J&q){return pairCall(*pendingDevice,q);};if(completePair(*crypto,*pending,*storage,true,call)){auto p=*pending;auto files=pendingFiles;pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;update([](auto&v){v.pendingPair.reset();});if(!files.empty())stage(p,files);}}return;}if(broker){auto in=broker->requests(nowMs());update([&](auto&v){v.pendingPair=in.empty()?std::optional<PairView>{}:PairView{in.front().transcript,in.front().remote.label,in.front().sas,false};});}}
 void probe(const Discovered& d,const Peer& peer){auto ep=endpoint(d);try{auto c=connect(d);Pair p{storage->identity(),peer,"",""};auto call=[&](const J&q){require(enabled&&!stopping&&!revokedPeer(p.remote.id),"Stopped");return c->call(q);};auto items=inbox(*crypto,p,call);presence.success(d.id,ep,ms());if(!paused){unsigned i=0,count=(unsigned)std::min(items.size(),AutoReceive::maxBatch);for(auto& m:items){if(i>=count)break;requireReceive(p);auto meta=fileMeta(*crypto,p,m);auto dest=storage->destination(p,m);++i;receive(*crypto,p,m,*dest,*storage,[&](const J&q){requireReceive(p);return c->call(q);},[&](ReceiveProgress progress){requireReceive(p);update([&](auto&v){v.transfer={peer.label,meta.name,progress.receipt?"Saved":"Receiving",progress.verified,progress.total,i,count,progress.receipt,m.id};});});}}c->stop();}
  catch(...){presence.failure(d.id,ep,ms());if(lan)lan->invalidateEndpoint(d);status(paused?"Receiving paused":"Connection interrupted; retrying");}
 }
 void tick(){
  if(!enabled){if(lan)closeNetwork();status("Sharing disabled");return;}
  if(ms()>=lastLink+5000||!lan){lastLink=ms();if(!lan&&ms()<nextNetwork)return;try{auto n=selectLocalLink();if(!lan||!sameLink(n,link)){closeNetwork();startNetwork();}}catch(...){closeNetwork();nextNetwork=ms()+5000;status("No local network");return;}}
  try{pairTick();}catch(...){status("Verification waiting or interrupted");}
  auto pins=storage->trusted();auto ds=lan->peers();std::set<string> trusted;for(auto&p:pins)trusted.insert(p.id);presence.retain(trusted);
  if(!ds.empty())for(size_t i=0;i<ds.size();i++){auto d=ds[cursor++%ds.size()];auto pin=storage->known(d.id);if(pin&&!revokedPeer(d.id)&&presence.due(d.id,endpoint(d),ms())){probe(d,*pin);break;}}
  std::vector<PeerView> views;for(auto& p:pins){auto d=std::find_if(ds.begin(),ds.end(),[&](auto& x){return x.id==p.id;});bool online=d!=ds.end()&&presence.online(p.id,endpoint(*d),ms());views.push_back({p.id,p.label,online?"LAN":"none",true,online});}
  for(auto& d:ds)if(!trusted.count(d.id))views.push_back({d.id,d.label,"LAN hint",false,false});
  auto outgoing=storage->outgoing();update([&](auto&v){v.peers=views;v.outgoing=outgoing;v.enabled=enabled;v.paused=paused;v.available=bool(lan);});
 }
 void run(){try{crypto=platformCrypto();storage=std::make_unique<WindowsNearbyStorage>(*crypto);auto saved=storage->backgroundSettings();enabled=saved.first;paused=saved.second;status("Ready");while(!stopping){std::function<void()> command;{std::unique_lock<std::mutex> g(lock);cv.wait_for(g,std::chrono::milliseconds(1200),[&]{return stopping||!commands.empty();});if(stopping)break;if(!commands.empty()){command=std::move(commands.front());commands.pop_front();}}try{if(command)command();tick();}catch(...){status("Operation interrupted; retained verified data");}}closeNetwork();}catch(...){status("Nearby background host unavailable");}}
};
NearbyAgent::NearbyAgent(Event e):p(std::make_unique<Impl>(std::move(e))){}
NearbyAgent::~NearbyAgent()=default;
NearbySnapshot NearbyAgent::snapshot()const{return p->snapshot();}
void NearbyAgent::enable(bool b){if(!b){p->enabled=false;p->interrupt();}p->enqueue([q=p.get(),b]{q->storage->backgroundSettings(b,q->paused);q->enabled=b;});}
void NearbyAgent::pause(bool b){if(b){p->paused=true;p->interrupt();}p->enqueue([q=p.get(),b]{q->storage->backgroundSettings(q->enabled,b);q->paused=b;});}
void NearbyAgent::attachPairUi(bool b){p->pairUi=b;p->cv.notify_one();}
void NearbyAgent::send(const string& id,const std::vector<std::filesystem::path>& files){require(uuid(id)&&!files.empty()&&files.size()<=16,"Selected files");p->enqueue([q=p.get(),id,files]{q->requestPair(id,files);});}
void NearbyAgent::verify(const string& id){require(uuid(id));p->enqueue([q=p.get(),id]{q->requestPair(id,{});});}
void NearbyAgent::confirm(const string& transcript,bool yes){require(hexn(transcript,64));p->enqueue([q=p.get(),transcript,yes]{q->confirmPair(transcript,yes);});}
void NearbyAgent::forget(const string& id){require(uuid(id));{std::lock_guard<std::mutex> g(p->lock);p->revoked.insert(id);}p->interrupt();p->enqueue([q=p.get(),id]{if(q->broker)q->broker->forgetPeer(id);else q->storage->forget(id);q->presence.reset();{std::lock_guard<std::mutex>g(q->lock);q->revoked.erase(id);}});}
}
