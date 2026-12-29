#include "../core/json.hpp"
#include <cassert>
#include <iostream>
using namespace obs;
int main(){int count=0;auto reject=[&](auto fn){try{fn();assert(false);}catch(const std::runtime_error&){count++;}};
 auto j=Parser("{\"z\":5,\"x\":[null,true,\"Δ\",\"\\ud83d\\ude00\"]}").parse();assert(canonical(j)=="{\"x\":[null,true,\"Δ\",\"😀\"],\"z\":5}");count++;
 for(string s:{"{}x","[1,]","{\"a\":1,\"a\":2}","01","-.1","1e","\"\\ud800\"","\"\\udc00\"","\"\xc0\x80\"","\"\xed\xa0\x80\"","{\"a\":}"})reject([&]{Parser(s).parse();});
 reject([&]{canonical(Parser("1.1").parse());});reject([&]{Parser("9007199254740992").parse().integer();});reject([&]{Parser("[0]",2).parse();});
 assert(Parser("1.25e1").parse().num()==12.5);count++;std::cout<<count<<" native JSON tests PASS\n";}
