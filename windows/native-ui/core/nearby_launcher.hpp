#pragma once
// Candidate-only visible native Nearby window. Exact sibling executable SHA is
// compiled in by the candidate packaging step; ordinary builds do not enable it.
#include "windows_worker_ipc.hpp"
namespace obsui {
#ifdef OBSERVATORY_NEARBY_CANDIDATE
#ifndef OBSERVATORY_NEARBY_SHA256
#error Candidate requires pinned nearby executable SHA-256
#endif
inline void openNearbyWindow(HWND owner){
 static HANDLE process=nullptr;static DWORD pid=0;
 if(process&&WaitForSingleObject(process,0)==WAIT_TIMEOUT){struct Search{DWORD pid;HWND hwnd;};Search search{pid,nullptr};EnumWindows([](HWND h,LPARAM p)->BOOL{auto s=reinterpret_cast<Search*>(p);DWORD id=0;GetWindowThreadProcessId(h,&id);if(id==s->pid&&IsWindowVisible(h)){s->hwnd=h;return FALSE;}return TRUE;},reinterpret_cast<LPARAM>(&search));if(search.hwnd){ShowWindow(search.hwnd,SW_RESTORE);SetForegroundWindow(search.hwnd);}return;}
 if(process){CloseHandle(process);process=nullptr;pid=0;}
 try{auto path=obs::siblingTool(L"Observatory-Nearby.exe");obs::Handle pin(CreateFileW(path.c_str(),GENERIC_READ,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr));need(pin.v!=INVALID_HANDLE_VALUE,"Nearby executable missing");BY_HANDLE_FILE_INFORMATION info{};need(GetFileInformationByHandle(pin,&info)&&!(info.dwFileAttributes&(FILE_ATTRIBUTE_REPARSE_POINT|FILE_ATTRIBUTE_DIRECTORY)),"Nearby executable shape");need(digestFile(pin,16*1024*1024)==OBSERVATORY_NEARBY_SHA256,"Nearby executable hash mismatch");auto cmd=obs::quoteArg(path);std::vector<wchar_t> mutableCmd(cmd.begin(),cmd.end());mutableCmd.push_back(0);STARTUPINFOW si{};si.cb=sizeof(si);PROCESS_INFORMATION pi{};need(CreateProcessW(path.c_str(),mutableCmd.data(),nullptr,nullptr,FALSE,0,nullptr,nullptr,&si,&pi),"Nearby launch failed");CloseHandle(pi.hThread);process=pi.hProcess;pid=pi.dwProcessId;
 }catch(...){MessageBoxW(owner,L"Nearby share is missing or its installed file did not match this build. Reinstall a verified package.",L"Nearby share",MB_OK|MB_ICONWARNING);}
}
#endif
}
