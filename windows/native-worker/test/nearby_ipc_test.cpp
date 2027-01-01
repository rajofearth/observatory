#include "nearby_ipc.hpp"
#include <cassert>
#include <iostream>
using namespace obsnearby;
int main(){auto id=std::string("00112233-4455-4677-8899-aabbccddeeff");
 auto command=parseNearbyCommand(J::obj({{"op",J::st("send")},{"peer",J::st(id)},{"files",J::arr({J::st("C:/Users/demo/test.pdf")})}}));assert(command.files.size()==1&&command.id==id);
 bool rejected=false;try{parseNearbyCommand(J::obj({{"op",J::st("read_files")}}));}catch(...){rejected=true;}assert(rejected);
 rejected=false;try{parseNearbyCommand(J::obj({{"op",J::st("enable")},{"value",J::bl(true)},{"extra",J::st("no")}}));}catch(...){rejected=true;}assert(rejected);
 auto pause=parseNearbyCommand(J::obj({{"op",J::st("pause_send")},{"ids",J::arr({J::st(id)})},{"value",J::bl(true)}}));assert(pause.value&&pause.ids.size()==1);assert(parseNearbyCommand(J::obj({{"op",J::st("stop_preparing")}})).op=="stop_preparing");rejected=false;try{parseNearbyCommand(J::obj({{"op",J::st("pause_send")},{"ids",J::arr({J::st(id),J::st(id)})},{"value",J::bl(true)}}));}catch(...){rejected=true;}assert(rejected);
 auto snap=snapshotJson(NearbySnapshot{});assert(!snap.at("available").boolean()&&!snap.at("enabled").boolean());assert(snap.at("pending_pair").null());std::cout<<"Local IPC command bounds, no remote controls, truthful offline snapshot passed\n";
}
