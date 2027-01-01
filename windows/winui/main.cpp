// Native WinUI 3 presentation. Layout and controls are built from official
// WinUI APIs, not painted Win32, embedded web content or a replicated old UI.
// Inspired by Microsoft's MIT programmatic C++/WinRT sample; attribution in README.
#include <winsock2.h>
#include <windows.h>
#include <appmodel.h>
#include <dwmapi.h>
#ifdef GetCurrentTime
#undef GetCurrentTime
#endif
#include <shellapi.h>
#include <shobjidl.h>
#include <microsoft.ui.xaml.window.h>
#include <winrt/Windows.Foundation.h>
#include <winrt/Windows.Foundation.Collections.h>
#include <winrt/Windows.UI.Core.h>
#include <winrt/Windows.UI.Text.h>
#include <winrt/Windows.UI.Xaml.Interop.h>
#include <winrt/Windows.Storage.Streams.h>
#include <winrt/Microsoft.UI.Xaml.Media.Imaging.h>
#include <winrt/Microsoft.UI.Xaml.h>
#include <winrt/Microsoft.UI.Xaml.Controls.h>
#include <winrt/Microsoft.UI.Xaml.Controls.Primitives.h>
#include <winrt/Microsoft.UI.Xaml.Markup.h>
#include <winrt/Microsoft.UI.Xaml.XamlTypeInfo.h>
#include <winrt/Microsoft.UI.Xaml.Media.h>
#include <winrt/Microsoft.UI.Dispatching.h>
#include <winrt/Microsoft.Windows.AppNotifications.h>
#include <winrt/Microsoft.Windows.AppNotifications.Builder.h>
#include <WindowsAppSDK-VersionInfo.h>
#include <chrono>
#include <ctime>
#include <iterator>
#include <map>
#include <unordered_map>
#include <set>
#include <memory>
#include <thread>
#include <fstream>
#include <iomanip>
#include <sstream>
#include <algorithm>
#include "nearby_ipc_session.hpp"
#include "startup_registration.hpp"
#include "../data-provider/dashboard_windows.hpp"
#include "../native-ui/core/windows_file_dialog.hpp"
#include "../native-ui/core/journal_ui_model.hpp"
#include "../native-ui/core/media_download_ui.hpp"
#include "../native-ui/core/pc_share_ui.hpp"
extern "C" {HRESULT __stdcall MddBootstrapInitialize2(UINT32,PCWSTR,PACKAGE_VERSION,UINT32) noexcept;void __stdcall MddBootstrapShutdown() noexcept;}
using namespace winrt;
using namespace winrt::Microsoft::UI::Xaml;
using namespace winrt::Microsoft::UI::Xaml::Controls;
using namespace winrt::Microsoft::UI::Dispatching;
using winrt::Windows::Foundation::IInspectable;
namespace {
std::wstring smokeTrace;
void traceStage(const char* stage,uint32_t code=0) noexcept{
 if(smokeTrace.empty())return;
 try{std::ofstream out(std::filesystem::path(smokeTrace),std::ios::app);out<<stage<<" code=0x"<<std::hex<<code<<"\n";out.flush();}catch(...){}
}
void initSmokeTrace(){
 int count=0;auto args=CommandLineToArgvW(GetCommandLineW(),&count);if(!args)return;
 for(int i=1;i+1<count;i++)if(wcscmp(args[i],L"--ui-smoke")==0||wcscmp(args[i],L"--framework-base-probe")==0){smokeTrace=std::wstring(args[i+1])+L".trace";break;}
 LocalFree(args);
}
// Hosted synthetic fixture only: capture the actual visible native window.
// No desktop-wide output or capture of real user data is permitted.
bool captureFixtureWindow(HWND window,const std::filesystem::path& output){
 if(!window||GetForegroundWindow()!=window||!IsWindowVisible(window))return false;
 RECT r{};if(FAILED(DwmGetWindowAttribute(window,DWMWA_EXTENDED_FRAME_BOUNDS,&r,sizeof(r)))&&!GetWindowRect(window,&r))return false;
 int w=r.right-r.left,h=r.bottom-r.top;if(w<320||h<240||w>4096||h>4096)return false;
 const int sx=GetSystemMetrics(SM_XVIRTUALSCREEN),sy=GetSystemMetrics(SM_YVIRTUALSCREEN);
 if(r.left<sx||r.top<sy||r.right>sx+GetSystemMetrics(SM_CXVIRTUALSCREEN)||r.bottom>sy+GetSystemMetrics(SM_CYVIRTUALSCREEN))return false;
 HDC screen=GetDC(nullptr);if(!screen)return false;HDC copy=CreateCompatibleDC(screen);HBITMAP bitmap=copy?CreateCompatibleBitmap(screen,w,h):nullptr;
 if(!bitmap){if(copy)DeleteDC(copy);ReleaseDC(nullptr,screen);return false;}
 auto old=SelectObject(copy,bitmap);BOOL copied=BitBlt(copy,0,0,w,h,screen,r.left,r.top,SRCCOPY|CAPTUREBLT);SelectObject(copy,old);
 BITMAPINFO details{};details.bmiHeader.biSize=sizeof(BITMAPINFOHEADER);details.bmiHeader.biWidth=w;details.bmiHeader.biHeight=h;details.bmiHeader.biPlanes=1;details.bmiHeader.biBitCount=32;details.bmiHeader.biCompression=BI_RGB;
 std::vector<unsigned char> pixels(size_t(w)*size_t(h)*4);auto got=copied?GetDIBits(copy,bitmap,0,UINT(h),pixels.data(),&details,DIB_RGB_COLORS):0;DeleteObject(bitmap);DeleteDC(copy);ReleaseDC(nullptr,screen);
 if(got!=h)return false;
 // A compositor/remote-session black frame is not a screenshot success.
 std::set<uint32_t> colors;for(size_t i=0;i<pixels.size();i+=4*97){uint32_t rgb=uint32_t(pixels[i])|uint32_t(pixels[i+1])<<8|uint32_t(pixels[i+2])<<16;colors.insert(rgb);if(colors.size()>12)break;}
 if(colors.size()<=12)return false;
 BITMAPFILEHEADER file{};file.bfType=0x4d42;file.bfOffBits=sizeof(file)+sizeof(BITMAPINFOHEADER);file.bfSize=file.bfOffBits+DWORD(pixels.size());
 std::ofstream out(output,std::ios::binary);out.write(reinterpret_cast<const char*>(&file),sizeof(file));out.write(reinterpret_cast<const char*>(&details.bmiHeader),sizeof(BITMAPINFOHEADER));out.write(reinterpret_cast<const char*>(pixels.data()),std::streamsize(pixels.size()));out.flush();return bool(out);
}
void sizeFixtureWindow(HWND h){RECT area{};if(SystemParametersInfoW(SPI_GETWORKAREA,0,&area,0)){int width=std::min(1120,int(area.right-area.left)),height=std::min(800,int(area.bottom-area.top));SetWindowPos(h,HWND_TOP,area.left+std::max(0,(int(area.right-area.left)-width)/2),area.top+std::max(0,(int(area.bottom-area.top)-height)/2),width,height,SWP_SHOWWINDOW);SetForegroundWindow(h);}}
hstring hs(const std::wstring& s){return hstring(s);}
hstring hs(const std::string& s){return to_hstring(s);}
TextBlock label(const hstring& text,double size=14,bool bold=false,bool quiet=false){
 TextBlock t;t.Text(text);t.FontSize(size);t.TextWrapping(TextWrapping::Wrap);
 if(bold)t.FontWeight(Windows::UI::Text::FontWeight{600});if(quiet)t.Opacity(.72);return t;
}
void text(TextBlock const& t,const hstring& s){if(t.Text()!=s)t.Text(s);}
void visible(UIElement const& t,bool show){auto v=show?Visibility::Visible:Visibility::Collapsed;if(t.Visibility()!=v)t.Visibility(v);}
void enable(Control const& c,bool on){if(c.IsEnabled()!=on)c.IsEnabled(on);}
Button action(hstring caption,bool primary=false){
 Button b;b.Content(box_value(caption));b.MinHeight(36);
 if(primary){try{auto style=Application::Current().Resources().Lookup(box_value(L"AccentButtonStyle"));if(style)b.Style(style.as<Style>());}catch(...){}}
 return b;
}
StackPanel pagePanel(){StackPanel p;p.Spacing(16);p.Padding(Thickness{30,24,30,28});p.MaxWidth(1100);p.HorizontalAlignment(HorizontalAlignment::Stretch);return p;}
ScrollViewer scroll(StackPanel const& panel){ScrollViewer sc;sc.VerticalScrollBarVisibility(ScrollBarVisibility::Auto);sc.HorizontalScrollBarVisibility(ScrollBarVisibility::Disabled);sc.Content(panel);return sc;}
StackPanel horizontal(double spacing=12){StackPanel p;p.Orientation(Orientation::Horizontal);p.Spacing(spacing);return p;}
std::wstring bytes(uint64_t n){const wchar_t* unit[]={L"B",L"KiB",L"MiB",L"GiB"};double d=double(n);unsigned i=0;while(d>=1024&&i<3){d/=1024;++i;}std::wostringstream s;s<<std::fixed<<std::setprecision(i?1:0)<<d<<L" "<<unit[i];return s.str();}
std::wstring duration(int64_t ms){auto min=ms/60000;if(min==0&&ms>0)return L"<1 min";return std::to_wstring(min/60)+L"h "+std::to_wstring(min%60)+L"m";}
std::wstring localDay(){auto t=std::chrono::system_clock::to_time_t(std::chrono::system_clock::now()+std::chrono::seconds(19800));tm value{};gmtime_s(&value,&t);wchar_t b[16]{};wcsftime(b,16,L"%Y-%m-%d",&value);return b;}
int64_t nowMs(){return std::chrono::duration_cast<std::chrono::milliseconds>(std::chrono::system_clock::now().time_since_epoch()).count();}
std::wstring clockText(int64_t ms){std::time_t t=ms/1000+19800;tm value{};gmtime_s(&value,&t);wchar_t b[12]{};wcsftime(b,12,L"%H:%M",&value);return b;}
struct ComPick{IFileOpenDialog* dialog=nullptr;IShellItemArray* items=nullptr;~ComPick(){if(items)items->Release();if(dialog)dialog->Release();}};
std::vector<std::filesystem::path> pickFiles(HWND owner,bool folder=false){
 ComPick p;check_hresult(CoCreateInstance(CLSID_FileOpenDialog,nullptr,CLSCTX_INPROC_SERVER,IID_PPV_ARGS(&p.dialog)));
 DWORD options=0;check_hresult(p.dialog->GetOptions(&options));check_hresult(p.dialog->SetOptions(options|FOS_FORCEFILESYSTEM|FOS_NOCHANGEDIR|(folder?FOS_PICKFOLDERS:(FOS_FILEMUSTEXIST|FOS_ALLOWMULTISELECT))));
 p.dialog->SetTitle(folder?L"Choose collector journal folder":L"Choose files to share");
 auto hr=p.dialog->Show(owner);if(hr==HRESULT_FROM_WIN32(ERROR_CANCELLED))return {};check_hresult(hr);check_hresult(p.dialog->GetResults(&p.items));
 DWORD n=0;check_hresult(p.items->GetCount(&n));if(n>16)throw hresult_error(E_INVALIDARG,L"Choose at most 16 files.");
 std::vector<std::filesystem::path> out;for(DWORD i=0;i<n;i++){com_ptr<IShellItem> item;check_hresult(p.items->GetItemAt(i,item.put()));PWSTR raw=nullptr;check_hresult(item->GetDisplayName(SIGDN_FILESYSPATH,&raw));out.emplace_back(raw);CoTaskMemFree(raw);}return out;
}
struct StableList {
 ListView view{nullptr};Windows::Foundation::Collections::IObservableVector<IInspectable> rows{nullptr};
 std::vector<std::wstring> values;
 void init(){view=ListView();rows=single_threaded_observable_vector<IInspectable>();view.ItemsSource(rows);view.SelectionMode(ListViewSelectionMode::None);}
 // No Clear() or ItemSource replacement; only changed positions are touched.
 void apply(const std::vector<std::wstring>& next){
  if(next==values)return;size_t common=std::min(next.size(),values.size());
  for(size_t i=0;i<common;i++)if(next[i]!=values[i])rows.SetAt(uint32_t(i),box_value(hs(next[i])));
  while(rows.Size()>next.size())rows.RemoveAtEnd();
  for(size_t i=common;i<next.size();i++)rows.Append(box_value(hs(next[i])));
  values=next;
 }
};
struct Route {const wchar_t* name;Symbol icon;};
constexpr Route routes[]={{L"Your day",Symbol::Home},{L"Timeline",Symbol::Clock},{L"Apps",Symbol::AllApps},{L"Device health",Symbol::View},{L"Movement",Symbol::Map},{L"Devices",Symbol::Contact},{L"Journal",Symbol::Audio},{L"Media and files",Symbol::Pictures},{L"Transfers",Symbol::Share},{L"Privacy and access",Symbol::Setting},{L"Paired stats",Symbol::Library},{L"Share PC day",Symbol::Document},{L"Nearby share",Symbol::Send}};
}
struct App : ApplicationT<App,winrt::Microsoft::UI::Xaml::Markup::IXamlMetadataProvider> {
 using IXamlType=winrt::Microsoft::UI::Xaml::Markup::IXamlType;
 // Built-in Fluent control templates use their own XAML types. The simple
 // official unstyled sample can return null; the styled product cannot.
 using ControlMetadata=winrt::Microsoft::UI::Xaml::XamlTypeInfo::XamlControlsXamlMetaDataProvider;
 ControlMetadata controlMetadata{nullptr};
 ControlMetadata metadata(){if(!controlMetadata){traceStage("control metadata activation");controlMetadata=ControlMetadata();traceStage("control metadata ready");}return controlMetadata;}
 IXamlType GetXamlType(Windows::UI::Xaml::Interop::TypeName const& name){return metadata().GetXamlType(name);}
 IXamlType GetXamlType(hstring const& name){return metadata().GetXamlType(name);}
 com_array<winrt::Microsoft::UI::Xaml::Markup::XmlnsDefinition> GetXmlnsDefinitions(){return metadata().GetXmlnsDefinitions();}
 Window window{nullptr};NavigationView nav{nullptr};DispatcherQueueTimer timer{nullptr},dashboardTimer{nullptr};
 std::vector<ScrollViewer> pages;std::vector<NavigationViewItem> navItems;
 std::vector<TextBlock> status;
 TextBlock todayHeader{nullptr},usedText{nullptr},coverageText{nullptr},phoneText{nullptr},cpuText{nullptr},batteryText{nullptr},memoryText{nullptr};
 StableList timeline,apps,appDetails,health,devices,movement,paired,queue;
 ComboBox phonePicker{nullptr};size_t currentRoute=SIZE_MAX;uint64_t generation=0,lastRevision=0;
 std::vector<obsstats::Meta> phoneMeta;bool selectingPhone=false;
 std::shared_ptr<const obsdash::DashboardSnapshot> latestDashboard;
 bool actionBusy=false;std::shared_ptr<std::atomic_bool> cancelAction;
 TextBlock journalActionStatus{nullptr},mediaActionStatus{nullptr},transferActionStatus{nullptr},deviceActionStatus{nullptr},shareActionStatus{nullptr},statsActionStatus{nullptr};
 ComboBox journalPick{nullptr},journalInboxPick{nullptr},mediaPick{nullptr},mediaControlPick{nullptr},relayPeerPick{nullptr},queuePick{nullptr},inboxPick{nullptr},sharePeerPick{nullptr},statsInboxPick{nullptr},shareQueuePick{nullptr};
 TextBox ownerFingerprint{nullptr},deviceLabel{nullptr};CheckBox shareApps{nullptr};
 StableList journalDetails,mediaRows;
 std::vector<obsjournal::Session> journalSessions;obsui::InboxPage journalInbox,relayInbox,mediaControls,statsInbox;
 std::optional<obsjournal::Session> detailSession;std::optional<int64_t> journalNext;std::vector<obsshare::Outgoing> shareOutgoing;Image mediaPreview{nullptr};
 obsmedia::Ui mediaState;std::optional<obsmedia::DownloadDisplay> download;
 std::vector<obsui::Peer> relayPeers,sharePeers;std::optional<obsui::Candidate> pendingEnrollment;
 void runAction(obs::J,DWORD,TextBlock,std::function<void(const obs::J&)>);
 void addCommand(StackPanel const&,hstring,TextBlock,std::function<void()>);
 void initDeviceActions(StackPanel const&);void initJournalActions(StackPanel const&);void initMediaActions(StackPanel const&);void initTransferActions(StackPanel const&);void initShareActions(StackPanel const&);void initStatsActions(StackPanel const&);
 void loadMedia(size_t offset=0);fire_and_forget showThumbnail(obsmedia::Item,obs::J);void readJournal(const obsjournal::Session&,std::optional<int64_t> after={});void mediaRequest(std::string target,std::string cursor="");void loadDownload();void relayFile(bool send);void syncRelayChoices(const obsdash::DashboardSnapshot&);
 obsui::Model relayModel()const;
 void stopWaiting(){if(cancelAction)cancelAction->store(true);}
 void cancelAndClose(){if(cancelAction)cancelAction->store(true);}

 TextBox date{nullptr};TextBlock scopeText{nullptr};Button refreshButton{nullptr};
 std::wstring selectedDate=localDay(),scopeOverride;bool fixture=false,smoke=false,loading=false,frameworkProbe=false;
 std::wstring smokePath;
 std::shared_ptr<obswinui::PersistentNearbySession> nearby;std::shared_ptr<const obswinui::NearbySnapshot> lastNearby;
 ToggleSwitch nearbySwitch{nullptr},pauseSwitch{nullptr};Button chooseButton{nullptr},moreButton{nullptr},pauseButton{nullptr};
 StackPanel peerRows{nullptr},nearbyFilesPanel{nullptr},transferPanel{nullptr},queuedPanel{nullptr};
 TextBlock nearbyStatus{nullptr},filesHeading{nullptr},peerHeading{nullptr},peerEmpty{nullptr},transferTitle{nullptr},transferDetail{nullptr},totalLabel{nullptr};
 ProgressBar fileBar{nullptr},totalBar{nullptr};InfoBar receipt{nullptr};StableList files,queuedFiles;
 MenuFlyout moreFlyout{nullptr};MenuFlyoutSubItem trustedMenu{nullptr},outgoingMenu{nullptr};MenuFlyoutItem pauseMenu{nullptr},tailnetMenu{nullptr};
 std::map<std::string,Button> peerButtons;std::vector<obswinui::NearbyPeer> displayedPeers;
 std::vector<obswinui::NearbyTrusted> displayedTrusted;std::vector<obswinui::NearbyOutgoing> displayedOutgoing;std::string activePrompt;uint64_t lastReceipt=0;bool notificationsRegistered=false;
 bool updatingNearby=false,pairAttached=false;
 ToggleSwitch startupSwitch{nullptr};TextBlock startupHint{nullptr};bool startupUpdating=false,startupBusy=false;
std::shared_ptr<obsdash::DashboardProvider> provider;
 HWND owner(){auto native=window.as<::IWindowNative>();HWND h{};check_hresult(native->get_WindowHandle(&h));return h;}
 void parseArgs(){
  int count=0;auto argv=CommandLineToArgvW(GetCommandLineW(),&count);if(!argv)return;
  for(int i=1;i<count;i++){std::wstring arg=argv[i];if(arg==L"--fixture")fixture=true;else if(arg==L"--ui-smoke"&&i+1<count){fixture=true;smoke=true;smokePath=argv[++i];}else if(arg==L"--framework-base-probe"&&i+1<count){fixture=true;frameworkProbe=true;smokePath=argv[++i];}else if(arg==L"--collector-scope"&&i+1<count)scopeOverride=argv[++i];else if(arg==L"--date"&&i+1<count)selectedDate=argv[++i];}
  LocalFree(argv);
 }
 void routeTo(size_t i){if(i>=pages.size()||currentRoute==i)return;
  currentRoute=i;nav.Content(pages[i]);if(nav.SelectedItem()!=navItems[i])nav.SelectedItem(navItems[i]);
  if(nearby&&!fixture){pairAttached=i==12;nearby->attachPairUi(pairAttached);}if(i==9)refreshStartup();
 }
 StackPanel newPage(size_t i,hstring initial=L""){
  traceStage("build route",static_cast<uint32_t>(i));auto p=pagePanel();p.Children().Append(label(routes[i].name,28,true));
  auto st=label(initial,14,false,true);p.Children().Append(st);status.push_back(st);pages.push_back(scroll(p));return p;
 }
 void buildOverview(){
  auto p=newPage(0,L"Reading local sources…");
  auto commands=horizontal();date=TextBox();date.Header(box_value(L"Date (YYYY-MM-DD)"));date.Text(hs(selectedDate));date.Width(166);commands.Children().Append(date);
  refreshButton=action(L"Refresh");refreshButton.VerticalAlignment(VerticalAlignment::Bottom);refreshButton.Click([this](auto&&,auto&&){selectedDate=date.Text().c_str();refresh();});commands.Children().Append(refreshButton);
  auto scopeButton=action(L"Choose source");scopeButton.VerticalAlignment(VerticalAlignment::Bottom);scopeButton.Click([this](auto&&,auto&&){try{auto paths=pickFiles(owner(),true);if(!paths.empty()){scopeOverride=paths[0].wstring();resetProvider();refresh();}}catch(...){text(status[0],L"Could not choose the journal folder.");}});commands.Children().Append(scopeButton);p.Children().Append(commands);
  scopeText=label(L"",12,false,true);p.Children().Append(scopeText);
  auto metrics=horizontal(28);
  auto metric=[&](hstring name,TextBlock& value){StackPanel col;col.Spacing(6);col.MinWidth(125);col.Children().Append(label(name,13,false,true));value=label(L"—",28,true);col.Children().Append(value);metrics.Children().Append(col);};
  metric(L"PC active time",usedText);metric(L"Observed coverage",coverageText);metric(L"Phone screen time",phoneText);p.Children().Append(metrics);
  p.Children().Append(label(L"Top applications",20,true));p.Children().Append(apps.view);
 }
 void applyStartup(obswinui::StartupStatus const& s){
  using S=obswinui::StartupState;startupUpdating=true;startupSwitch.IsOn(s.registered);startupSwitch.IsEnabled(s.canChange&&!fixture);
  switch(s.state){
   case S::Off:text(startupHint,L"Not registered. Nearby starts only when you open Observatory.");break;
   case S::Registered:text(startupHint,L"Registered for your Windows sign-in. Windows Startup settings still apply. Sharing itself follows the Nearby switch.");break;
   case S::Stale:text(startupHint,L"The registered agent is missing or changed. Turn off to remove this shortcut.");break;
   case S::Conflict:text(startupHint,L"A different startup shortcut already uses this name. It has been left untouched.");break;
   default:text(startupHint,L"Startup registration unavailable. Keep the verified app folder in place.");break;
  }
  startupUpdating=false;
 }
 void refreshStartup(std::optional<bool> change={}){
  if(fixture){startupSwitch.IsEnabled(false);text(startupHint,L"Startup changes are disabled in fixture mode.");return;}
  if(startupBusy)return;startupBusy=true;enable(startupSwitch,false);text(startupHint,change.has_value()?L"Updating startup registration…":L"Checking startup registration…");
  auto dispatcher=window.DispatcherQueue();auto weak=get_weak();
  std::thread([dispatcher,weak,change]{
   obswinui::StartupStatus status;
   try{init_apartment(apartment_type::single_threaded);status=change.has_value()?obswinui::setStartup(*change):obswinui::startupStatus();uninit_apartment();}catch(...){}
   dispatcher.TryEnqueue([weak,status,change]{if(auto self=weak.get()){self->startupBusy=false;self->applyStartup(status);
    if(change.has_value()&&*change!=status.registered&&status.state!=obswinui::StartupState::Conflict&&status.state!=obswinui::StartupState::Stale&&status.state!=obswinui::StartupState::Unavailable)
     text(self->startupHint,L"Windows did not change the startup shortcut. Try again or use Startup apps.");
   }});
  }).detach();
 }
 void buildStartupSettings(StackPanel const& page){
  page.Children().Append(label(L"Background sharing",20,true));
  startupSwitch=ToggleSwitch();startupSwitch.Header(box_value(L"Start with Windows"));startupSwitch.OnContent(box_value(L"Registered"));startupSwitch.OffContent(box_value(L"Not registered"));startupSwitch.IsEnabled(false);
  startupSwitch.Toggled([this](auto&&,auto&&){if(!startupUpdating&&!startupBusy&&!fixture)refreshStartup(startupSwitch.IsOn());});
  page.Children().Append(startupSwitch);startupHint=label(L"Starts the Nearby agent at your sign-in, not the app or collector.",14,false,true);page.Children().Append(startupHint);
  auto windowsSettings=action(L"Windows Startup apps");windowsSettings.Click([this](auto&&,auto&&){if(!fixture)ShellExecuteW(owner(),L"open",L"ms-settings:startupapps",nullptr,nullptr,SW_SHOWNORMAL);});page.Children().Append(windowsSettings);
 }
 void buildRoutes(){
  auto p=newPage(1,L"No verified intervals for the selected date.");p.Children().Append(timeline.view);
  p=newPage(2,L"Application activity uses recorded foreground intervals.");p.Children().Append(appDetails.view);
  p=newPage(3,L"No verified hardware samples.");auto row=horizontal(28);
  auto metric=[&](hstring name,TextBlock& value){StackPanel col;col.Spacing(6);col.MinWidth(105);col.Children().Append(label(name,13,false,true));value=label(L"—",26,true);col.Children().Append(value);row.Children().Append(col);};
  metric(L"CPU",cpuText);metric(L"Battery",batteryText);metric(L"Memory",memoryText);p.Children().Append(row);p.Children().Append(health.view);
  p=newPage(4,L"Movement is unavailable until a verified phone report is present.");p.Children().Append(movement.view);
  p=newPage(5,L"Device enrollment and verified source availability.");p.Children().Append(devices.view);initDeviceActions(p);
  p=newPage(6,L"Choose the date and refresh verified received sessions.");initJournalActions(p);
  p=newPage(7,L"No verified media scope. Media browsing and download require an explicitly granted device.");initMediaActions(p);
  p=newPage(8,L"Use Nearby share for direct local files, or an explicitly enrolled relay recipient.");auto b=action(L"Open Nearby share",true);b.Click([this](auto&&,auto&&){routeTo(12);});p.Children().Append(b);p.Children().Append(queue.view);initTransferActions(p);
  p=newPage(9,L"Local history is read-only. Paired reports must be authenticated; unavailable sources never become synthetic data.");auto access=action(L"Choose local journal folder");access.Click([this](auto&&,auto&&){try{auto paths=pickFiles(owner(),true);if(!paths.empty()){scopeOverride=paths[0].wstring();resetProvider();refresh();}}catch(...){text(status[9],L"Could not choose the folder.");}});p.Children().Append(access);buildStartupSettings(p);
  p=newPage(10,L"No verified paired report.");phonePicker=ComboBox();phonePicker.Header(box_value(L"Phone source"));phonePicker.PlaceholderText(L"Choose a verified phone source");phonePicker.SelectionChanged([this](auto&&,auto&&){if(selectingPhone||!provider)return;int i=phonePicker.SelectedIndex();if(i>=0&&size_t(i)<phoneMeta.size()){auto m=phoneMeta[size_t(i)];provider->selectPhoneSource(m.device,m.source);refresh();}});p.Children().Append(phonePicker);p.Children().Append(paired.view);initStatsActions(p);
  p=newPage(11,L"Sharing a PC day requires a fresh local source, verified enrollment and an explicit recipient.");initShareActions(p);
  buildNearby();
 }
 void buildNearby(){
  auto p=newPage(12,L"Nearby is off.");nearbyStatus=status[12];
  nearbySwitch=ToggleSwitch();nearbySwitch.Header(box_value(L"Nearby share"));nearbySwitch.OnContent(box_value(L"On"));nearbySwitch.OffContent(box_value(L"Off"));nearbySwitch.Toggled([this](auto&&,auto&&){if(updatingNearby||fixture)return;try{nearby->setEnabled(nearbySwitch.IsOn());}catch(...){text(nearbyStatus,L"Nearby could not be enabled.");}});p.Children().Append(nearbySwitch);
  auto commands=horizontal();chooseButton=action(L"Choose files",true);chooseButton.Click([this](auto&&,auto&&){chooseNearby();});commands.Children().Append(chooseButton);
  moreButton=action(L"More");moreFlyout=MenuFlyout();
  // Official transient acrylic; let WinUI own theme, contrast and fallback.
  try{moreFlyout.SystemBackdrop(winrt::Microsoft::UI::Xaml::Media::DesktopAcrylicBackdrop());traceStage("native Acrylic menu attached");}catch(hresult_error const&e){traceStage("native menu fallback",static_cast<uint32_t>(e.code()));}
  auto saved=MenuFlyoutItem();saved.Text(L"Open saved files");saved.Click([this](auto&&,auto&&){if(!fixture&&nearby)try{nearby->openSavedFolder();}catch(...){text(nearbyStatus,L"No saved files yet.");}});moreFlyout.Items().Append(saved);
  trustedMenu=MenuFlyoutSubItem();trustedMenu.Text(L"Trusted devices");moreFlyout.Items().Append(trustedMenu);outgoingMenu=MenuFlyoutSubItem();outgoingMenu.Text(L"Queued files");moreFlyout.Items().Append(outgoingMenu);
  pauseMenu=MenuFlyoutItem();pauseMenu.Text(L"Pause receiving");pauseMenu.Click([this](auto&&,auto&&){if(!fixture){auto s=nearby->snapshot();nearby->setPaused(!s.paused);nearbyTick();}});moreFlyout.Items().Append(pauseMenu);tailnetMenu=MenuFlyoutItem();tailnetMenu.Text(L"Enable existing Tailscale");tailnetMenu.Click([this](auto&&,auto&&){if(!fixture&&nearby){auto s=nearby->snapshot();nearby->setTailnet(!s.tailnetEnabled);}});moreFlyout.Items().Append(tailnetMenu);moreButton.Flyout(moreFlyout);commands.Children().Append(moreButton);p.Children().Append(commands);
  nearbyFilesPanel=StackPanel();nearbyFilesPanel.Spacing(6);filesHeading=label(L"Files",18,true);nearbyFilesPanel.Children().Append(filesHeading);nearbyFilesPanel.Children().Append(files.view);p.Children().Append(nearbyFilesPanel);
  peerHeading=label(L"Nearby devices",18,true);p.Children().Append(peerHeading);peerRows=StackPanel();peerRows.Spacing(8);p.Children().Append(peerRows);
  peerEmpty=label(L"Open Nearby share on another device.",14,false,true);p.Children().Append(peerEmpty);
  transferPanel=StackPanel();transferPanel.Spacing(10);
  transferTitle=label(L"",20,true);transferPanel.Children().Append(transferTitle);transferDetail=label(L"",14,false,true);transferPanel.Children().Append(transferDetail);
  fileBar=ProgressBar();fileBar.Minimum(0);fileBar.Maximum(100);transferPanel.Children().Append(fileBar);totalLabel=label(L"Overall progress",13,false,true);transferPanel.Children().Append(totalLabel);
  totalBar=ProgressBar();totalBar.Minimum(0);totalBar.Maximum(100);transferPanel.Children().Append(totalBar);
  pauseButton=action(L"Pause receiving");pauseButton.Click([this](auto&&,auto&&){if(!fixture&&nearby){auto s=nearby->snapshot();if(s.activity=="Preparing")nearby->stopPreparing();else if(s.activity=="Sending"&&!s.activeId.empty())nearby->pauseSend(s.activeId,true);else if(s.activity=="Receiving")nearby->setPaused(true);}});transferPanel.Children().Append(pauseButton);p.Children().Append(transferPanel);
  queuedPanel=StackPanel();queuedPanel.Spacing(6);queuedPanel.Children().Append(label(L"Queued files",18,true));queuedPanel.Children().Append(queuedFiles.view);p.Children().Append(queuedPanel);
  receipt=InfoBar();receipt.Severity(InfoBarSeverity::Success);receipt.IsClosable(true);receipt.IsOpen(false);p.Children().Append(receipt);
  applyNearby(obswinui::NearbySnapshot{});
 }
 void chooseNearby(std::string select={}){
  if(fixture)return;try{auto selected=pickFiles(owner());if(selected.empty())return;nearby->choose(std::move(selected));if(!select.empty())nearby->send(select);nearbyTick();}
  catch(hresult_error const& e){text(nearbyStatus,e.message());}catch(...){text(nearbyStatus,L"Could not choose files.");}
 }
 void syncPeers(const std::vector<obswinui::NearbyPeer>& next){
  if(next==displayedPeers)return;
  for(auto it=peerButtons.begin();it!=peerButtons.end();){if(std::none_of(next.begin(),next.end(),[&](auto& p){return p.id==it->first;})){
    uint32_t index=0;if(peerRows.Children().IndexOf(it->second,index))peerRows.Children().RemoveAt(index);it=peerButtons.erase(it);
   }else ++it;}
  for(auto& p:next){auto i=peerButtons.find(p.id);auto caption=hs(p.name+(p.trusted?(p.online?L" · "+p.route:L" · Offline, trusted"):L" · Verify when sharing"));
   if(i==peerButtons.end()){auto button=action(caption);button.HorizontalAlignment(HorizontalAlignment::Stretch);auto id=p.id;button.Click([this,id](auto&&,auto&&){if(fixture)return;auto snap=nearby->snapshot();if(snap.files.empty())chooseNearby(id);else{try{nearby->send(id);nearbyTick();}catch(...){text(nearbyStatus,L"Could not queue selected files.");}}});peerRows.Children().Append(button);peerButtons.emplace(id,button);}
   else if(unbox_value<hstring>(i->second.Content())!=caption)i->second.Content(box_value(caption));
  }
  displayedPeers=next;
 }
 void syncTrusted(const std::vector<obswinui::NearbyTrusted>& next){
  bool same=next.size()==displayedTrusted.size();if(same)for(size_t i=0;i<next.size();i++)same=same&&next[i].id==displayedTrusted[i].id&&next[i].name==displayedTrusted[i].name;if(same)return;
  trustedMenu.Items().Clear();for(auto& t:next){auto item=MenuFlyoutItem();item.Text(hs(L"Forget "+t.name));auto id=t.id;auto name=t.name;item.Click([this,id,name](auto&&,auto&&){confirmForget(id,name);});trustedMenu.Items().Append(item);}trustedMenu.IsEnabled(!next.empty());displayedTrusted=next;
 }
 void syncOutgoing(const std::vector<obswinui::NearbyOutgoing>& next){
  std::vector<std::wstring> rows;for(auto& file:next){auto state=file.paused?L"Paused":file.sent==file.size?L"Waiting for receipt":file.sent?L"Sending":L"Queued";rows.push_back(file.name+L" · "+file.recipient+L" · "+state+(file.sent?L" · "+bytes(file.sent)+L" / "+bytes(file.size):L""));}
  queuedFiles.apply(rows);visible(queuedPanel,!next.empty());
  bool same=next.size()==displayedOutgoing.size();if(same)for(size_t i=0;i<next.size();++i)if(next[i].id!=displayedOutgoing[i].id||next[i].name!=displayedOutgoing[i].name||next[i].paused!=displayedOutgoing[i].paused){same=false;break;}
  if(same)return;
  outgoingMenu.Items().Clear();for(auto& file:next){auto action=MenuFlyoutItem();action.Text(hs((file.paused?L"Resume ":L"Pause ")+file.name));auto id=file.id;bool pause=!file.paused;action.Click([this,id,pause](auto&&,auto&&){if(!fixture&&nearby)nearby->pauseSend(id,pause);});outgoingMenu.Items().Append(action);}enable(outgoingMenu,!next.empty());displayedOutgoing=next;
 }
 fire_and_forget confirmForget(std::string id,std::wstring name){auto lifetime=get_strong();ContentDialog d;d.XamlRoot(nav.XamlRoot());d.Title(box_value(hs(L"Forget "+name+L"?")));d.Content(box_value(L"Saved files are kept. New sharing will require verification."));d.PrimaryButtonText(L"Forget device");d.CloseButtonText(L"Cancel");if((co_await d.ShowAsync())==ContentDialogResult::Primary&&!fixture&&nearby)nearby->forget(id);}
 fire_and_forget showPair(obswinui::NearbyPrompt prompt){
  auto lifetime=get_strong();activePrompt=prompt.token;ContentDialog d;d.XamlRoot(nav.XamlRoot());d.Title(box_value(hs(L"Verify "+prompt.name)));
  StackPanel details;details.Spacing(12);details.Children().Append(label(L"Compare these six digits on both devices."));details.Children().Append(label(hs(prompt.code),30,true));details.Children().Append(label(L"Confirm only if they match. Trusted incoming files save automatically.",14,false,true));
  d.Content(details);d.PrimaryButtonText(L"Codes match");d.CloseButtonText(L"Cancel");bool yes=false;try{yes=co_await d.ShowAsync()==ContentDialogResult::Primary;}catch(...){}
  if(!fixture&&nearby)nearby->confirm(prompt.token,yes);activePrompt.clear();
 }
 void applyNearby(const obswinui::NearbySnapshot& s){
  using P=obswinui::NearbyPhase;updatingNearby=true;if(nearbySwitch.IsOn()!=s.enabled)nearbySwitch.IsOn(s.enabled);updatingNearby=false;
  enable(nearbySwitch,fixture||s.hostConnected);text(nearbyStatus,hs(s.status.empty()?(s.enabled?L"Looking for nearby devices…":L"Nearby is off."):s.status));
  enable(chooseButton,s.available&&!s.busy);for(auto& i:peerButtons)enable(i.second,s.available&&!s.busy);syncPeers(s.peers);for(auto& i:peerButtons)enable(i.second,s.available&&!s.busy);
  files.apply(s.files);visible(nearbyFilesPanel,!s.files.empty());visible(peerHeading,!s.peers.empty());visible(peerRows,!s.peers.empty());visible(peerEmpty,s.enabled&&s.available&&s.peers.empty());
  syncTrusted(s.trusted);syncOutgoing(s.outgoing);enable(outgoingMenu,!s.outgoing.empty());enable(trustedMenu,!s.trusted.empty());enable(moreButton,fixture||s.hostConnected);enable(tailnetMenu,s.enabled);tailnetMenu.Text(s.tailnetEnabled?(s.tailnetAvailable?L"Disable Tailscale (route available)":L"Disable Tailscale (route unavailable)"):L"Enable existing Tailscale");hstring pauseText=s.paused?L"Resume receiving":L"Pause receiving";if(pauseMenu.Text()!=pauseText)pauseMenu.Text(pauseText);
  const bool realProgress=s.phase==P::Transfer,working=s.phase==P::Working,waiting=s.phase==P::Waiting;
  visible(transferPanel,realProgress||((working||waiting)&&s.busy));visible(transferTitle,realProgress);visible(transferDetail,realProgress);
  text(transferTitle,hs(s.title));text(transferDetail,hs(s.detail));visible(fileBar,realProgress&&s.fileTotal>0);visible(totalBar,realProgress&&s.totalBytes>s.fileTotal);visible(totalLabel,realProgress&&s.totalBytes>s.fileTotal);visible(pauseButton,realProgress&&(s.activity=="Receiving"||s.activity=="Preparing"||(s.activity=="Sending"&&!s.activeId.empty())));
  auto pauseCaption=s.activity=="Preparing"?L"Stop preparing":s.activity=="Sending"?L"Pause this file":L"Pause receiving";
  if(unbox_value<hstring>(pauseButton.Content())!=pauseCaption)pauseButton.Content(box_value(pauseCaption));if(!s.aggregateLabel.empty())text(totalLabel,hs(s.aggregateLabel));else text(totalLabel,L"Overall progress");
  if(s.fileTotal){auto value=std::clamp(100.0*s.file/s.fileTotal,0.,100.);if(fileBar.Value()!=value)fileBar.Value(value);}if(s.totalBytes){auto value=std::clamp(100.0*s.total/s.totalBytes,0.,100.);if(totalBar.Value()!=value)totalBar.Value(value);}
  if(s.phase==P::Receipt&&s.receiptId!=lastReceipt){lastReceipt=s.receiptId;receipt.Title(hs(s.title));receipt.Message(hs(s.detail));receipt.IsOpen(true);
   // The persistent background host is the OS notification owner.

  }else if(s.phase==P::Working||s.phase==P::Transfer){receipt.IsOpen(false);}
  if(s.prompt&&activePrompt.empty()&&!fixture&&currentRoute==12)showPair(*s.prompt);
 }
 void nearbyTick(){if(fixture||!nearby)return;auto next=nearby->latest();if(next==lastNearby)return;bool restored=(!lastNearby||!lastNearby->hostConnected)&&next->hostConnected;lastNearby=next;applyNearby(*next);if(restored&&currentRoute==12&&nearby)nearby->attachPairUi(true);}
 void resetProvider();
 void refresh();
 void applySnapshot(const obsdash::DashboardSnapshot&);
 void build(){
  nav=NavigationView();nav.PaneTitle(L"Observatory");nav.IsBackButtonVisible(NavigationViewBackButtonVisible::Collapsed);nav.IsSettingsVisible(false);nav.PaneDisplayMode(NavigationViewPaneDisplayMode::Auto);nav.OpenPaneLength(240);nav.CompactPaneLength(48);
  for(size_t i=0;i<std::size(routes);i++){NavigationViewItem item;item.Content(box_value(routes[i].name));item.Icon(SymbolIcon(routes[i].icon));nav.MenuItems().Append(item);navItems.push_back(item);}
  buildOverview();traceStage("overview built");buildRoutes();traceStage("routes built");nav.SelectionChanged([this](auto&&,NavigationViewSelectionChangedEventArgs const& args){auto selected=args.SelectedItem();for(size_t i=0;i<navItems.size();i++)if(selected==navItems[i]){routeTo(i);break;}});
  window.Content(nav);routeTo(0);
 }
 void OnLaunched(LaunchActivatedEventArgs const&){
  traceStage("OnLaunched");
  parseArgs();traceStage("arguments parsed");
  if(frameworkProbe){ // Diagnostic only: no provider, subprocess or network.
   window=Window();traceStage("base native Window");
   StackPanel panel;Button button;button.Content(box_value(L"Native framework probe"));panel.Children().Append(button);window.Content(panel);window.Activate();traceStage("base native Window activated");
   auto probe=window.DispatcherQueue().CreateTimer();probe.Interval(std::chrono::milliseconds(500));probe.IsRepeating(false);probe.Tick([this,probe,button](auto&&,auto&&){bool ok=button.Content()!=nullptr&&button.IsLoaded();std::ofstream out{std::filesystem::path(smokePath)};out<<(ok?"PASS base native Window":"FAIL base native Window")<<"\n";out.close();window.Close();});probe.Start();return;
  }
  metadata();traceStage("existing application resources");
  auto dict=Resources();traceStage("create Fluent controls resources");
  auto controls=XamlControlsResources();traceStage("merge Fluent controls resources");
  dict.MergedDictionaries().Append(controls);traceStage("XAML resources");
  timeline.init();apps.init();appDetails.init();health.init();devices.init();movement.init();paired.init();queue.init();files.init();queuedFiles.init();journalDetails.init();mediaRows.init();window=Window();window.Title(L"Observatory");traceStage("native window");
  // The supported built-in backdrop automatically tracks system theme,
  // transparency, activation and accessibility; unsupported systems use a
  // solid system resource. No hard-coded alpha, material color or blur.
  try{window.SystemBackdrop(winrt::Microsoft::UI::Xaml::Media::MicaBackdrop());traceStage("native Mica attached");}catch(hresult_error const&e){traceStage("native backdrop fallback",static_cast<uint32_t>(e.code()));}
  build();traceStage("shell built");window.Activate();traceStage("window activated");
  if(!fixture){auto dispatcher=window.DispatcherQueue();auto weak=get_weak();nearby=std::make_shared<obswinui::PersistentNearbySession>([dispatcher,weak]{dispatcher.TryEnqueue([weak]{if(auto self=weak.get())self->nearbyTick();});});nearbyTick();}
  resetProvider();refresh();traceStage("provider refresh queued");
  // Nearby uses host revision events, not a UI poll timer.
  if(!fixture){dashboardTimer=window.DispatcherQueue().CreateTimer();dashboardTimer.Interval(std::chrono::seconds(15));dashboardTimer.Tick([this](auto&&,auto&&){refresh();});dashboardTimer.Start();}
  if(smoke){auto tick=window.DispatcherQueue().CreateTimer();tick.Interval(std::chrono::milliseconds(500));tick.IsRepeating(true);
   auto attempts=std::make_shared<int>(0);auto phase=std::make_shared<int>(0);auto demo=std::make_shared<obswinui::NearbySnapshot>();
   tick.Tick([this,tick,attempts,phase,demo](auto&&,auto&&){
    if(lastRevision==0&&++*attempts<30)return;
    auto folder=std::filesystem::path(smokePath).parent_path();
    if(*phase==0){sizeFixtureWindow(owner());routeTo(0);*phase=1;return;}
    if(*phase==1){traceStage(captureFixtureWindow(owner(),folder/L"WINUI-OVERVIEW.bmp")?"overview screenshot captured":"overview screenshot unavailable");routeTo(12);demo->enabled=true;demo->available=true;demo->hostConnected=true;demo->status=L"Explicit synthetic fixture · not live devices";demo->peers={{"fixture-peer",L"Fixture device",true,true,L"LAN"}};demo->files={L"fixture.pdf"};applyNearby(*demo);*phase=2;return;}
    if(*phase==2){traceStage(captureFixtureWindow(owner(),folder/L"WINUI-NEARBY.bmp")?"Nearby screenshot captured":"Nearby screenshot unavailable");tick.Stop();traceStage("fixture assertion start");
     auto x=*demo;routeTo(9);bool startupSafe=!startupSwitch.IsEnabled()&&!startupSwitch.IsOn();routeTo(12);bool stable=startupSafe&&usedText.Text()==L"1h 0m"&&coverageText.Text()==L"1h 5m"&&peerButtons.size()==1&&fileBar.Visibility()==Visibility::Collapsed;
     auto original=peerButtons.begin()->second;applyNearby(x);stable=stable&&peerButtons.begin()->second==original;
     x.phase=obswinui::NearbyPhase::Transfer;x.busy=true;x.title=L"fixture.pdf";x.file=2;x.fileTotal=4;x.total=2;x.totalBytes=8;applyNearby(x);stable=stable&&fileBar.Visibility()==Visibility::Visible&&totalBar.Visibility()==Visibility::Visible;
     x.phase=obswinui::NearbyPhase::Receipt;x.busy=false;x.receiptId=1;x.title=L"File delivered";x.detail=L"Signed receipt confirmed";applyNearby(x);stable=stable&&receipt.IsOpen()&&fileBar.Visibility()==Visibility::Collapsed;
     std::ofstream out{std::filesystem::path(smokePath)};out<<(stable?"PASS WinUI shell and native Nearby state controls":"FAIL WinUI states")<<"\n";out.close();traceStage(stable?"fixture assertions PASS":"fixture assertions FAIL");window.Close();
    }
   });tick.Start();}

  window.Activated([this](auto&&,WindowActivatedEventArgs const& e){if(currentRoute==9&&!fixture&&e.WindowActivationState()!=WindowActivationState::Deactivated)refreshStartup();});
  window.Closed([this](auto&&,auto&&){traceStage("window closed");if(timer)timer.Stop();if(dashboardTimer)dashboardTimer.Stop();cancelAndClose();++generation;if(nearby)nearby->attachPairUi(false);nearby.reset();if(notificationsRegistered)try{winrt::Microsoft::Windows::AppNotifications::AppNotificationManager::Default().Unregister();}catch(...){}});
 }
};
void App::resetProvider(){
 ++generation;loading=false;lastRevision=0;
 if(fixture){
  // Explicit, labelled fixture only: never invoke a collector, reader, paired
  // worker, discovery or transport in this path (including hosted smoke).
  provider=std::make_shared<obsdash::DashboardProvider>(obsdash::Inputs{},[](const obs::Day& day){
   obsdash::DashboardSnapshot x;x.date=day;
   obs::Source source;source.day=day;source.spans={{day.lo+3600000,day.lo+7200000,0,"active","Fixture editor","",false},{day.lo+7200000,day.lo+7500000,0,"idle","","",false}};
   source.samples={{day.lo+7200000,42.0,78.0,55.0,std::nullopt,std::nullopt}};
   x.local=source;x.combined=obsstats::combine(day,x.local,"","",std::nullopt);return x;
  });
 }else{
  obsdash::WindowsConfig config;config.collectorScope=scopeOverride;
  config.readerSha256="8a03d99976c80a10645b340c61ab3051d251f192bb5c7bc39a3849f52f3a37de";
  provider=std::shared_ptr<obsdash::DashboardProvider>(obsdash::makeWindowsProvider(std::move(config)));
 }
 if(scopeText)text(scopeText,fixture?L"Explicit synthetic fixture · not live data":scopeOverride.empty()?L"Local Windows collector · paired reports verified separately":L"Selected local journal · read-only");
}
void App::refresh(){
 if(mediaPreview&&!mediaState.active(nowMs()))mediaPreview.Source(nullptr);
 if(loading||actionBusy||!provider)return;
 std::string day;try{day=to_string(hs(selectedDate));obs::indiaDay(day);}catch(...){text(status[0],L"Enter a date in YYYY-MM-DD format.");return;}
 loading=true;enable(refreshButton,false);enable(phonePicker,false);
 auto source=provider;auto token=generation;auto dispatcher=window.DispatcherQueue();auto weak=get_weak();
 std::thread([source,day,token,dispatcher,weak]{
  std::shared_ptr<const obsdash::DashboardSnapshot> snapshot;
  try{snapshot=source->refresh(day,obsdash::nowMs());}catch(...){}
  dispatcher.TryEnqueue([weak,token,snapshot]{
   if(auto self=weak.get()){if(token!=self->generation)return;self->loading=false;enable(self->refreshButton,true);enable(self->phonePicker,true);
    if(snapshot){self->applySnapshot(*snapshot);}else text(self->status[0],L"Local sources could not be verified.");
   }
  });
 }).detach();
}
void App::applySnapshot(const obsdash::DashboardSnapshot& x){
 if(lastRevision==x.revision)return;traceStage("dashboard snapshot");lastRevision=x.revision;latestDashboard=std::make_shared<obsdash::DashboardSnapshot>(x);
 auto detail=[&](TextBlock const& t,const obsdash::SourceAvailability& a){text(t,hs(a.detail));};
 detail(status[0],x.windowsTimeline);detail(status[1],x.windowsTimeline);detail(status[2],x.windowsTimeline);detail(status[3],x.windowsHealth);detail(status[4],x.phoneMovement);
 detail(status[5],x.phoneSummary);detail(status[6],x.journal);detail(status[7],x.media);detail(status[8],x.transfer);detail(status[10],x.phoneSummary);
 auto time=[](std::optional<int64_t> v){return v?hs(duration(*v)):hstring(L"—");};
 text(usedText,x.combined.local?time(x.combined.local->use):hstring(L"—"));text(coverageText,x.combined.local?time(x.combined.local->observed):hstring(L"—"));text(phoneText,x.combined.remote?time(x.combined.remote->use):hstring(L"—"));
 std::vector<std::wstring> spans,appRows,healthRows,deviceRows,movementRows,reportRows,queueRows;
 for(auto& s:x.combined.spans){auto name=s.app.empty()?std::wstring(hs(s.state).c_str()):std::wstring(hs(s.app).c_str());spans.push_back(clockText(s.start)+L" – "+clockText(s.end)+L"   ·   "+(s.device?L"Phone":L"PC")+L"   ·   "+name);}
 for(auto& a:x.combined.apps)appRows.push_back(std::wstring(hs(a.app).c_str())+L"   ·   "+(a.slot?L"Phone":L"PC")+L"   ·   "+duration(a.usedMs));
 timeline.apply(spans);appDetails.apply(appRows);if(appRows.size()>5)appRows.resize(5);apps.apply(appRows);
 auto pct=[](std::optional<double> n){return n?std::wstring(std::to_wstring(int(*n+.5))+L"%"):std::wstring(L"—");};
 std::optional<double> cpu,battery,memory;
 if(x.liveHealth){cpu=x.liveHealth->cpuPercent;battery=x.liveHealth->batteryPercent;memory=x.liveHealth->memoryPercent;healthRows.push_back(L"Live system sample · "+clockText(x.liveHealth->atMs));}
 if(x.local&&!x.local->samples.empty()){auto& h=x.local->samples.back();if(!x.liveHealth){cpu=h.cpu;battery=h.battery;memory=h.memory;}
  healthRows.push_back(L"Latest recorded PC sample · "+clockText(h.at));
  healthRows.push_back(L"CPU "+pct(h.cpu)+L" · Battery "+pct(h.battery)+L" · Memory "+pct(h.memory));}
 text(cpuText,hs(pct(cpu)));text(batteryText,hs(pct(battery)));text(memoryText,hs(pct(memory)));
 deviceRows.push_back(L"Windows PC · "+std::wstring(hs(x.windowsTimeline.detail).c_str()));
 if(x.pairing)for(auto& p:x.pairing->peers)deviceRows.push_back(std::wstring(hs(p.label).c_str())+(p.revoked?L" · Revoked":L" · Enrolled"));
 if(x.combined.remoteDetails){auto& r=*x.combined.remoteDetails;
  if(r.movement){if(r.movement->steps)movementRows.push_back(std::to_wstring(*r.movement->steps)+L" steps");if(r.movement->distanceM)movementRows.push_back(std::to_wstring(*r.movement->distanceM)+L" m recorded distance");}
  if(r.health){auto& h=*r.health;if(h.batteryPercent)healthRows.push_back(L"Phone battery "+std::to_wstring(*h.batteryPercent)+L"% · signed sample");}
 }
 for(auto& m:x.phoneSources)reportRows.push_back(std::wstring(hs(m.label).c_str())+L" · "+std::wstring(hs(m.day).c_str())+L" · revision "+std::to_wstring(m.revision));
 for(auto& q:x.outgoing)queueRows.push_back(std::wstring(hs(q.kind).c_str())+L" · "+bytes(q.bytes)+L" · "+(q.receipt?L"Delivered · signed receipt":std::wstring(hs(q.state).c_str())));
 health.apply(healthRows);devices.apply(deviceRows);movement.apply(movementRows);paired.apply(reportRows);queue.apply(queueRows);
 bool same=phoneMeta.size()==x.phoneSources.size();if(same)for(size_t i=0;i<phoneMeta.size();i++)same=same&&obsdash::same(phoneMeta[i],x.phoneSources[i]);
 if(!same){selectingPhone=true;phoneMeta=x.phoneSources;phonePicker.Items().Clear();int32_t selected=-1;for(size_t i=0;i<phoneMeta.size();i++){auto&m=phoneMeta[i];phonePicker.Items().Append(box_value(hs(m.label+" · "+m.day)));if(x.remote&&x.remote->base.device==m.device&&x.remote->base.source==m.source)selected=int32_t(i);}phonePicker.SelectedIndex(selected);selectingPhone=false;}
 visible(phonePicker,!phoneMeta.empty());syncRelayChoices(x);
}
#include "native_actions.inc"
int WINAPI wWinMain(HINSTANCE,HINSTANCE,LPWSTR,int){
 initSmokeTrace();traceStage("entry");
 try{
  init_apartment(apartment_type::single_threaded);traceStage("COM initialized");
  PACKAGE_VERSION version{};version.Version=WINDOWSAPPSDK_RUNTIME_VERSION_UINT64;
  auto hr=MddBootstrapInitialize2(WINDOWSAPPSDK_RELEASE_MAJORMINOR,WINDOWSAPPSDK_RELEASE_VERSION_TAG_W,version,0);
  traceStage("bootstrap result",static_cast<uint32_t>(hr));
  if(FAILED(hr))return static_cast<int>(hr);
  Application::Start([](auto&&){traceStage("Application::Start callback");auto app=make<App>();app.UnhandledException([](auto&&,UnhandledExceptionEventArgs const& args){traceStage("XAML unhandled exception",static_cast<uint32_t>(args.Exception()));if(!smokeTrace.empty())try{auto message=to_string(args.Message());traceStage(message.c_str());}catch(...){}});traceStage("App constructed");});
  traceStage("application returned");MddBootstrapShutdown();traceStage("bootstrap shutdown");
  return 0;
 }catch(hresult_error const& ex){traceStage("HRESULT exception",static_cast<uint32_t>(ex.code()));if(!smokeTrace.empty())try{auto message=to_string(ex.message());traceStage(message.c_str());}catch(...){}return static_cast<int>(ex.code());}catch(...){traceStage("C++ exception",1);return 1;}
}
