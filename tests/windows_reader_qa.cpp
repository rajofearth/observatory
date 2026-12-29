#ifndef UNICODE
#define UNICODE
#endif
#include "../core/windows_reader.hpp"
#include <cstdio>
int wmain(int argc,wchar_t**argv){if(argc!=3)return 1;try{std::wstring wday=argv[2];auto day=obs::indiaDay(std::string(wday.begin(),wday.end()));const auto src=obs::readSourceWindows(argv[1],day);auto t=obs::unionTotals(src.spans,day.lo,day.hi);printf("timeline=%zu health=%zu trailing=%d missing=%d exact_active_ms=%lld\n",src.spans.size(),src.samples.size(),src.trailing,src.missing,(long long)t.use[0]);return 0;}catch(const std::exception&){fputs("reader failed closed\n",stderr);return 2;}}
