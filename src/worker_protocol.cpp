#include "worker_protocol.hpp"
#include <algorithm>
namespace obsrelay{
namespace{
bool exact(const J&d,std::initializer_list<const char*>f){return d.keys(f)&&d.at("v").integer()==1;}
bool hexn(const string&s,size_t n){return s.size()==n&&std::all_of(s.begin(),s.end(),[](char c){return(c>='0'&&c<='9')||(c>='a'&&c<='f');});}
bool mime(const string&s){auto p=s.find('/');if(s.empty()||s.size()>200||p==string::npos||p==0||p==s.size()-1||s.find('/',p+1)!=string::npos)return false;for(char c:s)if(!((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='.'||c=='+'||c=='-'||c=='_'||c=='/'))return false;return true;}
bool label(const string&s){if(s.empty()||s.size()>320||s.front()==' '||s.back()==' ')return false;try{size_t units=0;for(size_t i=0;i<s.size();){auto c=obs::utfNext(s,i);if(c<32)return false;units+=c>65535?2:1;}return units<=80;}catch(...){return false;}}
}
bool safeWindowsPath(const string&s,bool folder){if(s.size()<3||s.size()>1024||!((s[0]>='A'&&s[0]<='Z')||(s[0]>='a'&&s[0]<='z'))||s[1]!=':'||s[2]!='\\')return false;if(s.size()==3)return folder;if(s.back()=='\\')return false;size_t pos=3,units=3;while(pos<s.size()){auto end=s.find('\\',pos);if(end==string::npos)end=s.size();if(end==pos)return false;auto comp=s.substr(pos,end-pos);if(!safeName(comp))return false;try{for(size_t i=0;i<comp.size();){auto c=obs::utfNext(comp,i);if(c==127)return false;units+=c>65535?2:1;}}catch(...){return false;}units++;pos=end+1;}return units<=259;}
WorkerRequest parseWorkerRequest(const string&raw){require(!raw.empty()&&raw.size()<=WORKER_REQUEST_MAX,"request_size");auto d=obs::Parser(raw,WORKER_REQUEST_MAX,12000).parse();require(d.type==J::Object&&d.has("v")&&d.has("op")&&d.at("v").integer()==1,"request_schema");auto op=d.at("op").str();auto id=[&](const char*k){return uuid(d.at(k).str());};
 if(op=="status"||op=="list_queue"||op=="enroll_cancel")require(exact(d,{"v","op"}),"request_schema");
 else if(op=="list"||op=="media_list")require(exact(d,{"v","op"})||(exact(d,{"v","op","after"})&&id("after")),"request_schema");
 else if(op=="media_state")require(exact(d,{"v","op"})||(exact(d,{"v","op","offset"})&&d.at("offset").integer()>=0&&d.at("offset").integer()<=950),"request_schema");
 else if(op=="media_retry"||op=="media_clear"||op=="media_download_status"||op=="media_download_next"||op=="media_download_pause"||op=="media_download_finalize"||op=="media_download_discard")require(exact(d,{"v","op"}),"request_schema");
 else if(op=="media_accept")require(exact(d,{"v","op","id"})&&id("id"),"request_schema");
 else if(op=="media_request"){require(exact(d,{"v","op","operation","args"})&&d.at("args").type==J::Object,"request_schema");auto k=d.at("operation").str();require(k=="list"||k=="thumbnail"||k=="range","request_schema");}
 else if(op=="media_download_begin")require(exact(d,{"v","op","item_id","revision","destination"})&&id("item_id")&&hexn(d.at("revision").str(),64)&&safeWindowsPath(d.at("destination").str(),true),"request_schema");
 else if(op=="media_thumbnail")require(exact(d,{"v","op","item_id","revision"})&&id("item_id")&&hexn(d.at("revision").str(),64),"request_schema");
 else if(op=="enroll_start")require(exact(d,{"v","op","offer","owner_fingerprint","label"})&&d.at("offer").keys({"offer","offer_sig"})&&hexn(d.at("owner_fingerprint").str(),64)&&label(d.at("label").str()),"request_schema");
 else if(op=="enroll_complete")require(exact(d,{"v","op","registry","endpoint"})&&d.at("registry").keys({"registry","registry_sig"})&&d.at("endpoint").keys({"endpoint","endpoint_sig"}),"request_schema");
 else if(op=="update_registry")require(exact(d,{"v","op","registry"})&&d.at("registry").keys({"registry","registry_sig"}),"request_schema");
 else if(op=="update_endpoint")require(exact(d,{"v","op","endpoint"})&&d.at("endpoint").keys({"endpoint","endpoint_sig"}),"request_schema");
 else if(op=="queue"||op=="send"){require(exact(d,{"v","op","recipient","source","kind","mime"})&&id("recipient")&&safeWindowsPath(d.at("source").str(),false)&&mime(d.at("mime").str())&&d.at("mime").str()!="application/vnd.observatory.media-v1+json","request_schema");auto k=d.at("kind").str();require(k=="file"||k=="audio"||k=="stats","request_schema");}
 else if(op=="resume"||op=="transfer_status")require(exact(d,{"v","op","id"})&&id("id"),"request_schema");
 else if(op=="receive")require(exact(d,{"v","op","id","destination"})&&id("id")&&safeWindowsPath(d.at("destination").str(),true),"request_schema");
 else {require(false,"unknown_operation");}return {std::move(d),std::move(op)};}
string stateName(State s){switch(s){case State::unpaired:return "unpaired";case State::ready:return "ready";case State::queued:return "queued";case State::reserving:return "reserving";case State::uploading:return "uploading";case State::waiting_for_receiver:return "waiting_for_receiver";case State::receiving:return "receiving";case State::delivered:return "delivered";case State::offline_keep_local:return "offline_keep_local";case State::conflict:return "conflict";case State::error:return "error";}return "error";}
J snapshotResponse(const RelaySnapshot&s,const string&id){std::map<string,J>o{{"ok",J::bl(s.state!=State::error&&s.state!=State::conflict)},{"state",J::st(stateName(s.state))},{"byte_count",J::n(s.byte_count)},{"verified_sha256",J::st(s.verified_sha256)},{"receipt_verified",J::bl(s.receipt_verified)},{"error_kind",J::st(s.error_kind)}};if(!id.empty()){require(uuid(id));o.emplace("id",J::st(id));}return J::obj(std::move(o));}
J workerError(const string&s){return J::obj({{"ok",J::bl(false)},{"state",J::st("error")},{"error_kind",J::st(s)}});}
}
