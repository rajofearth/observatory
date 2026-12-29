#include "../core/stats_ui_model.hpp"
#include <iostream>
using namespace obsstats;
int main(){string id="2242804a-a955-4da2-8898-6606c493a6f6",src="c1b72d29-b664-4eb4-b869-3cfcd5c364f0";Meta m;m.device=id;m.source=src;m.day="2026-12-28";for(auto d:{listRequest(m.day),readRequest(m),importRequest("C:\\Synthetic\\summary.json"),inboxRequest(),inboxRequest(id),receiveRequest(id)})std::cout<<canonical(d)<<"\n";}
