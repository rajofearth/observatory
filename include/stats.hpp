#pragma once
#include "timezone.hpp"
namespace obs {
inline bool uuid(const string&s){if(s.size()!=36)return false;for(size_t i=0;i<s.size();i++){char c=s[i];if(i==8||i==13||i==18||i==23){if(c!='-')return false;}else if(!((c>='0'&&c<='9')||(c>='a'&&c<='f')))return false;}return true;}
struct VerifiedStats{string identity,device,source,timezone,metric,kind,wire;Day day;int64_t revision;std::optional<int64_t> used,observed,unknown,idle,locked;vector<Span> spans;};
inline VerifiedStats validateStats(const J&r,const string&authenticated,const string&owner,IcuDay&calendar){
 need(r.keys({"v","identity_id","device_id","source_id","day","timezone","day_start_ms","day_end_ms","revision","source_kind","coverage","report","intervals"})&&r.at("v").integer()==1,"stats envelope");
 VerifiedStats out;out.identity=r.at("identity_id").str();out.device=r.at("device_id").str();out.source=r.at("source_id").str();out.timezone=r.at("timezone").str();out.kind=r.at("source_kind").str();out.revision=r.at("revision").integer();
 need(uuid(out.identity)&&uuid(out.device)&&uuid(out.source)&&out.identity==owner&&out.device==authenticated&&out.revision>=0&&out.revision<=2000000000&&(out.kind=="interval"||out.kind=="aggregate"),"stats identity/revision");
 out.day=calendar.bounds(r.at("day").str(),out.timezone);
 need(r.at("day_start_ms").integer()==out.day.lo&&r.at("day_end_ms").integer()==out.day.hi,"stats civil day bounds");auto duration=out.day.hi-out.day.lo;
 auto&c=r.at("coverage");auto&p=r.at("report");
 need(c.keys({"observed_ms","unknown_ms"})&&p.keys({"used_ms","metric","idle_ms","locked_ms"}),"stats projection shape");
 out.metric=p.at("metric").str();need(out.metric=="windows_foreground"||out.metric=="android_screen","stats metric");out.used=optInt(p.at("used_ms"),duration);out.idle=optInt(p.at("idle_ms"),duration);out.locked=optInt(p.at("locked_ms"),duration);out.observed=optInt(c.at("observed_ms"),duration);out.unknown=optInt(c.at("unknown_ms"),duration);
 if(out.observed&&out.unknown)need(*out.observed+*out.unknown<=duration,"stats coverage conflict");
 if(out.used&&out.observed)need(*out.used<=*out.observed,"stats use conflict");
 auto&i=r.at("intervals");need(i.type==J::Array&&i.a.size()<=10000,"stats interval cap");
 if(out.kind=="aggregate"){need(i.a.empty(),"aggregate must not invent intervals");out.wire=canonical(r);return out;}
 int64_t previous=out.day.lo,idle=0,locked=0;int dev=out.metric=="windows_foreground"?0:1;
 for(auto&sp:i.a){need(sp.keys({"start_ms","end_ms","status","app","domain"}),"stats interval shape");auto a=sp.at("start_ms").integer(),b=sp.at("end_ms").integer();auto state=sp.at("status").str();need(a>=previous&&b>a&&b<=out.day.hi,"stats interval order");
 need((state=="active"&&dev==0)||(state=="screen"&&dev==1)||state=="idle"||state=="locked"||state=="unobserved","stats status/metric");
 auto app=cleanMeta(sp.at("app"),128),domain=cleanMeta(sp.at("domain"),253,true);
 if(state=="idle"){idle+=b-a;}
 if(state=="locked"){locked+=b-a;}
 out.spans.push_back({a,b,dev,state,app,domain,false});previous=b;
 }
 auto unioned=unionTotals(out.spans,out.day.lo,out.day.hi);auto observed=unioned.observed[dev],used=unioned.use[dev];
 need((!out.used||*out.used==used)&&(!out.observed||*out.observed==observed)&&(!out.unknown||*out.unknown==duration-observed)&&(!out.idle||*out.idle==idle)&&(!out.locked||*out.locked==locked),"stats aggregate conflict");
 out.wire=canonical(r);return out;
}
class RevisionStore {
 map<string,VerifiedStats> records;
public:
 string insert(VerifiedStats r){auto key=r.identity+"/"+r.device+"/"+r.source+"/"+r.day.date;auto prev=records.find(key);if(prev!=records.end()){if(prev->second.revision>r.revision)return "stale";if(prev->second.revision==r.revision){need(prev->second.wire==r.wire,"same revision conflict");return "duplicate";}}records.insert_or_assign(key,std::move(r));return "stored";}
 const map<string,VerifiedStats>& all()const{return records;}
};
// Only interval sources with matching civil bounds take part in exact union. Aggregate-only data remains separate.
inline std::optional<Totals> mergeSameDay(const vector<Span>&local,const Day&day,const VerifiedStats&remote){
 if(remote.kind!="interval"||remote.metric!="android_screen"||remote.day.lo!=day.lo||remote.day.hi!=day.hi)return {};
 vector<Span> spans=local;spans.insert(spans.end(),remote.spans.begin(),remote.spans.end());return unionTotals(spans,day.lo,day.hi);
}
}
