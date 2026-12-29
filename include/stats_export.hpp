#pragma once
#include "stats_transport.hpp"
#include <cmath>
namespace obsrelay {
struct StatsProjection{J doc;bool partial;};
inline StatsProjection projectWindowsDay(const obs::Source&source,const string&owner,const string&device,const string&sourceId,int64_t revision,bool shareApps,int64_t now){
 require(uuid(owner)&&uuid(device)&&uuid(sourceId)&&revision>=1&&revision<=2000000000,"stats_export_identity");
 auto d=obs::indiaDay(source.day.date);require(d.lo==source.day.lo&&d.hi==source.day.hi&&d.lo<=now+SKEW,"stats_export_day");
 int64_t last=d.lo,idle=0,locked=0;std::map<string,int64_t> apps;bool incomplete=false;
 require(source.spans.size()<=10000&&source.samples.size()<=10000,"stats_export_bound");
 for(auto&s:source.spans){require(s.device==0&&s.start>=last&&s.end>s.start&&s.end<=d.hi&&s.end<=now+SKEW&&(s.state=="active"||s.state=="idle"||s.state=="locked"||s.state=="unobserved"),"stats_export_timeline");last=s.end;auto amount=s.end-s.start;if(s.state=="idle")idle+=amount;if(s.state=="locked")locked+=amount;if(s.state=="active"&&shareApps){if(s.app.empty()){incomplete=true;continue;}auto name=obs::cleanMeta(J::st(s.app),128);require(!name.empty(),"stats_export_label");apps[name]+=amount;}}
 auto total=obs::unionTotals(source.spans,d.lo,d.hi);auto observed=total.observed[0];require(!source.timelineMissing||source.spans.empty(),"stats_export_missing_conflict");bool known=!source.timelineMissing;bool usable=known&&observed>0;J labels;bool truncated=false;
 if(shareApps&&usable){std::vector<std::pair<string,int64_t>> sorted(apps.begin(),apps.end());std::sort(sorted.begin(),sorted.end(),[](auto&a,auto&b){return a.second==b.second?a.first<b.first:a.second>b.second;});truncated=incomplete||sorted.size()>128;std::vector<J> rows;for(auto&a:sorted){if(rows.size()==128)break;rows.push_back(J::obj({{"app",J::st(a.first)},{"used_ms",J::n(a.second)}}));}labels=J::arr(rows);}
 J health;int64_t prev=d.lo-1;for(auto&h:source.samples){require(h.at>=d.lo&&h.at<d.hi&&h.at>=prev&&h.at<=now+SKEW,"stats_export_health");prev=h.at;if(h.battery){require(std::isfinite(*h.battery)&&*h.battery>=0&&*h.battery<=100,"stats_export_battery");health=J::obj({{"at_ms",J::n(h.at)},{"battery_percent",J::n((int64_t)std::lround(*h.battery))},{"memory_available_bytes",J{}},{"storage_free_bytes",J{}},{"mobile_bytes",J{}},{"wifi_bytes",J{}}});}}
 require(!source.healthMissing||source.samples.empty(),"stats_export_missing_conflict");
 auto doc=J::obj({{"v",J::n(2)},{"identity_id",J::st(owner)},{"device_id",J::st(device)},{"source_id",J::st(sourceId)},{"day",J::st(d.date)},{"timezone",J::st("Asia/Kolkata")},{"day_start_ms",J::n(d.lo)},{"day_end_ms",J::n(d.hi)},{"revision",J::n(revision)},{"source_kind",J::st("aggregate")},{"coverage",J::obj({{"observed_ms",known?J::n(observed):J{}},{"unknown_ms",known?J::n(d.hi-d.lo-observed):J{}}})},{"report",J::obj({{"metric",J::st("windows_foreground")},{"used_ms",usable?J::n(total.use[0]):J{}},{"idle_ms",usable?J::n(idle):J{}},{"locked_ms",usable?J::n(locked):J{}}})},{"intervals",J::arr({})},{"details",J::obj({{"apps",labels},{"apps_truncated",J::bl(truncated)},{"movement",J{}},{"health",health}})}});
 return {doc,source.timelineMissing||source.trailing||observed!=d.hi-d.lo};
}
inline J signWindowsStats(Crypto&c,const Device&d,const Registry&r,const J&doc,const string&recipient,int64_t now){
 auto&self=r.active(d.id,"relay:send");r.active(d.id,"relay:stats");auto&peer=r.active(recipient,"relay:receive");r.active(recipient,"relay:stats");require(self.kind=="desktop"&&peer.kind=="phone"&&d.id!=recipient&&self.sign_spki==c.spki(d.sign)&&self.enc_spki==c.spki(d.enc),"stats_export_scope");
 obs::IcuDay calendar;auto verified=obsstats::validateDocument(doc,r.pin.id,d.id,self.kind,calendar);require(verified.base.day.lo<=now+SKEW&&verified.base.kind=="aggregate"&&doc.at("v").integer()==2&&doc.at("intervals").a.empty(),"stats_export_schema");
 auto result=J::obj({{"doc",doc},{"signature",J::st(signDoc(c,d.sign,"OBS1-STATS",doc))}});require(obs::canonical(result).size()<=STATS_MAX,"stats_export_limit");return result;
}
#ifdef _WIN32
std::unique_ptr<QueueSource> stageWindowsStatsQueue(Crypto&,const Registry&,const Device&,const string&recipient,const J&envelope,bool shareApps,bool partial,const std::filesystem::path&privateRoot);
J windowsStatsQueueItem(Crypto&,const Registry&,const Device&,const string&id,const std::filesystem::path&privateRoot);
std::vector<J> windowsStatsQueueList(Crypto&,const Registry&,const Device&,const std::filesystem::path&privateRoot);
#endif
}
