#pragma once
// Separate current-user DPAPI/NCRYPT file-only storage. Never reads the owner
// registry, statistics, gallery, journal, or any folder other than chosen input
// and the known Downloads/Observatory-saves destination.
#include "nearby_engine.hpp"
#include <filesystem>
namespace obsnearby {
struct OutgoingFile {string id,name,recipient;uint64_t size=0;bool delivered=false;uint64_t sent=0,rate=0;bool paused=false;std::optional<uint64_t> eta;};
class WindowsNearbyStorage final:public TrustStore,public FileQueue,public FileChunkCache {
 struct Impl;std::unique_ptr<Impl> p;
public:
 explicit WindowsNearbyStorage(Crypto&);
#ifdef OBS_NEARBY_TEST_FIXTURE
 explicit WindowsNearbyStorage(Crypto&,const std::filesystem::path& testRoot);
#endif
 ~WindowsNearbyStorage();
 WindowsNearbyStorage(const WindowsNearbyStorage&)=delete;WindowsNearbyStorage& operator=(const WindowsNearbyStorage&)=delete;
 std::set<string> pausedOutgoing();void pausedOutgoing(const std::set<string>&);
 bool tailnetEnabled();void tailnetEnabled(bool);
 J route(const Peer&,int64_t now);void rememberRoute(const Peer&,const J&,int64_t now);
 std::pair<bool,bool> backgroundSettings();void backgroundSettings(bool enabled,bool paused);
 Device identity()const;string label()const;std::filesystem::path saveFolder()const;
 std::optional<Peer> known(const string&)override;void remember(const Pair&)override;void forget(const string&)override;
 std::vector<Peer> trusted();
 Manifest stage(const Pair&,const std::filesystem::path& chosen,const std::function<void(uint64_t,uint64_t)>& progress={});
 std::vector<OutgoingFile> outgoing();
 std::vector<Manifest> pendingFor(const Pair&)override;std::unique_ptr<QueueSource> exact(const Pair&,const string&)override;
 std::optional<Bytes> read(const Manifest&,size_t)override;void store(const Manifest&,size_t,const Bytes&)override;void clear(const Manifest&)override;
 std::unique_ptr<Destination> destination(const Pair&, const Manifest&);
};
}
