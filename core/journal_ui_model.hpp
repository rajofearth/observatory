#pragma once
#include "relay_ui_model.hpp"
#include "timezone.hpp"
namespace obsjournal {
using namespace obs;
inline constexpr const char* MIME="application/vnd.observatory.journal-v1";
inline bool clipId(const string&s){if(s.size()!=46||s[13]!='-')return false;for(size_t i=0;i<13;i++)if(s[i]<'0'||s[i]>'9')return false;for(size_t i=14;i<s.size();i++)if(!((s[i]>='0'&&s[i]<='9')||(s[i]>='a'&&s[i]<='f')))return false;return true;}
inline string journalId(const J&j){auto s=j.str();need(clipId(s),"journal id");return s;}
inline J listRequest(const string&day){indiaDay(day);auto d=obsui::request("audio_journal_list");d.o["day"]=J::st(day);return d;}
inline J inboxRequest(const string&after=""){auto d=obsui::request("audio_journal_inbox");if(!after.empty()){need(obsui::uuid(after),"journal cursor");d.o["after"]=J::st(after);}return d;}
inline J receiveRequest(const string&id){need(obsui::uuid(id),"journal transfer id");auto d=obsui::request("audio_journal_receive");d.o["id"]=J::st(id);return d;}
inline J sessionRequest(const string&device,const string&session,const string&day){need(obsui::uuid(device)&&clipId(session),"journal selected session");indiaDay(day);auto d=obsui::request("audio_journal_session");d.o["device_id"]=J::st(device);d.o["session_id"]=J::st(session);d.o["day"]=J::st(day);return d;}
inline obsui::InboxPage inbox(const J&d){auto p=obsui::inbox(d);for(auto&i:p.items){need(i.kind=="audio"&&i.mime==MIME&&i.bytes>=9&&i.bytes<=1048576+4104,"dedicated journal inbox");need(i.name.rfind("obs-journal-",0)==0&&i.name.size()==12+46+4&&i.name.substr(i.name.size()-4)==".ojr"&&clipId(i.name.substr(12,46)),"journal encrypted filename");}return p;}
struct Segment {string clip,day,timezone;int64_t index=0,started=0,duration=0,bytes=0;};
struct Coverage {int64_t earliest=0,latest=0,receivedMs=0,gapMs=0,overlapMs=0,bytes=0;size_t count=0;};
inline Coverage coverage(vector<Segment> segments){Coverage c;c.count=segments.size();if(segments.empty())return c;std::set<int64_t> indices;std::set<string> clips;for(auto&s:segments){need(s.started>=1000000000000LL&&s.started<9000000000000LL&&s.duration>0&&s.duration<=120000&&s.bytes>0&&s.bytes<=1048576&&s.index>=0&&s.index<=4095&&clipId(s.clip)&&indices.insert(s.index).second&&clips.insert(s.clip).second,"verified segment bounds/identity");c.bytes+=s.bytes;}std::sort(segments.begin(),segments.end(),[](auto&a,auto&b){return a.started<b.started;});c.earliest=segments.front().started;c.latest=c.earliest;for(auto&s:segments){auto end=s.started+s.duration;if(s.started>c.latest)c.gapMs+=s.started-c.latest;auto uncovered=std::max(s.started,c.latest);if(end>uncovered)c.receivedMs+=end-uncovered;c.overlapMs+=s.duration-std::max<int64_t>(0,end-uncovered);c.latest=std::max(c.latest,end);}return c;}
}
