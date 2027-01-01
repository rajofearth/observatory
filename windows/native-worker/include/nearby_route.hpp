#pragma once
#include "nearby_protocol.hpp"
#include <mutex>
#include <cctype>
#include <set>
namespace obsnearby {
constexpr uint16_t TAILNET_PORT=53519;
constexpr int64_t ROUTE_LIFETIME=7LL*24*60*60*1000;
inline bool tailnetIPv4(uint32_t a){unsigned b=(a>>16)&255,c=(a>>8)&255;return (a>>24)==100&&b>=64&&b<=127&&!(b==100&&(c==0||c==100))&&!(b==115&&(c==92||c==93));}
inline uint32_t routeAddress(const string& s){uint32_t value=0;size_t start=0;for(int i=0;i<4;i++){auto end=i==3?s.size():s.find('.',start);require(end!=string::npos&&end>start&&end-start<=3);auto token=s.substr(start,end-start);require(token=="0"||token[0]!='0');unsigned n=0;for(char c:token){require(c>='0'&&c<='9');n=n*10+c-'0';}require(n<=255);value=(value<<8)|n;start=end+1;}require(start==s.size()+1&&tailnetIPv4(value),"Exact Tailscale address");return value;}
inline string routeText(uint32_t a){return std::to_string(a>>24)+"."+std::to_string((a>>16)&255)+"."+std::to_string((a>>8)&255)+"."+std::to_string(a&255);}
inline bool magicDnsName(const string& s){return s.empty()||(s.size()>7&&s.size()<=253&&s.substr(s.size()-7)==".ts.net"&&std::isalnum((unsigned char)s[0])&&std::all_of(s.begin(),s.end(),[](char c){return (c>='a'&&c<='z')||(c>='0'&&c<='9')||c=='-'||c=='.';}));}
inline J routeHint(const string& ip,const string& dns,int64_t now){if(ip.empty())return J::obj({});routeAddress(ip);require(magicDnsName(dns));return J::obj({{"ip",J::st(ip)},{"dns",J::st(dns)},{"port",J::n(TAILNET_PORT)},{"expires",J::n(now+ROUTE_LIFETIME)}});}
inline J validateRouteHint(const J& h,int64_t now){require(h.type==J::Object);if(h.o.empty())return h;require(h.keys({"ip","dns","port","expires"}));routeAddress(h.at("ip").str());auto expires=h.at("expires").integer();require(magicDnsName(h.at("dns").str())&&h.at("port").integer()==TAILNET_PORT&&expires>=now&&expires<=now+ROUTE_LIFETIME+WINDOW,"Endpoint expired");return h;}
inline J makeRoute(Crypto& c,const Pair& p,const J& hint,int64_t now){validateRouteHint(hint,now);auto body=J::obj({{"v",J::n(1)},{"from",J::st(p.local.id)},{"to",J::st(p.remote.id)},{"nonce",J::st(hex(c.random(16)))},{"time",J::n(now)},{"endpoint",hint}});return J::obj({{"type",J::st("route")},{"request",envelope(c,p.local.sign,"OBS-NEARBY-ROUTE-REQUEST-1",body)}});}
inline J verifyRouteRequest(Crypto&c,const Pair&p,const J&q,Replay& replay,int64_t now){require(q.keys({"type","request"})&&q.at("type").str()=="route");auto& s=q.at("request");require(s.keys({"body","sig"}));const auto& b=s.at("body");require(b.keys({"v","from","to","nonce","time","endpoint"}));auto t=b.at("time").integer();auto nonce=b.at("nonce").str();require(b.at("v").integer()==1&&b.at("from").str()==p.remote.id&&b.at("to").str()==p.local.id&&t>=now-WINDOW&&t<=now+WINDOW&&hexn(nonce,32)&&verifyDoc(c,p.remote.sign_spki,"OBS-NEARBY-ROUTE-REQUEST-1",b,s.at("sig").str()),"Unapproved route signer");replay.accept(p.remote.id,nonce,t,now);validateRouteHint(b.at("endpoint"),now);return b;}
inline J routeAnswer(Crypto&c,const Pair&p,const J& verified,const J& hint,int64_t now,const string& confirmed=""){validateRouteHint(hint,now);if(!confirmed.empty())routeAddress(confirmed);return envelope(c,p.local.sign,"OBS-NEARBY-ROUTE-RESPONSE-1",J::obj({{"v",J::n(1)},{"from",J::st(p.local.id)},{"to",J::st(p.remote.id)},{"request_sha256",J::st(hex(c.sha256(bytes(obs::canonical(verified)))))},{"endpoint",hint},{"confirmed_ip",J::st(confirmed)}}));}
inline J verifyRouteAnswer(Crypto&c,const Pair&p,const J&q,const J& response,int64_t now){require(response.keys({"body","sig"}));auto& b=response.at("body");require(b.keys({"v","from","to","request_sha256","endpoint","confirmed_ip"})&&b.at("v").integer()==1&&b.at("from").str()==p.remote.id&&b.at("to").str()==p.local.id&&b.at("request_sha256").str()==hex(c.sha256(bytes(obs::canonical(q.at("request").at("body")))))&&verifyDoc(c,p.remote.sign_spki,"OBS-NEARBY-ROUTE-RESPONSE-1",b,response.at("sig").str()),"Unapproved route response");auto confirmed=b.at("confirmed_ip").str();if(!confirmed.empty()){routeAddress(confirmed);auto& offered=q.at("request").at("body").at("endpoint");require(offered.has("ip")&&offered.at("ip").str()==confirmed,"Wrong confirmed endpoint");}return validateRouteHint(b.at("endpoint"),now);}
class ExactTailnetPeers {
 mutable std::mutex lock;std::set<uint32_t> peers;
public:
 void replace(std::set<uint32_t> p){require(p.size()<=32);for(auto a:p)require(tailnetIPv4(a));std::lock_guard<std::mutex> g(lock);peers=std::move(p);}
 bool contains(uint32_t a)const{std::lock_guard<std::mutex> g(lock);return peers.count(a)!=0;}
};
}
