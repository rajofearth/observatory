#include "nearby_agent.hpp"
#include "nearby_socket_win.hpp"
#include "nearby_presence.hpp"
#include "nearby_tailnet_win.hpp"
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
string endpoint(const Discovered& d){return string(d.tailnet?"tailnet/":"lan/")+std::to_string(d.address)+":"+std::to_string(d.port);}
bool sameLink(const LocalLink&a,const LocalLink&b){return a.address==b.address&&a.prefix==b.prefix&&a.interfaceIndex==b.interfaceIndex;}
}
struct NearbyAgent::Impl {
 mutable std::mutex lock;std::condition_variable cv;std::deque<std::function<void()>> commands;
 NearbySnapshot view; Event event; std::atomic<bool> stopping{false},enabled{false},paused{false},pairUi{false},tailnetEnabled{false},routeDirty{false};
 std::thread worker;std::shared_ptr<WindowsSocketClient> connection;
 std::unique_ptr<Crypto> crypto;std::unique_ptr<WindowsNearbyStorage> storage;std::unique_ptr<PairBroker> broker;
 std::unique_ptr<FileServer> server;std::unique_ptr<WindowsSocketServer> listener;std::unique_ptr<WindowsLan> lan;
 LocalLink link{},tailLink{};Presence presence,tailPresence;std::unique_ptr<WindowsSocketServer> tailListener;std::vector<Discovered> tailDevices;std::mutex routeLock;Replay routeReplay;J localRouteHint=J::obj({});std::set<uint32_t> confirmedAddresses;std::map<string,int64_t> routeRefresh;int64_t nextTailCheck=0;std::atomic<uint64_t> publication{0};size_t cursor=0;int64_t nextNetwork=0,lastLink=0;
 std::optional<Pair> pending;std::optional<Discovered> pendingDevice;std::vector<std::filesystem::path> pendingFiles;
 int64_t pairingUntil=0;bool localAccepted=false;std::set<string> revoked;
 Impl(Event e):event(std::move(e)){worker=std::thread([this]{run();});}
 ~Impl(){stopping=true;interrupt();cv.notify_all();if(worker.joinable())worker.join();}
 NearbySnapshot snapshot()const{std::lock_guard<std::mutex> g(lock);return view;}
 void update(std::function<void(NearbySnapshot&)> edit){NearbySnapshot next;{std::lock_guard<std::mutex> g(lock);edit(view);next=view;}if(event)try{event(next);}catch(...){}}
 void status(const string& s){update([&](auto& v){v.status=s;v.enabled=enabled;v.paused=paused;v.available=bool(lan)||bool(tailListener);v.tailnetEnabled=tailnetEnabled;v.tailnetAvailable=bool(tailListener);});}
 void enqueue(std::function<void()> f){std::lock_guard<std::mutex> g(lock);require(commands.size()<32,"Nearby command queue full");commands.push_back(std::move(f));cv.notify_one();}
 void interrupt(){std::shared_ptr<WindowsSocketClient> c;{std::lock_guard<std::mutex> g(lock);c=connection;}if(c)c->stop();}
 bool revokedPeer(const string& id){std::lock_guard<std::mutex> g(lock);return revoked.count(id)!=0;}
 void requireReceive(const Pair& p){require(!stopping&&enabled&&!paused&&!revokedPeer(p.remote.id),"Receive paused");auto pin=storage->known(p.remote.id);require(pin&&same(*pin,p.remote),"File trust revoked");}
 void closeLan(){if(lan)lan->stop();lan.reset();if(listener)listener->stop();listener.reset();presence.reset();}
 void closeTail(){if(tailLink.tailnet)tailLink.tailnet->replace({});if(tailListener)tailListener->stop();tailListener.reset();tailLink={};tailDevices.clear();tailPresence.reset();routeRefresh.clear();std::lock_guard<std::mutex>g(routeLock);localRouteHint=J::obj({});confirmedAddresses.clear();}
 void closeNetwork(){interrupt();closeLan();closeTail();server.reset();broker.reset();pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;update([](auto& v){v.available=false;v.tailnetAvailable=false;v.pendingPair.reset();for(auto& peer:v.peers)peer.online=false;});}
 J hint(){std::lock_guard<std::mutex> g(routeLock);if(localRouteHint.o.empty())return localRouteHint;return routeHint(localRouteHint.at("ip").str(),localRouteHint.at("dns").str(),nowMs());}
 J handle(const J&q,bool vpn){require(enabled&&!stopping,"Sharing disabled");if(q.has("type")){auto kind=q.at("type").str();if(kind=="route"){auto id=q.at("request").at("body").at("from").str();auto pin=storage->known(id);require(pin.has_value(),"Route pin required");Pair p{storage->identity(),*pin,"",""};J verified;{std::lock_guard<std::mutex>g(routeLock);verified=verifyRouteRequest(*crypto,p,q,routeReplay,nowMs());}if(tailnetEnabled){storage->rememberRoute(*pin,verified.at("endpoint"),nowMs());routeDirty=true;}string confirmed;auto offered=verified.at("endpoint");{std::lock_guard<std::mutex>g(routeLock);if(tailnetEnabled&&offered.has("ip")&&confirmedAddresses.count(routeAddress(offered.at("ip").str())))confirmed=offered.at("ip").str();}return routeAnswer(*crypto,p,verified,hint(),nowMs(),confirmed);}require(!vpn&&pairUi,"New pairing requires visible Nearby over LAN");}return server->process(q,nowMs());}
 void ensureEngine(){if(!broker){broker=std::make_unique<PairBroker>(*crypto,storage->identity(),storage->label(),*storage);server=std::make_unique<FileServer>(*crypto,storage->identity(),*storage,*broker,*storage,[this]{return publication.load();});}}
 void startNetwork(){link=selectLocalLink();ensureEngine();listener=std::make_unique<WindowsSocketServer>(link,[this](const J&q){return handle(q,false);});lan=std::make_unique<WindowsLan>(link,storage->identity().id,storage->label(),listener->port());status("Looking for nearby devices");}
 void refreshTail(const std::vector<Peer>& pins){if(!tailnetEnabled){if(tailListener)closeTail();return;}if(!routeDirty.exchange(false)&&ms()<nextTailCheck)return;nextTailCheck=ms()+60000;
  std::map<string,J> hints;std::set<uint32_t> selected;for(auto&p:pins)try{auto h=storage->route(p,nowMs());if(!h.null()&&!h.o.empty()){auto ip=routeAddress(h.at("ip").str());selected.insert(ip);hints.emplace(p.id,h);}}catch(...){}
  auto current=readExistingTailnet(selected);if(!current){closeTail();nextTailCheck=ms()+10000;return;}auto candidate=current->link;std::set<uint32_t> allowed;std::vector<Discovered> devices;
  for(auto&p:pins){auto h=hints.find(p.id);if(h==hints.end())continue;auto ip=routeAddress(h->second.at("ip").str());auto admitted=current->admitted.find(ip);if(admitted==current->admitted.end())continue;auto dns=h->second.at("dns").str();if(!dns.empty()&&dns!=admitted->second)continue;allowed.insert(ip);devices.push_back({p.id,p.label,ip,TAILNET_PORT,true});}
  if(!tailListener||!sameLink(tailLink,candidate)){closeTail();try{tailLink=candidate;tailLink.tailnet->replace(allowed);ensureEngine();tailListener=std::make_unique<WindowsSocketServer>(tailLink,[this](const J&q){return handle(q,true);},FrameSent{},TAILNET_PORT);}catch(...){closeTail();return;}}
  else tailLink.tailnet->replace(allowed);tailDevices=std::move(devices);{std::lock_guard<std::mutex>g(routeLock);localRouteHint=routeHint(routeText(tailLink.address),current->dns,nowMs());confirmedAddresses=allowed;}
 }
 Presence& state(const Discovered& d){return d.tailnet?tailPresence:presence;}
 bool online(const Discovered& d){return state(d).online(d.id,endpoint(d),ms());}
 std::shared_ptr<WindowsSocketClient> connect(const Discovered& d){require(enabled&&!stopping,"Sharing disabled");auto c=std::make_shared<WindowsSocketClient>(d.tailnet?tailLink:link,d);{std::lock_guard<std::mutex> g(lock);connection=c;}if(!enabled||stopping){c->stop();throw std::runtime_error("Sharing disabled");}return c;}
 void exchangeRoute(const Discovered& d,const Pair& pair){if(!tailnetEnabled||!tailListener)return;if(routeRefresh[d.id]>ms())return;routeRefresh[d.id]=ms()+60000;try{auto socket=std::make_shared<WindowsSocketClient>(d.tailnet?tailLink:link,d);auto q=makeRoute(*crypto,pair,hint(),nowMs());auto response=socket->call(q);auto h=verifyRouteAnswer(*crypto,pair,q,response,nowMs());storage->rememberRoute(pair.remote,h,nowMs());if(!h.o.empty())routeRefresh[d.id]=ms()+12LL*60*60*1000;routeDirty=true;socket->stop();}catch(...){}}
 J pairCall(const Discovered& d,const J& q){auto c=connect(d);auto r=c->call(q);c->stop();return r;}
 void stage(const Pair& p,const std::vector<std::filesystem::path>& files){require(!files.empty()&&files.size()<=16,"Selected file count");++publication;try{for(auto& f:files){require(enabled&&!stopping&&!revokedPeer(p.remote.id),"Send interrupted");storage->stage(p,f,[&](uint64_t n,uint64_t total){require(enabled&&!stopping&&!revokedPeer(p.remote.id),"Send interrupted");update([&](auto&v){v.transfer={p.remote.label,f.filename().u8string(),"Preparing",n,total,0,(unsigned)files.size(),false};});});}}catch(...){++publication;throw;}++publication;status("Encrypted files queued; awaiting signed receipts");}
 void requestPair(const string& id,std::vector<std::filesystem::path> files){
  require(enabled&&pairUi,"Open Nearby to verify a device");auto ds=lan?lan->peers():std::vector<Discovered>{};auto it=std::find_if(ds.begin(),ds.end(),[&](auto d){return d.id==id;});auto pin=storage->known(id);
  if(pin){if(!files.empty())stage(Pair{storage->identity(),*pin,"",""},files);return;}
  require(it!=ds.end()&&!pending,"Peer unavailable or another pairing active");auto d=*it;auto call=[&](const J&q){return pairCall(d,q);};pending=beginPair(*crypto,storage->identity(),storage->label(),id,call);pendingDevice=d;pendingFiles=std::move(files);localAccepted=false;pairingUntil=ms()+90000;
  update([&](auto&v){v.pendingPair=PairView{pending->transcript,pending->remote.label,pending->sas,true};});
 }
 void confirmPair(const string& transcript,bool yes){if(pending&&pending->transcript==transcript){if(!yes){pending.reset();pendingFiles.clear();pendingDevice.reset();localAccepted=false;update([](auto&v){v.pendingPair.reset();});return;}require(pairUi,"Pair UI closed");localAccepted=true;}else{require(pairUi&&broker,"Pair UI closed");broker->humanConfirm(transcript,yes,nowMs());update([](auto&v){v.pendingPair.reset();});}}
 void pairTick(){if(!pairUi){pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;if(broker)broker->clear();return;}if(pending){if(ms()>pairingUntil){pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;update([](auto&v){v.pendingPair.reset();});status("Verification expired");return;}if(localAccepted&&pendingDevice){auto call=[&](const J&q){return pairCall(*pendingDevice,q);};if(completePair(*crypto,*pending,*storage,true,call)){auto p=*pending;auto files=pendingFiles;pending.reset();pendingDevice.reset();pendingFiles.clear();localAccepted=false;update([](auto&v){v.pendingPair.reset();});if(!files.empty())stage(p,files);}}return;}if(broker){auto in=broker->requests(nowMs());update([&](auto&v){v.pendingPair=in.empty()?std::optional<PairView>{}:PairView{in.front().transcript,in.front().remote.label,in.front().sas,false};});}}
 void probe(const Discovered& d,const Peer& peer){auto ep=endpoint(d);try{auto c=connect(d);Pair p{storage->identity(),peer,"",""};auto call=[&](const J&q){require(enabled&&!stopping&&!revokedPeer(p.remote.id),"Stopped");return c->call(q);};auto items=inbox(*crypto,p,call);state(d).success(d.id,ep,ms());exchangeRoute(d,p);status(d.tailnet?"Connected via Tailscale":"Connected via LAN");if(!paused){unsigned i=0,count=(unsigned)std::min(items.size(),AutoReceive::maxBatch);for(auto& m:items){if(i>=count)break;requireReceive(p);auto meta=fileMeta(*crypto,p,m);auto dest=storage->destination(p,m);++i;receive(*crypto,p,m,*dest,*storage,[&](const J&q){requireReceive(p);return c->call(q);},[&](ReceiveProgress progress){requireReceive(p);update([&](auto&v){v.transfer={peer.label,meta.name,progress.receipt?"Saved":"Receiving",progress.verified,progress.total,i,count,progress.receipt,m.id};});});}}c->stop();}
  catch(...){state(d).failure(d.id,ep,ms());if(lan&&!d.tailnet)lan->invalidateEndpoint(d);status(paused?"Receiving paused":"Connection interrupted; retrying");}
 }
 void tick(){
  if(!enabled){if(lan||tailListener||broker)closeNetwork();status("Sharing disabled");return;}
  ensureEngine();auto pins=storage->trusted();refreshTail(pins);
  if(ms()>=lastLink+5000||!lan){lastLink=ms();if(lan||ms()>=nextNetwork)try{auto n=selectLocalLink();if(!lan||!sameLink(n,link)){closeLan();startNetwork();}}catch(...){closeLan();nextNetwork=ms()+5000;}}
  if(!lan&&!tailListener){status("No Wi-Fi or configured Tailscale route");return;}
  try{pairTick();}catch(...){status("Verification waiting or interrupted");}
  auto ds=lan?lan->peers():std::vector<Discovered>{};std::set<string> trusted;for(auto&p:pins)trusted.insert(p.id);presence.retain(trusted);tailPresence.retain(trusted);for(auto it=routeRefresh.begin();it!=routeRefresh.end();)if(!trusted.count(it->first))it=routeRefresh.erase(it);else ++it;
  auto candidates=ds;for(auto& d:tailDevices){bool lanOnline=false;for(auto& l:ds)if(l.id==d.id&&online(l))lanOnline=true;if(!lanOnline)candidates.push_back(d);}
  if(!candidates.empty())for(size_t i=0;i<candidates.size();i++){auto d=candidates[cursor++%candidates.size()];auto pin=storage->known(d.id);if(pin&&!revokedPeer(d.id)&&state(d).due(d.id,endpoint(d),ms())){probe(d,*pin);break;}}
  std::vector<PeerView> views;for(auto& p:pins){auto d=std::find_if(ds.begin(),ds.end(),[&](auto&x){return x.id==p.id&&online(x);});auto t=std::find_if(tailDevices.begin(),tailDevices.end(),[&](auto&x){return x.id==p.id&&online(x);});bool l=d!=ds.end(),vpn=t!=tailDevices.end();views.push_back({p.id,p.label,l?"LAN":vpn?"Tailnet":"none",true,l||vpn});}
  for(auto& d:ds)if(!trusted.count(d.id))views.push_back({d.id,d.label,"LAN hint",false,false});
  auto outgoing=storage->outgoing();update([&](auto&v){v.peers=views;v.outgoing=outgoing;v.enabled=enabled;v.paused=paused;v.available=bool(lan)||bool(tailListener);v.tailnetEnabled=tailnetEnabled;v.tailnetAvailable=bool(tailListener);});
 }
 void run(){try{crypto=platformCrypto();storage=std::make_unique<WindowsNearbyStorage>(*crypto);auto saved=storage->backgroundSettings();enabled=saved.first;paused=saved.second;tailnetEnabled=storage->tailnetEnabled();status("Ready");while(!stopping){std::function<void()> command;{std::unique_lock<std::mutex> g(lock);cv.wait_for(g,std::chrono::milliseconds(1200),[&]{return stopping||!commands.empty();});if(stopping)break;if(!commands.empty()){command=std::move(commands.front());commands.pop_front();}}try{if(command)command();tick();}catch(...){status("Operation interrupted; retained verified data");}}closeNetwork();}catch(...){status("Nearby background host unavailable");}}
};
NearbyAgent::NearbyAgent(Event e):p(std::make_unique<Impl>(std::move(e))){}
NearbyAgent::~NearbyAgent()=default;
NearbySnapshot NearbyAgent::snapshot()const{return p->snapshot();}
void NearbyAgent::enable(bool b){if(!b){p->enabled=false;p->interrupt();}p->enqueue([q=p.get(),b]{q->storage->backgroundSettings(b,q->paused);q->enabled=b;});}
void NearbyAgent::pause(bool b){if(b){p->paused=true;p->interrupt();}p->enqueue([q=p.get(),b]{q->storage->backgroundSettings(q->enabled,b);q->paused=b;});}
void NearbyAgent::tailnet(bool b){if(!b){p->tailnetEnabled=false;p->interrupt();}p->enqueue([q=p.get(),b]{q->storage->tailnetEnabled(b);q->tailnetEnabled=b;q->routeDirty=true;});}
void NearbyAgent::attachPairUi(bool b){p->pairUi=b;p->cv.notify_one();}
void NearbyAgent::send(const string& id,const std::vector<std::filesystem::path>& files){require(uuid(id)&&!files.empty()&&files.size()<=16,"Selected files");p->enqueue([q=p.get(),id,files]{q->requestPair(id,files);});}
void NearbyAgent::verify(const string& id){require(uuid(id));p->enqueue([q=p.get(),id]{q->requestPair(id,{});});}
void NearbyAgent::confirm(const string& transcript,bool yes){require(hexn(transcript,64));p->enqueue([q=p.get(),transcript,yes]{q->confirmPair(transcript,yes);});}
void NearbyAgent::forget(const string& id){require(uuid(id));{std::lock_guard<std::mutex> g(p->lock);p->revoked.insert(id);}p->interrupt();p->enqueue([q=p.get(),id]{if(q->broker)q->broker->forgetPeer(id);else q->storage->forget(id);q->presence.reset();q->tailPresence.reset();q->routeDirty=true;if(q->tailLink.tailnet)q->tailLink.tailnet->replace({});{std::lock_guard<std::mutex>g(q->lock);q->revoked.erase(id);}});}
}
