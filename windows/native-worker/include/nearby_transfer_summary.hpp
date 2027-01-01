#pragma once
#include "nearby_agent.hpp"
#include <algorithm>
namespace obsnearby {
inline std::optional<TransferView> outgoingSummary(const std::vector<OutgoingFile>& rows,const std::vector<string>& ids,const string& label){
 if(ids.empty())return {};
 uint64_t total=0,sent=0,verified=0,rate=0;unsigned index=0,currentIndex=0;std::optional<OutgoingFile> current;bool allPaused=true;
 for(auto&id:ids){++index;auto r=std::find_if(rows.begin(),rows.end(),[&](auto& f){return f.id==id;});if(r==rows.end())return {};total+=r->size;sent+=std::min(r->size,r->sent);verified+=r->delivered?r->size:0;rate+=r->rate;if(!r->delivered)allPaused&=r->paused;if(!r->delivered&&(!current||(current->paused&&!r->paused))){current=*r;currentIndex=index;}}
 if(!current)return TransferView{label,"","Delivered",0,0,(unsigned)ids.size(),(unsigned)ids.size(),true,"","send",0,sent,verified,total,0,true,{}};
 string phase=allPaused?"Sending paused":current->sent==current->size?"Awaiting signed receipt":rate?"Sending":"Queued";
 return TransferView{label,current->name,phase,current->delivered?current->size:0,current->size,currentIndex,(unsigned)ids.size(),current->delivered,current->id,"send",current->sent,sent,verified,total,rate,true,rate&&sent<total?std::optional<uint64_t>((total-sent+rate-1)/rate):std::nullopt};
}
}
