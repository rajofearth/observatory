#pragma once
#include <cstddef>
#include <cstdint>
#include <tuple>
namespace obsnearby {
// Presentation state only: no discovery, trust, socket, storage or transfer policy.
enum class SharePhase { Idle, Working, Transfer, Waiting, Receipt, Notice };
struct SharePresentation {
    size_t files=0,peers=0;
    bool choose=false,send=false,pause=false,hint=false,showFiles=false,showPeers=false,
         title=false,detail=false,current=false,aggregate=false;
    auto asTuple() const {return std::tie(files,peers,choose,send,pause,hint,showFiles,showPeers,title,detail,current,aggregate);}
    bool operator==(const SharePresentation& other) const {return asTuple()==other.asTuple();}
    bool operator!=(const SharePresentation& other) const {return !(*this==other);}
};
inline SharePresentation presentNearby(SharePhase phase,bool busy,bool available,size_t files,
        size_t peers,bool canSend,uint64_t fileTotal,uint64_t totalBytes) {
    SharePresentation p;
    p.files=files;p.peers=peers;
    const bool active=phase==SharePhase::Working||phase==SharePhase::Transfer||phase==SharePhase::Waiting;
    p.choose=!active||!busy;
    p.send=canSend&&!busy&&available;
    p.pause=busy&&active;
    p.showFiles=files>0;
    p.showPeers=peers>0&&!active;
    p.hint=available&&peers==0&&!active&&phase!=SharePhase::Receipt;
    p.title=phase==SharePhase::Transfer||phase==SharePhase::Receipt;
    p.detail=p.title;
    p.current=phase==SharePhase::Transfer&&fileTotal>0;
    p.aggregate=phase==SharePhase::Transfer&&totalBytes>fileTotal;
    return p;
}
}
