#pragma once
#include "crypto.hpp"
#include "wire.hpp"
#include <functional>
#include <filesystem>
#include <optional>
namespace obsrelay {
constexpr uint64_t DOWNLOAD_MAX=64ULL*1024*1024, DOWNLOAD_RANGE=1024*1024;
struct VerifiedRange{uint64_t offset,length;string sha256;};
inline string assembleVerifiedRanges(Crypto&c,uint64_t total,const std::vector<VerifiedRange>&ranges,
 const std::function<Bytes(const VerifiedRange&)>&read,const std::function<void(const Bytes&)>&write){
 require(total>0&&total<=DOWNLOAD_MAX&&ranges.size()>0&&ranges.size()<=64,"download_range_bound");
 uint64_t pos=0;auto sha=c.shaStream();
 for(auto&r:ranges){require(r.offset==pos&&r.length==std::min<uint64_t>(DOWNLOAD_RANGE,total-pos)&&r.length>0,"download_noncontiguous");
 auto b=read(r);try{require(b.size()==r.length&&hex(c.sha256(b))==r.sha256,"download_range_integrity");sha->update(b);write(b);}catch(...){c.wipe(b);throw;}c.wipe(b);pos+=r.length;}
 require(pos==total,"download_incomplete");return hex(sha->finish());
}
#ifdef _WIN32
struct DownloadFolder{string identity;};
DownloadFolder verifyDownloadFolder(const std::filesystem::path&,const string&filename);
void stageDownloadRange(Crypto&,const std::filesystem::path&root,const string&owner,const string&device,const string&download,const VerifiedRange&,const Bytes&);
Bytes loadDownloadRange(Crypto&,const std::filesystem::path&root,const string&owner,const string&device,const string&download,const VerifiedRange&);
void discardDownloadRanges(Crypto&,const std::filesystem::path&root,const string&owner,const string&device,const string&download,const std::vector<VerifiedRange>&,std::optional<uint64_t> discardUnjournaledOffset={});
struct DownloadSaved{string assembled,readback;uint64_t bytes;};
DownloadSaved finalizeDownloadRanges(Crypto&,const std::filesystem::path&root,const string&owner,const string&device,const string&download,const std::filesystem::path&folder,const string&folderIdentity,const string&filename,uint64_t total,const std::vector<VerifiedRange>&,const std::function<bool()>&stillAuthorized);
#endif
}
