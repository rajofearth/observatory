#pragma once
// Portable source model. The UI sees immutable snapshots; only the Windows adapter opens local files/IPC.
#include "../native-ui/core/stats_ui_model.hpp"
#include <memory>
#include <mutex>
#include <tuple>
#include <functional>
namespace obsdash {
using obs::Day; using obs::J; using obs::Source; using obs::Span; using obs::Health;
using obs::string; using obs::vector; using obsstats::Meta;
enum class State { NotConfigured, NoData, Ready, Stale, Error, Denied, Unsupported, Fixture };
struct SourceAvailability { State state=State::NotConfigured; string detail; std::optional<int64_t> asOfMs; uint64_t revision=0; std::optional<int64_t> verifiedAtMs; };
struct LiveHealth { int64_t atMs=0; std::optional<double> cpuPercent,batteryPercent,memoryPercent; std::optional<int64_t> memoryTotalBytes,memoryAvailableBytes; std::optional<bool> acPower; };
struct DashboardSnapshot {
 Day date; uint64_t revision=0; bool fixture=false;
 SourceAvailability windowsTimeline,windowsHealth,phoneSummary,phoneApps,phoneMovement,phoneHealth,media,journal,transfer,live;
 std::optional<Source> local; std::optional<obsstats::SignedStats> remote; obsstats::Combined combined;
 std::optional<LiveHealth> liveHealth; vector<Meta> phoneSources; vector<obsui::QueueItem> outgoing;
 std::optional<obsui::Status> pairing;
};
struct Inputs {
 // Only a previously authorized canonical scope. nullopt = not configured. A present empty Source is a real empty read.
 std::function<std::optional<Source>(const Day&)> localRead;
 // Local worker operations only. No network/origin/key/enrolment, no transfer operations; injected separately for test.
 std::function<J(const J&)> worker;
 std::function<std::optional<LiveHealth>()> readLive;
 // Explicit fixture callback is ONLY called by the separate fixture factory.
};
inline SourceAvailability avail(State state,string detail,std::optional<int64_t> stamp={}){return {state,std::move(detail),stamp,0};}
inline bool same(const Span&a,const Span&b){return std::tie(a.start,a.end,a.device,a.state,a.app,a.domain,a.audible)==std::tie(b.start,b.end,b.device,b.state,b.app,b.domain,b.audible);}
inline bool same(const Health&a,const Health&b){return std::tie(a.at,a.cpu,a.battery,a.memory,a.rx,a.tx)==std::tie(b.at,b.cpu,b.battery,b.memory,b.rx,b.tx);}
inline bool same(const Meta&a,const Meta&b){return std::tie(a.device,a.source,a.day,a.timezone,a.metric,a.kind,a.peerKind,a.label,a.revision)==std::tie(b.device,b.source,b.day,b.timezone,b.metric,b.kind,b.peerKind,b.label,b.revision);}
inline bool same(const obsui::QueueItem&a,const obsui::QueueItem&b){return std::tie(a.id,a.to,a.kind,a.state,a.manifestSha,a.lastAttempt,a.lastError,a.bytes,a.lastAttemptMs,a.receipt)==std::tie(b.id,b.to,b.kind,b.state,b.manifestSha,b.lastAttempt,b.lastError,b.bytes,b.lastAttemptMs,b.receipt);}
template<class T> inline bool sameVec(const vector<T>&a,const vector<T>&b){return a.size()==b.size()&&std::equal(a.begin(),a.end(),b.begin(),[](auto&l,auto&r){return same(l,r);});}
inline bool sameLocal(const std::optional<Source>&a,const std::optional<Source>&b,bool timeline){if(bool(a)!=bool(b))return false;if(!a)return true;if(timeline)return a->timelineMissing==b->timelineMissing&&a->trailing==b->trailing&&sameVec(a->spans,b->spans);return a->healthMissing==b->healthMissing&&a->trailing==b->trailing&&sameVec(a->samples,b->samples);}
inline bool sameRemote(const std::optional<obsstats::SignedStats>&a,const std::optional<obsstats::SignedStats>&b){return bool(a)==bool(b)&&(!a||(a->base.wire==b->base.wire&&a->base.device==b->base.device&&a->base.source==b->base.source));}
inline bool sameLive(const std::optional<LiveHealth>&a,const std::optional<LiveHealth>&b){return bool(a)==bool(b)&&(!a||std::tie(a->cpuPercent,a->batteryPercent,a->memoryPercent,a->memoryTotalBytes,a->memoryAvailableBytes,a->acPower)==std::tie(b->cpuPercent,b->batteryPercent,b->memoryPercent,b->memoryTotalBytes,b->memoryAvailableBytes,b->acPower));}
inline bool sameStatus(const std::optional<obsui::Status>&a,const std::optional<obsui::Status>&b){if(bool(a)!=bool(b))return false;if(!a)return true;if(std::tie(a->state,a->device,a->ownerFingerprint,a->registryVersion,a->endpointValid,a->endpointExpiry)!=std::tie(b->state,b->device,b->ownerFingerprint,b->registryVersion,b->endpointValid,b->endpointExpiry)||a->peers.size()!=b->peers.size())return false;for(size_t i=0;i<a->peers.size();i++){auto&l=a->peers[i];auto&r=b->peers[i];if(std::tie(l.id,l.label,l.kind,l.scope,l.revoked)!=std::tie(r.id,r.label,r.kind,r.scope,r.revoked))return false;}return true;}
inline bool hasStatsPeer(const obsui::Status&s,const string&id){for(auto&p:s.peers)if(p.id==id&&p.kind=="phone"&&!p.revoked&&p.scope.count("relay:stats"))return true;return false;}
inline bool sameDay(const Day&a,const Day&b){return std::tie(a.date,a.lo,a.hi)==std::tie(b.date,b.lo,b.hi);}
inline State localState(bool missing,bool empty,bool trailing,std::optional<int64_t> stamp,const Day&d,int64_t now){if(missing||empty)return State::NoData;if(trailing)return State::Stale;if(now>=d.lo&&now<d.hi&&stamp&&now-*stamp>180000)return State::Stale;return State::Ready;}
inline string localDetail(State s){switch(s){case State::Ready:return "Verified local journal";case State::Stale:return "Last verified local records; latest coverage may be partial";case State::NoData:return "No verified records for this day";default:return "Local journal unavailable";}}
class DashboardProvider {
 Inputs in; bool explicitFixture=false; std::function<DashboardSnapshot(const Day&)> fixtureRead;
 std::mutex mutex; std::shared_ptr<const DashboardSnapshot> last; uint64_t serial=0;
 string selectedDevice,selectedSource;
 // Confirmed same-day data is retained only for local read failures. Remote content is always withheld if the worker cannot verify current authorization.
 void readLocal(DashboardSnapshot&x,const DashboardSnapshot*prev,int64_t now){
  if(!in.localRead){x.windowsTimeline=x.windowsHealth=avail(State::NotConfigured,"No authorized local collector scope configured");return;}
  try{auto local=in.localRead(x.date);if(!local){x.windowsTimeline=x.windowsHealth=avail(State::NotConfigured,"Windows collector folder is not available");return;}obs::need(sameDay(local->day,x.date),"local wrong day");x.local=std::move(local);auto&t=x.local->spans;auto&h=x.local->samples;
   std::optional<int64_t> ts=t.empty()?std::nullopt:std::optional<int64_t>(t.back().end),hs=h.empty()?std::nullopt:std::optional<int64_t>(h.back().at);auto a=localState(x.local->timelineMissing,t.empty(),x.local->trailing,ts,x.date,now),b=localState(x.local->healthMissing,h.empty(),x.local->trailing,hs,x.date,now);x.windowsTimeline=avail(a,localDetail(a),ts);x.windowsHealth=avail(b,localDetail(b),hs);
  }catch(...){if(prev&&prev->local){x.local=prev->local;x.windowsTimeline=avail(State::Stale,"Local read failed; retained last verified same-day timeline",prev->windowsTimeline.asOfMs);x.windowsHealth=avail(State::Stale,"Local read failed; retained last verified same-day health",prev->windowsHealth.asOfMs);}else x.windowsTimeline=x.windowsHealth=avail(State::Error,"Local journal could not be verified");}
 }
 void unavailablePhone(DashboardSnapshot&x,State s,const string&m){x.phoneSummary=x.phoneApps=x.phoneMovement=x.phoneHealth=avail(s,m);}
 void readPhone(DashboardSnapshot&x,int64_t now){
  x.media=avail(State::Unsupported,"Media requires a separately approved folder/device request");x.journal=avail(State::Unsupported,"Audio journal requires a separately scoped manual session");x.transfer=avail(State::NotConfigured,"No verified local relay queue");
  if(!in.worker){unavailablePhone(x,State::NotConfigured,"Phone summary source not configured");return;}
  try{x.pairing=obsui::status(in.worker(obsui::request("status")));}catch(...){unavailablePhone(x,State::Error,"Paired device status unavailable; no phone data displayed");x.transfer=avail(State::Error,"Local relay status unavailable");return;}
  auto&s=*x.pairing;
  if(s.state!=obsui::Enroll::ready){auto st=s.state==obsui::Enroll::revoked?State::Denied:State::NotConfigured;unavailablePhone(x,st,s.state==obsui::Enroll::revoked?"Device authorization revoked":"No enrolled stats device");return;}
  // Read local metadata, never enumerate remote inbox. Queue is a separate local read-only capability.
  try{x.outgoing=obsui::queueList(in.worker(obsui::request("list_queue")));x.transfer=avail(x.outgoing.empty()?State::NoData:State::Ready,x.outgoing.empty()?"No local queued transfers":"Local transfer queue; only signed receipts count as delivered");}catch(...){x.transfer=avail(State::Error,"Local queue unavailable");}
  bool allowed=false;for(auto&p:s.peers)if(p.kind=="phone"&&!p.revoked&&p.scope.count("relay:stats"))allowed=true;
  if(!allowed){unavailablePhone(x,State::Denied,"No authorized phone summary peer; ordinary Nearby file trust is not stats access");return;}
  try{auto list=obsstats::sourceList(in.worker(obsstats::listRequest(x.date.date)),x.date.date);obs::need(list.local==s.device,"worker identity mismatch");for(auto&m:list.rows)if(m.peerKind=="phone"&&hasStatsPeer(s,m.device))x.phoneSources.push_back(m);
   if(x.phoneSources.empty()){unavailablePhone(x,State::NoData,"No locally verified phone summary for selected day");return;}
   const Meta* selected=nullptr;for(auto&m:x.phoneSources)if(m.device==selectedDevice&&m.source==selectedSource)selected=&m;
   if(!selected&&selectedDevice.empty()&&x.phoneSources.size()==1)selected=&x.phoneSources.front();
   if(!selected){unavailablePhone(x,State::NoData,"Select a verified phone source; multiple or changed sources are not merged implicitly");return;}
   obs::IcuDay calendar;auto remote=obsstats::verifiedWorkerRead(in.worker(obsstats::readRequest(*selected)),list,*selected,calendar);obs::need(hasStatsPeer(s,remote.base.device),"peer denied");x.remote=std::move(remote);auto&r=*x.remote;
   x.phoneSummary=avail(r.base.used||r.base.observed||!r.base.spans.empty()?State::Ready:State::NoData,"Locally cached signed phone summary; not live connection");x.phoneSummary.verifiedAtMs=now;
   if(!r.details){x.phoneApps=x.phoneMovement=x.phoneHealth=avail(State::Unsupported,"This signed summary version has no typed detail");return;}
   auto&d=*r.details;x.phoneApps=avail(d.apps?State::Ready:State::NoData,d.apps?"Verified phone app durations":"App durations not shared");x.phoneMovement=avail(d.movement&&(d.movement->steps||d.movement->distanceM)?State::Ready:State::NoData,"Signed step/distance aggregates only; precise routes not shared");x.phoneHealth=avail(d.health?(now>=r.base.day.lo&&now<r.base.day.hi&&now-d.health->at>300000?State::Stale:State::Ready):State::NoData,d.health?"Latest sampled phone health in signed summary":"Phone health not shared",d.health?std::optional<int64_t>(d.health->at):std::nullopt);
  }catch(...){x.remote.reset();unavailablePhone(x,State::Error,"Signed phone summary could not be verified");}
 }
 static void project(DashboardSnapshot&x){
  // No implicit PC identity binding. Keep local & remote metrics separated even when the known worker is enrolled.
  x.combined=obsstats::combine(x.date,x.local,"","",std::nullopt);
  if(x.remote){auto y=obsstats::combine(x.date,std::nullopt,x.pairing->device,x.remote->base.identity,x.remote);x.combined.remote=y.remote;x.combined.remoteDetails=y.remoteDetails;x.combined.remoteAligned=y.remoteAligned;x.combined.spans.insert(x.combined.spans.end(),y.spans.begin(),y.spans.end());x.combined.apps.insert(x.combined.apps.end(),y.apps.begin(),y.apps.end());std::stable_sort(x.combined.apps.begin(),x.combined.apps.end(),[](auto&a,auto&b){return a.usedMs>b.usedMs;});x.combined.mergeReason="Device totals remain separate; no explicit binding of the local journal to the paired identity.";}
 }
public:
 explicit DashboardProvider(Inputs i):in(std::move(i)){}
 // Fictional data is only available via this explicitly named constructor path. Production defaults never call it.
 DashboardProvider(Inputs i,std::function<DashboardSnapshot(const Day&)> f):in(std::move(i)),explicitFixture(true),fixtureRead(std::move(f)){obs::need(bool(fixtureRead),"fixture callback missing");}
 void selectPhoneSource(string device,string source){std::lock_guard<std::mutex> l(mutex);obs::need((device.empty()&&source.empty())||(obs::uuid(device)&&obs::uuid(source)),"phone selection");selectedDevice=std::move(device);selectedSource=std::move(source);}
 std::shared_ptr<const DashboardSnapshot> latest(){std::lock_guard<std::mutex> l(mutex);return last;}
 std::shared_ptr<const DashboardSnapshot> refresh(const string&date,int64_t now){std::lock_guard<std::mutex> l(mutex);auto x=std::make_shared<DashboardSnapshot>();x->date=obs::indiaDay(date);auto*prev=last&&sameDay(last->date,x->date)?last.get():nullptr;
  if(explicitFixture){*x=fixtureRead(x->date);obs::need(x->date.date==date,"fixture date mismatch");x->fixture=true;auto f=avail(State::Fixture,"Illustrative fixture — never real data");x->windowsTimeline=x->windowsHealth=x->phoneSummary=x->phoneApps=x->phoneMovement=x->phoneHealth=x->media=x->journal=x->transfer=x->live=f;}
  else{readLocal(*x,prev,now);readPhone(*x,now);if(in.readLive&&now>=x->date.lo&&now<x->date.hi){try{x->liveHealth=in.readLive();x->live=x->liveHealth?avail(State::Ready,"Live system resource sample",x->liveHealth->atMs):avail(State::NoData,"System sample unavailable");}catch(...){x->live=avail(State::Error,"System sample failed");}}else x->live=avail(State::Unsupported,"Live resources are only shown for today");project(*x);}
  bool changed=!prev;auto track=[&](SourceAvailability&cur,const SourceAvailability*old,bool sameData){bool eq=old&&old->state==cur.state&&old->detail==cur.detail&&sameData;cur.revision=eq?old->revision:++serial;changed|=!eq;};
  track(x->windowsTimeline,prev?&prev->windowsTimeline:nullptr,prev&&sameLocal(x->local,prev->local,true));track(x->windowsHealth,prev?&prev->windowsHealth:nullptr,prev&&sameLocal(x->local,prev->local,false));bool rp=prev&&sameRemote(x->remote,prev->remote)&&sameVec(x->phoneSources,prev->phoneSources)&&sameStatus(x->pairing,prev->pairing);track(x->phoneSummary,prev?&prev->phoneSummary:nullptr,rp);track(x->phoneApps,prev?&prev->phoneApps:nullptr,rp);track(x->phoneMovement,prev?&prev->phoneMovement:nullptr,rp);track(x->phoneHealth,prev?&prev->phoneHealth:nullptr,rp);track(x->media,prev?&prev->media:nullptr,prev&&sameStatus(x->pairing,prev->pairing));track(x->journal,prev?&prev->journal:nullptr,prev&&sameStatus(x->pairing,prev->pairing));track(x->transfer,prev?&prev->transfer:nullptr,prev&&sameVec(x->outgoing,prev->outgoing));track(x->live,prev?&prev->live:nullptr,prev&&sameLive(x->liveHealth,prev->liveHealth));x->revision=changed?++serial:prev->revision;last=x;return last;
 }
};
}
