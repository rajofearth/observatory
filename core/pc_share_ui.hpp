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
}
