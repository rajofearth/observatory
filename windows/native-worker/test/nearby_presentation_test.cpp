#include "nearby_presentation.hpp"
#include <cassert>
#include <iostream>
using namespace obsnearby;
int main(){
 auto idle=presentNearby(SharePhase::Idle,false,true,0,0,false,0,0);
 assert(idle.choose&&idle.hint&&!idle.showFiles&&!idle.showPeers&&!idle.current&&!idle.aggregate&&!idle.title&&!idle.detail&&!idle.pause&&!idle.send);
 auto polling=presentNearby(SharePhase::Idle,true,true,0,0,false,0,0);
 assert(polling.choose&&!polling.pause&&!polling.current&&!polling.aggregate);
 auto offline=presentNearby(SharePhase::Notice,false,false,0,0,false,0,0);
 assert(offline.choose&&!offline.hint&&!offline.current&&!offline.aggregate);
 auto selected=presentNearby(SharePhase::Idle,false,true,2,0,false,0,0);
 assert(selected.showFiles&&!selected.showPeers&&selected.hint&&selected.choose&&!selected.send);
 auto peer=presentNearby(SharePhase::Idle,false,true,0,2,false,0,0);
 assert(peer.showPeers&&!peer.showFiles&&peer.choose&&!peer.send&&!peer.hint);
 auto ready=presentNearby(SharePhase::Idle,false,true,2,2,true,0,0);
 assert(ready.showFiles&&ready.showPeers&&ready.send&&!ready.current);
 auto working=presentNearby(SharePhase::Working,true,true,2,1,false,0,0);
 assert(working.pause&&!working.current&&!working.aggregate&&!working.choose&&!working.showPeers);
 auto receiving=presentNearby(SharePhase::Transfer,true,true,0,1,false,100,100);
 assert(receiving.pause&&receiving.title&&receiving.detail&&receiving.current&&!receiving.aggregate&&!receiving.showFiles&&!receiving.showPeers);
 auto multi=presentNearby(SharePhase::Transfer,true,true,2,1,false,100,300);
 assert(multi.title&&multi.detail&&multi.current&&multi.aggregate&&multi.pause&&multi.showFiles);
 auto waiting=presentNearby(SharePhase::Waiting,false,true,2,1,false,100,300);
 assert(!waiting.current&&!waiting.aggregate&&!waiting.title&&!waiting.pause&&waiting.choose);
 auto outgoing=presentNearby(SharePhase::Transfer,false,true,2,1,false,100,300);
 assert(outgoing.current&&outgoing.aggregate&&!outgoing.pause&&outgoing.choose);
 auto receipt=presentNearby(SharePhase::Receipt,false,true,0,1,false,100,300);
 assert(receipt.title&&receipt.detail&&!receipt.current&&!receipt.aggregate&&!receipt.pause&&receipt.choose&&!receipt.hint&&receipt.showPeers);
 auto notice=presentNearby(SharePhase::Notice,false,true,0,0,false,100,300);
 assert(!notice.current&&!notice.aggregate&&!notice.title);
 assert(idle==presentNearby(SharePhase::Idle,false,true,0,0,false,200,300));
 std::cout<<"PASS 14 Nearby idle, discovery, waiting, transfer, receipt, offline phase cases\n";
}
