#pragma once
#include "nearby_controller.hpp"
#include <functional>
#include <memory>
namespace obswinui {
// View owns only selected paths and a thread-safe read model. The verified
// sibling owns DPAPI, discovery, sockets, trust and receipts across windows.
class PersistentNearbySession {
 struct Shared;
 std::shared_ptr<Shared> state;
public:
 using Event=std::function<void()>;
 explicit PersistentNearbySession(Event);
 ~PersistentNearbySession();
 PersistentNearbySession(const PersistentNearbySession&)=delete;
 PersistentNearbySession& operator=(const PersistentNearbySession&)=delete;
 std::shared_ptr<const NearbySnapshot> latest()const;
 NearbySnapshot snapshot()const{return *latest();}
 void attachPairUi(bool);
 void setEnabled(bool);void setPaused(bool);void setTailnet(bool);void pauseSend(std::string id,bool);void stopPreparing();
 void choose(std::vector<std::filesystem::path>);void send(std::string);
 void confirm(std::string,bool);void forget(std::string);void openSavedFolder();
};
}
