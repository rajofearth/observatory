#pragma once
#include "crypto.hpp"
#include "json.hpp"
#include <map>
#include <set>
#include <chrono>
namespace obsrelay {
using obs::J;
constexpr size_t MAX_BODY=4300000,MAX_CHUNK=3*1024*1024,MAX_META=16384,MAX_CHUNKS=1024,MAX_CLOUD_CHUNKS=64;
constexpr uint64_t MAX_TRANSFER=1024ULL*1024*1024,MAX_CLOUD_TRANSFER=64ULL*1024*1024;
constexpr int64_t SKEW=300000;
struct OwnerPin{string id;Bytes spki;};
struct Peer{string id,label,kind;Bytes sign_spki,enc_spki;std::set<string> scopes;int64_t paired_ms=0,revoked_ms=0;};
struct Registry{OwnerPin pin;int64_t version=0,issued_ms=0;std::map<string,Peer> peers;J signed_doc;const Peer& active(const string&id,const string&scope="")const;};
struct Device{string id;KeyPtr sign,enc;};
struct Endpoint{string origin,path;int64_t expires_ms=0;};
struct Request{string body;std::map<string,string> headers;};
struct Chunk{size_t index;size_t size;string sha256;};
struct Manifest{J doc;string id,from,to,kind,sha256,signature;int64_t created_ms;Bytes ephemeral_spki,prefix,meta;std::vector<Chunk> chunks;uint64_t bytes=0;};
struct Meta{string name,mime,sha256;uint64_t bytes=0;};
struct Sealed{Manifest manifest;std::vector<Bytes> ciphertext;};
struct Opened{Meta meta;Bytes plaintext;};
int64_t nowMs();void require(bool b,const char* why="invalid_protocol");bool uuid(const string&s);string newUuid(Crypto& c);
string domain(const string& name,const J& doc);string signDoc(Crypto& c,const KeyPtr& k,const string& name,const J& doc);bool verifyDoc(Crypto&c,const Bytes&k,const string&name,const J&doc,const string&signature);
Registry validateRegistry(Crypto& c,const J& doc,const OwnerPin& pin,int64_t now);
void verifyRegistryUpdate(const Registry& prior,const Registry& next);
Endpoint verifyEndpoint(Crypto&c,const J& doc,const OwnerPin& pin,int64_t now);
J pairCandidate(Crypto& c,const J& offerSigned,const string& pinnedFingerprint,const Device& d,const string& label,const string& kind,int64_t now);
Request makeRequest(Crypto& c,const Device& d,const J& doc,int64_t now,const string& nonce="");
Manifest parseManifest(Crypto& c,const J& doc,const string& signature);
void verifyManifest(Crypto& c,const Manifest& m,const Registry& registry,const Device& local,bool sending,int64_t now);
Meta parseMeta(const Bytes& b);
bool safeName(const string&s);
Bytes nonceFor(const Bytes&prefix,uint32_t index);Bytes aadFor(const string&id,uint32_t index);
Bytes transferKey(Crypto&c,const KeyPtr&k,const Bytes&remote,const string&id);
Sealed seal(Crypto& c,const Device& sender,const Peer& receiver,const string& kind,const string& name,const string& mime,const Bytes& plain,int64_t now,size_t chunk=1024*1024);
Opened open(Crypto& c,const Device& local,const Peer& sender,const Manifest& m,const std::vector<Bytes>& ciphertext);
J receiptFor(Crypto& c,const Device& receiver,const Manifest&m,int64_t now);
bool validReceipt(Crypto&c,const Manifest&m,const Peer&receiver,const J& receipt,const string& sig,int64_t now);
}
