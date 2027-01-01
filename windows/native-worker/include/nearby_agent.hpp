#pragma once
#include "nearby_storage_win.hpp"
#include <filesystem>
#include <functional>
#include <memory>
namespace obsnearby {
struct PeerView {string id,label,route;bool trusted=false,online=false;};
struct PairView {string transcript,label,sas;bool outgoing=false;};
struct TransferView {string peer,file,phase;uint64_t verified=0,total=0;unsigned index=0,count=0;bool receipt=false;string id;};
struct NearbySnapshot {
 bool enabled=false,paused=false,available=false,tailnetEnabled=false,tailnetAvailable=false;
 string status="Offline";
 std::vector<PeerView> peers;
 std::vector<OutgoingFile> outgoing;
 std::optional<PairView> pendingPair;
 TransferView transfer;
};
// Lifetime belongs to the current-user background host, never to a page or window.
// Callback runs on backend thread; dispatch immutable snapshot to UI.
class NearbyAgent {
 struct Impl;std::unique_ptr<Impl> p;
public:
 using Event=std::function<void(const NearbySnapshot&)>;
 explicit NearbyAgent(Event event={});
 ~NearbyAgent();
 NearbyAgent(const NearbyAgent&)=delete;NearbyAgent& operator=(const NearbyAgent&)=delete;
 NearbySnapshot snapshot()const;
 void enable(bool);
 void pause(bool);
 void tailnet(bool);
 void attachPairUi(bool);
 void send(const string& peer,const std::vector<std::filesystem::path>& files);
 void verify(const string& peer);
 void confirm(const string& transcript,bool matches);
 void forget(const string& peer);
};
}
