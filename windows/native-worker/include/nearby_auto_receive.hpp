#pragma once
#include <algorithm>
#include <atomic>
#include <cstdint>
#include <optional>
#include <string>
#include <vector>
namespace obsnearby {
class AutoReceive {
 std::atomic<bool> paused_{false};size_t cursor=0;
public:
 bool paused()const{return paused_;}void pause(){paused_=true;}void resume(){paused_=false;}
 static constexpr size_t maxBatch=16;
 std::optional<std::string> next(std::vector<std::string> trustedVisible){if(paused()||trustedVisible.empty())return {};std::sort(trustedVisible.begin(),trustedVisible.end());trustedVisible.erase(std::unique(trustedVisible.begin(),trustedVisible.end()),trustedVisible.end());auto id=trustedVisible[cursor%trustedVisible.size()];cursor=(cursor+1)%trustedVisible.size();return id;}
};
inline uint64_t requiredReceiveSpace(uint64_t size){return 2*size+32ULL*1024*1024;}
}
