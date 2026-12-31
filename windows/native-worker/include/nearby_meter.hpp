#pragma once
#include "nearby_protocol.hpp"
#include <deque>
#include <mutex>
#include <optional>
namespace obsnearby {
// Monotonic, transfer-specific rolling rate; unique successful outbound chunk
// writes only. A signed ACK marks delivery, never local socket writes alone.
struct MeterView {uint64_t bytes=0,total=0,rate=0;std::optional<uint64_t> eta;bool receipt=false;};
class RateMeter {
 struct Pt {int64_t ms;uint64_t bytes;};std::deque<Pt> points;uint64_t value=0;
public:
 void update(uint64_t network,int64_t now){if(network<value||(!points.empty()&&now<points.back().ms)){points.clear();}value=network;if(points.empty()||points.back().bytes!=network)points.push_back({now,network});while(points.size()>2&&points[1].ms<now-4000)points.pop_front();while(points.size()>128)points.pop_front();}
 uint64_t rate(int64_t now)const{if(points.size()<2||now<points.back().ms||now-points.back().ms>3000)return 0;auto& first=points.front();auto& last=points.back();auto dt=last.ms-first.ms;if(dt<200||last.bytes<=first.bytes)return 0;return (last.bytes-first.bytes)*1000/uint64_t(dt);}
};
class OutboundMeter {
 struct FileState {std::set<size_t> seen;uint64_t bytes=0;RateMeter rate;bool receipt=false;};mutable std::mutex lock;std::map<string,FileState> files;
public:
 void sent(const J& q,const J& response,int64_t now){try{auto op=q.at("body").at("op").str();auto d=response.at("body").at("data");if(op!="read"&&op!="ack")return;auto id=d.at("id").str();require(uuid(id));std::lock_guard<std::mutex> g(lock);if(!files.count(id)&&files.size()>=256)return;auto& f=files[id];if(op=="ack"){f.receipt=d.at("accepted").boolean();return;}auto n=d.at("index").integer();auto size=d.at("payload_bytes").integer();require(n>=0&&n<MAX_CHUNKS&&size>=16&&size<=MAX_CHUNK);if(f.seen.empty())f.rate.update(0,now);if(f.seen.insert(size_t(n)).second){f.bytes+=uint64_t(size-16);f.rate.update(f.bytes,now);}}catch(...){} }
 MeterView view(const string& id,uint64_t total,int64_t now,bool durable)const{std::lock_guard<std::mutex> g(lock);MeterView m;m.total=total;auto i=files.find(id);if(i!=files.end()){m.bytes=std::min(i->second.bytes,total);m.rate=i->second.rate.rate(now);}m.receipt=durable;if(durable){m.bytes=total;m.rate=0;}if(m.rate&&m.bytes<total)m.eta=(total-m.bytes+m.rate-1)/m.rate;return m;}
};
}
