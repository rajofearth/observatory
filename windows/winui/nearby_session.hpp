#pragma once
#include "nearby_controller.hpp"
#include <algorithm>
#include <chrono>
#include <condition_variable>
#include <deque>
#include <functional>
#include <mutex>
#include <thread>
#include <tuple>
namespace obswinui {
inline bool equivalent(const NearbySnapshot&a,const NearbySnapshot&b){
 if(std::tie(a.enabled,a.available,a.busy,a.paused,a.tailnetEnabled,a.tailnetAvailable,a.hostConnected,a.phase,a.status,a.title,a.detail,a.aggregateLabel,a.activity,a.direction,a.activeId,a.outgoing,a.file,a.fileTotal,a.total,a.totalBytes,a.receiptId,a.peers,a.files)!=
    std::tie(b.enabled,b.available,b.busy,b.paused,b.tailnetEnabled,b.tailnetAvailable,b.hostConnected,b.phase,b.status,b.title,b.detail,b.aggregateLabel,b.activity,b.direction,b.activeId,b.outgoing,b.file,b.fileTotal,b.total,b.totalBytes,b.receiptId,b.peers,b.files)) return false;
 if(a.trusted.size()!=b.trusted.size()||bool(a.prompt)!=bool(b.prompt))return false;
 for(size_t i=0;i<a.trusted.size();++i)if(a.trusted[i].id!=b.trusted[i].id||a.trusted[i].name!=b.trusted[i].name)return false;
 return !a.prompt||(std::tie(a.prompt->token,a.prompt->name,a.prompt->code,a.prompt->incoming)==std::tie(b.prompt->token,b.prompt->name,b.prompt->code,b.prompt->incoming));
}
// One app-session background owner. The UI never opens sockets or reads trust
// stores; it enqueues commands and receives immutable content-deduplicated
// snapshots. The later persistent agent IPC can implement this same surface.
class NearbySession {
 using Command=std::function<void(NearbyController&)>;
 mutable std::mutex lock;std::condition_variable wake;
 std::deque<Command> pending;bool stopping=false;
 std::shared_ptr<const NearbySnapshot> current=std::make_shared<NearbySnapshot>();
 std::thread worker;
 void run(){
  NearbyController backend;
  for(;;){
   std::deque<Command> execute;
   {std::unique_lock<std::mutex> g(lock);wake.wait_for(g,std::chrono::milliseconds(300),[&]{return stopping||!pending.empty();});if(stopping)break;execute.swap(pending);}
   try{
    for(auto& command:execute)command(backend);
    backend.tick();auto state=std::make_shared<NearbySnapshot>(backend.snapshot());
    std::lock_guard<std::mutex> g(lock);if(!equivalent(*current,*state))current=std::move(state);
   }catch(...){
    auto state=std::make_shared<NearbySnapshot>();state->phase=NearbyPhase::Notice;state->status=L"Nearby is unavailable. Try again.";
    std::lock_guard<std::mutex> g(lock);if(!equivalent(*current,*state))current=std::move(state);
   }
  }
 }
 void enqueue(Command command){std::lock_guard<std::mutex> g(lock);if(stopping||pending.size()>=32)return;pending.push_back(std::move(command));wake.notify_one();}
public:
 NearbySession():worker([this]{run();}){}
 ~NearbySession(){{std::lock_guard<std::mutex> g(lock);stopping=true;pending.clear();}wake.notify_all();if(worker.joinable())worker.join();}
 std::shared_ptr<const NearbySnapshot> latest()const{std::lock_guard<std::mutex> g(lock);return current;}
 NearbySnapshot snapshot()const{return *latest();}
 void setEnabled(bool b){enqueue([b](auto& c){c.setEnabled(b);});}
 void choose(std::vector<std::filesystem::path> files){enqueue([files=std::move(files)](auto& c){c.choose(files);});}
 void send(std::string id){enqueue([id=std::move(id)](auto&c){c.send(id);});}
 void setPaused(bool p){enqueue([p](auto&c){c.setPaused(p);});}
 void pauseTransfer(){enqueue([](auto&c){c.pauseTransfer();});}
 void confirm(std::string id,bool yes){enqueue([id=std::move(id),yes](auto&c){c.confirm(id,yes);});}
 void forget(std::string id){enqueue([id=std::move(id)](auto&c){c.forget(id);});}
 void openSavedFolder(){enqueue([](auto&c){c.openSavedFolder();});}
};
}
