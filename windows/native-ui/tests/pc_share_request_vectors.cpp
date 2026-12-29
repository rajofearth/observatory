#include "../core/pc_share_ui.hpp"
#include <iostream>
using namespace obsshare;
int main(){Plan p;p.checked=p.actual=p.localFresh=true;p.day="2026-12-28";p.scope="C:\\Synthetic\\Collector";p.peer="2242804a-a955-4da2-8898-6606c493a6f6";p.status.device="a1c671f1-9a8b-480d-97bf-866419cfa4c0";p.status.state=obsui::Enroll::ready;p.status.endpointValid=true;p.status.peers.push_back({p.peer,"Synthetic phone","phone",{"relay:receive","relay:stats"},false});auto a=request(p);p.shareApps=true;auto b=request(p);Outgoing o;o.id="c1b72d29-b664-4eb4-b869-3cfcd5c364f0";o.state="queued";for(auto d:{a,b,listRequest(),resume(o)})std::cout<<canonical(d)<<"\n";}
