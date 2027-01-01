#pragma once
#include "nearby_agent.hpp"
namespace obsnearby {
inline J snapshotJson(const NearbySnapshot& v){
 std::vector<J> peers,out;for(auto&p:v.peers)peers.push_back(J::obj({{"id",J::st(p.id)},{"label",J::st(p.label)},{"route",J::st(p.route)},{"trusted",J::bl(p.trusted)},{"online",J::bl(p.online)}}));
 for(auto&p:v.outgoing)out.push_back(J::obj({{"id",J::st(p.id)},{"name",J::st(p.name)},{"recipient",J::st(p.recipient)},{"size",J::n(p.size)},{"delivered",J::bl(p.delivered)}}));
 auto& t=v.transfer;J transfer=J::obj({{"id",J::st(t.id)},{"peer",J::st(t.peer)},{"file",J::st(t.file)},{"phase",J::st(t.phase)},{"verified",J::n(t.verified)},{"total",J::n(t.total)},{"index",J::n(t.index)},{"count",J::n(t.count)},{"receipt",J::bl(t.receipt)}});
 J pair=v.pendingPair?J::obj({{"transcript",J::st(v.pendingPair->transcript)},{"label",J::st(v.pendingPair->label)},{"sas",J::st(v.pendingPair->sas)},{"outgoing",J::bl(v.pendingPair->outgoing)}}):J{};
 return J::obj({{"enabled",J::bl(v.enabled)},{"paused",J::bl(v.paused)},{"available",J::bl(v.available)},{"tailnet_enabled",J::bl(v.tailnetEnabled)},{"tailnet_available",J::bl(v.tailnetAvailable)},{"status",J::st(v.status)},{"peers",J::arr(peers)},{"outgoing",J::arr(out)},{"pending_pair",pair},{"transfer",transfer}});
}
// Strict local-only facade command decoder, no remote file API or arbitrary operations.
struct NearbyCommand {string op,id,transcript;bool value=false;std::vector<std::filesystem::path> files;};
inline NearbyCommand parseNearbyCommand(const J& request){
 NearbyCommand c;c.op=request.at("op").str();
 if(c.op=="snapshot"){require(request.keys({"op"}));}
 else if(c.op=="enable"||c.op=="pause"||c.op=="pair_ui"||c.op=="tailnet"){require(request.keys({"op","value"}));c.value=request.at("value").boolean();}
 else if(c.op=="verify"||c.op=="forget"){require(request.keys({"op","peer"}));c.id=request.at("peer").str();require(uuid(c.id));}
 else if(c.op=="confirm"){require(request.keys({"op","transcript","matches"}));c.transcript=request.at("transcript").str();require(hexn(c.transcript,64));c.value=request.at("matches").boolean();}
 else if(c.op=="send"){require(request.keys({"op","peer","files"}));c.id=request.at("peer").str();require(uuid(c.id));auto& a=request.at("files");require(a.type==J::Array&&!a.a.empty()&&a.a.size()<=16);for(auto& e:a.a){auto path=e.str();require(path.size()<=32768&&path.find('\0')==string::npos,"Invalid selected path");c.files.push_back(std::filesystem::u8path(path));}}
 else throw std::runtime_error("Unsupported nearby command");
 return c;
}
}
