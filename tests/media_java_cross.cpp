#include "../core/media_scope.hpp"
#include "crypto.hpp"
#include <fstream>
#include <sstream>
#include <cassert>
#include <iostream>
int main(){std::ifstream f("tests/fixtures/media-java-vector.json");std::stringstream s;s<<f.rdbuf();auto x=obs::Parser(s.str(),1500000).parse();assert(x.at("warning").str()=="SYNTHETIC TEST VECTOR ONLY");auto phone=x.at("phone_id").str(),desktop=x.at("desktop_id").str(),mime=x.at("mime").str();auto now=x.at("now_ms").integer();auto c=obsrelay::platformCrypto();auto phoneKey=obsrelay::unbase64(x.at("phone_sign_spki").str(),91,91),desktopKey=obsrelay::unbase64(x.at("desktop_sign_spki").str(),91,91);
 auto verify=[&](const obs::string&from,const obs::string&text,const obs::string&sig){try{auto key=from==phone?phoneKey:from==desktop?desktopKey:obsrelay::Bytes{};return !key.empty()&&c->verify(key,obsrelay::bytes(text),obsrelay::unbase64(sig,80,8));}catch(...){return false;}};
 auto digest=[&](const std::vector<unsigned char>&b,const obs::string&h){return obsrelay::hex(c->sha256(b))==h;};
 auto ctl=[&](const char*key,bool toPhone=false){return obsmedia::verifiedControl(obs::canonical(x.at(key)),mime,toPhone?desktop:phone,toPhone?phone:desktop,now,verify);};
 obsmedia::Session m;m.setGrant(ctl("grant"));m.begin(obsmedia::requestDoc(ctl("list_request",true),*m.cap),now);m.response(ctl("list_response"),now,digest);assert(m.items.size()==50&&!m.next.empty());
 m.begin(obsmedia::requestDoc(ctl("range_request",true),*m.cap),now);auto bytes=m.response(ctl("range_response"),now,digest);auto h=obsrelay::hex(c->sha256(bytes));assert(bytes.size()==4096&&h==x.at("expected_range_sha256").str());
 auto forgery=x.at("range_response");forgery.o["doc"].o["status"]=obs::J::st("denied");bool rejected=false;try{obsmedia::verifiedControl(obs::canonical(forgery),mime,phone,desktop,now,verify);}catch(...){rejected=true;}assert(rejected);
 m.revoke(ctl("revoke"));assert(!m.active(now)&&m.items.empty());std::cout<<"PASS actual Java to native C++ OBS1-MEDIA signatures, 50/51 page, range bytes="<<bytes.size()<<" SHA256="<<h<<", forged body rejected, revoke\n";
}
