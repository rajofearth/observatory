#pragma once
#include <map>
#include <string>
#include <cstdint>
namespace obsnearby {
// Generation tracks the first PTR observation per listener, not callback order.
class EndpointGeneration {
 uint64_t next=0;std::map<std::wstring,uint64_t> generations;std::map<std::string,uint64_t> newest;
public:
 uint64_t observe(const std::wstring& name){auto it=generations.find(name);if(it!=generations.end())return it->second;if(generations.size()>=128){auto oldest=generations.begin();for(auto i=generations.begin();i!=generations.end();++i)if(i->second<oldest->second)oldest=i;generations.erase(oldest);}return generations.emplace(name,++next).first->second;}
 bool accept(const std::string& id,uint64_t generation){auto i=newest.find(id);if(i!=newest.end()&&generation<i->second)return false;if(i==newest.end()&&newest.size()>=32){auto oldest=newest.begin();for(auto k=newest.begin();k!=newest.end();++k)if(k->second<oldest->second)oldest=k;newest.erase(oldest);}newest[id]=generation;return true;}
};
class EndpointRetries {
 unsigned attempts=0;
public:
 static constexpr unsigned limit=3;
 unsigned nextDelay(){if(attempts>=limit)return 0;return 1u<<attempts++;}
 void reset(){attempts=0;}
};
}
