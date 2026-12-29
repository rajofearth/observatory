#pragma once
#include "stats_transport.hpp"
namespace obsrelay {
inline constexpr const char* JOURNAL_MIME="application/vnd.observatory.journal-v1";
inline constexpr size_t JOURNAL_HEADER_MAX=4096,JOURNAL_CONTENT_MAX=1024*1024,JOURNAL_FRAME_MAX=JOURNAL_CONTENT_MAX+JOURNAL_HEADER_MAX+8;
struct JournalClip{J header;string owner,device,recipient,clip,session,day,timezone,contentHash;int64_t index=0,started=0,duration=0;uint64_t contentBytes=0;};
struct JournalPayload{JournalClip clip;Bytes content;};
bool journalId(const string&);
bool journalM4a(const Bytes&);
class AudioStore{
public:
 virtual ~AudioStore()=default;
 virtual J header(const string&device,const string&clip)=0;
 virtual Bytes content(const string&device,const string&clip)=0;
 virtual std::vector<J> headers(const string&device="")=0;
 virtual void put(const JournalClip&,const Bytes&)=0;
 virtual J receipt(const string&transfer)=0;
 virtual void record(const string&transfer,const J&)=0;
};
class AudioJournal{
 Crypto&c;const Registry&r;const Device&local;AudioStore&store;obs::IcuDay calendar;
 J result(const JournalClip&,const string&);
 std::vector<JournalClip> session(const string&device,const string&session,int64_t now);
 J summarize(const std::vector<JournalClip>&,const string&day);
 void durable(const JournalClip&);
public:
 AudioJournal(Crypto&,const Registry&,const Device&,AudioStore&);
 bool activeSender(const string&)const;
 JournalClip verifyHeader(const J&,const string&sender,int64_t now);
 JournalPayload verifyFrame(const Bytes&,const string&sender,int64_t now);
 J ingest(const JournalPayload&,int64_t now);
 J list(const string&day,int64_t now);
 J read(const string&device,const string&session,const string&day,int afterIndex,int64_t now);
 void metadata(const Manifest&,const Meta&);
 J previous(const Manifest&,const Meta&);
 void record(const Manifest&,const Meta&,const J&ack,const J&result);
};
struct JournalResult{RelaySnapshot snapshot;J result;};
class AudioTransport{
 Crypto&c;Transport&tr;Device local;Registry registry;AudioJournal journal;
public:
 AudioTransport(Crypto&,Transport&,Device,Registry,AudioStore&);
 InboxPage list(const string&after="");
 JournalResult consume(const string&id);
};
std::unique_ptr<AudioStore> windowsAudioStore(Crypto&,const OwnerPin&,const Device&,const std::filesystem::path&);
}
