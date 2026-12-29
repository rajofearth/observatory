#pragma once
#include "client.hpp"
#include <filesystem>
namespace obsrelay {
inline constexpr const char* MEDIA_MIME="application/vnd.observatory.media-v1+json";
inline constexpr size_t MEDIA_REQUEST_MAX=16384,MEDIA_CONTROL_MAX=2*1024*1024,MEDIA_RESULT_MAX=16384;
struct ControlResult{RelaySnapshot snapshot;J safe_result;};
using AuthorizeControl=std::function<bool(const J&,int64_t)>;
// Callback must independently validate full inner schema/scope/correlation, update idempotent engine state,
// and durably persist state before returning. Safe result must contain no raw payload or private paths.
using ApplyControl=std::function<J(const Manifest&,const Meta&,const Bytes&)>;
struct ControlStore{
 virtual ~ControlStore()=default;
 virtual std::unique_ptr<QueueSource> findOutbound(const string& innerId,const string& bodyHash)=0;
 virtual std::unique_ptr<QueueSource> stageOutbound(const string& innerId,const string& bodyHash,Sealed&&)=0;
 // Return null or exact prior private {ack,result}, after manifest and metadata binding checks.
 virtual J previous(const Manifest&,const Meta&)=0;
 virtual void record(const Manifest&,const Meta&,const J& ack,const J& safeResult)=0;
};
Meta controlMetadata(Crypto&,const Device&,const Manifest&);
J verifyMediaEnvelope(Crypto&,const Registry&,const Device&,const Manifest*,const Meta*,const Bytes&,bool outgoing,int64_t now);
class ControlTransport{
 Crypto& c_;Transport& tr_;Device local_;Registry registry_;ControlStore& store_;
public:
 ControlTransport(Crypto&,Transport&,Device,Registry,ControlStore&);
 RelaySnapshot sealAndSend(const J& signedEnvelope,const string& to,const string& safeName,const string& idempotencyKey,AuthorizeControl beforeUpload);
 ControlResult consume(const string& transferId,ApplyControl validateAndApply);
 InboxPage list(const string&after=""); // safe metadata filter; does not consume or ACK
};
std::unique_ptr<ControlStore> windowsControlStore(Crypto&,const Registry&,const Device&,const std::filesystem::path& privateRoot);
}
