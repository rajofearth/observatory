#pragma once
#include "model.hpp"
namespace obs {
struct WireFixtureResult{int64_t byteCount;string verifiedSha;bool receiptSignatureValid;};
// Offline vector verification is not delivery. Only exact predetermined fixture results are accepted.
inline WireFixtureResult wireFixtureResult(const string&json){
 auto r=Parser(json,4096,64).parse();need(r.keys({"scope","state","byte_count","verified_sha256","receipt_verified","error_kind"}),"unexpected fixture result");
 need(r.at("scope").str()=="synthetic_offline_only"&&r.at("state").str()=="ready"&&r.at("error_kind").str().empty(),"offline fixture scope");
 auto bytes=r.at("byte_count").integer();auto sha=r.at("verified_sha256").str();bool receipt=r.at("receipt_verified").boolean();
 need(bytes==83&&sha=="fd609de53fa90626e8917f751181dc5231f7d0d51e9eeff5bf176b2f12f43b20"&&receipt,"offline cryptographic verification failed");
 return {bytes,sha,receipt};
}
}
