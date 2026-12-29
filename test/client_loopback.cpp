#ifndef OBSRELAY_TEST_FIXTURE
#error Synthetic host fixture only
#endif
#include "client.hpp"
#include <curl/curl.h>
#include <filesystem>
#include <fstream>
#include <iostream>
#include <cassert>
#include <fcntl.h>
#include <unistd.h>
#include <sys/stat.h>
using namespace obsrelay;namespace fs=std::filesystem;
static Bytes read(const fs::path&p){std::ifstream f(p,std::ios::binary);require(bool(f));return Bytes(std::istreambuf_iterator<char>(f),{});}
static J readJ(const fs::path&p){auto b=read(p);return obs::Parser(ascii(b),MAX_BODY).parse();}
static void writeNew(const fs::path&p,const Bytes&b){int f=::open(p.c_str(),O_WRONLY|O_CREAT|O_EXCL,0600);require(f>=0);size_t at=0;while(at<b.size()){auto n=::write(f,b.data()+at,b.size()-at);require(n>0);at+=n;}require(::fsync(f)==0&&::close(f)==0);}
static Device device(Crypto&c,const J&j){return {j.at("id").str(),c.importFixture(Purpose::signing,unbase64(j.at("sign_private_pkcs8_b64").str(),512),unbase64(j.at("sign_spki").str(),91,91)),c.importFixture(Purpose::encryption,unbase64(j.at("enc_private_pkcs8_b64").str(),512),unbase64(j.at("enc_spki").str(),91,91))};}
static Bytes fixtureData(){Bytes b(2*1024*1024+97);for(size_t i=0;i<b.size();i++)b[i]=(i*157+(i>>12))&255;return b;}
struct Curl final:Transport{
 string url;int breakChunk=-1;bool breakAck=false;std::vector<size_t> uploaded;
 explicit Curl(int port):url("http://127.0.0.1:"+std::to_string(port)+"/api/relay"){require(port>=1024&&port<=65535);}
 static size_t receive(char*p,size_t n,size_t z,void*ctx){auto&s=*(string*)ctx;if(n*z>MAX_BODY-s.size())return 0;s.append(p,n*z);return n*z;}
 Response post(const Request&r)override{
  auto j=obs::Parser(r.body).parse();auto action=j.at("action").str();if(action=="chunk"){auto i=j.at("index").integer();if(i==breakChunk)return {0,J{}};uploaded.push_back(i);}if(action=="ack"&&breakAck)return {0,J{}};
  auto c=curl_easy_init();require(c);curl_slist*h=nullptr;h=curl_slist_append(h,"Content-Type: application/json");for(auto&[k,v]:r.headers)h=curl_slist_append(h,(k+": "+v).c_str());string response;curl_easy_setopt(c,CURLOPT_URL,url.c_str());curl_easy_setopt(c,CURLOPT_PROXY,"");curl_easy_setopt(c,CURLOPT_FOLLOWLOCATION,0L);curl_easy_setopt(c,CURLOPT_POSTFIELDS,r.body.data());curl_easy_setopt(c,CURLOPT_POSTFIELDSIZE,(long)r.body.size());curl_easy_setopt(c,CURLOPT_HTTPHEADER,h);curl_easy_setopt(c,CURLOPT_TIMEOUT_MS,10000L);curl_easy_setopt(c,CURLOPT_WRITEFUNCTION,receive);curl_easy_setopt(c,CURLOPT_WRITEDATA,&response);auto result=curl_easy_perform(c);long status=0;curl_easy_getinfo(c,CURLINFO_RESPONSE_CODE,&status);curl_slist_free_all(h);curl_easy_cleanup(c);if(result!=CURLE_OK)return {0,J{}};return {(int)status,obs::Parser(response,MAX_BODY).parse()};
 }
};
struct Queue final:QueueSource{
 Crypto& c;Manifest m;fs::path dir;Peer peer;
 Queue(Crypto&cc,Manifest mm,fs::path p,Peer to):c(cc),m(std::move(mm)),dir(std::move(p)),peer(std::move(to)){}
 const Manifest& manifest()const override{return m;}
 Bytes chunk(size_t i)override{return read(dir/("chunk-"+std::to_string(i)));}
 void acknowledge(const J&r,const string&s)override{require(validReceipt(c,m,peer,r,s,nowMs()));auto p=dir/"receipt.json";if(!fs::exists(p))writeNew(p,bytes(obs::canonical(J::obj({{"receipt",r},{"receipt_sig",J::st(s)}}))));for(size_t i=0;i<m.chunks.size();i++){auto f=dir/("chunk-"+std::to_string(i));if(fs::exists(f)){require(hex(c.sha256(read(f)))==m.chunks[i].sha256);fs::remove(f);}}}
};
struct Dest final:Destination{
 Crypto&c;fs::path dir,out,tmp,receipt;int fd=-1;bool own=false;int writes=0;
 Dest(Crypto&cc,fs::path p):c(cc),dir(std::move(p)),out(dir/"received.bin"),tmp(dir/"part"),receipt(dir/"receipt.json"){fs::create_directories(dir);}
 ~Dest(){abort();}
 J existing(const Manifest&,const Meta&meta)override{if(!fs::exists(receipt))return J{};require(hex(c.sha256(read(out)))==meta.sha256,"fixture_conflict");return readJ(receipt);}
 void begin(const Manifest&,const Meta&)override{if(fs::exists(out))throw LocalConflict();fd=::open(tmp.c_str(),O_CREAT|O_EXCL|O_WRONLY,0600);require(fd>=0);own=true;}
 void append(const Bytes&b)override{size_t pos=0;while(pos<b.size()){auto z=::write(fd,b.data()+pos,b.size()-pos);require(z>0);pos+=z;}writes++;}
 void commit(const Manifest&,const Meta&meta)override{require(::fsync(fd)==0&&::close(fd)==0);fd=-1;require(::link(tmp.c_str(),out.c_str())==0);require(::unlink(tmp.c_str())==0);own=false;int d=::open(dir.c_str(),O_DIRECTORY);require(d>=0&&::fsync(d)==0&&::close(d)==0);require(hex(c.sha256(read(out)))==meta.sha256);}
 void record(const Manifest&,const Meta&,const J&ack)override{writeNew(receipt,bytes(obs::canonical(ack)));}
 void abort()noexcept override{if(fd>=0){::close(fd);fd=-1;}if(own){::unlink(tmp.c_str());own=false;}}
};
int main(int argc,char**argv){try{require(argc==5);string phase=argv[1];int port=std::stoi(argv[2]);fs::path root=argv[3];auto v=readJ(argv[4]);require(v.at("warning").str().find("SYNTHETIC TEST KEYS ONLY")==0);auto c=platformCrypto();auto pin=OwnerPin{v.at("owner_pinned").at("id").str(),unbase64(v.at("owner_pinned").at("spki").str(),91,91)};auto pc=device(*c,v.at("receiver"));auto phone=v.at("sender").at("id").str();auto reg=validateRegistry(*c,v.at("registry"),pin,nowMs());Curl t(port);Client client(*c,t,pc,reg);
 if(phase.rfind("send-",0)==0){auto dir=root/"native-queue";Manifest m;
  if(phase=="send-first"){require(fs::create_directory(dir));auto s=seal(*c,pc,reg.active(phone),"file","native-fixture.bin","application/octet-stream",fixtureData(),nowMs(),1024*1024);m=s.manifest;writeNew(dir/"manifest.json",bytes(obs::canonical(J::obj({{"manifest",m.doc},{"manifest_sig",J::st(m.signature)}}))));for(size_t i=0;i<s.ciphertext.size();i++)writeNew(dir/("chunk-"+std::to_string(i)),s.ciphertext[i]);t.breakChunk=1;}
  else{auto j=readJ(dir/"manifest.json");m=parseManifest(*c,j.at("manifest"),j.at("manifest_sig").str());}
  Queue q(*c,m,dir,reg.active(phone));auto s=client.send(q);if(phase=="send-first"){require(s.state==State::offline_keep_local&&t.uploaded==std::vector<size_t>{0});}else if(phase=="send-resume"){require(s.state==State::waiting_for_receiver&&t.uploaded==std::vector<size_t>({1,2}));}else if(phase=="send-ack"){require(s.state==State::delivered&&s.receipt_verified&&t.uploaded.empty()&&fs::exists(dir/"receipt.json")&&!fs::exists(dir/"chunk-0"));}else require(false);
  std::cout<<"{\"phase\":\""<<phase<<"\",\"result\":\"PASS\",\"id\":\""<<m.id<<"\",\"manifest_sha256\":\""<<m.sha256<<"\"}\n";
 }else{auto page=client.inboxPage();require(page.items.size()==1&&page.next_cursor.empty());auto m=client.incoming(page.items[0].id);require(m.sha256==page.items[0].sha256);auto dir=root/(phase=="recv-conflict"?"conflict":"receiver");Dest dest(*c,dir);if(phase=="recv-conflict"){writeNew(dest.out,bytes("existing sentinel"));auto s=client.receive(m,dest);require(s.state==State::conflict&&ascii(read(dest.out))=="existing sentinel");}else if(phase=="recv-lost"){t.breakAck=true;auto s=client.receive(m,dest);require(s.state==State::offline_keep_local&&dest.writes==3&&read(dest.out)==fixtureData()&&fs::exists(dest.receipt));}else if(phase=="recv-ack"){auto old=fs::last_write_time(dest.out);auto s=client.receive(m,dest);require(s.state==State::delivered&&s.receipt_verified&&dest.writes==0&&fs::last_write_time(dest.out)==old&&read(dest.out)==fixtureData());}else require(false);
 std::cout<<"{\"phase\":\""<<phase<<"\",\"result\":\"PASS\",\"manifest_sha256\":\""<<m.sha256<<"\"}\n";
 }return 0;
 }catch(const std::exception&e){std::cerr<<e.what()<<"\n";return 1;}}
