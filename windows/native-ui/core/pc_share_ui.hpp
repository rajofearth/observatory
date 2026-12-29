#pragma once
#include "stats_ui_model.hpp"
namespace obsshare {
using namespace obs;
struct Plan {
 obsui::Status status;
 bool checked=false,shareApps=false,actual=false,localFresh=false,busy=false;
 string day,scope,peer;
 const obsui::Peer* selected()const {for(auto& p:status.peers)if(p.id==peer)return &p;return nullptr;}
 static bool eligible(const obsui::Status&s,const obsui::Peer&p){return s.state==obsui::Enroll::ready&&p.kind=="phone"&&p.id!=s.device&&!p.revoked&&p.scope.count("relay:receive")&&p.scope.count("relay:stats");}
 bool allowed()const {auto p=selected();return checked&&actual&&localFresh&&!busy&&status.endpointValid&&p&&eligible(status,*p)&&!scope.empty();}
 void resetPeer(){checked=false;peer.clear();shareApps=false;status={};}
};
inline J request(const Plan&p){need(p.allowed(),"explicit signed PC share gate");indiaDay(p.day);need(p.scope.size()>3&&p.scope.size()<=1024&&p.scope[1]==':'&&p.scope[2]=='\\'&&p.scope.find('"')==string::npos&&p.scope.find('\0')==string::npos,"explicit approved local scope");auto q=obsui::request("stats_send_day");q.o["recipient"]=J::st(p.peer);q.o["source"]=J::st(p.scope);q.o["day"]=J::st(p.day);q.o["share_apps"]=J::bl(p.shareApps);return q;}
struct Facts{string day,source;int64_t revision=0;bool apps=false,partial=false;std::optional<int64_t> used,observed,unknown;};
inline Facts facts(const J&j){Facts f;f.day=j.at("day").str();auto d=indiaDay(f.day);f.source=obsui::id(j.at("source_id"));f.revision=obsui::number(j.at("revision"),2000000000);need(f.revision>0,"stats revision");f.apps=j.at("share_apps").boolean();f.partial=j.at("partial").boolean();f.used=obsstats::optInt(j.at("used_ms"),d.hi-d.lo);f.observed=obsstats::optInt(j.at("observed_ms"),d.hi-d.lo);f.unknown=obsstats::optInt(j.at("unknown_ms"),d.hi-d.lo);need(!f.observed||!f.used||*f.used<=*f.observed,"use coverage");need(!f.observed||!f.unknown||*f.observed+*f.unknown==d.hi-d.lo,"coverage sum");return f;}
struct Outgoing{string id,to,state,manifest;Facts summary;int64_t bytes=0;bool receipt=false;string lastAttempt,lastError;};
inline vector<Outgoing> queue(const J&r){need(r.keys({"ok","items"})&&r.at("ok").boolean(),"stats queue shape");auto&a=r.at("items");need(a.type==J::Array&&a.a.size()<=128,"stats queue cap");vector<Outgoing> out;std::set<string> seen;for(auto&j:a.a){need(obsui::fields(j,{"id","to","kind","day","source_id","revision","share_apps","partial","used_ms","observed_ms","unknown_ms","byte_count","state","receipt_verified","manifest_sha256"},{"last_attempt_state","last_attempt_ms","last_error_kind"}),"stats queue row shape");need(j.at("kind").str()=="stats","dedicated outgoing kind");Outgoing o;o.id=obsui::id(j.at("id"));o.to=obsui::id(j.at("to"));o.state=j.at("state").str();o.manifest=obsui::hash(j.at("manifest_sha256"));o.bytes=obsui::number(j.at("byte_count"),obsstats::MAX_SIGNED_STATS);o.receipt=j.at("receipt_verified").boolean();need(seen.insert(o.id).second&&obsui::allowed(o.state,{"queued","delivered","blocked"})&&o.receipt==(o.state=="delivered"),"queue receipt/state");o.summary=facts(j);if(j.has("last_attempt_state"))o.lastAttempt=obsui::label(j.at("last_attempt_state"),64);if(j.has("last_error_kind"))o.lastError=obsui::label(j.at("last_error_kind"),64);if(j.has("last_attempt_ms"))obsui::number(j.at("last_attempt_ms"),9007199254740991LL);out.push_back(std::move(o));}return out;}
struct ShareResult{obsui::Snapshot transfer;Facts summary;};
inline ShareResult sent(const J&r){need(r.keys({"ok","state","byte_count","verified_sha256","receipt_verified","error_kind","id","day","source_id","revision","share_apps","partial","used_ms","observed_ms","unknown_ms"}),"stats send result");auto f=facts(r);auto base=r;for(auto*k:{"day","source_id","revision","share_apps","partial","used_ms","observed_ms","unknown_ms"})base.o.erase(k);auto snap=obsui::snapshot(base);need(snap.bytes<=obsstats::MAX_SIGNED_STATS,"stats send cap");return {snap,f};}
inline J listRequest(){return obsui::request("stats_send_list");}
inline J resume(const Outgoing&o){need(obsui::uuid(o.id)&&o.state=="queued"&&!o.receipt,"stats retry gate");auto r=obsui::request("stats_send_resume");r.o["id"]=J::st(o.id);return r;}
}
