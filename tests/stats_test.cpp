#include "../core/stats.hpp"
#include <fstream>
#include <sstream>
#include <iostream>
#include <cassert>
using namespace obs;
int main(){std::ifstream f("tests/fixtures/stats-parity.json");std::stringstream buf;buf<<f.rdbuf();auto cases=Parser(buf.str()).parse();IcuDay cal;int pass=0,fail=0;for(auto&c:cases.at("rows").a){bool got=true;try{validateStats(c.at("value"),cases.at("device").str(),cases.at("owner").str(),cal);}catch(const std::exception&){got=false;}if(got==c.at("expected").boolean())pass++;else{fail++;std::cerr<<"Mismatch "<<c.at("name").str()<<"\n";}}
 auto first=validateStats(cases.at("rows").a[0].at("value"),cases.at("device").str(),cases.at("owner").str(),cal);RevisionStore rs;assert(rs.insert(first)=="stored"&&rs.insert(first)=="duplicate");auto old=first;old.revision=0;assert(rs.insert(old)=="stale");auto newer=first;newer.revision=2;assert(rs.insert(newer)=="stored");assert(!mergeSameDay({},first.day,first));auto d=cal.bounds("2026-03-08","America/New_York");assert(d.hi-d.lo==23*3600000LL);auto d2=cal.bounds("2026-11-01","America/New_York");assert(d2.hi-d2.lo==25*3600000LL);
 std::cout<<pass<<" shared parity cases passed, "<<fail<<" failed; 7 additional revision/merge/DST assertions passed\n";return fail?1:0;}
