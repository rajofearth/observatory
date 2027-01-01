#define WIN32_LEAN_AND_MEAN
#define NOMINMAX
#include <windows.h>
#include <shlobj.h>
#include <shobjidl.h>
#include <objidl.h>
#include <filesystem>
#include <iostream>
#include <string>
#include <memory>
#include <vector>
#include "../native-ui/core/windows_worker_ipc.hpp"
#include "nearby-host-pin.hpp"
#include "startup_registration.hpp"
namespace obswinui {
namespace {
using obs::need;
namespace fs=std::filesystem;
constexpr wchar_t ShortcutName[]=L"Observatory Nearby.lnk";
constexpr wchar_t HostName[]=L"Observatory-Nearby-Agent.exe";
constexpr wchar_t Marker[]=L"Observatory Nearby background agent (current user)";
constexpr size_t LinkCap=1024*1024;
template<class T> struct Com {
 T* ptr=nullptr;~Com(){if(ptr)ptr->Release();}T** out(){return &ptr;}T* operator->()const{return ptr;}
 Com()=default;Com(const Com&)=delete;Com& operator=(const Com&)=delete;
};
void hr(HRESULT result,const char* why){need(SUCCEEDED(result),why);}
bool same(const fs::path&a,const fs::path&b){return _wcsicmp(a.c_str(),b.c_str())==0;}
void localPath(const fs::path&p){need(p.is_absolute()&&p.native().size()<MAX_PATH&&p.native().size()>3&&p.native()[1]==L':'&&p.native()[2]==L'\\',"Ordinary local path required");}
// Shell Link may persist a valid 8.3 alias rather than the long local name.
// Accept only an existing, ordinary local short/long alias to the same exact
// path. Do not Resolve the link, expand variables or follow alternate targets.
bool sameLocalAlias(const fs::path& a,const fs::path& b){
 if(same(a,b))return true;
 try{localPath(a);localPath(b);if(a.native().find(L'%')!=std::wstring::npos||b.native().find(L'%')!=std::wstring::npos)return false;
  for(const auto& part:a)if(part==L"."||part==L"..")return false;
  for(const auto& part:b)if(part==L"."||part==L"..")return false;
  wchar_t aa[MAX_PATH]{},bb[MAX_PATH]{};const auto al=GetLongPathNameW(a.c_str(),aa,MAX_PATH),bl=GetLongPathNameW(b.c_str(),bb,MAX_PATH);
  return al>0&&al<MAX_PATH&&bl>0&&bl<MAX_PATH&&same(fs::path(aa),fs::path(bb));
 }catch(...){return false;}
}
fs::path currentStartup(){
 PWSTR raw=nullptr;auto h=SHGetKnownFolderPath(FOLDERID_Startup,KF_FLAG_DONT_VERIFY,nullptr,&raw);
 std::unique_ptr<wchar_t,decltype(&CoTaskMemFree)> path(raw,CoTaskMemFree);
 need(SUCCEEDED(h)&&raw,"Current-user Startup folder unavailable");return fs::path(raw);
}
fs::path expectedHost(){return fs::path(obs::siblingTool(HostName));}
void hostPin(const fs::path& host,obs::Handle& pin){
 localPath(host);need(host.filename()==HostName,"Exact agent filename");
 pin.v=CreateFileW(host.c_str(),GENERIC_READ,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr);
 BY_HANDLE_FILE_INFORMATION info{};
 need(pin.v!=INVALID_HANDLE_VALUE&&GetFileInformationByHandle(pin,&info)&&!(info.dwFileAttributes&(FILE_ATTRIBUTE_REPARSE_POINT|FILE_ATTRIBUTE_DIRECTORY)),"Pinned agent unavailable");
 need(obsui::digestFile(pin,16*1024*1024)==OBSERVATORY_PERSISTENT_HOST_SHA256,"Agent hash mismatch");
}
void directoryPin(const fs::path& folder,obs::Handle& pin){
 localPath(folder);pin.v=CreateFileW(folder.c_str(),FILE_READ_ATTRIBUTES,FILE_SHARE_READ|FILE_SHARE_WRITE,nullptr,OPEN_EXISTING,FILE_FLAG_BACKUP_SEMANTICS|FILE_FLAG_OPEN_REPARSE_POINT,nullptr);
 BY_HANDLE_FILE_INFORMATION info{};need(pin.v!=INVALID_HANDLE_VALUE&&GetFileInformationByHandle(pin,&info)&&(info.dwFileAttributes&FILE_ATTRIBUTE_DIRECTORY)&&!(info.dwFileAttributes&FILE_ATTRIBUTE_REPARSE_POINT),"Startup folder unavailable or redirected");
}
void makeLink(Com<IShellLinkW>& link){hr(CoCreateInstance(CLSID_ShellLink,nullptr,CLSCTX_INPROC_SERVER,IID_PPV_ARGS(link.out())),"Shell link activation");}
void memoryStream(Com<IStream>& stream){hr(CreateStreamOnHGlobal(nullptr,TRUE,stream.out()),"Memory stream");}
void seekStart(IStream* stream){LARGE_INTEGER pos{};hr(stream->Seek(pos,STREAM_SEEK_SET,nullptr),"Stream seek");}
std::vector<unsigned char> encodeLink(const fs::path& target,const std::wstring& arguments=L""){
 Com<IShellLinkW> link;makeLink(link);
 hr(link->SetPath(target.c_str()),"Target path");hr(link->SetArguments(arguments.c_str()),"Arguments");hr(link->SetWorkingDirectory(target.parent_path().c_str()),"Working directory");hr(link->SetDescription(Marker),"Description");hr(link->SetShowCmd(SW_SHOWNORMAL),"Show mode");
 Com<IShellLinkDataList> flags;hr(link->QueryInterface(IID_PPV_ARGS(flags.out())),"Link flags");DWORD value=0;hr(flags->GetFlags(&value),"Link flags read");value|=SLDF_FORCE_NO_LINKTRACK;hr(flags->SetFlags(value),"Disable distributed link tracking");
 Com<IPersistStream> persistence;hr(link->QueryInterface(IID_PPV_ARGS(persistence.out())),"Link persistence");
 Com<IStream> stream;memoryStream(stream);hr(persistence->Save(stream.ptr,TRUE),"Link serialize");
 STATSTG st{};hr(stream->Stat(&st,STATFLAG_NONAME),"Link stream length");need(st.cbSize.QuadPart>0&&st.cbSize.QuadPart<=LinkCap,"Link size");seekStart(stream.ptr);
 std::vector<unsigned char> b(size_t(st.cbSize.QuadPart));ULONG got=0;hr(stream->Read(b.data(),ULONG(b.size()),&got),"Link stream read");need(got==b.size(),"Link stream incomplete");return b;
}
bool exactLink(HANDLE file,const fs::path& host,std::string* reason=nullptr){
 try{
  BY_HANDLE_FILE_INFORMATION info{};LARGE_INTEGER sz{};need(GetFileInformationByHandle(file,&info)&&!(info.dwFileAttributes&(FILE_ATTRIBUTE_REPARSE_POINT|FILE_ATTRIBUTE_DIRECTORY))&&GetFileSizeEx(file,&sz)&&sz.QuadPart>0&&sz.QuadPart<=LinkCap,"Link file type");
  std::vector<unsigned char> b(size_t(sz.QuadPart));DWORD got=0;need(ReadFile(file,b.data(),DWORD(b.size()),&got,nullptr)&&got==b.size(),"Link read");
  Com<IStream> stream;memoryStream(stream);ULONG written=0;hr(stream->Write(b.data(),ULONG(b.size()),&written),"Link memory write");need(written==b.size(),"Link memory incomplete");seekStart(stream.ptr);
  Com<IShellLinkW> link;makeLink(link);Com<IPersistStream> persistence;hr(link->QueryInterface(IID_PPV_ARGS(persistence.out())),"Link persistence");hr(persistence->Load(stream.ptr),"Link decode");
  // Never Resolve(): read only the existing raw target/arguments/metadata.
  std::wstring target(32768,L'\0'),arguments(32768,L'\0'),working(32768,L'\0'),description(1024,L'\0');
  WIN32_FIND_DATAW data{};hr(link->GetPath(target.data(),int(target.size()),&data,SLGP_RAWPATH),"Raw target");hr(link->GetArguments(arguments.data(),int(arguments.size())),"Raw arguments");hr(link->GetWorkingDirectory(working.data(),int(working.size())),"Raw working directory");hr(link->GetDescription(description.data(),int(description.size())),"Raw description");
  target.resize(wcsnlen(target.c_str(),target.size()));arguments.resize(wcsnlen(arguments.c_str(),arguments.size()));working.resize(wcsnlen(working.c_str(),working.size()));description.resize(wcsnlen(description.c_str(),description.size()));
  Com<IShellLinkDataList> flags;hr(link->QueryInterface(IID_PPV_ARGS(flags.out())),"Link flags");DWORD v=0;hr(flags->GetFlags(&v),"Link flags");
  constexpr DWORD unsafe=SLDF_HAS_EXP_SZ|SLDF_RUN_IN_SEPARATE|SLDF_HAS_DARWINID|SLDF_RUNAS_USER|SLDF_FORCE_UNCNAME|SLDF_RUN_WITH_SHIMLAYER;
  int show=0;hr(link->GetShowCmd(&show),"Show mode");
  need(!(v&unsafe),"Link has unsafe flags");need((v&SLDF_FORCE_NO_LINKTRACK)!=0,"Link tracking flag lost");need(arguments.empty(),"Link arguments differ");need(description==Marker,"Link description differs");need(show==SW_SHOWNORMAL,"Link show mode differs");need(sameLocalAlias(fs::path(target),host),"Link target differs");need(sameLocalAlias(fs::path(working),host.parent_path()),"Link working directory differs");return true;
 }catch(const std::exception& e){if(reason)*reason=e.what();return false;}catch(...){if(reason)*reason="Unknown link validation failure";return false;}
}
fs::path randomChild(const fs::path& parent,const wchar_t* prefix){
 GUID id{};hr(CoCreateGuid(&id),"Temporary identity");wchar_t text[40]{};need(StringFromGUID2(id,text,40)>0,"Temporary identity string");return parent/(std::wstring(prefix)+text+L".tmp");
}
void removeHandle(HANDLE h){FILE_DISPOSITION_INFO d{TRUE};need(SetFileInformationByHandle(h,FileDispositionInfo,&d,sizeof(d)),"Exact entry removal failed");}
void createLink(const fs::path& folder,const fs::path& dest,const fs::path& target,const std::wstring& args=L"",bool requireExact=true){
 auto b=encodeLink(target,args);auto temp=randomChild(folder,L".observatory-startup-");
 obs::Handle h(CreateFileW(temp.c_str(),GENERIC_READ|GENERIC_WRITE|DELETE,FILE_SHARE_READ,nullptr,CREATE_NEW,FILE_ATTRIBUTE_NORMAL|FILE_FLAG_WRITE_THROUGH,nullptr));
 need(h.v!=INVALID_HANDLE_VALUE,"Temporary entry creation");
 try{
  DWORD written=0;need(WriteFile(h,b.data(),DWORD(b.size()),&written,nullptr)&&written==b.size()&&FlushFileBuffers(h),"Shortcut write");
  LARGE_INTEGER beginning{};need(SetFilePointerEx(h,beginning,nullptr,FILE_BEGIN),"Shortcut seek");
  if(requireExact){std::string reason;const bool exact=exactLink(h,target,&reason);need(exact,reason.c_str());}
  auto path=dest.native();size_t bytes=path.size()*sizeof(wchar_t);std::vector<unsigned char> rename(sizeof(FILE_RENAME_INFO)+bytes+sizeof(wchar_t));
  auto* ri=reinterpret_cast<FILE_RENAME_INFO*>(rename.data());ri->ReplaceIfExists=FALSE;ri->RootDirectory=nullptr;ri->FileNameLength=DWORD(bytes);memcpy(ri->FileName,path.data(),bytes);
  need(SetFileInformationByHandle(h,FileRenameInfo,ri,DWORD(rename.size())),"Shortcut exists or cannot be atomically installed");
 }catch(...){try{removeHandle(h);}catch(...){}throw;}
}
bool verifiedHost(const fs::path& host){try{obs::Handle pin;hostPin(host,pin);return true;}catch(...){return false;}}
bool missing(DWORD e){return e==ERROR_FILE_NOT_FOUND||e==ERROR_PATH_NOT_FOUND;}
StartupStatus inspect(const fs::path& folder,const fs::path& host){
 obs::Handle dir;directoryPin(folder,dir);auto path=folder/ShortcutName;
 obs::Handle file(CreateFileW(path.c_str(),GENERIC_READ,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr));
 if(file.v==INVALID_HANDLE_VALUE){if(!missing(GetLastError()))return {};bool valid=verifiedHost(host);return {valid?StartupState::Off:StartupState::Unavailable,false,valid};}
 if(!exactLink(file,host))return {StartupState::Conflict,false,false};
 bool valid=verifiedHost(host);return {valid?StartupState::Registered:StartupState::Stale,true,true};
}
StartupStatus change(const fs::path& folder,const fs::path& host,bool enable){
 obs::Handle directory;directoryPin(folder,directory);auto dest=folder/ShortcutName;
 if(enable){
  // Pin executable while writing and verifying the shortcut; no launch.
  obs::Handle pin;hostPin(host,pin);
  auto current=inspect(folder,host);if(current.state==StartupState::Registered)return current;
  need(current.state==StartupState::Off,"Existing entry is not ours");
  createLink(folder,dest,host);
 }else{
  obs::Handle file(CreateFileW(dest.c_str(),GENERIC_READ|DELETE,FILE_SHARE_READ,nullptr,OPEN_EXISTING,FILE_FLAG_OPEN_REPARSE_POINT,nullptr));
  if(file.v==INVALID_HANDLE_VALUE){need(missing(GetLastError()),"Exact entry unavailable");}
  else{need(exactLink(file,host),"Existing entry is not ours");removeHandle(file);}
 }
 return inspect(folder,host);
}
}
StartupStatus startupStatus()noexcept{try{return inspect(currentStartup(),expectedHost());}catch(...){return {};}}
StartupStatus setStartup(bool enable)noexcept{try{return change(currentStartup(),expectedHost(),enable);}catch(...){return startupStatus();}}
bool startupRegistrationSelfTest()noexcept{
 fs::path test;bool ownFixture=false;
 try{
  wchar_t path[MAX_PATH]{};need(GetTempPathW(MAX_PATH,path)>0,"Temporary directory");test=randomChild(fs::path(path),L"Observatory-Startup-Synthetic-");need(fs::create_directory(test),"Create explicit fixture");ownFixture=true;
  auto folder=test/L"Startup",host=test/HostName;need(fs::create_directory(folder),"Create fixture Startup");
  auto real=expectedHost();obs::Handle pinned;hostPin(real,pinned);need(CopyFileW(real.c_str(),host.c_str(),TRUE),"Copy exact pinned executable");
  auto sentinel=folder/L"unrelated.txt";{obs::Handle f(CreateFileW(sentinel.c_str(),GENERIC_WRITE,0,nullptr,CREATE_NEW,FILE_ATTRIBUTE_NORMAL,nullptr));need(f.v!=INVALID_HANDLE_VALUE,"Fixture sentinel");}
  need(inspect(folder,host).state==StartupState::Off,"Default Off");
  need(change(folder,host,true).state==StartupState::Registered,"Enable exact");
  need(change(folder,host,true).state==StartupState::Registered,"Idempotent");
  need(change(folder,host,false).state==StartupState::Off&&fs::exists(sentinel),"Disable exact only");
  auto dest=folder/ShortcutName;createLink(folder,dest,host,L"--unexpected",false);
  need(inspect(folder,host).state==StartupState::Conflict,"Argument rejection");
  bool rejected=false;try{change(folder,host,false);}catch(...){rejected=true;}need(rejected&&fs::exists(dest),"Preserve conflicting link");
  rejected=false;try{change(folder,host,true);}catch(...){rejected=true;}need(rejected&&fs::exists(dest),"No overwrite");
  fs::remove(dest);
  auto foreign=test/L"Different.exe";need(CopyFileW(real.c_str(),foreign.c_str(),TRUE),"Synthetic different target");createLink(folder,dest,foreign);
  need(inspect(folder,host).state==StartupState::Conflict,"Wrong target rejected");rejected=false;try{change(folder,host,false);}catch(...){rejected=true;}need(rejected&&fs::exists(dest),"Wrong target kept");fs::remove(dest);
  need(change(folder,host,true).state==StartupState::Registered,"Re-enable exact");
  {obs::Handle f(CreateFileW(host.c_str(),FILE_APPEND_DATA,0,nullptr,OPEN_EXISTING,0,nullptr));DWORD n=0;unsigned char x=1;need(f.v!=INVALID_HANDLE_VALUE&&WriteFile(f,&x,1,&n,nullptr)&&n==1,"Synthetic tamper");}
  need(inspect(folder,host).state==StartupState::Stale,"Changed host detected");
  need(!change(folder,host,false).registered&&!fs::exists(dest),"Stale exact entry removed");
  rejected=false;try{change(folder,host,true);}catch(...){rejected=true;}need(rejected&&!fs::exists(dest)&&fs::exists(sentinel),"Hash mismatch blocks registration");
  fs::remove_all(test);return true;
 }catch(const std::exception& e){std::cerr<<"Startup synthetic fixture: "<<e.what()<<"\n";if(ownFixture)try{fs::remove_all(test);}catch(...){}return false;}catch(...){std::cerr<<"Startup synthetic fixture: unknown failure\n";if(ownFixture)try{fs::remove_all(test);}catch(...){}return false;}
}
}
