#include "nearby_dns_name.hpp"
#include <cassert>
int main(){using namespace obsnearby;
 assert(dnsSdPtrTtl(0)==0&&dnsSdPtrTtl(60)==60&&dnsSdPtrTtl(4500)==4500&&dnsSdPtrTtl(9000)==4500);
 assert(dnsSdLocalHost(L"MY-PC",L"Observatory-12345678")==L"MY-PC.local");
 assert(dnsSdLocalHost(L"host.example",L"Observatory-12345678")==L"Observatory-12345678.local");
 assert(dnsSdLocalHost(L"-bad",L"Observatory-12345678")==L"Observatory-12345678.local");
 assert(dnsSdLocalHost(L"",L"Observatory-12345678")==L"Observatory-12345678.local");
 assert(dnsSdLocalHost(std::wstring(64,L'a'),L"Observatory-12345678")==L"Observatory-12345678.local");
}
