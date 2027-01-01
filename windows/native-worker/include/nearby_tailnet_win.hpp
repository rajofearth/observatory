#pragma once
#include "nearby_lan_win.hpp"
#include <optional>
namespace obsnearby {
struct TailnetStatus {LocalLink link;string dns;std::map<uint32_t,string> admitted;};
inline string tailDns(const J& node){if(!node.has("DNSName"))return "";auto s=node.at("DNSName").str();if(!s.empty()&&s.back()=='.')s.pop_back();return magicDnsName(s)?s:"";}
inline std::pair<uint32_t,string> tailSelf(const J& status){require(status.at("BackendState").str()=="Running");auto& self=status.at("Self");auto& ips=self.at("TailscaleIPs");require(ips.type==J::Array&&ips.a.size()<=16);uint32_t found=0;for(auto& ip:ips.a){uint32_t a=0;try{a=routeAddress(ip.str());}catch(const std::exception&){}if(a){require(!found||found==a,"Ambiguous tailnet self");found=a;}}require(found!=0,"No exact Tailscale self IPv4");return {found,tailDns(self)};}
inline std::optional<string> tailPeer(const J& status,uint32_t exact){if(!status.has("Peer"))return {};auto& peers=status.at("Peer");require(peers.type==J::Object&&peers.o.size()<=4096);std::optional<string> found;for(auto& row:peers.o){auto& peer=row.second;if(!peer.has("TailscaleIPs"))continue;auto& ips=peer.at("TailscaleIPs");if(ips.type!=J::Array||ips.a.size()>16)continue;for(auto& ip:ips.a)try{if(routeAddress(ip.str())==exact){auto name=tailDns(peer);if(found&&*found!=name)return {};found=name;}}catch(const std::exception&){} }return found;}
std::optional<TailnetStatus> readExistingTailnet(const std::set<uint32_t>& selected);
}
