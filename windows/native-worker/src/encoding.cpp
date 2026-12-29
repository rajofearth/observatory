#include "crypto.hpp"
#include <algorithm>
#include <stdexcept>
namespace obsrelay {
static void require(bool b){if(!b)throw std::runtime_error("invalid_encoding");}
Bytes bytes(const string&s){return Bytes(s.begin(),s.end());}string ascii(const Bytes& b){return string(b.begin(),b.end());}
string hex(const Bytes& b){static constexpr char h[]="0123456789abcdef";string o;o.resize(b.size()*2);for(size_t i=0;i<b.size();i++){o[2*i]=h[b[i]>>4];o[2*i+1]=h[b[i]&15];}return o;}
Bytes unhex(const string&s,size_t exact){require(s.size()==2*exact);Bytes b(exact);auto nib=[](char c){return c>='0'&&c<='9'?c-'0':c>='a'&&c<='f'?c-'a'+10:-1;};for(size_t i=0;i<exact;i++){int a=nib(s[2*i]),c=nib(s[2*i+1]);require(a>=0&&c>=0);b[i]=(unsigned char)(a*16+c);}return b;}
static constexpr char alpha[]="ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
string base64(const Bytes& b){string o;o.reserve(((b.size()+2)/3)*4);for(size_t i=0;i<b.size();i+=3){unsigned v=(unsigned)b[i]<<16;if(i+1<b.size())v|=(unsigned)b[i+1]<<8;if(i+2<b.size())v|=b[i+2];o+=alpha[(v>>18)&63];o+=alpha[(v>>12)&63];o+=i+1<b.size()?alpha[(v>>6)&63]:'=';o+=i+2<b.size()?alpha[v&63]:'=';}return o;}
Bytes unbase64(const string&s,size_t max,size_t min){require(s.size()<=((max+2)/3)*4&&s.size()%4==0);Bytes out;out.reserve(s.size()/4*3);auto val=[](char c){return c>='A'&&c<='Z'?c-'A':c>='a'&&c<='z'?c-'a'+26:c>='0'&&c<='9'?c-'0'+52:c=='+'?62:c=='/'?63:-1;};for(size_t i=0;i<s.size();i+=4){int a=val(s[i]),b=val(s[i+1]),c=val(s[i+2]),d=val(s[i+3]);require(a>=0&&b>=0);if(c<0)require(s[i+2]=='='&&s[i+3]=='='&&i+4==s.size());if(d<0)require(s[i+3]=='='&&i+4==s.size());unsigned v=(unsigned)a<<18|(unsigned)b<<12|(unsigned)(c<0?0:c)<<6|(unsigned)(d<0?0:d);out.push_back((unsigned char)(v>>16));if(c>=0)out.push_back((unsigned char)(v>>8));if(d>=0)out.push_back((unsigned char)v);}require(out.size()>=min&&out.size()<=max&&base64(out)==s);return out;}
// DER codec only: CNG supplies raw R||S; wire uses minimally encoded ASN.1 ECDSA-Sig-Value.
Bytes derToRaw(const Bytes& d){require(d.size()>=8&&d.size()<=72&&d[0]==0x30&&d[1]==d.size()-2);Bytes r(64);size_t p=2;for(size_t i=0;i<2;i++){require(p+2<=d.size()&&d[p++]==2);size_t n=d[p++];require(n>=1&&n<=33&&p+n<=d.size());require((d[p]&0x80)==0);if(n>1&&d[p]==0){require((d[p+1]&0x80)!=0);p++;n--;}require(n<=32);std::copy_n(d.begin()+p,n,r.begin()+i*32+32-n);p+=n;require(std::any_of(r.begin()+i*32,r.begin()+(i+1)*32,[](unsigned char b){return b!=0;}));}require(p==d.size());return r;}
Bytes rawToDer(const Bytes&r){require(r.size()==64);Bytes out{0x30,0};for(size_t i=0;i<2;i++){size_t p=i*32,end=(i+1)*32;while(p+1<end&&r[p]==0)p++;require(std::any_of(r.begin()+i*32,r.begin()+end,[](unsigned char b){return b!=0;}));bool pad=(r[p]&128)!=0;out.push_back(2);out.push_back((unsigned char)(end-p+pad));if(pad)out.push_back(0);out.insert(out.end(),r.begin()+p,r.begin()+end);}out[1]=(unsigned char)(out.size()-2);return out;}
static const Bytes prefix=unhex("3059301306072a8648ce3d020106082a8648ce3d03010703420004",27);
Bytes spkiPoint(const Bytes&s){require(s.size()==91&&std::equal(prefix.begin(),prefix.end(),s.begin()));return Bytes(s.begin()+prefix.size(),s.end());}
Bytes pointToSpki(const Bytes&p){require(p.size()==64);Bytes s=prefix;s.insert(s.end(),p.begin(),p.end());return s;}
}
