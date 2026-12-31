#pragma once
// Direct wire framing compatible with Android NearbySocket. A caller supplies exact
// deadline-bounded reads/writes, independent of socket or test transport.
#include "nearby_protocol.hpp"
#include <functional>
namespace obsnearby {
using ReadExact=std::function<Bytes(size_t)>;
using WriteExact=std::function<void(const Bytes&)>;
inline void writeFrame(const J& value,const WriteExact& write){
    J header=value;Bytes payload;
    if(value.has("chunk_payload")){
        require(value.keys({"body","sig","chunk_payload"}));header.o.erase("chunk_payload");
        auto& data=header.at("body").at("data");payload=unbase64(value.at("chunk_payload").str(),MAX_CHUNK,16);
        require(data.at("payload_bytes").integer()==int64_t(payload.size())&&hexn(data.at("payload_sha256").str(),64),"binary frame");
    }
    auto raw=bytes(obs::canonical(header));require(raw.size()>=2&&raw.size()<=MAX_BODY,"frame bound");auto n=uint32_t(raw.size());
    write(Bytes{uint8_t(n>>24),uint8_t(n>>16),uint8_t(n>>8),uint8_t(n)});write(raw);if(!payload.empty())write(payload);
}
inline J readFrame(const ReadExact& read){
    auto b=read(4);require(b.size()==4,"frame prefix");uint32_t n=uint32_t(b[0])<<24|uint32_t(b[1])<<16|uint32_t(b[2])<<8|b[3];require(n>=2&&n<=MAX_BODY,"frame bound");
    auto raw=read(n);require(raw.size()==n,"short frame");auto s=ascii(raw);J j=obs::Parser(s,MAX_BODY).parse();require(obs::canonical(j)==s,"canonical frame");
    require(!j.has("chunk_payload"),"unexpected inline payload");
    if(j.has("body")&&j.at("body").has("data")){
        auto& d=j.at("body").at("data");if(d.has("payload_bytes")){
            auto k=d.at("payload_bytes").integer();require(j.keys({"body","sig"})&&k>=16&&k<=MAX_CHUNK&&hexn(d.at("payload_sha256").str(),64),"binary frame");auto p=read(size_t(k));require(p.size()==size_t(k),"short binary");j.o.emplace("chunk_payload",J::st(base64(p)));
        }
    }return j;
}
inline bool privateIPv4(uint32_t host){return (host&0xff000000u)==0x0a000000u||(host&0xfff00000u)==0xac100000u||(host&0xffff0000u)==0xc0a80000u||(host&0xffff0000u)==0xa9fe0000u;}
inline bool localPeerIPv4(uint32_t own,uint32_t other,uint8_t prefix){if(prefix<1||prefix>30||!privateIPv4(own)||!privateIPv4(other)||own==other)return false;uint32_t mask=0xffffffffu<<(32-prefix),host=other&~mask;return (own&mask)==(other&mask)&&host!=0&&host!=~mask;}
}
