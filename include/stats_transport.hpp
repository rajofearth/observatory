#pragma once
#include "control.hpp"
#include "paired_stats.hpp"
namespace obsrelay {
inline constexpr const char* STATS_MIME="application/vnd.observatory.stats-v1+json";
inline constexpr size_t STATS_MAX=192*1024;
struct StatsKey{string device,source,day;};
bool statsDay(const string&);
class StatsStore{
public:
 virtual ~StatsStore()=default;
 virtual J get(const StatsKey&)=0;
 virtual void put(const StatsKey&,const J& envelope)=0;
 virtual std::vector<StatsKey> list(const string&day)=0;
 virtual J receipt(const string&transfer)=0;
 virtual void record(const string&transfer,const J& receipt)=0;
};
class StatsJournal{
 Crypto& c;const Registry&r;const Device&local;StatsStore&store;obs::IcuDay calendar;
public:
 StatsJournal(Crypto&,const Registry&,const Device&,StatsStore&);
 obsstats::SignedStats verify(const J&,const string& authenticatedSender,int64_t now);
 J read(const StatsKey&,int64_t now);
 J list(const string&day,int64_t now);
 J import(const J&,const string& authenticatedSender,int64_t now);
 J metadata(const Manifest&,const Meta&);
 J previous(const Manifest&,const Meta&);
 void record(const Manifest&,const Meta&,const J&ack,const J&result);
 bool activeSender(const string&)const;
};
struct StatsResult{RelaySnapshot snapshot;J result;};
class StatsTransport{
 Crypto& c;Transport&tr;Device local;Registry registry;StatsJournal journal;
public:
 StatsTransport(Crypto&,Transport&,Device,Registry,StatsStore&);
 StatsResult consume(const string&id);
 InboxPage list(const string&after="");
};
std::unique_ptr<StatsStore> windowsStatsStore(Crypto&,const OwnerPin&,const Device&,const std::filesystem::path&);
}
