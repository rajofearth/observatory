#include "nearby_session.hpp"
#include <cassert>
#include <iostream>
int main(){using namespace obswinui;NearbySnapshot a,b;assert(equivalent(a,b));a.peers.push_back({"id",L"Phone",true});assert(!equivalent(a,b));b.peers=a.peers;assert(equivalent(a,b));b.peers[0].trusted=false;assert(!equivalent(a,b));b.peers=a.peers;a.file=1;assert(!equivalent(a,b));b.file=a.file;assert(equivalent(a,b));a.receiptId=1;assert(!equivalent(a,b));b.receiptId=1;assert(equivalent(a,b));a.prompt=NearbyPrompt{"p",L"Phone",L"123456",true};assert(!equivalent(a,b));b.prompt=a.prompt;assert(equivalent(a,b));b.prompt->code=L"000000";assert(!equivalent(a,b));std::cout<<"PASS 11 WinUI snapshot dedup cases\n";}
