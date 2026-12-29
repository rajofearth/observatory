#include "worker_protocol.hpp"
#include <iostream>
using namespace obsrelay;
static void reject(const string&s){try{parseWorkerRequest(s);}catch(...){return;}throw std::runtime_error("expected rejection");}
int main(){try{
for(const auto&s:{"C:\\Users\\Owner\\file.bin","P:\\Media\\Δ notes.txt","C:\\x\\archive.tar.gz"})require(safeWindowsPath(s,false));
require(safeWindowsPath("C:\\",true)&&!safeWindowsPath("C:\\",false));
for(const auto&s:{"\\\\server\\share\\file","\\\\?\\C:\\file","\\\\.\\C:\\file","C:file","relative\\f","C:\\a\\..\\b","C:\\a\\.\\b","C:\\a\\\\f","C:/a/f","C:\\a\\f:stream","C:\\a\\CON.txt","C:\\a\\COM¹.txt","C:\\a\\name.","C:\\a\\name ","C:\\a\\NUL","C:\\a\\<bad>","C:\\a\\x\\","C:\\a\\.incoming-tmp"})require(!safeWindowsPath(s,false));
std::cout<<"PASS normal Unicode drive paths and hostile UNC/device/ADS/traversal/reserved-name cases\n";
require(parseWorkerRequest("{\"v\":1,\"op\":\"status\"}").op=="status");
reject("{\"v\":1,\"op\":\"status\",\"origin\":\"https://evil.example.com\"}");reject("{\"v\":1,\"op\":\"status\",\"op\":\"send\"}");reject("{\"v\":2,\"op\":\"status\"}");reject(string(WORKER_REQUEST_MAX+1,'x'));
require(parseWorkerRequest("{\"v\":1,\"op\":\"receive\",\"id\":\"c94fba49-4a54-4558-8e8c-04bc2efa6a60\",\"destination\":\"C:\\\\Users\\\\Owner\\\\Inbox\"}").op=="receive");reject("{\"v\":1,\"op\":\"receive\",\"id\":\"../etc\",\"destination\":\"C:\\\\Inbox\"}");
require(parseWorkerRequest("{\"v\":1,\"op\":\"send\",\"recipient\":\"c94fba49-4a54-4558-8e8c-04bc2efa6a60\",\"source\":\"P:\\\\x.bin\",\"kind\":\"file\",\"mime\":\"application/octet-stream\"}").op=="send");reject("{\"v\":1,\"op\":\"send\",\"recipient\":\"c94fba49-4a54-4558-8e8c-04bc2efa6a60\",\"source\":\"P:\\\\x.bin\",\"kind\":\"file\",\"mime\":\"application/octet-stream\",\"endpoint\":\"http://127.0.0.1\"}");
std::cout<<"PASS bounded exact one-request IPC schema, duplicate keys, wrong version, arbitrary endpoint and malformed ID deny\n";
auto e=snapshotResponse({State::offline_keep_local,0,"",false,"http_429"});require(e.at("ok").boolean()&&e.at("state").str()=="offline_keep_local"&&!e.at("receipt_verified").boolean());require(!snapshotResponse({State::conflict,0,"",false,"destination_conflict"}).at("ok").boolean());std::cout<<"PASS worker response semantics\n";return 0;}catch(...){return 1;}}
