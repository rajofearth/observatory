#include "control.hpp"
namespace obsrelay {
namespace{
struct Secret{Crypto&c;Bytes b;~Secret(){c.wipe(b);}};
bool mediaName(const string&n,const string&id){return uuid(id)&&n=="obs-media-"+id+".json";}
void dual(const Registry&r,const string&id){r.active(id,"relay:send");r.active(id,"relay:receive");}
void safeResult(const J&j){require(j.type==J::Object&&obs::canonical(j).size()<=MEDIA_RESULT_MAX,"media_result_bound");}
struct Guarded final:Transport{Transport&inner;const J&doc;AuthorizeControl permit;Guarded(Transport&t,const J&d,AuthorizeControl p):inner(t),doc(d),permit(std::move(p)){}Response post(const Request&r)override{if(!permit||!permit(doc,nowMs()))return {403,J{}};return inner.post(r);}};
struct Dest final:Destination{
 Crypto&c;const Registry&r;const Device&local;ControlStore&store;ApplyControl apply;Bytes body;J result;bool started=false,committed=false;
 Dest(Crypto&cc,const Registry&rr,const Device&d,ControlStore&s,ApplyControl a):c(cc),r(rr),local(d),store(s),apply(std::move(a)){}
 ~Dest(){c.wipe(body);}
 bool privateControl()const override{return true;}
 J existing(const Manifest&m,const Meta&meta)override{require(m.kind=="file"&&meta.mime==MEDIA_MIME&&meta.bytes>0&&meta.bytes<=MEDIA_CONTROL_MAX,"media_control_metadata");auto prev=store.previous(m,meta);if(prev.null())return J{};require(prev.keys({"ack","result"}),"media_receipt_record");safeResult(prev.at("result"));result=prev.at("result");return prev.at("ack");}
 void begin(const Manifest&m,const Meta&meta)override{require(m.kind=="file"&&meta.mime==MEDIA_MIME&&meta.bytes>0&&meta.bytes<=MEDIA_CONTROL_MAX&&meta.name.rfind("obs-media-",0)==0&&meta.name.size()==51,"media_control_metadata");body.reserve(meta.bytes);started=true;}
 void append(const Bytes&b)override{require(started&&body.size()+b.size()<=MEDIA_CONTROL_MAX,"media_control_bound");body.insert(body.end(),b.begin(),b.end());}
 void commit(const Manifest&m,const Meta&meta)override{require(started&&body.size()==meta.bytes&&hex(c.sha256(body))==meta.sha256,"media_control_integrity");(void)verifyMediaEnvelope(c,r,local,&m,&meta,body,false,nowMs());require(bool(apply),"media_apply_required");result=apply(m,meta,body);safeResult(result);committed=true;c.wipe(body);}
 void record(const Manifest&m,const Meta&meta,const J&ack)override{require(committed,"media_not_applied");store.record(m,meta,ack,result);}
 void abort()noexcept override{c.wipe(body);}
};
}
Meta controlMetadata(Crypto&c,const Device&d,const Manifest&m){require(m.to==d.id);Secret key{c,transferKey(c,d.enc,m.ephemeral_spki,m.id)};Secret plain{c,c.decrypt(key.b,nonceFor(m.prefix,0xffffffff),aadFor(m.id,0xffffffff),m.meta)};auto meta=parseMeta(plain.b);require(m.bytes>=16*m.chunks.size()&&meta.bytes==m.bytes-16*m.chunks.size(),"metadata_size_integrity");return meta;}
J verifyMediaEnvelope(Crypto&c,const Registry&r,const Device&local,const Manifest*m,const Meta*meta,const Bytes&body,bool outgoing,int64_t now){
 require(body.size()>0&&body.size()<=(outgoing?MEDIA_REQUEST_MAX:MEDIA_CONTROL_MAX),"media_control_bound");auto text=ascii(body);auto e=obs::Parser(text,MEDIA_CONTROL_MAX,32000).parse();require(obs::canonical(e)==text&&e.keys({"doc","signature"}),"media_control_canonical");auto&d=e.at("doc");require(d.type==J::Object&&d.at("v").integer()==1&&uuid(d.at("id").str())&&uuid(d.at("scope").str()),"media_control_schema");auto from=d.at("from").str(),to=d.at("to").str(),type=d.at("type").str();require(uuid(from)&&uuid(to)&&from!=to&&(outgoing?from==local.id:to==local.id),"media_control_peer");
 dual(r,from);dual(r,to);const auto&sender=r.active(from);const auto&receiver=r.active(to);require((outgoing?sender.kind:receiver.kind)=="desktop"&&(outgoing?receiver.kind:sender.kind)=="phone","media_control_device_kind");
 require(outgoing?type=="request":(type=="grant"||type=="response"||type=="revoke"),"media_control_direction");auto issued=d.at("issued_ms").integer(),expires=d.at("expires_ms").integer();require(issued>0&&issued<=now+30000&&expires>now&&expires>issued&&expires-issued<=(type=="grant"?86400000:300000),"media_control_expired");require(verifyDoc(c,sender.sign_spki,"OBS1-MEDIA",d,e.at("signature").str()),"media_control_signature");
 if(m&&meta){require(m->kind=="file"&&m->from==from&&m->to==to&&meta->mime==MEDIA_MIME&&mediaName(meta->name,d.at("id").str())&&meta->bytes==body.size()&&meta->sha256==hex(c.sha256(body)),"media_manifest_binding");}
 return e;
}
ControlTransport::ControlTransport(Crypto&c,Transport&t,Device d,Registry r,ControlStore&s):c_(c),tr_(t),local_(std::move(d)),registry_(std::move(r)),store_(s){dual(registry_,local_.id);auto&p=registry_.active(local_.id);require(p.kind=="desktop"&&p.sign_spki==c_.spki(local_.sign)&&p.enc_spki==c_.spki(local_.enc),"media_local_identity");}
RelaySnapshot ControlTransport::sealAndSend(const J&envelope,const string&to,const string&name,const string&id,AuthorizeControl permit){
 try{Secret body{c_,bytes(obs::canonical(envelope))};auto checked=verifyMediaEnvelope(c_,registry_,local_,nullptr,nullptr,body.b,true,nowMs());const auto&doc=checked.at("doc");require(doc.at("to").str()==to&&doc.at("id").str()==id&&mediaName(name,id),"media_control_binding");require(permit&&permit(doc,nowMs()),"media_scope_inactive");auto hash=hex(c_.sha256(body.b));auto q=store_.findOutbound(id,hash);if(!q){auto sealed=seal(c_,local_,registry_.active(to,"relay:receive"),"file",name,MEDIA_MIME,body.b,nowMs());q=store_.stageOutbound(id,hash,std::move(sealed));}
 require(q&&q->manifest().to==to&&q->manifest().from==local_.id&&q->manifest().kind=="file"&&q->manifest().bytes<=MEDIA_REQUEST_MAX+16*MAX_CLOUD_CHUNKS,"media_queue_binding");Guarded guard(tr_,doc,std::move(permit));Client client(c_,guard,local_,registry_);return client.send(*q);
 }catch(...){return {State::error,0,"",false,"media_control_or_scope_invalid"};}
}
ControlResult ControlTransport::consume(const string&id,ApplyControl apply){try{Client client(c_,tr_,local_,registry_);auto manifest=client.incoming(id);auto meta=controlMetadata(c_,local_,manifest);require(meta.mime==MEDIA_MIME&&meta.bytes<=MEDIA_CONTROL_MAX,"media_control_metadata");Dest dest(c_,registry_,local_,store_,std::move(apply));auto snap=client.receive(manifest,dest);return {snap,snap.receipt_verified?dest.result:J{}};}catch(...){return {{State::error,0,"",false,"media_control_invalid"},J{}};}}
InboxPage ControlTransport::list(const string&after){Client client(c_,tr_,local_,registry_);auto page=client.inboxPage(after);std::vector<Manifest> selected;for(auto&m:page.items){auto meta=controlMetadata(c_,local_,m);if(m.kind=="file"&&meta.mime==MEDIA_MIME&&meta.bytes<=MEDIA_CONTROL_MAX)selected.push_back(std::move(m));}return {std::move(selected),page.next_cursor};}
}
