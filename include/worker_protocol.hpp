#pragma once
#include "wire.hpp"
#include "relay_ui.hpp"
namespace obsrelay{
constexpr size_t WORKER_REQUEST_MAX=128*1024,WORKER_RESPONSE_MAX=256*1024;
struct WorkerRequest{J doc;string op;};
WorkerRequest parseWorkerRequest(const string&);
bool safeWindowsPath(const string&,bool folder);
string stateName(State);
J snapshotResponse(const RelaySnapshot&,const string&id="");
J workerError(const string&);
}
