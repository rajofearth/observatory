#pragma once
#include <map>
#include <set>
#include <string>
#include <algorithm>
#include <cstdint>
namespace obsnearby {
class Presence {
 struct State {std::string endpoint; int64_t verified=-1,next=0;unsigned failures=0;};
 std::map<std::string,State> peers;
public:
 bool due(const std::string& id,const std::string& endpoint,int64_t now){
  if(peers.size()>=32&&!peers.count(id))return false;
  auto& s=peers[id];if(s.endpoint!=endpoint){s={};s.endpoint=endpoint;s.next=now;}return now>=s.next;
 }
 void success(const std::string& id,const std::string& endpoint,int64_t now){auto i=peers.find(id);if(i!=peers.end()&&i->second.endpoint==endpoint){i->second.verified=now;i->second.next=now+3500;i->second.failures=0;}}
 void failure(const std::string& id,const std::string& endpoint,int64_t now){auto i=peers.find(id);if(i!=peers.end()&&i->second.endpoint==endpoint){auto& s=i->second;s.verified=-1;s.next=now+std::min<int64_t>(30000,1000LL<<std::min(5u,s.failures++));}}
 bool online(const std::string& id,const std::string& endpoint,int64_t now)const{auto i=peers.find(id);return i!=peers.end()&&i->second.endpoint==endpoint&&i->second.verified>=0&&now-i->second.verified<=15000;}
 void retain(const std::set<std::string>& ids){for(auto it=peers.begin();it!=peers.end();)if(!ids.count(it->first))it=peers.erase(it);else ++it;}
 void reset(){peers.clear();}
};
}
