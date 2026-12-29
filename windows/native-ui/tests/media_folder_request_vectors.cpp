#include "../core/media_ui_model.hpp"
#include <iostream>
using namespace obsmedia;
int main(){auto id="2242804a-a955-4da2-8898-6606c493a6f6";DisplayState a;a.active=true;a.scope="a1c671f1-9a8b-480d-97bf-866419cfa4c0";a.ops={"list","navigate"};a.breadcrumbs={{"","Root"}};Item folder;folder.kind="folder";folder.id=id;folder.name="Trips";a.rows.push_back(folder);auto emit=[](const J&d){std::cout<<obs::canonical(d)<<"\n";};emit(req("list",listArgs(a,"")));emit(req("list",listArgs(a,id)));a.folder=id;a.breadcrumbs.push_back({id,"Trips"});emit(req("list",listArgs(a,id,string(64,'a')+":50:"+string(64,'b'))));emit(req("list",listArgs(a,"")));}
