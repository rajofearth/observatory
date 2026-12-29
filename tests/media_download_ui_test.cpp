#include "../core/media_download_ui.hpp"
#include "../core/media_download.hpp"
#include <cassert>
#include <iostream>
using namespace obsmedia;
int main(){auto a="2242804a-a955-4da2-8898-6606c493a6f6",b="a1c671f1-9a8b-480d-97bf-866419cfa4c0",s="edab023d-5ad4-4cf3-a96f-90e11b883010",q="c1b72d29-b664-4eb4-b869-3cfcd5c364f0";Item i;i.id=q;i.revision=string(64,'a');i.name="fixture.jpg";i.mime="image/jpeg";i.bytes=4096;i.modified=12345;auto p=DownloadPlan::start(a,s,b,i,"c1b72d29-b664-4eb4-b869-3cfcd5c364f1",999999,12345);auto reply=J::obj({{"ok",J::bl(true)},{"download",p.summary()}});auto d=downloadDisplay(reply);assert(d&&d->verified==0&&!d->saved);auto bad=reply;bad.o["download"].o["saved"]=J::bl(true);bool rejected=false;try{downloadDisplay(bad);}catch(...){rejected=true;}assert(rejected);assert(downloadBegin(i,"C:\\Synthetic").at("destination").str()=="C:\\Synthetic");auto g=DisplayState{};g.active=true;g.scope=s;g.peer=b;g.expires=999999;g.ops.insert("range");assert(matches(*d,g,12345)&&!matches(*d,g,999999));std::cout<<"PASS download UI completion/phase, expiry, exact folder request gates\n";}
