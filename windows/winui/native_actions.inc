// Explicit native controls use existing validated worker models. No network or
// side-effect action runs automatically. All IPC is bounded and off the UI thread.
namespace {
template<class T> std::string pickerKey(const T& row){return row.id;}
inline std::string pickerKey(const obsjournal::Session& row){return row.device+"/"+row.id;}
template<class T,class F> void fillPicker(ComboBox const& box,const std::vector<T>& list,F label){
 std::vector<std::wstring> names;for(auto& r:list)names.push_back(label(r));
 bool same=box.Items().Size()==names.size();if(same)for(uint32_t i=0;i<names.size();++i){
  auto old=box.Items().GetAt(i).as<ComboBoxItem>();if(unbox_value<hstring>(old.Content())!=hs(names[i])||unbox_value<hstring>(old.Tag())!=hs(pickerKey(list[i]))){same=false;break;}
 }
 if(same)return;
 hstring selected;if(auto old=box.SelectedItem().try_as<ComboBoxItem>())selected=unbox_value<hstring>(old.Tag());
 box.Items().Clear();int32_t at=-1;
 for(size_t i=0;i<names.size();++i){ComboBoxItem item;item.Content(box_value(hs(names[i])));item.Tag(box_value(hs(pickerKey(list[i]))));box.Items().Append(item);if(hs(pickerKey(list[i]))==selected)at=int32_t(i);}
 box.SelectedIndex(at>=0?at:names.size()==1?0:-1);
}
template<class T> const T& pick(ComboBox const& box,const std::vector<T>& rows){int i=box.SelectedIndex();obs::need(i>=0&&size_t(i)<rows.size(),"No item selected");auto item=box.SelectedItem().as<ComboBoxItem>();obs::need(unbox_value<hstring>(item.Tag())==hs(pickerKey(rows[size_t(i)])),"Selection changed");return rows[size_t(i)];}
std::wstring ws(const std::string&s){return std::wstring(hs(s).c_str());}
}
void App::runAction(obs::J request,DWORD timeout,TextBlock label,std::function<void(const obs::J&)> onResponse){
 if(fixture){text(label,L"Unavailable in explicit synthetic fixture.");return;}
 if(actionBusy||loading){text(label,L"Another request is in progress. Try again shortly.");return;}
 actionBusy=true;cancelAction=std::make_shared<std::atomic_bool>(false);auto cancel=cancelAction;auto weak=get_weak();auto dispatcher=window.DispatcherQueue();
 text(label,L"Working…");
 std::thread([request=std::move(request),timeout,label,onResponse=std::move(onResponse),cancel,weak,dispatcher]{
  auto outcome=std::make_shared<obsui::WorkerOutcome>();bool failed=false;
  try{*outcome=obsui::workerCall(request,cancel,timeout);}catch(...){failed=true;}
  dispatcher.TryEnqueue([weak,outcome,failed,label,onResponse]{
   auto self=weak.get();if(!self)return;self->actionBusy=false;self->cancelAction.reset();
   if(failed||!outcome->response){text(label,outcome->stopped?L"Stopped waiting. Check verified state before retrying.":L"Worker unavailable or response could not be verified.");return;}
   try{
    const auto& response=*outcome->response;if(!response.has("ok")||!response.at("ok").boolean()){text(label,L"Request was not accepted. Check enrollment, authorization and connectivity.");return;}
    text(label,L"Response received.");onResponse(response);
   }catch(...){text(label,L"The response did not pass the required validation.");}
  });
 }).detach();
}
void App::addCommand(StackPanel const& panel,hstring caption,TextBlock st,std::function<void()> fn){
 auto b=action(caption);b.HorizontalAlignment(HorizontalAlignment::Left);
 b.Click([this,st,fn=std::move(fn)](auto&&,auto&&){try{if(fixture){text(st,L"Not available in fixture mode.");return;}fn();}catch(hresult_error const& e){text(st,e.message());}catch(...){text(st,L"Select an eligible item and verify the source or enrollment first.");}});
 panel.Children().Append(b);
}
obsui::Model App::relayModel()const{
 obsui::Model m;obs::need(latestDashboard&&latestDashboard->pairing.has_value(),"No verified paired status");
 m.enabled=true;m.setStatus(*latestDashboard->pairing);m.queue=latestDashboard->outgoing;return m;
}
void App::syncRelayChoices(const obsdash::DashboardSnapshot& x){
 std::vector<obsui::Peer> senders,shares;if(x.pairing)for(auto& p:x.pairing->peers){
  if(!p.revoked&&p.id!=x.pairing->device&&p.scope.count("relay:receive"))senders.push_back(p);
  if(obsshare::Plan::eligible(*x.pairing,p))shares.push_back(p);
 }
 auto same=[](const auto& a,const auto& b){if(a.size()!=b.size())return false;for(size_t i=0;i<a.size();++i)if(a[i].id!=b[i].id||a[i].label!=b[i].label||a[i].scope!=b[i].scope)return false;return true;};
 if(!same(relayPeers,senders)){relayPeers=std::move(senders);fillPicker(relayPeerPick,relayPeers,[](const auto& p){return ws(p.label);});}
 if(!same(sharePeers,shares)){sharePeers=std::move(shares);fillPicker(sharePeerPick,sharePeers,[](const auto& p){return ws(p.label);});}
 fillPicker(queuePick,x.outgoing,[](const auto& q){return ws(q.kind)+L" · "+bytes(q.bytes)+L" · "+ws(q.state);});
}
void App::initDeviceActions(StackPanel const& p){
 deviceActionStatus=label(L"Signed owner enrollment is separate from Nearby file trust.",14,false,true);p.Children().Append(deviceActionStatus);
 ownerFingerprint=TextBox();ownerFingerprint.Header(box_value(L"Independently verified owner fingerprint"));ownerFingerprint.MaxLength(64);p.Children().Append(ownerFingerprint);
 deviceLabel=TextBox();deviceLabel.Header(box_value(L"Device name"));deviceLabel.MaxLength(80);p.Children().Append(deviceLabel);
 auto commands=horizontal();
 addCommand(commands,L"Start enrollment",deviceActionStatus,[this]{
  auto m=relayModel();obs::need(m.canStart(),"Enrollment not available");
  auto path=obsui::chooseOpen(owner(),false,L"Choose signed owner invitation",true);if(!path)return;
  auto q=obsui::enrollmentStart(obsui::readSelectedJson(*path),to_string(ownerFingerprint.Text()),to_string(deviceLabel.Text()));
  runAction(std::move(q),30000,deviceActionStatus,[this](auto& r){pendingEnrollment=obsui::candidate(r);text(deviceActionStatus,L"Candidate created. Save it for owner approval.");refresh();});
 });
 addCommand(commands,L"Save candidate",deviceActionStatus,[this]{obs::need(pendingEnrollment.has_value(),"No pending candidate");auto path=obsui::chooseSave(owner(),L"Save candidate for owner approval",L"observatory-candidate.json");if(path){obsui::saveCandidate(*path,pendingEnrollment->envelope);text(deviceActionStatus,L"Candidate saved to the chosen new file.");}});
 p.Children().Append(commands);commands=horizontal();
 addCommand(commands,L"Import approval",deviceActionStatus,[this]{auto m=relayModel();obs::need(m.canComplete(),"Not pending");auto reg=obsui::chooseOpen(owner(),false,L"Choose owner-signed registry",true);if(!reg)return;auto endpoint=obsui::chooseOpen(owner(),false,L"Choose owner-signed endpoint",true);if(!endpoint)return;runAction(obsui::enrollmentComplete(obsui::readSelectedJson(*reg),obsui::readSelectedJson(*endpoint)),30000,deviceActionStatus,[this](auto&r){auto st=obsui::status(r);pendingEnrollment.reset();text(deviceActionStatus,st.state==obsui::Enroll::ready?L"Local enrollment verified.":L"Enrollment not ready.");refresh();});});
 addCommand(commands,L"Cancel enrollment",deviceActionStatus,[this]{auto m=relayModel();obs::need(m.canComplete(),"Not pending");runAction(obsui::request("enroll_cancel"),10000,deviceActionStatus,[this](auto&r){obsui::status(r);pendingEnrollment.reset();text(deviceActionStatus,L"Pending enrollment cancelled.");refresh();});});
 p.Children().Append(commands);commands=horizontal();
 for(bool registry:{true,false})addCommand(commands,registry?L"Update registry":L"Update endpoint",deviceActionStatus,[this,registry]{auto m=relayModel();obs::need(m.canLocalList(),"Not enrolled");auto f=obsui::chooseOpen(owner(),false,registry?L"Choose owner-signed registry update":L"Choose owner-signed endpoint update",true);if(f)runAction(obsui::updateSigned(registry,obsui::readSelectedJson(*f)),30000,deviceActionStatus,[this](auto&r){obsui::status(r);text(deviceActionStatus,L"Signed settings verified.");refresh();});});
 p.Children().Append(commands);
}
void App::initJournalActions(StackPanel const& p){
 journalActionStatus=label(L"Only authenticated received sessions are listed.",14,false,true);p.Children().Append(journalActionStatus);
 journalPick=ComboBox();journalPick.Header(box_value(L"Received session"));journalPick.PlaceholderText(L"Choose a session");
 journalInboxPick=ComboBox();journalInboxPick.Header(box_value(L"Incoming audio"));journalInboxPick.PlaceholderText(L"Choose encrypted audio");
 auto row=horizontal();
 addCommand(row,L"Refresh sessions",journalActionStatus,[this]{auto day=to_string(hs(selectedDate));runAction(obsjournal::listRequest(day),10000,journalActionStatus,[this,day](auto&r){obs::IcuDay calendar;journalSessions=obsjournal::sessions(r,day,calendar);fillPicker(journalPick,journalSessions,[](const auto& s){return ws(s.label)+L" · "+clockText(s.first)+L" · "+duration(s.receivedMs);});text(journalActionStatus,journalSessions.empty()?L"No verified sessions for this date.":hs(std::to_wstring(journalSessions.size())+L" verified sessions"));});});
 addCommand(row,L"View session",journalActionStatus,[this]{readJournal(pick(journalPick,journalSessions));});
 addCommand(row,L"Next clips",journalActionStatus,[this]{obs::need(detailSession&&journalNext,"No additional clip metadata");auto selected=pick(journalPick,journalSessions);obs::need(selected.id==detailSession->id&&selected.device==detailSession->device,"Session changed");readJournal(selected,journalNext);});
 p.Children().Append(row);p.Children().Append(journalPick);p.Children().Append(journalDetails.view);
 row=horizontal();
 addCommand(row,L"Check audio inbox",journalActionStatus,[this]{obs::need(relayModel().canList(),"No verified endpoint");runAction(obsjournal::inboxRequest(),60000,journalActionStatus,[this](auto&r){journalInbox=obsjournal::inbox(r);fillPicker(journalInboxPick,journalInbox.items,[](auto&i){return ws(i.fromLabel)+L" · "+ws(i.name);});text(journalActionStatus,L"Verified encrypted audio inbox.");});});
 addCommand(row,L"Receive audio",journalActionStatus,[this]{obs::need(relayModel().canList(),"No verified endpoint");auto i=pick(journalInboxPick,journalInbox.items);runAction(obsjournal::receiveRequest(i.id),120000,journalActionStatus,[this,i](auto&r){obs::IcuDay calendar;auto stored=obsjournal::received(r,i.id,calendar);text(journalActionStatus,stored.transfer.receipt?L"Audio saved; verified signed receipt.":L"Audio receipt not yet confirmed.");});});
 p.Children().Append(row);p.Children().Append(journalInboxPick);
}
void App::readJournal(const obsjournal::Session& s,std::optional<int64_t> after){
 runAction(obsjournal::sessionRequest(s.device,s.id,s.day,after),10000,journalActionStatus,[this,s,after](auto&r){
  obs::IcuDay calendar;auto d=obsjournal::detail(r,s,after,calendar);detailSession=s;journalNext=d.next;
  std::vector<std::wstring> list;for(auto&c:d.clips)list.push_back(clockText(c.started)+L" · "+duration(c.duration)+L" · "+bytes(c.bytes));
  journalDetails.apply(list);text(journalActionStatus,d.next?L"Verified clip metadata · more clips available.":L"Verified clip metadata.");
 });
}
void App::loadMedia(size_t offset){
 runAction(obsmedia::stateReq(offset),10000,mediaActionStatus,[this,offset](auto&r){mediaState.replace(obsmedia::displayState(r),offset);mediaPreview.Source(nullptr);fillPicker(mediaPick,mediaState.state.rows,[](auto&i){return ws(i.name)+(i.kind=="folder"?L" · Folder":i.bytes?L" · "+bytes(*i.bytes):L"");});std::vector<std::wstring> list;for(auto&i:mediaState.state.rows)list.push_back(ws(i.name)+(i.kind=="folder"?L" · Folder":L""));mediaRows.apply(list);text(mediaActionStatus,mediaState.state.active?hs(mediaState.state.status):hstring(L"No active verified media grant."));});
}
fire_and_forget App::showThumbnail(obsmedia::Item item,obs::J d){
 auto lifetime=get_strong();
 try{
  obs::need(d.keys({"ok","mime","payload_b64","sha256","item_id","revision"})&&d.at("ok").boolean()&&d.at("mime").str()=="image/jpeg","thumbnail shape");
  obs::need(obsui::id(d.at("item_id"))==item.id&&obsui::hash(d.at("revision"))==item.revision,"thumbnail identity");
  auto b=obsmedia::b64(d.at("payload_b64").str(),65536);obs::need(obsmedia::jpegBound(b),"thumbnail dimensions");
  BCRYPT_ALG_HANDLE alg=nullptr;obs::need(BCryptOpenAlgorithmProvider(&alg,BCRYPT_SHA256_ALGORITHM,nullptr,0)>=0,"SHA provider");
  unsigned char digest[32];auto rc=BCryptHash(alg,nullptr,0,b.data(),ULONG(b.size()),digest,32);BCryptCloseAlgorithmProvider(alg,0);
  obs::need(rc>=0,"SHA");std::string hash;const char* hex="0123456789abcdef";for(auto n:digest){hash+=hex[n>>4];hash+=hex[n&15];}obs::need(hash==obsui::hash(d.at("sha256")),"thumbnail hash");
  winrt::Windows::Storage::Streams::InMemoryRandomAccessStream memory;winrt::Windows::Storage::Streams::DataWriter writer(memory);writer.WriteBytes(winrt::array_view<const uint8_t>(b.data(),b.data()+b.size()));co_await writer.StoreAsync();writer.DetachStream();SecureZeroMemory(b.data(),b.size());memory.Seek(0);
  winrt::Microsoft::UI::Xaml::Media::Imaging::BitmapImage bitmap;co_await bitmap.SetSourceAsync(memory);
  auto selected=pick(mediaPick,mediaState.state.rows);
  if(mediaState.active(nowMs())&&selected.id==item.id&&selected.revision==item.revision){mediaPreview.Source(bitmap);text(mediaActionStatus,L"Verified thumbnail · selected item.");}
 }catch(...){text(mediaActionStatus,L"Thumbnail not available or could not be verified.");}
}

void App::mediaRequest(std::string target,std::string cursor){
 obs::need(relayModel().canList()&&mediaState.canRequest(nowMs(),"list"),"No active list grant");
 runAction(obsmedia::req("list",obsmedia::listArgs(mediaState.state,target,cursor)),120000,mediaActionStatus,[this](auto&){text(mediaActionStatus,L"Request accepted. Check incoming signed controls for the response.");loadMedia();});
}
void App::loadDownload(){
 runAction(obsui::request("media_download_status"),10000,mediaActionStatus,[this](auto&r){download=obsmedia::downloadDisplay(r);if(download)text(mediaActionStatus,hs(ws(download->name)+L" · "+bytes(download->verified)+L" / "+bytes(download->total)+L" · "+ws(download->phase)));else text(mediaActionStatus,L"No active download.");});
}
void App::initMediaActions(StackPanel const& p){
 mediaActionStatus=label(L"Check the local verified grant before browsing.",14,false,true);p.Children().Append(mediaActionStatus);
 mediaPick=ComboBox();mediaPick.Header(box_value(L"Folder or media item"));mediaPreview=Image();mediaPreview.MaxWidth(256);mediaPreview.MaxHeight(256);mediaPreview.HorizontalAlignment(HorizontalAlignment::Left);mediaPick.SelectionChanged([this](auto&&,auto&&){mediaPreview.Source(nullptr);});mediaControlPick=ComboBox();mediaControlPick.Header(box_value(L"Signed media control"));
 auto row=horizontal();addCommand(row,L"Check scope",mediaActionStatus,[this]{loadMedia();});addCommand(row,L"Check incoming grants",mediaActionStatus,[this]{obs::need(relayModel().canList(),"Endpoint unavailable");runAction(obsui::request("media_list"),60000,mediaActionStatus,[this](auto&r){mediaControls=obsui::inbox(r);for(auto&i:mediaControls.items)obs::need(i.kind=="file"&&i.mime==obsmedia::MIME,"Invalid control");fillPicker(mediaControlPick,mediaControls.items,[](auto&i){return ws(i.fromLabel)+L" · "+ws(i.name);});text(mediaActionStatus,L"Choose a signed grant or reply.");});});
 addCommand(row,L"Accept control",mediaActionStatus,[this]{obs::need(relayModel().canList(),"Endpoint unavailable");auto i=pick(mediaControlPick,mediaControls.items);auto q=obsui::request("media_accept");q.o["id"]=obs::J::st(i.id);runAction(q,120000,mediaActionStatus,[this](auto&){loadMedia();});});
 p.Children().Append(row);p.Children().Append(mediaControlPick);
 row=horizontal();addCommand(row,L"Refresh folder",mediaActionStatus,[this]{mediaRequest(mediaState.state.folder);});
 addCommand(row,L"Open folder",mediaActionStatus,[this]{auto i=pick(mediaPick,mediaState.state.rows);obs::need(i.kind=="folder","Select folder");mediaRequest(i.id);});
 addCommand(row,L"Go up",mediaActionStatus,[this]{auto& b=mediaState.state.breadcrumbs;obs::need(b.size()>1,"Root folder");mediaRequest(b[b.size()-2].id);});
 addCommand(row,L"Next page",mediaActionStatus,[this]{obs::need(!mediaState.state.next.empty(),"No more results");mediaRequest(mediaState.state.folder,mediaState.state.next);});
 p.Children().Append(row);p.Children().Append(mediaPick);p.Children().Append(mediaRows.view);
 row=horizontal();addCommand(row,L"Previous local page",mediaActionStatus,[this]{obs::need(mediaState.offset>=50,"First local page");loadMedia(mediaState.offset-50);});
 addCommand(row,L"Next local page",mediaActionStatus,[this]{obs::need(mediaState.offset+50<size_t(mediaState.state.count),"No more cached entries");loadMedia(mediaState.offset+50);});
 addCommand(row,L"Request preview",mediaActionStatus,[this]{auto item=pick(mediaPick,mediaState.state.rows);obs::need(item.kind=="media"&&item.thumbnail&&relayModel().canList()&&mediaState.canRequest(nowMs(),"thumbnail"),"Preview not granted");runAction(obsmedia::req("thumbnail",obsmedia::itemArgs(item)),120000,mediaActionStatus,[this](auto&){loadMedia();});});
 addCommand(row,L"Show preview",mediaActionStatus,[this]{auto item=pick(mediaPick,mediaState.state.rows);obs::need(mediaState.active(nowMs()),"Scope expired");runAction(obsmedia::thumbnailReq(item),10000,mediaActionStatus,[this,item](auto&r){showThumbnail(item,r);});});p.Children().Append(row);p.Children().Append(mediaPreview);
 row=horizontal();addCommand(row,L"Download status",mediaActionStatus,[this]{loadDownload();});addCommand(row,L"Download selected",mediaActionStatus,[this]{auto item=pick(mediaPick,mediaState.state.rows);mediaState.selected=item.id;obs::need(relayModel().canList()&&obsmedia::canStart(download,mediaState,nowMs()),"Download unavailable");auto folder=obsui::chooseOpen(owner(),true,L"Save verified media copy");if(!folder)return;runAction(obsmedia::downloadBegin(item,to_string(hs(*folder))),15000,mediaActionStatus,[this](auto&r){download=obsmedia::downloadDisplay(r);text(mediaActionStatus,L"Download prepared. Request verified ranges.");});});
 addCommand(row,L"Next range",mediaActionStatus,[this]{obs::need(download&&relayModel().canList()&&obsmedia::matches(*download,mediaState.state,nowMs())&&(download->phase=="ready"||download->phase=="paused"),"Download not active");runAction(obsui::request("media_download_next"),120000,mediaActionStatus,[this](auto&){loadDownload();});});
 addCommand(row,L"Pause",mediaActionStatus,[this]{obs::need(download&&download->phase=="ready","Not active");runAction(obsui::request("media_download_pause"),10000,mediaActionStatus,[this](auto&){loadDownload();});});
 addCommand(row,L"Save verified file",mediaActionStatus,[this]{obs::need(download&&relayModel().canList()&&obsmedia::matches(*download,mediaState.state,nowMs())&&download->phase=="ranges_complete","Ranges incomplete");runAction(obsui::request("media_download_finalize"),120000,mediaActionStatus,[this](auto&r){download=obsmedia::downloadDisplay(r);text(mediaActionStatus,download&&download->saved?L"Verified file saved.":L"Not yet saved.");});});
 p.Children().Append(row);
}
void App::relayFile(bool sendNow){
 auto m=relayModel();auto p=pick(relayPeerPick,relayPeers);m.peerId=p.id;obs::need(m.canChoose(),"Recipient unavailable");auto source=obsui::chooseOpen(owner(),false,L"Choose file to share");if(!source)return;m.source=to_string(hs(*source));
 auto q=obsui::queueRequest(m,sendNow,"application/octet-stream");
 runAction(q,sendNow?300000:30000,transferActionStatus,[this](auto&r){auto t=obsui::snapshot(r);text(transferActionStatus,t.receipt?L"Delivered · signed receipt verified.":hs(L"Local status: "+ws(t.state)));refresh();});
}
void App::initTransferActions(StackPanel const& p){
 transferActionStatus=label(L"Enrolled relay recipients only. Nearby trust is separate.",14,false,true);p.Children().Append(transferActionStatus);
 relayPeerPick=ComboBox();relayPeerPick.Header(box_value(L"Verified recipient"));p.Children().Append(relayPeerPick);auto row=horizontal();
 addCommand(row,L"Queue file",transferActionStatus,[this]{relayFile(false);});addCommand(row,L"Send file",transferActionStatus,[this]{relayFile(true);});p.Children().Append(row);
 queuePick=ComboBox();queuePick.Header(box_value(L"Local encrypted queue"));p.Children().Append(queuePick);row=horizontal();addCommand(row,L"Refresh queue",transferActionStatus,[this]{refresh();});
 addCommand(row,L"Resume selected",transferActionStatus,[this]{auto m=relayModel();auto q=pick(queuePick,m.queue);m.queueId=q.id;runAction(obsui::resumeRequest(m),300000,transferActionStatus,[this](auto&r){auto t=obsui::snapshot(r);text(transferActionStatus,t.receipt?L"Delivered · signed receipt verified.":hs(L"Local status: "+ws(t.state)));refresh();});});p.Children().Append(row);
 inboxPick=ComboBox();inboxPick.Header(box_value(L"Verified incoming file"));p.Children().Append(inboxPick);row=horizontal();
 addCommand(row,L"Check inbox",transferActionStatus,[this]{obs::need(relayModel().canList(),"No endpoint");runAction(obsui::inboxRequest(""),60000,transferActionStatus,[this](auto&r){relayInbox=obsui::inbox(r);relayInbox.items.erase(std::remove_if(relayInbox.items.begin(),relayInbox.items.end(),[](auto&i){return i.kind!="file"||i.mime==obsmedia::MIME;}),relayInbox.items.end());fillPicker(inboxPick,relayInbox.items,[](auto&i){return ws(i.name)+L" · "+ws(i.fromLabel);});text(transferActionStatus,L"Verified inbox refreshed.");});});
 addCommand(row,L"Receive file",transferActionStatus,[this]{auto m=relayModel();m.received=relayInbox;m.inboxFresh=true;m.inboxId=pick(inboxPick,relayInbox.items).id;obs::need(m.canReceive(),"Cannot receive");auto dest=obsui::chooseOpen(owner(),true,L"Choose save folder");if(dest)runAction(obsui::receiveRequest(m,to_string(hs(*dest))),300000,transferActionStatus,[this](auto&r){auto t=obsui::snapshot(r);text(transferActionStatus,t.receipt?L"File saved · signed receipt verified.":L"Receipt not yet confirmed.");});});addCommand(row,L"Stop waiting",transferActionStatus,[this]{stopWaiting();});p.Children().Append(row);
}
void App::initShareActions(StackPanel const& p){
 shareActionStatus=label(L"Share only the selected day's recorded coverage.",14,false,true);p.Children().Append(shareActionStatus);
 sharePeerPick=ComboBox();sharePeerPick.Header(box_value(L"Verified phone"));p.Children().Append(sharePeerPick);shareApps=CheckBox();shareApps.Content(box_value(L"Include application durations"));shareApps.IsChecked(false);p.Children().Append(shareApps);
 addCommand(p,L"Share selected PC day",shareActionStatus,[this]{
  auto m=relayModel();auto peer=pick(sharePeerPick,sharePeers);obsshare::Plan plan;plan.status=m.st;plan.checked=true;plan.actual=!fixture;plan.day=to_string(hs(selectedDate));plan.scope=to_string(hs(scopeOverride.empty()?obsdash::defaultCollectorScope():scopeOverride));plan.peer=peer.id;
  plan.localFresh=latestDashboard&&latestDashboard->windowsTimeline.state==obsdash::State::Ready&&latestDashboard->date.date==plan.day&&latestDashboard->combined.local&&latestDashboard->combined.local->observed.value_or(0)>0;
  plan.shareApps=shareApps.IsChecked()&&shareApps.IsChecked().Value();runAction(obsshare::request(plan),300000,shareActionStatus,[this](auto&r){auto t=obsshare::sent(r);text(shareActionStatus,t.transfer.receipt?L"PC day delivered · signed receipt verified.":hs(L"Local status: "+ws(t.transfer.state)));refresh();});
 });
 shareQueuePick=ComboBox();shareQueuePick.Header(box_value(L"Outgoing summary"));p.Children().Append(shareQueuePick);
 auto row=horizontal();addCommand(row,L"Check shared summaries",shareActionStatus,[this]{obs::need(relayModel().canLocalList(),"Not enrolled");runAction(obsshare::listRequest(),10000,shareActionStatus,[this](auto&r){shareOutgoing=obsshare::queue(r);fillPicker(shareQueuePick,shareOutgoing,[](auto&i){return ws(i.summary.day)+L" · "+ws(i.state);});text(shareActionStatus,L"Verified local summary queue.");});});
 addCommand(row,L"Retry summary",shareActionStatus,[this]{obs::need(relayModel().canList(),"Endpoint unavailable");auto item=pick(shareQueuePick,shareOutgoing);runAction(obsshare::resume(item),300000,shareActionStatus,[this](auto&r){auto t=obsshare::sent(r);text(shareActionStatus,t.transfer.receipt?L"Delivered · signed receipt verified.":hs(L"Local status: "+ws(t.transfer.state)));refresh();});});p.Children().Append(row);
}

void App::initStatsActions(StackPanel const& p){
 statsActionStatus=label(L"Import only signed reports from enrolled devices.",14,false,true);p.Children().Append(statsActionStatus);statsInboxPick=ComboBox();statsInboxPick.Header(box_value(L"Incoming signed report"));
 auto row=horizontal();addCommand(row,L"Import signed report",statsActionStatus,[this]{obs::need(relayModel().canLocalList(),"Enrollment unavailable");auto f=obsui::chooseOpen(owner(),false,L"Choose signed summary",true);if(f)runAction(obsstats::importRequest(to_string(hs(*f))),30000,statsActionStatus,[this](auto&r){obs::need(r.keys({"ok","result"}),"Import response shape");text(statsActionStatus,L"Import processed. Verifying stored source.");refresh();});});
 addCommand(row,L"Check report inbox",statsActionStatus,[this]{obs::need(relayModel().canList(),"Endpoint unavailable");runAction(obsstats::inboxRequest(),60000,statsActionStatus,[this](auto&r){statsInbox=obsstats::statsInbox(r);fillPicker(statsInboxPick,statsInbox.items,[](auto&i){return ws(i.fromLabel)+L" · "+ws(i.name);});text(statsActionStatus,L"Verified report inbox.");});});
 addCommand(row,L"Receive report",statsActionStatus,[this]{obs::need(relayModel().canList(),"Endpoint unavailable");auto item=pick(statsInboxPick,statsInbox.items);runAction(obsstats::receiveRequest(item.id),120000,statsActionStatus,[this,item](auto&r){auto base=r;base.o.erase("result");auto t=obsui::snapshot(base);obs::need(t.id==item.id,"Receipt identity");text(statsActionStatus,t.receipt?L"Report received · signed receipt verified.":L"Receipt not confirmed.");refresh();});});p.Children().Append(row);p.Children().Append(statsInboxPick);
}
