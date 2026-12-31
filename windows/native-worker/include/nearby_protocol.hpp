#pragma once
// Portable native protocol core; no owner-registry access or background listener.
// Android Java NearbyTrust is the wire counterpart. Unknown peers MUST complete
// matching SAS on both screens before persisting a file-only pin.
#include "wire.hpp"
#include <cstdio>
#include <algorithm>
namespace obsnearby {
using namespace obsrelay;
constexpr int64_t WINDOW=120000;
constexpr uint64_t FILE_LIMIT=256ULL*1024*1024;
inline bool hexn(const string& s,size_t n){return s.size()==n&&std::all_of(s.begin(),s.end(),[](char c){return (c>='0'&&c<='9')||(c>='a'&&c<='f');});}
inline J envelope(Crypto&c,const KeyPtr&key,const string&domainName,const J&body){return J::obj({{"body",body},{"sig",J::st(signDoc(c,key,domainName,body))}});}
struct Hello{J signedDoc,body;Peer peer;};
inline J createHello(Crypto&c,const Device&own,const string&label,const string&challenge,int64_t now){require(uuid(own.id)&&safeName(label)&&label.size()<=80&&(challenge.empty()||hexn(challenge,64)),"nearby hello");auto b=J::obj({{"v",J::n(1)},{"id",J::st(own.id)},{"label",J::st(label)},{"sign_spki",J::st(base64(c.spki(own.sign)))},{"enc_spki",J::st(base64(c.spki(own.enc)))},{"nonce",J::st(hex(c.random(32)))},{"challenge",J::st(challenge)},{"time",J::n(now)}});return envelope(c,own.sign,"OBS-NEARBY-HELLO-1",b);}
inline Hello verifyHello(Crypto&c,const J&doc,int64_t now){
    require(doc.keys({"body","sig"}));const auto&b=doc.at("body");require(b.keys({"v","id","label","sign_spki","enc_spki","nonce","challenge","time"}));auto t=b.at("time").integer();auto id=b.at("id").str(),label=b.at("label").str(),nonce=b.at("nonce").str(),challenge=b.at("challenge").str();
    require(b.at("v").integer()==1&&uuid(id)&&safeName(label)&&!label.empty()&&label.size()<=80&&hexn(nonce,64)&&(challenge.empty()||hexn(challenge,64))&&t>=now-WINDOW&&t<=now+WINDOW,"nearby hello shape");
    auto sig=unbase64(b.at("sign_spki").str(),512),enc=unbase64(b.at("enc_spki").str(),512);spkiPoint(sig);spkiPoint(enc);require(sig!=enc&&verifyDoc(c,sig,"OBS-NEARBY-HELLO-1",b,doc.at("sig").str()),"hello signature");
    Peer peer;peer.id=id;peer.label=label;peer.kind="computer";peer.sign_spki=sig;peer.enc_spki=enc;return{doc,b,peer};
}
inline bool same(const Peer&a,const Peer&b){return a.id==b.id&&a.sign_spki==b.sign_spki&&a.enc_spki==b.enc_spki;}
inline string fingerprint(Crypto&c,const Peer&p){return hex(c.sha256(bytes(obs::canonical(J::obj({{"id",J::st(p.id)},{"sign",J::st(base64(p.sign_spki))},{"enc",J::st(base64(p.enc_spki))}})))));}
struct Pair{Device local;Peer remote;string transcript,sas;};
inline Pair session(Crypto&c,const Device&own,const J&a,const J&b,int64_t now){
    Hello first=verifyHello(c,a,now),second=verifyHello(c,b,now);require(first.body.at("challenge").str().empty()&&second.body.at("challenge").str()==first.body.at("nonce").str()&&first.peer.id!=second.peer.id&&first.body.at("nonce").str()!=second.body.at("nonce").str(),"challenge mismatch");
    const Hello& us=first.peer.id==own.id?first:second;const Hello& them=first.peer.id==own.id?second:first;
    require(us.peer.id==own.id&&us.peer.sign_spki==c.spki(own.sign)&&us.peer.enc_spki==c.spki(own.enc),"wrong local identity");
    auto transcript=hex(c.sha256(bytes("OBS-NEARBY-TRANSCRIPT-1\n"+obs::canonical(first.body)+"\n"+obs::canonical(second.body))));auto secret=c.ecdh(own.enc,them.peer.enc_spki);auto tag=c.hmac256(secret,bytes("OBS-NEARBY-SAS-1\n"+transcript));c.wipe(secret);
    require(tag.size()>=3);unsigned n=(unsigned(tag[0])<<16)|(unsigned(tag[1])<<8)|tag[2];char digits[7];std::snprintf(digits,sizeof(digits),"%06u",n%1000000u);c.wipe(tag);
    return {own,them.peer,transcript,digits};
}
inline J confirm(Crypto&c,const Pair&p,bool humanMatches){require(humanMatches,"human comparison required");return envelope(c,p.local.sign,"OBS-NEARBY-CONFIRM-1",J::obj({{"v",J::n(1)},{"from",J::st(p.local.id)},{"to",J::st(p.remote.id)},{"transcript",J::st(p.transcript)}}));}
inline void verifyConfirm(Crypto&c,const Pair&p,const J&s){require(s.keys({"body","sig"}));auto&b=s.at("body");require(b.keys({"v","from","to","transcript"})&&b.at("v").integer()==1&&b.at("from").str()==p.remote.id&&b.at("to").str()==p.local.id&&b.at("transcript").str()==p.transcript&&verifyDoc(c,p.remote.sign_spki,"OBS-NEARBY-CONFIRM-1",b,s.at("sig").str()),"confirmation mismatch");}
inline bool fileOp(const string&op){return op=="list"||op=="read"||op=="ack";}
struct Replay{std::map<string,int64_t> seen;void accept(const string&peer,const string&nonce,int64_t time,int64_t now){for(auto it=seen.begin();it!=seen.end();)if(it->second<now-WINDOW)it=seen.erase(it);else ++it;auto k=peer+":"+nonce;require(seen.size()<4096&&!seen.count(k),"replay");seen.emplace(k,time);}};
inline J request(Crypto&c,const Pair&p,const string&op,const J&data,int64_t now){require(fileOp(op),"file only");return envelope(c,p.local.sign,"OBS-NEARBY-REQUEST-1",J::obj({{"v",J::n(1)},{"op",J::st(op)},{"from",J::st(p.local.id)},{"to",J::st(p.remote.id)},{"time",J::n(now)},{"nonce",J::st(hex(c.random(16)))},{"data",data}}));}
inline J verifyRequest(Crypto&c,const Pair&p,const J&s,Replay&seen,int64_t now){require(s.keys({"body","sig"}));auto&b=s.at("body");require(b.keys({"v","op","from","to","time","nonce","data"}));auto ts=b.at("time").integer();auto nonce=b.at("nonce").str();require(b.at("v").integer()==1&&fileOp(b.at("op").str())&&b.at("from").str()==p.remote.id&&b.at("to").str()==p.local.id&&ts>=now-WINDOW&&ts<=now+WINDOW&&hexn(nonce,32)&&verifyDoc(c,p.remote.sign_spki,"OBS-NEARBY-REQUEST-1",b,s.at("sig").str()),"request unapproved");seen.accept(p.remote.id,nonce,ts,now);return b;}
inline J response(Crypto&c,const Pair&p,const J&requestBody,const J&data){return envelope(c,p.local.sign,"OBS-NEARBY-RESPONSE-1",J::obj({{"v",J::n(1)},{"from",J::st(p.local.id)},{"to",J::st(p.remote.id)},{"request_sha256",J::st(hex(c.sha256(bytes(obs::canonical(requestBody)))))},{"data",data}}));}
inline J verifyResponse(Crypto&c,const Pair&p,const J&request,const J&s){bool binary=s.has("chunk_payload");require(binary?s.keys({"body","sig","chunk_payload"}):s.keys({"body","sig"}));auto&b=s.at("body");require(b.keys({"v","from","to","request_sha256","data"})&&b.at("v").integer()==1&&b.at("from").str()==p.remote.id&&b.at("to").str()==p.local.id&&b.at("request_sha256").str()==hex(c.sha256(bytes(obs::canonical(request.at("body")))))&&verifyDoc(c,p.remote.sign_spki,"OBS-NEARBY-RESPONSE-1",b,s.at("sig").str()),"response mismatch");auto d=b.at("data");if(binary){require(request.at("body").at("op").str()=="read"&&d.keys({"id","index","payload_bytes","payload_sha256"}));auto size=d.at("payload_bytes").integer();require(size>=16&&size<=MAX_CHUNK);auto payload=unbase64(s.at("chunk_payload").str(),MAX_CHUNK,16);require(payload.size()==size&&hex(c.sha256(payload))==d.at("payload_sha256").str(),"binary hash");return J::obj({{"id",d.at("id")},{"index",d.at("index")},{"payload",s.at("chunk_payload")}});}require(!d.has("payload_bytes")&&!d.has("payload_sha256"));return d;}
inline Manifest verifyFile(Crypto&c,const Pair&p,const J&doc,const string&sig,const string&hash){auto m=parseManifest(c,doc,sig);require(m.from==p.remote.id&&m.to==p.local.id&&m.kind=="file"&&m.bytes>=16*m.chunks.size()&&m.bytes-16*m.chunks.size()<=FILE_LIMIT&&m.sha256==hash&&verifyDoc(c,p.remote.sign_spki,"OBS1-MANIFEST",m.doc,m.signature),"nearby file signature");return m;}
}
