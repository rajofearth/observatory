#pragma once
#ifndef OBS_SHARED_JSON_HPP
#define OBS_SHARED_JSON_HPP
// Bounded native JSON parser: strict UTF-8, duplicate-key rejection, no unchecked conversion.
// Canonical serialization is supported only for exact integer/string/bool/null objects used by OBS1.
#include <string>
#include <map>
#include <vector>
#include <stdexcept>
#include <cstdint>
#include <cmath>
#include <cstdlib>
#include <limits>
#include <cerrno>
#include <charconv>
namespace obs {
using std::string; using std::vector; using std::map;
struct J {
 enum Type{Null,Bool,Number,Str,Array,Object}; Type type=Null; bool b=false; string s; vector<J> a; map<string,J> o;
 const J& at(const string& key) const {if(type!=Object||!o.count(key))throw std::runtime_error("missing JSON field");return o.at(key);}
 bool has(const string& key)const{return type==Object&&o.count(key);}
 string str()const{if(type!=Str)throw std::runtime_error("expected JSON string");return s;}
 int64_t integer()const{if(type!=Number||s.find_first_of(".eE")!=string::npos)throw std::runtime_error("expected exact integer");int64_t n;auto r=std::from_chars(s.data(),s.data()+s.size(),n);if(r.ec!=std::errc()||r.ptr!=s.data()+s.size()||n>9007199254740991LL||n< -9007199254740991LL)throw std::runtime_error("integer range");return n;}
 double num()const{if(type!=Number)throw std::runtime_error("expected number");char*e;errno=0;double n=strtod(s.c_str(),&e);if(errno||e!=s.c_str()+s.size()||!std::isfinite(n))throw std::runtime_error("number range");return n;}
 bool boolean()const{if(type!=Bool)throw std::runtime_error("expected JSON bool");return b;}
 bool null()const{return type==Null;}
 bool keys(std::initializer_list<const char*> k)const{if(type!=Object||o.size()!=k.size())return false;for(auto x:k)if(!o.count(x))return false;return true;}
 static J obj(map<string,J> o){J v;v.type=Object;v.o=std::move(o);return v;}
 static J arr(vector<J> a){J v;v.type=Array;v.a=std::move(a);return v;}
 static J st(string s){J v;v.type=Str;v.s=std::move(s);return v;}
 static J n(int64_t n){J v;v.type=Number;v.s=std::to_string(n);return v;}
 static J bl(bool b){J v;v.type=Bool;v.b=b;return v;}
};
inline void utf8add(string&out,unsigned cp){if(cp<=0x7f)out+=(char)cp;else if(cp<=0x7ff){out+=(char)(0xc0|(cp>>6));out+=(char)(0x80|(cp&63));}else if(cp<=0xffff){out+=(char)(0xe0|(cp>>12));out+=(char)(0x80|((cp>>6)&63));out+=(char)(0x80|(cp&63));}else{out+=(char)(0xf0|(cp>>18));out+=(char)(0x80|((cp>>12)&63));out+=(char)(0x80|((cp>>6)&63));out+=(char)(0x80|(cp&63));}}
inline unsigned utfNext(const string&s,size_t&i){if(i>=s.size())throw std::runtime_error("bad UTF8");unsigned b=(unsigned char)s[i++];if(b<128)return b;int n=0;unsigned cp=0,min=0;if(b>=0xc2&&b<=0xdf){n=1;cp=b&31;min=0x80;}else if(b>=0xe0&&b<=0xef){n=2;cp=b&15;min=0x800;}else if(b>=0xf0&&b<=0xf4){n=3;cp=b&7;min=0x10000;}else throw std::runtime_error("bad UTF8 lead");while(n--){if(i>=s.size())throw std::runtime_error("short UTF8");b=(unsigned char)s[i++];if((b&0xc0)!=0x80)throw std::runtime_error("bad UTF8 trail");cp=(cp<<6)|(b&63);}if(cp<min||cp>0x10ffff||(cp>=0xd800&&cp<=0xdfff))throw std::runtime_error("bad UTF8 scalar");return cp;}
class Parser {
 const string&s;size_t p=0,nodes=0; const size_t maxNodes;
 void ws(){while(p<s.size()&&(s[p]==' '||s[p]=='\t'||s[p]=='\r'||s[p]=='\n'))p++;}
 [[noreturn]] void bad(){throw std::runtime_error("invalid JSON");}
 bool take(char c){ws();if(p<s.size()&&s[p]==c){p++;return true;}return false;}
 void expect(char c){if(!take(c))bad();}
 int hex4(){int v=0;for(int i=0;i<4;i++){if(p>=s.size())bad();char c=s[p++];int z=c>='0'&&c<='9'?c-'0':c>='a'&&c<='f'?c-'a'+10:c>='A'&&c<='F'?c-'A'+10:-1;if(z<0)bad();v=(v<<4)|z;}return v;}
 string quoted(){expect('"');string out;while(p<s.size()){unsigned char c=s[p++];if(c=='"')return out;if(c<32)bad();if(c=='\\'){if(p>=s.size())bad();char q=s[p++];switch(q){case '"':case '\\':case '/':out+=q;break;case 'b':out+='\b';break;case 'f':out+='\f';break;case 'n':out+='\n';break;case 'r':out+='\r';break;case 't':out+='\t';break;case 'u':{unsigned cp=hex4();if(cp>=0xd800&&cp<=0xdbff){if(p+2>s.size()||s[p++]!='\\'||s[p++]!='u')bad();unsigned low=hex4();if(low<0xdc00||low>0xdfff)bad();cp=0x10000+((cp-0xd800)<<10)+(low-0xdc00);}else if(cp>=0xdc00&&cp<=0xdfff)bad();utf8add(out,cp);break;}default:bad();}}else if(c>=128){p--;size_t start=p;utfNext(s,p);out.append(s,start,p-start);}else out+=(char)c;}bad();}
 J value(unsigned depth){ws();if(depth>32||++nodes>maxNodes||p>=s.size())bad();J v;char c=s[p];if(c=='{'){p++;v.type=J::Object;if(take('}'))return v;do{string key=quoted();expect(':');if(v.o.count(key))bad();v.o.emplace(std::move(key),value(depth+1));}while(take(','));expect('}');return v;}if(c=='['){p++;v.type=J::Array;if(take(']'))return v;do{v.a.push_back(value(depth+1));}while(take(','));expect(']');return v;}if(c=='"'){v.type=J::Str;v.s=quoted();return v;}for(auto l:{std::pair<const char*,J>("null",J{}),{"true",J::bl(true)},{"false",J::bl(false)}}){size_t k=std::char_traits<char>::length(l.first);if(s.compare(p,k,l.first)==0){p+=k;return l.second;}}size_t a=p;if(s[p]=='-')p++;if(p>=s.size())bad();if(s[p]=='0')p++;else if(s[p]>='1'&&s[p]<='9'){while(p<s.size()&&s[p]>='0'&&s[p]<='9')p++;}else bad();if(p<s.size()&&s[p]=='.'){p++;size_t d=p;while(p<s.size()&&s[p]>='0'&&s[p]<='9')p++;if(p==d)bad();}if(p<s.size()&&(s[p]=='e'||s[p]=='E')){p++;if(p<s.size()&&(s[p]=='+'||s[p]=='-'))p++;size_t d=p;while(p<s.size()&&s[p]>='0'&&s[p]<='9')p++;if(p==d)bad();}v.type=J::Number;v.s=s.substr(a,p-a);return v;}
public:Parser(const string&s,size_t maxBytes=8u*1024u*1024u,size_t maxNodes=500000):s(s),maxNodes(maxNodes){if(s.size()>maxBytes)throw std::runtime_error("JSON size limit");}J parse(){J v=value(0);ws();if(p!=s.size())bad();return v;}
};
inline string quoted(const string&s){string o="\"";const char*hex="0123456789abcdef";for(size_t i=0;i<s.size();){size_t p=i;auto c=utfNext(s,i);if(c=='"'||c=='\\'){o+='\\';o+=(char)c;}else if(c<32){switch(c){case 8:o+="\\b";break;case 9:o+="\\t";break;case 10:o+="\\n";break;case 12:o+="\\f";break;case 13:o+="\\r";break;default:o+="\\u00";o+=hex[c>>4];o+=hex[c&15];}}else o.append(s,p,i-p);}return o+'"';}
inline string canonical(const J&v){switch(v.type){case J::Null:return "null";case J::Bool:return v.b?"true":"false";case J::Number:return std::to_string(v.integer());case J::Str:return quoted(v.s);case J::Array:{string s="[";for(auto&i:v.a){if(s.size()>1)s+=',';s+=canonical(i);}return s+"]";}case J::Object:{string s="{";for(auto&[k,i]:v.o){if(k.empty())throw std::runtime_error("empty canonical key");for(unsigned char c:k)if(c>127)throw std::runtime_error("non-ascii canonical key");if(s.size()>1)s+=',';s+=quoted(k)+':'+canonical(i);}return s+"}";}}throw std::runtime_error("JSON type");}
}

#endif // OBS_SHARED_JSON_HPP
