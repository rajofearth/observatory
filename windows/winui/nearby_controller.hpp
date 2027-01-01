#pragma once
#include <cstdint>
#include <filesystem>
#include <memory>
#include <optional>
#include <string>
#include <vector>
namespace obswinui {
enum class NearbyPhase { Idle, Working, Transfer, Waiting, Receipt, Notice };
struct NearbyPeer {std::string id;std::wstring name;bool trusted=false,online=false;std::wstring route;bool operator==(const NearbyPeer& o)const{return id==o.id&&name==o.name&&trusted==o.trusted&&online==o.online&&route==o.route;}};
struct NearbyTrusted {std::string id;std::wstring name;};
struct NearbyPrompt {std::string token;std::wstring name,code;bool incoming=false;};
struct NearbyOutgoing {
 std::string id;std::wstring name,recipient;uint64_t size=0,sent=0,rate=0;bool paused=false,delivered=false;std::optional<uint64_t> eta;
 bool operator==(const NearbyOutgoing&o)const{return id==o.id&&name==o.name&&recipient==o.recipient&&size==o.size&&sent==o.sent&&rate==o.rate&&paused==o.paused&&delivered==o.delivered&&eta==o.eta;}
};
struct NearbySnapshot {
 bool enabled=false,available=false,busy=false,paused=false,tailnetEnabled=false,tailnetAvailable=false;
 NearbyPhase phase=NearbyPhase::Idle;
 std::wstring status,title,detail,aggregateLabel;std::string activity,direction,activeId;bool hostConnected=false;
 uint64_t file=0,fileTotal=0,total=0,totalBytes=0,receiptId=0;
 std::vector<NearbyPeer> peers;std::vector<std::wstring> files;
 std::vector<NearbyTrusted> trusted;std::vector<NearbyOutgoing> outgoing;std::optional<NearbyPrompt> prompt;
};
class NearbyController {
 struct Impl;std::unique_ptr<Impl> impl;
public:
 NearbyController();~NearbyController();
 NearbyController(const NearbyController&)=delete;NearbyController& operator=(const NearbyController&)=delete;
 void setEnabled(bool);void tick();
 void choose(std::vector<std::filesystem::path>);
 void send(const std::string& peerId);
 void setPaused(bool);void pauseTransfer();void confirm(const std::string& token,bool);
 void forget(const std::string& id);void openSavedFolder();
 NearbySnapshot snapshot();
};
}
