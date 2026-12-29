#include "worker_protocol.hpp"
#include <iostream>
int main(int argc,char**argv){std::string line;int n=0;while(std::getline(std::cin,line)){try{auto r=obsrelay::parseWorkerRequest(line);if(r.op.empty())return 2;n++;}catch(...){std::cerr<<"UI request rejected at "<<n+1<<"\n";return 1;}}std::cout<<n<<" native UI requests accepted by exact worker parser (shape only, no side effects)\n";return n==(argc==2?std::stoi(argv[1]):14)?0:3;}
