#pragma once
#include "model.hpp"
#include <memory>
#ifdef _WIN32
#include <windows.h>
#else
#include <dlfcn.h>
#endif
namespace obs {
// Windows 10 1903+ ships ICU C API (icu.dll). Use OS timezone database, no bundled runtime.
class IcuDay {
#ifdef _WIN32
 HMODULE lib=nullptr;
#else
 void*lib=nullptr;std::string suffix;
#endif
 using Cal=void;using Err=int32_t;using U16=uint16_t;
 using FnCanon=int32_t(*)(const U16*,int32_t,U16*,int32_t,int8_t*,Err*);
 using FnOpen=Cal*(*)(const U16*,int32_t,const char*,int32_t,Err*);
 using FnClose=void(*)(Cal*);
 using FnSet=void(*)(Cal*,double,Err*);
 using FnGet=int32_t(*)(const Cal*,int32_t,Err*);
 FnCanon canon=nullptr;FnOpen open=nullptr;FnClose close=nullptr;FnSet set=nullptr;FnGet get=nullptr;
 template<class T>T sym(const char*n){
#ifdef _WIN32
 return reinterpret_cast<T>(GetProcAddress(lib,n));
#else
 return reinterpret_cast<T>(dlsym(lib,(std::string(n)+suffix).c_str()));
#endif
 }
 void unload(){
#ifdef _WIN32
 if(lib)FreeLibrary(lib);
#else
 if(lib)dlclose(lib);
#endif
 lib=nullptr;}
 public:IcuDay(){
#ifdef _WIN32
 lib=LoadLibraryExW(L"icu.dll",nullptr,LOAD_LIBRARY_SEARCH_SYSTEM32);
#else
 // Test host only: system ICU 76 is present in this cloud image. No production Linux dependency.
 lib=dlopen("libicui18n.so.76",RTLD_NOW|RTLD_LOCAL);suffix="_76";
#endif
 need(lib!=nullptr,"OS ICU unavailable");canon=sym<FnCanon>("ucal_getCanonicalTimeZoneID");open=sym<FnOpen>("ucal_open");close=sym<FnClose>("ucal_close");set=sym<FnSet>("ucal_setMillis");get=sym<FnGet>("ucal_get");
 if(!canon||!open||!close||!set||!get){unload();throw std::runtime_error("ICU API unavailable");}}
 ~IcuDay(){unload();}IcuDay(const IcuDay&)=delete;
 Day bounds(const string&date,const string&zone){
 auto approx=indiaDay(date); // local date validation and tentative UTC epoch.
 need(!zone.empty()&&zone.size()<=64,"invalid IANA timezone");vector<U16> z;for(unsigned char c:zone){need((c>='a'&&c<='z')||(c>='A'&&c<='Z')||(c>='0'&&c<='9')||c=='/'||c=='_'||c=='-'||c=='+',"invalid IANA timezone");z.push_back(c);}U16 result[128];int8_t isSystem=0;Err err=0;auto n=canon(z.data(),(int32_t)z.size(),result,128,&isSystem,&err);need(err<=0&&isSystem&&n>0&&n<128,"unknown IANA timezone");err=0;Cal*raw=open(z.data(),(int32_t)z.size(),"en_US_POSIX",1,&err);need(err<=0&&raw,"ICU calendar unavailable");auto guard=std::unique_ptr<Cal,FnClose>(raw,close);
 int target=std::stoi(date.substr(0,4))*10000+std::stoi(date.substr(5,2))*100+std::stoi(date.substr(8,2));
 auto local=[&](int64_t ms){Err st=0;set(raw,(double)ms,&st);need(st<=0,"ICU set time");int y=get(raw,1,&st),m=get(raw,2,&st),d=get(raw,5,&st);need(st<=0,"ICU civil date");return y*10000+(m+1)*100+d;};
 auto first=[&](bool after){int64_t a=approx.lo-36*3600000LL,b=approx.lo+60*3600000LL;while(a<b){auto m=a+(b-a)/2;int x=local(m);if(after?x>target:x>=target)b=m;else a=m+1;}return a;};
 auto lo=first(false),hi=first(true);need(local(lo)==target&&local(hi-1)==target&&local(lo-1)!=target&&local(hi)!=target&&hi-lo>=20*3600000LL&&hi-lo<=28*3600000LL,"unsupported civil day");return {date,lo,hi};
 }
};
}
