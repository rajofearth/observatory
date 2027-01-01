// Run manually only in hosted QA. Tests an independently created temp Startup
// fixture; never reads/writes the account's real Startup folder.
#include <windows.h>
#include <objbase.h>
#include <iostream>
#include "startup_registration.hpp"
int wmain(int argc,wchar_t** argv){
 if(argc!=2||wcscmp(argv[1],L"--explicit-temp-startup-fixture")!=0)return 2;
 auto com=CoInitializeEx(nullptr,COINIT_APARTMENTTHREADED);if(FAILED(com))return 3;
 bool pass=obswinui::startupRegistrationSelfTest();CoUninitialize();
 if(!pass){std::cerr<<"FAIL synthetic exact Startup link registration\n";return 1;}
 std::cout<<"PASS temporary Startup fixture: default off, exact host SHA, COM raw link target/empty args, idempotent add, exact-only remove, conflict and changed hash refusal, unrelated sentinel preserved, cleanup; real Startup folder untouched, no executable launched.\n";
 return 0;
}
