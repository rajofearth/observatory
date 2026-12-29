#pragma once
#include "windows_reader.hpp"
#include "wire_fixture_result.hpp"
#include <bcrypt.h>
namespace obs {
inline WireFixtureResult verifyWireFixtureWindows(const std::wstring&path){
 need(path.size()>3&&path[1]==L':'&&path[2]==L'\\'&&path.find(L'"')==std::wstring::npos,"explicit synthetic fixture required");
 Handle file(CreateFileW(path.c_str(),GENERIC_READ,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr));need(file.v!=INVALID_HANDLE_VALUE,"synthetic file unavailable");
 BY_HANDLE_FILE_INFORMATION fi{};LARGE_INTEGER sz{};need(GetFileInformationByHandle(file,&fi)&&!(fi.dwFileAttributes&(FILE_ATTRIBUTE_DIRECTORY|FILE_ATTRIBUTE_REPARSE_POINT))&&GetFileSizeEx(file,&sz)&&sz.QuadPart==9899,"fixture size or type");
 // Keep file write/delete locked through helper execution. The fixed SHA identifies the public test vector only.
 std::vector<unsigned char>b(9899);DWORD got=0;need(ReadFile(file,b.data(),(DWORD)b.size(),&got,nullptr)&&got==b.size(),"fixture read");BCRYPT_ALG_HANDLE h=nullptr;
 auto status=BCryptOpenAlgorithmProvider(&h,BCRYPT_SHA256_ALGORITHM,nullptr,0);need(status>=0,"SHA provider unavailable");unsigned char digest[32]{};status=BCryptHash(h,nullptr,0,b.data(),(ULONG)b.size(),digest,sizeof(digest));BCryptCloseAlgorithmProvider(h,0);SecureZeroMemory(b.data(),b.size());need(status>=0,"fixture SHA failed");const char*hex="0123456789abcdef";std::string actual;for(auto c:digest){actual+=hex[c>>4];actual+=hex[c&15];}SecureZeroMemory(digest,sizeof(digest));need(actual=="d0413f81996f67c7289d691a9a2faefb7af524a6b57e66fa2cb43900447e4e","not the approved synthetic vector");
 wchar_t finalName[4096];DWORD n=GetFinalPathNameByHandleW(file,finalName,4096,FILE_NAME_NORMALIZED|VOLUME_NAME_DOS);need(n>4&&n<4096,"fixture canonical path");
 std::wstring resolved(finalName,n);need(resolved.rfind(L"\\\\?\\",0)==0&&resolved.size()<260,"fixture QA local path");resolved.erase(0,4);need(resolved.size()>3&&resolved[1]==L':'&&resolved[2]==L'\\',"fixture QA drive scope");for(auto c:resolved)need(c>=32&&c<127,"fixture QA path must be ASCII");auto r=runSiblingTool(L"Observatory-Relay-Native-WireQA-arm64.exe",{L"--relay-fixture",resolved},4096,15000);need(r.code==0,"offline fixture helper failed");return wireFixtureResult(r.output);
}
}
