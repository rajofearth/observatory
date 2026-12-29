#include "wire.hpp"
#include <fstream>
#include <iostream>
#include <functional>
#include <sstream>
using namespace obsrelay;
static J readJson(const char* path){std::ifstream f(path,std::ios::binary);require(bool(f));string s((std::istreambuf_iterator<char>(f)),{});return obs::Parser(s,1024*1024).parse();}
static Device fixture(Crypto&c,const J&j){return {j.at("id").str(),c.importFixture(Purpose::signing,unbase64(j.at("sign_private_pkcs8_b64").str(),512),unbase64(j.at("sign_spki").str(),91,91)),c.importFixture(Purpose::encryption,unbase64(j.at("enc_private_pkcs8_b64").str(),512),unbase64(j.at("enc_spki").str(),91,91))};}
int main(int argc,char** argv){
 bool jsonMode=argc==3&&string(argv[1])=="--relay-fixture";std::ostringstream suppressed;auto* console=std::cout.rdbuf();if(jsonMode)std::cout.rdbuf(suppressed.rdbuf());
 try{
 require(argc==2||jsonMode);auto v=readJson(argv[jsonMode?2:1]);require(v.at("warning").str().find("SYNTHETIC TEST KEYS ONLY")==0);auto c=platformCrypto();auto& owner=v.at("owner_pinned");OwnerPin pin{owner.at("id").str(),unbase64(owner.at("spki").str(),91,91)};auto now=v.at("manifest").at("created_ms").integer();
 auto sender=fixture(*c,v.at("sender")),receiver=fixture(*c,v.at("receiver"));
 auto registry=validateRegistry(*c,v.at("registry"),pin,now);require(registry.peers.size()==2);require(hex(c->sha256(pin.spki))==v.at("owner_fingerprint").str());
 auto manifest=parseManifest(*c,v.at("manifest"),v.at("manifest_sig").str());require(base64(bytes(obs::canonical(manifest.doc)))==v.at("manifest_canonical_utf8_b64").str());require(manifest.sha256==v.at("manifest_sha256").str());
 verifyManifest(*c,manifest,registry,sender,true,now);verifyManifest(*c,manifest,registry,receiver,false,now);
 std::vector<Bytes> chunks;for(auto&x:v.at("ciphertext_b64").a)chunks.push_back(unbase64(x.str(),MAX_CHUNK));
 auto opened=open(*c,receiver,registry.active(sender.id),manifest,chunks);require(base64(opened.plaintext)==v.at("expected_plaintext_b64").str());require(hex(c->sha256(opened.plaintext))==v.at("expected_plaintext_sha256").str());
 require(validReceipt(*c,manifest,registry.active(receiver.id),v.at("receipt"),v.at("receipt_sig").str(),now));
 std::cout<<"PASS exact Node registry, canonical manifest, ECDH/HKDF/AES-GCM and receipt vector\n";
 auto req=v.at("request");auto& h=req.at("headers");auto reqBody=unbase64(req.at("body_b64").str(),MAX_BODY);auto message=bytes("OBS1\nPOST\n/api/relay\n"+h.at("x-obs-time").str()+"\n"+h.at("x-obs-nonce").str()+"\n"+hex(c->sha256(reqBody)));
 require(c->verify(registry.active(sender.id).sign_spki,message,unbase64(h.at("x-obs-signature").str(),128)));
 auto made=makeRequest(*c,sender,obs::Parser(ascii(reqBody)).parse(),std::stoll(h.at("x-obs-time").str()),h.at("x-obs-nonce").str());require(made.body==ascii(reqBody));require(c->verify(registry.active(sender.id).sign_spki,message,unbase64(made.headers.at("x-obs-signature"),128)));
 std::cout<<"PASS fixed Node signed HTTP body, native ECDSA signature verifies\n";
 auto a=seal(*c,sender,registry.active(receiver.id),"file","native Δ.bin","application/octet-stream",bytes("native synthetic content"),now,5);verifyManifest(*c,a.manifest,registry,receiver,false,now);auto b=open(*c,receiver,registry.active(sender.id),a.manifest,a.ciphertext);require(ascii(b.plaintext)=="native synthetic content");
 auto receipt=receiptFor(*c,receiver,a.manifest,now);require(validReceipt(*c,a.manifest,registry.active(receiver.id),receipt.at("receipt"),receipt.at("receipt_sig").str(),now));
 auto empty=seal(*c,sender,registry.active(receiver.id),"file","empty.bin","application/octet-stream",{},now);require(empty.ciphertext.size()==1&&empty.ciphertext[0].size()==16);require(open(*c,receiver,registry.active(sender.id),empty.manifest,empty.ciphertext).plaintext.empty());
 std::cout<<"PASS native seal/open and zero-length authenticated chunk\n";
 auto fails=[](std::function<void()> f){try{f();}catch(...){return;}throw std::runtime_error("expected rejection");};
 auto damaged=a.ciphertext;damaged[0][0]^=1;fails([&]{open(*c,receiver,registry.active(sender.id),a.manifest,damaged);});
 auto altered=a.manifest.doc;altered.o["to"]=J::st(sender.id);fails([&]{parseManifest(*c,altered,a.manifest.signature);});
 auto alteredReceipt=receipt.at("receipt");alteredReceipt.o["manifest_sha256"]=J::st(string(64,'0'));require(!validReceipt(*c,a.manifest,registry.active(receiver.id),alteredReceipt,receipt.at("receipt_sig").str(),now));
 fails([]{obs::Parser("{\"x\":1,\"x\":2}").parse();});fails([]{unbase64("YQ=A",16);});fails([]{unbase64("YR==",16);});fails([]{derToRaw(Bytes{0x30,6,2,1,0,2,1,1});});
 for(auto s:{"../x","a/b","a\\b","CON.txt","file.","file ",".incoming-bad"}){require(!safeName(s));}require(safeName("safe Δ.bin"));
 std::cout<<"PASS hostile JSON/base64/DER/path/manifest/ciphertext/receipt rejection\n";
 auto ok=c->generate(Purpose::signing),eph=c->generate(Purpose::encryption);OwnerPin owner2{newUuid(*c),c->spki(ok)};auto o=J::obj({{"v",J::n(1)},{"owner_id",J::st(owner2.id)},{"owner_spki",J::st(base64(owner2.spki))},{"invite_id",J::st(newUuid(*c))},{"challenge",J::st(base64(c->random(32)))},{"ecdh_spki",J::st(base64(c->spki(eph)))},{"expires_ms",J::n(now+300000)}});auto os=J::obj({{"offer",o},{"offer_sig",J::st(signDoc(*c,ok,"OBS1-PAIR-OFFER",o))}});auto candidate=pairCandidate(*c,os,hex(c->sha256(owner2.spki)),receiver,"test desktop","desktop",now);auto shared=c->ecdh(eph,c->spki(receiver.enc));require(c->hmac256(shared,bytes(domain("OBS1-PAIR-ECDH",candidate.at("candidate"))))==unbase64(candidate.at("ecdh_proof").str(),32,32));c->wipe(shared);require(verifyDoc(*c,c->spki(receiver.sign),"OBS1-PAIR-CANDIDATE",candidate.at("candidate"),candidate.at("candidate_sig").str()));fails([&]{pairCandidate(*c,os,string(64,'0'),receiver,"test desktop","desktop",now);});
 auto end=J::obj({{"v",J::n(1)},{"owner_id",J::st(owner2.id)},{"origin",J::st("https://relay.example.com")},{"path",J::st("/api/v1/relay")},{"issued_ms",J::n(now)},{"expires_ms",J::n(now+3600000)}});auto edoc=J::obj({{"endpoint",end},{"endpoint_sig",J::st(signDoc(*c,ok,"OBS1-ENDPOINT",end))}});require(verifyEndpoint(*c,edoc,owner2,now).origin=="https://relay.example.com");fails([&]{verifyEndpoint(*c,edoc,owner2,now+3600000);});end.o["origin"]=J::st("https://127.0.0.1");edoc=J::obj({{"endpoint",end},{"endpoint_sig",J::st(signDoc(*c,ok,"OBS1-ENDPOINT",end))}});fails([&]{verifyEndpoint(*c,edoc,owner2,now);});
 std::cout<<"PASS fresh pairing proof, pinned owner, signed endpoint and expiry\n";
 #ifdef _WIN32
 auto prot=c->protect(bytes("test synthetic"),bytes("ctx"));require(c->unprotect(prot,bytes("ctx"))==bytes("test synthetic"));fails([&]{c->unprotect(prot,bytes("wrong"));});std::cout<<"PASS current-user DPAPI fixture\n";
 #endif
 std::cout<<"ALL NATIVE WIRE TESTS PASSED\n";if(jsonMode){std::cout.rdbuf(console);std::cout<<"{\"scope\":\"synthetic_offline_only\",\"state\":\"ready\",\"byte_count\":"<<opened.plaintext.size()<<",\"verified_sha256\":\""<<hex(c->sha256(opened.plaintext))<<"\",\"receipt_verified\":true,\"error_kind\":\"\"}\n";}return 0;
 }catch(const std::exception&e){if(jsonMode){std::cout.rdbuf(console);std::cout<<"{\"scope\":\"synthetic_offline_only\",\"state\":\"error\",\"byte_count\":0,\"verified_sha256\":\"\",\"receipt_verified\":false,\"error_kind\":\"wire_fixture_failed\"}\n";}else std::cerr<<e.what()<<"\n";return 1;}
}
