#define WIN32_LEAN_AND_MEAN
#include <windows.h>
#include <shlobj.h>
#include <io.h>
#include <fcntl.h>
#include <filesystem>
#include <iostream>
#include <chrono>
#include <set>
#include "worker_protocol.hpp"
#include "local_win.hpp"
namespace obsrelay {
namespace fs=std::filesystem;
namespace{
struct Handle{HANDLE h=INVALID_HANDLE_VALUE;~Handle(){if(h!=INVALID_HANDLE_VALUE)CloseHandle(h);}Handle()=default;Handle(const Handle&)=delete;};
struct Secret{Crypto&c;Bytes b;~Secret(){c.wipe(b);}};
void win(bool x,const char*why="local_worker_failure"){require(x,why);}
bool missing(const fs::path&p){DWORD a=GetFileAttributesW(p.c_str());if(a!=INVALID_FILE_ATTRIBUTES)return false;auto e=GetLastError();win(e==ERROR_FILE_NOT_FOUND||e==ERROR_PATH_NOT_FOUND);return true;}
void realDir(const fs::path&p){win(safeWindowsPath(p.u8string(),true),"unsafe_local_storage");auto cur=p.root_path();for(const auto part:p.relative_path()){cur/=part;auto a=GetFileAttributesW(cur.c_str());win(a!=INVALID_FILE_ATTRIBUTES&&(a&FILE_ATTRIBUTE_DIRECTORY)&&!(a&FILE_ATTRIBUTE_REPARSE_POINT),"unsafe_local_storage");}}
void ensureDir(const fs::path&p){realDir(p.parent_path());if(missing(p)){if(!CreateDirectoryW(p.c_str(),nullptr)&&GetLastError()!=ERROR_ALREADY_EXISTS)win(false);}realDir(p);}
void checkRegular(Handle&f){BY_HANDLE_FILE_INFORMATION i{};win(GetFileInformationByHandle(f.h,&i)&&!(i.dwFileAttributes&(FILE_ATTRIBUTE_REPARSE_POINT|FILE_ATTRIBUTE_DIRECTORY))&&GetFileType(f.h)==FILE_TYPE_DISK,"unsafe_local_storage");}
Bytes readFile(const fs::path&p,size_t max){realDir(p.parent_path());Handle f;f.h=CreateFileW(p.c_str(),GENERIC_READ,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr);win(f.h!=INVALID_HANDLE_VALUE);checkRegular(f);LARGE_INTEGER n{};win(GetFileSizeEx(f.h,&n)&&n.QuadPart>=0&&(uint64_t)n.QuadPart<=max,"keyring_size");Bytes b((size_t)n.QuadPart);size_t at=0;while(at<b.size()){DWORD z=0;win(ReadFile(f.h,b.data()+at,(DWORD)(b.size()-at),&z,nullptr)&&z>0);at+=z;}return b;}
void writeExclusive(const fs::path&p,const Bytes&b){realDir(p.parent_path());Handle f;f.h=CreateFileW(p.c_str(),GENERIC_WRITE,0,nullptr,CREATE_NEW,FILE_FLAG_OPEN_REPARSE_POINT|FILE_FLAG_WRITE_THROUGH,nullptr);win(f.h!=INVALID_HANDLE_VALUE);size_t at=0;while(at<b.size()){DWORD z=0;win(WriteFile(f.h,b.data()+at,(DWORD)(b.size()-at),&z,nullptr)&&z>0);at+=z;}win(FlushFileBuffers(f.h));}
Bytes entropy(){return bytes("ObservatoryRelay-v1/native-worker-keyring");}
J readProtected(Crypto&c,const fs::path&p){auto enc=readFile(p,1024*1024);Secret plain{c,c.unprotect(enc,entropy())};win(plain.b.size()<=WORKER_REQUEST_MAX,"keyring_size");return obs::Parser(ascii(plain.b),WORKER_REQUEST_MAX,12000).parse();}
void saveProtected(Crypto&c,const fs::path&p,const J&doc){Secret plain{c,bytes(obs::canonical(doc))};win(plain.b.size()<=WORKER_REQUEST_MAX,"keyring_size");auto encrypted=c.protect(plain.b,entropy());auto tmp=p.parent_path()/fs::u8path(".keyring-"+newUuid(c)+".tmp");writeExclusive(tmp,encrypted);win(MoveFileExW(tmp.c_str(),p.c_str(),MOVEFILE_REPLACE_EXISTING|MOVEFILE_WRITE_THROUGH),"keyring_atomic_write");}
fs::path storageRoot(){PWSTR raw=nullptr;auto hr=SHGetKnownFolderPath(FOLDERID_LocalAppData,0,nullptr,&raw);win(SUCCEEDED(hr)&&raw,"local_storage_unavailable");fs::path root(raw);CoTaskMemFree(raw);realDir(root);return root/L"Observatory"/L"RelayV1";}
struct WorkerLock{Handle f;explicit WorkerLock(const fs::path&p){realDir(p);f.h=CreateFileW((p/L"worker.lock").c_str(),GENERIC_READ|GENERIC_WRITE,0,nullptr,OPEN_ALWAYS,FILE_FLAG_OPEN_REPARSE_POINT,nullptr);win(f.h!=INVALID_HANDLE_VALUE,"worker_busy");checkRegular(f);}};
string keyName(const string&id,const string&suffix){win(uuid(id),"keyring_invalid");return "ObservatoryRelay-"+id+"-"+suffix;}
OwnerPin pinFrom(Crypto&c,const J&d){auto owner=d.at("owner_id").str(),fp=d.at("owner_fingerprint").str();auto spki=unbase64(d.at("owner_spki").str(),91,91);spkiPoint(spki);win(uuid(owner)&&hex(c.sha256(spki))==fp,"keyring_invalid");return {owner,std::move(spki)};}
struct Identity{J doc;OwnerPin pin;Device device;string state;};
Identity loadIdentity(Crypto&c,const fs::path&p){auto d=readProtected(c,p);win(d.at("v").integer()==1,"keyring_invalid");auto state=d.at("state").str();if(state=="pending")win(d.keys({"v","state","device_id","owner_id","owner_spki","owner_fingerprint","label","offer","candidate","created_ms","expires_ms"}),"keyring_invalid");else win(state=="paired"&&d.keys({"v","state","device_id","owner_id","owner_spki","owner_fingerprint","label","endpoint"}),"keyring_invalid");
 auto pin=pinFrom(c,d);auto id=d.at("device_id").str();win(uuid(id)&&id!=pin.id,"keyring_invalid");Device dev{id,c.open(Purpose::signing,keyName(id,"sign")),c.open(Purpose::encryption,keyName(id,"enc"))};
 if(state=="pending"){auto&cand=d.at("candidate");win(cand.keys({"candidate","candidate_sig","ecdh_proof"}),"keyring_invalid");auto&body=cand.at("candidate");auto&local=body.at("device");win(local.at("id").str()==id&&local.at("sign_spki").str()==base64(c.spki(dev.sign))&&local.at("enc_spki").str()==base64(c.spki(dev.enc))&&verifyDoc(c,c.spki(dev.sign),"OBS1-PAIR-CANDIDATE",body,cand.at("candidate_sig").str()),"keyring_invalid");}
 return {std::move(d),std::move(pin),std::move(dev),state};}
void verifyOffer(Crypto&c,const J&doc,const string&fp,int64_t now){win(doc.keys({"offer","offer_sig"}),"offer_invalid");const auto&o=doc.at("offer");win(o.keys({"v","owner_id","owner_spki","invite_id","challenge","ecdh_spki","expires_ms"})&&o.at("v").integer()==1&&uuid(o.at("owner_id").str())&&uuid(o.at("invite_id").str()),"offer_invalid");auto owner=unbase64(o.at("owner_spki").str(),91,91);spkiPoint(owner);spkiPoint(unbase64(o.at("ecdh_spki").str(),91,91));unbase64(o.at("challenge").str(),32,32);win(hex(c.sha256(owner))==fp,"owner_fingerprint_mismatch");auto expiry=o.at("expires_ms").integer();win(expiry>=now&&expiry<=now+2*SKEW,"offer_expired");win(verifyDoc(c,owner,"OBS1-PAIR-OFFER",o,doc.at("offer_sig").str()),"offer_signature");}
J pendingResponse(Crypto&c,const J&d){auto&cand=d.at("candidate");return J::obj({{"ok",J::bl(true)},{"state",J::st("pending")},{"device_id",d.at("device_id")},{"owner_fingerprint",d.at("owner_fingerprint")},{"candidate",cand},{"candidate_fingerprint",J::st(hex(c.sha256(bytes(obs::canonical(cand.at("candidate"))))))},{"expires_ms",d.at("expires_ms")}});}
struct BudgetTransport final:Transport{std::unique_ptr<Transport> inner;size_t requests=0;std::chrono::steady_clock::time_point deadline=std::chrono::steady_clock::now()+std::chrono::minutes(10);explicit BudgetTransport(std::unique_ptr<Transport>t):inner(std::move(t)){}Response post(const Request&r)override{if(++requests>150||std::chrono::steady_clock::now()>=deadline)return {0,J{}};return inner->post(r);}};
class Worker{
 std::unique_ptr<Crypto> crypto_=platformCrypto();Crypto&c=*crypto_;fs::path root=storageRoot(),keyring=root/L"identity.dpapi",registry=root/L"registry.dpapi",queue=root/L"queue",receipts=root/L"receipts";
 bool hasIdentity(){return !missing(keyring);}
 void initialize(){ensureDir(root.parent_path());ensureDir(root);ensureDir(queue);ensureDir(receipts);}
 J unpaired(){return J::obj({{"ok",J::bl(true)},{"state",J::st("unpaired")},{"peers",J::arr({})},{"network_verified",J::bl(false)}});}
 Registry loadReg(const Identity&i){auto r=loadProtectedRegistry(c,i.pin,registry,nowMs());auto it=r.peers.find(i.device.id);win(it!=r.peers.end()&&it->second.sign_spki==c.spki(i.device.sign)&&it->second.enc_spki==c.spki(i.device.enc),"registry_local_key_mismatch");return r;}
 J status(){if(!hasIdentity())return unpaired();auto i=loadIdentity(c,keyring);if(i.state=="pending"){auto p=pendingResponse(c,i.doc);p.o["expired"]=J::bl(nowMs()>i.doc.at("expires_ms").integer());p.o["network_verified"]=J::bl(false);p.o["peers"]=J::arr({});return p;}
  auto r=loadReg(i);std::vector<J> peers;for(auto&[id,p]:r.peers){if(id==i.device.id)continue;std::vector<J> scopes;for(auto&x:p.scopes)scopes.push_back(J::st(x));peers.push_back(J::obj({{"id",J::st(id)},{"label",J::st(p.label)},{"kind",J::st(p.kind)},{"scopes",J::arr(scopes)},{"revoked",J::bl(p.revoked_ms!=0)}}));}
  bool valid=false;int64_t expires=0;try{auto e=verifyEndpoint(c,i.doc.at("endpoint"),i.pin,nowMs());valid=true;expires=e.expires_ms;}catch(...){try{expires=i.doc.at("endpoint").at("endpoint").at("expires_ms").integer();}catch(...){}}
  return J::obj({{"ok",J::bl(true)},{"state",J::st(r.peers.at(i.device.id).revoked_ms?"revoked":"ready")},{"device_id",J::st(i.device.id)},{"owner_fingerprint",i.doc.at("owner_fingerprint")},{"registry_version",J::n(r.version)},{"endpoint_valid",J::bl(valid)},{"endpoint_expires_ms",J::n(expires)},{"peers",J::arr(peers)},{"network_verified",J::bl(false)}});
 }
 struct Net{BudgetTransport transport;Client client;Net(Crypto&c,const Identity&i,Registry r):transport(winHttpTransport(c,i.pin,i.doc.at("endpoint"),nowMs())),client(c,transport,i.device,std::move(r)){}};
 std::unique_ptr<Net> network(const Identity&i,Registry r){auto net=std::make_unique<Net>(c,i,std::move(r));net->client.refresh();storeProtectedRegistry(c,net->client.registry(),registry,nowMs());return net;}
 J enrollStart(const J&d){verifyOffer(c,d.at("offer"),d.at("owner_fingerprint").str(),nowMs());if(hasIdentity()){auto i=loadIdentity(c,keyring);win(i.state=="pending","already_enrolled");win(i.doc.at("expires_ms").integer()>=nowMs(),"pending_expired");win(obs::canonical(i.doc.at("offer"))==obs::canonical(d.at("offer"))&&i.doc.at("owner_fingerprint").str()==d.at("owner_fingerprint").str(),"pending_enrollment_exists");return pendingResponse(c,i.doc);}
  auto id=newUuid(c);Device dev{id,c.generate(Purpose::signing,keyName(id,"sign")),c.generate(Purpose::encryption,keyName(id,"enc"))};auto candidate=pairCandidate(c,d.at("offer"),d.at("owner_fingerprint").str(),dev,d.at("label").str(),"desktop",nowMs());auto&o=d.at("offer").at("offer");
  auto doc=J::obj({{"v",J::n(1)},{"state",J::st("pending")},{"device_id",J::st(id)},{"owner_id",o.at("owner_id")},{"owner_spki",o.at("owner_spki")},{"owner_fingerprint",d.at("owner_fingerprint")},{"label",d.at("label")},{"offer",d.at("offer")},{"candidate",candidate},{"created_ms",J::n(nowMs())},{"expires_ms",o.at("expires_ms")}});saveProtected(c,keyring,doc);return pendingResponse(c,doc);}
 J enrollComplete(const J&d){auto i=loadIdentity(c,keyring);win(i.state=="pending","already_enrolled");auto now=nowMs();auto next=validateRegistry(c,d.at("registry"),i.pin,now);auto&me=next.active(i.device.id);win(me.kind=="desktop"&&me.sign_spki==c.spki(i.device.sign)&&me.enc_spki==c.spki(i.device.enc)&&me.paired_ms>=i.doc.at("created_ms").integer()-SKEW&&me.paired_ms<=i.doc.at("expires_ms").integer()+SKEW,"owner_approval_mismatch");verifyEndpoint(c,d.at("endpoint"),i.pin,now);storeProtectedRegistry(c,next,registry,now);
  auto doc=J::obj({{"v",J::n(1)},{"state",J::st("paired")},{"device_id",i.doc.at("device_id")},{"owner_id",i.doc.at("owner_id")},{"owner_spki",i.doc.at("owner_spki")},{"owner_fingerprint",i.doc.at("owner_fingerprint")},{"label",i.doc.at("label")},{"endpoint",d.at("endpoint")}});saveProtected(c,keyring,doc);return status();}
 J cancelEnrollment(){auto i=loadIdentity(c,keyring);win(i.state=="pending","already_enrolled");win(missing(registry),"pending_registry_exists");auto abandoned=root/fs::u8path("abandoned-"+i.device.id+".dpapi");win(MoveFileExW(keyring.c_str(),abandoned.c_str(),MOVEFILE_WRITE_THROUGH),"keyring_atomic_write");return unpaired();}
 J sendOrQueue(const WorkerRequest&r,const Identity&i,Registry reg){auto&d=r.doc;auto q=stageWindowsQueue(c,reg,i.device,d.at("recipient").str(),d.at("kind").str(),d.at("mime").str(),fs::u8path(d.at("source").str()),queue);auto id=q->manifest().id;auto count=q->manifest().bytes;if(r.op=="queue")return snapshotResponse({State::queued,count,q->manifest().sha256,false,""},id);
  RelaySnapshot result;try{auto net=network(i,reg);q=loadWindowsQueue(c,net->client.registry(),i.device,id,queue);result=net->client.send(*q);}catch(...){result={State::offline_keep_local,count,"",false,"network_or_registry_unavailable"};}
  try{recordQueueSnapshot(c,id,queue,result);}catch(...){}return snapshotResponse(result,id);}
 J resume(const J&d,const Identity&i,Registry reg){auto id=d.at("id").str(); // Resolve exact local queue before initiating network.
  auto local=windowsQueueStatus(c,reg,i.device,id,queue);if(local.at("receipt_verified").boolean())return snapshotResponse({State::delivered,(uint64_t)local.at("byte_count").integer(),local.at("manifest_sha256").str(),true,""},id);
  win(local.at("state").str()!="orphaned_encrypted","queue_manifest");
  RelaySnapshot result;try{auto net=network(i,reg);auto q=loadWindowsQueue(c,net->client.registry(),i.device,id,queue);result=net->client.send(*q);}catch(...){result={State::offline_keep_local,(uint64_t)local.at("byte_count").integer(),"",false,"network_or_registry_unavailable"};}try{recordQueueSnapshot(c,id,queue,result);}catch(...){}return snapshotResponse(result,id);}
 J list(const J&d,const Identity&i,Registry reg){auto net=network(i,reg);auto page=net->client.inboxPage(d.has("after")?d.at("after").str():"");std::vector<J> items;for(auto&m:page.items){Secret key{c,transferKey(c,i.device.enc,m.ephemeral_spki,m.id)};Secret plain{c,c.decrypt(key.b,nonceFor(m.prefix,0xffffffff),aadFor(m.id,0xffffffff),m.meta)};auto meta=parseMeta(plain.b);win(meta.bytes<=MAX_CLOUD_TRANSFER&&m.bytes>=16*m.chunks.size()&&meta.bytes==m.bytes-16*m.chunks.size(),"metadata_size_integrity");auto&sender=net->client.registry().peers.at(m.from);items.push_back(J::obj({{"id",J::st(m.id)},{"from",J::st(m.from)},{"from_label",J::st(sender.label)},{"kind",J::st(m.kind)},{"name",J::st(meta.name)},{"mime",J::st(meta.mime)},{"byte_count",J::n(meta.bytes)},{"manifest_sha256",J::st(m.sha256)}}));}return J::obj({{"ok",J::bl(true)},{"items",J::arr(items)},{"next_cursor",page.next_cursor.empty()?J{}:J::st(page.next_cursor)}});}
public:
 J run(const WorkerRequest&r){auto&d=r.doc;auto op=r.op;if(missing(root)){if(op=="status")return unpaired();if(op=="list_queue")return J::obj({{"ok",J::bl(true)},{"items",J::arr({})}});win(op=="enroll_start","unpaired");verifyOffer(c,d.at("offer"),d.at("owner_fingerprint").str(),nowMs());initialize();}
  WorkerLock guard(root);if(op=="status")return status();if(op=="enroll_start")return enrollStart(d);win(hasIdentity(),"unpaired");if(op=="enroll_complete")return enrollComplete(d);if(op=="enroll_cancel")return cancelEnrollment();auto i=loadIdentity(c,keyring);win(i.state=="paired","pending_enrollment");auto reg=loadReg(i);
  if(op=="update_registry"){auto next=validateRegistry(c,d.at("registry"),i.pin,nowMs());storeProtectedRegistry(c,next,registry,nowMs());return status();}
  if(op=="list_queue")return J::obj({{"ok",J::bl(true)},{"items",J::arr(windowsQueueList(c,reg,i.device,queue))}});
  if(op=="transfer_status"){auto doc=windowsQueueStatus(c,reg,i.device,d.at("id").str(),queue);doc.o["ok"]=J::bl(true);return doc;}
  reg.active(i.device.id);
  if(op=="update_endpoint"){verifyEndpoint(c,d.at("endpoint"),i.pin,nowMs());auto previous=i.doc.at("endpoint").at("endpoint").at("issued_ms").integer(),next=d.at("endpoint").at("endpoint").at("issued_ms").integer();win(next>previous||(next==previous&&obs::canonical(d.at("endpoint"))==obs::canonical(i.doc.at("endpoint"))),"endpoint_rollback");i.doc.o["endpoint"]=d.at("endpoint");saveProtected(c,keyring,i.doc);return status();}
  if(op=="queue"||op=="send")return sendOrQueue(r,i,std::move(reg));
  if(op=="resume")return resume(d,i,std::move(reg));
  if(op=="list")return list(d,i,std::move(reg));
  if(op=="receive"){auto net=network(i,std::move(reg));auto m=net->client.incoming(d.at("id").str());auto destination=windowsDestination(c,fs::u8path(d.at("destination").str()),receipts);return snapshotResponse(net->client.receive(m,*destination),m.id);}
  return workerError("unknown_operation");}
};
string safeError(const std::exception&e){string s=e.what();static const std::set<string> allowed={"request_size","request_schema","unknown_operation","unpaired","pending_enrollment","pending_expired","pending_enrollment_exists","pending_registry_exists","already_enrolled","owner_fingerprint_mismatch","offer_invalid","offer_expired","offer_signature","owner_approval_mismatch","registry_signature","registry_rollback","registry_identity_changed","registry_local_key_mismatch","endpoint_signature","endpoint_rollback","queue_budget","queue_directory_bound","queue_manifest","worker_busy","unsafe_local_storage","local_storage_unavailable","scope_denied","unknown_or_revoked_peer","destination_conflict","staging_integrity","incoming_unavailable","local_key_unavailable"};return allowed.count(s)?s:"local_worker_failure";}
}
}
int main(){
 _setmode(_fileno(stdin),_O_BINARY);_setmode(_fileno(stdout),_O_BINARY);
 using namespace obsrelay;J response;
 try{string input;char buf[4096];for(;;){std::cin.read(buf,sizeof(buf));auto n=std::cin.gcount();if(n>0){require(input.size()+(size_t)n<=WORKER_REQUEST_MAX,"request_size");input.append(buf,(size_t)n);}if(std::cin.eof())break;require(std::cin.good(),"request_schema");}
  WorkerRequest req=parseWorkerRequest(input);Worker worker;response=worker.run(req);
 }catch(const std::exception&e){response=workerError(safeError(e));}catch(...){response=workerError("local_worker_failure");}
 try{auto body=obs::canonical(response);if(body.size()>WORKER_RESPONSE_MAX)body=obs::canonical(workerError("response_bound"));std::cout<<body<<"\n";return std::cout.good()?0:1;}catch(...){std::cout<<"{\"error_kind\":\"local_worker_failure\",\"ok\":false,\"state\":\"error\"}\n";return 0;}
}
