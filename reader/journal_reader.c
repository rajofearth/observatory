/* Actual Windows reader for the existing Blood collector's hex DPAPI line format.
   No collector modification, no network, no shell, stdout pipe only. */
#define WIN32_LEAN_AND_MEAN
#ifndef UNICODE
#define UNICODE
#endif
#include <windows.h>
#include <wincrypt.h>
#include <stdint.h>
#include <wchar.h>
#include <stdlib.h>
#include <stdio.h>
#include "journal_codec.h"
#define MAX_JOURNAL (64ULL*1024*1024)
#define MAX_OUTPUT (8ULL*1024*1024)
static int plain_line(HANDLE output,const uint8_t *line,size_t n,uint64_t *bytes){
 uint8_t cipher[OBS_MAX_HEX/2];size_t written=0;
 if(!obs_decode_hex(line,n,cipher,sizeof(cipher),&written))return 0;
 DATA_BLOB input={(DWORD)written,cipher},plain={0};
 BOOL ok=CryptUnprotectData(&input,NULL,NULL,NULL,NULL,CRYPTPROTECT_UI_FORBIDDEN,&plain);
 SecureZeroMemory(cipher,sizeof(cipher));
 if(!ok||!plain.pbData)return 0;
 int valid=obs_plain_json_record(plain.pbData,plain.cbData)&&*bytes+plain.cbData+1<=MAX_OUTPUT;DWORD sent=0,eol=0;
 if(valid)valid=WriteFile(output,plain.pbData,plain.cbData,&sent,NULL)&&sent==plain.cbData&&WriteFile(output,"\n",1,&eol,NULL)&&eol==1;
 if(valid)*bytes+=plain.cbData+1;
 SecureZeroMemory(plain.pbData,plain.cbData);LocalFree(plain.pbData);return valid;
}
static HANDLE open_scope(const wchar_t *raw,wchar_t *canonical,DWORD cap){
 if(!raw||wcslen(raw)<3||wcslen(raw)>3000||raw[1]!=L':'||raw[2]!=L'\\')return INVALID_HANDLE_VALUE;
 wchar_t full[4096];DWORD n=GetFullPathNameW(raw,4096,full,NULL);if(!n||n>=4096||full[1]!=L':'||full[2]!=L'\\')return INVALID_HANDLE_VALUE;
 while(n>3&&full[n-1]==L'\\')full[--n]=0;
 // Walk each component and reject reparse directories, including the final approved scope.
 for(DWORD i=3;i<=n;i++){if(i<n&&full[i]!=L'\\')continue;wchar_t save=full[i];full[i]=0;
   HANDLE h=CreateFileW(full,FILE_READ_ATTRIBUTES,FILE_SHARE_READ|FILE_SHARE_WRITE|FILE_SHARE_DELETE,NULL,OPEN_EXISTING,FILE_FLAG_BACKUP_SEMANTICS|FILE_FLAG_OPEN_REPARSE_POINT,NULL);
   full[i]=save;if(h==INVALID_HANDLE_VALUE)return INVALID_HANDLE_VALUE;
   BY_HANDLE_FILE_INFORMATION inf;BOOL ok=GetFileInformationByHandle(h,&inf)&&!(inf.dwFileAttributes&FILE_ATTRIBUTE_REPARSE_POINT)&&(inf.dwFileAttributes&FILE_ATTRIBUTE_DIRECTORY);
   if(!ok){CloseHandle(h);return INVALID_HANDLE_VALUE;}if(i==n){DWORD v=GetFinalPathNameByHandleW(h,canonical,cap,FILE_NAME_NORMALIZED|VOLUME_NAME_DOS);if(!v||v>=cap){CloseHandle(h);return INVALID_HANDLE_VALUE;}return h;}CloseHandle(h);
 }
 return INVALID_HANDLE_VALUE;
}
static int safe_prefix(const wchar_t*scope,const wchar_t*file){
 size_t n=wcslen(scope);if(n&&scope[n-1]==L'\\')return _wcsnicmp(scope,file,n)==0;
 return _wcsnicmp(scope,file,n)==0&&file[n]==L'\\';
}
int wmain(int argc,wchar_t **argv){
 if(argc!=4||(!wcscmp(argv[1],L"timeline")?0:wcscmp(argv[1],L"health"))||!obs_valid_day_ascii(argv[2]))return 10;
 HANDLE output=GetStdHandle(STD_OUTPUT_HANDLE);
 if(output==INVALID_HANDLE_VALUE||GetFileType(output)!=FILE_TYPE_PIPE)return 11;
 wchar_t scope[4096],path[4096],actual[4096];HANDLE dir=open_scope(argv[3],scope,4096);if(dir==INVALID_HANDLE_VALUE)return 12;
 int c=swprintf(path,4096,L"%ls%ls%ls-%ls.journal",scope,scope[wcslen(scope)-1]==L'\\'?L"":L"\\",argv[1],argv[2]);
 if(c<0||c>=4096){CloseHandle(dir);return 12;}
 HANDLE file=CreateFileW(path,GENERIC_READ,FILE_SHARE_READ|FILE_SHARE_WRITE|FILE_SHARE_DELETE,NULL,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,NULL);
 if(file==INVALID_HANDLE_VALUE){DWORD e=GetLastError();CloseHandle(dir);return e==ERROR_FILE_NOT_FOUND?2:13;}
 BY_HANDLE_FILE_INFORMATION info;LARGE_INTEGER size;DWORD v=GetFinalPathNameByHandleW(file,actual,4096,FILE_NAME_NORMALIZED|VOLUME_NAME_DOS);
 if(!v||v>=4096||!safe_prefix(scope,actual)||_wcsicmp(actual,path)!=0||!GetFileInformationByHandle(file,&info)||(info.dwFileAttributes&(FILE_ATTRIBUTE_REPARSE_POINT|FILE_ATTRIBUTE_DIRECTORY))||!GetFileSizeEx(file,&size)||size.QuadPart<0||(uint64_t)size.QuadPart>MAX_JOURNAL){CloseHandle(file);CloseHandle(dir);return 13;}
 uint8_t *line=malloc(OBS_MAX_HEX),block[8192];if(!line){CloseHandle(file);CloseHandle(dir);return 14;}
 // Read a bounded initial snapshot. A collector append after this snapshot remains for next refresh.
 size_t used=0;uint64_t remaining=(uint64_t)size.QuadPart,bytes=0,rows=0;int rc=0;
 while(remaining&&!rc){DWORD got=0,ask=(DWORD)(remaining<sizeof(block)?remaining:sizeof(block));if(!ReadFile(file,block,ask,&got,NULL)||!got||got>remaining){rc=15;break;}remaining-=got;
   for(DWORD i=0;i<got;i++){if(block[i]=='\n'){if(!plain_line(output,line,used,&bytes)){rc=16;break;}rows++;used=0;}else if(used>=OBS_MAX_HEX-1){rc=16;break;}else line[used++]=block[i];}}
 if(!rc){char trailer[128];int n=snprintf(trailer,sizeof(trailer),"{\"_reader\":{\"rows\":%llu,\"trailing_partial\":%s}}\n",(unsigned long long)rows,used?"true":"false");DWORD sent=0;if(n<0||n>127||!WriteFile(output,trailer,(DWORD)n,&sent,NULL)||sent!=(DWORD)n)rc=17;}
 SecureZeroMemory(line,OBS_MAX_HEX);free(line);SecureZeroMemory(block,sizeof(block));CloseHandle(file);CloseHandle(dir);return rc;
}
