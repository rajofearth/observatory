#ifndef OBSRELAY_TEST_FIXTURE
#error Host protocol fixture only
#endif
#include "worker_protocol.hpp"
#include <iostream>
using namespace obsrelay;
int main(){try{string raw;char b[4096];for(;;){std::cin.read(b,sizeof(b));auto n=std::cin.gcount();if(n>0){require(raw.size()+(size_t)n<=WORKER_REQUEST_MAX,"request_size");raw.append(b,(size_t)n);}if(std::cin.eof())break;require(std::cin.good());}auto req=parseWorkerRequest(raw);std::cout<<obs::canonical(J::obj({{"ok",J::bl(true)},{"scope",J::st("synthetic_protocol_only")},{"op",J::st(req.op)}}))<<"\n";return 0;}catch(...){std::cout<<"{\"error_kind\":\"request_schema\",\"ok\":false,\"scope\":\"synthetic_protocol_only\"}\n";return 0;}}
