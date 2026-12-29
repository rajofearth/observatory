#include "../core/media_ui_model.hpp"
#include <iostream>
using namespace obsmedia;
int main(){string id="2242804a-a955-4da2-8898-6606c493a6f6";auto emit=[](const J&d){std::cout<<obs::canonical(d)<<"\n";};emit(stateReq(0));emit(stateReq(50));emit(obsui::request("media_list"));auto x=obsui::request("media_list");x.o["after"]=J::st(id);emit(x);x=obsui::request("media_accept");x.o["id"]=J::st(id);emit(x);emit(req("list",J::obj({{"cursor",J{}},{"limit",J::n(50)}})));Item i;i.id=id;i.revision=string(64,'a');emit(req("thumbnail",itemArgs(i)));emit(thumbnailReq(i));emit(obsui::request("media_retry"));emit(obsui::request("media_clear"));}
