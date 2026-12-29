#include "../core/wire_fixture_result.hpp"
#include <cassert>
#include <iostream>
using namespace obs;
int main(){std::string good="{\"scope\":\"synthetic_offline_only\",\"state\":\"ready\",\"byte_count\":83,\"verified_sha256\":\"fd609de53fa90626e8917f751181dc5231f7d0d51e9eeff5bf176b2f12f43b20\",\"receipt_verified\":true,\"error_kind\":\"\"}";auto r=wireFixtureResult(good);assert(r.byteCount==83&&r.receiptSignatureValid);int n=1;for(auto [a,b]:{std::pair<std::string,std::string>{"ready","delivered"},{"synthetic_offline_only","production"},{"83","84"},{"true","false"},{"fd609d","dd609d"}}){auto bad=good;bad.replace(bad.find(a),a.size(),b);try{wireFixtureResult(bad);assert(false);}catch(const std::runtime_error&){n++;}}std::cout<<n<<" offline wire UI result tests PASS\n";}
