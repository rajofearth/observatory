#pragma once
#include "../core/media_scope.hpp"
namespace obsplay {
using namespace obsmedia;
// Portable experiment: verified selected-item read cache. No HTTP listener, no decoder,
// no product linkage. Caller supplies current active registry/grant and signed control verification.
struct Miss{uint64_t generation=0;int64_t offset=0,length=0;};
struct ReadResult{enum class State{bytes,need_range,eof,denied} state;vector<unsigned char> data;std::optional<Miss> miss;};
class Cache {
 struct Block{vector<unsigned char>bytes;uint64_t touched=0;};
 Grant grant;Item item;int64_t size=0,block=0,pos=0;size_t slots=0;uint64_t generation=1,tick=0;bool stopped=false;
 std::map<int64_t,Block> blocks;struct Pending{Miss miss;string id;int64_t expires;};std::optional<Pending> pending;
 std::function<bool(int64_t)> authorized;HashVerifier hash;
 bool permit(int64_t now){if(stopped)return false;if(now>=grant.expires||!authorized(now)){close();return false;}return true;}
 void wipe(Block&b){std::fill(b.bytes.begin(),b.bytes.end(),0);b.bytes.clear();}
 void evict(){while(blocks.size()>=slots){auto i=std::min_element(blocks.begin(),blocks.end(),[](auto&a,auto&b){return a.second.touched<b.second.touched;});wipe(i->second);blocks.erase(i);}}
public:
 Cache(Grant g,Item i,int64_t blockBytes,size_t cacheSlots,std::function<bool(int64_t)>a,HashVerifier h):grant(std::move(g)),item(std::move(i)),block(blockBytes),slots(cacheSlots),authorized(std::move(a)),hash(std::move(h)){need(grant.ops.count("range")&&item.kind=="media"&&item.mime.rfind("video/",0)==0&&item.bytes&&*item.bytes>0&&*item.bytes<=2LL*1024*1024*1024&&item.modified&&*item.modified>0&&block>0&&block<=grant.maxRange&&block<=1048576&&slots>0&&slots<=8&&(uint64_t)slots*(uint64_t)block<=8*1024*1024&&authorized&&hash,"selected playback scope/bounds");size=*item.bytes;}
 ~Cache(){close();}
 Cache(const Cache&)=delete;Cache&operator=(const Cache&)=delete;
 int64_t length()const{return size;}int64_t position()const{return pos;}size_t cachedBytes()const{size_t n=0;for(auto&b:blocks)n+=b.second.bytes.size();return n;}
 void seek(int64_t p,int64_t now){need(permit(now)&&p>=0&&p<=size,"seek denied/bounds");pos=p;generation++;pending.reset();}
 ReadResult read(size_t max,int64_t now){if(!permit(now))return {ReadResult::State::denied,{},std::nullopt};need(max>0&&max<=1048576,"read bound");if(pos==size)return {ReadResult::State::eof,{},std::nullopt};int64_t off=(pos/block)*block;auto i=blocks.find(off);if(i==blocks.end())return {ReadResult::State::need_range,{},Miss{generation,off,std::min(block,size-off)}};auto&b=i->second;need(pos>=off&&pos-off<(int64_t)b.bytes.size(),"cached block position");size_t n=std::min(max,b.bytes.size()-(size_t)(pos-off));vector<unsigned char> out(b.bytes.begin()+(pos-off),b.bytes.begin()+(pos-off)+n);b.touched=++tick;pos+=(int64_t)n;return {ReadResult::State::bytes,std::move(out),std::nullopt};}
 J args(const Miss&m,int64_t now){need(permit(now)&&m.generation==generation&&m.offset==(pos/block)*block&&m.offset<size&&m.length==std::min(block,size-m.offset),"playback miss correlation");return J::obj({{"item_id",J::st(item.id)},{"revision",J::st(item.revision)},{"offset",J::n(m.offset)},{"length",J::n(m.length)}});}
 void bind(const Miss&m,const Control&request,int64_t now){need(permit(now)&&!pending&&request.type=="request"&&request.scope==grant.scope&&request.from==grant.to&&request.to==grant.from&&request.expires>now&&request.expires<=grant.expires&&request.doc.at("op").str()=="range"&&obs::canonical(request.doc.at("args"))==obs::canonical(args(m,now)),"playback request binding");pending=Pending{m,request.id,request.expires};}
 void accept(const Control&c,int64_t now){need(permit(now)&&pending&&pending->miss.generation==generation&&c.type=="response"&&c.scope==grant.scope&&c.from==grant.from&&c.to==grant.to&&c.id==pending->id&&c.expires>now&&c.expires<=pending->expires&&c.doc.at("op").str()=="range"&&c.doc.at("status").str()=="ok","playback response correlation");auto p=*pending;auto&d=c.doc.at("data");need(d.keys({"item_id","revision","offset","length","total","payload_b64","sha256"})&&d.at("item_id").str()==item.id&&d.at("revision").str()==item.revision&&d.at("offset").integer()==p.miss.offset&&d.at("length").integer()==p.miss.length&&d.at("total").integer()==size,"playback range metadata");auto b=obsmedia::b64(d.at("payload_b64").str(),block);need((int64_t)b.size()==p.miss.length&&hash(b,obsui::hash(d.at("sha256"))),"playback range SHA");need(!blocks.count(p.miss.offset),"duplicate cache block");evict();blocks.emplace(p.miss.offset,Block{std::move(b),++tick});pending.reset();}
 void close(){if(stopped)return;stopped=true;generation++;pending.reset();for(auto&b:blocks)wipe(b.second);blocks.clear();}
};
}
