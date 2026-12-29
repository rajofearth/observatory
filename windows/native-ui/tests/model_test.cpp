#include "../core/model.hpp"
#include <iostream>
#include <cassert>
using namespace obs;
int main(){auto d=indiaDay("2026-12-28");assert(d.lo==1798396200000LL); // verify independently UTC clock before changing
 int count=0;
 auto reject=[&](auto fn){try{fn();assert(false);}catch(const std::runtime_error&){count++;}};
 reject([&]{indiaDay("2026-02-29");});assert(indiaDay("2028-02-29").hi-indiaDay("2028-02-29").lo==86400000);count++;
 auto r=J::obj({{"start_ms",J::n(d.lo+1000)},{"end_ms",J::n(d.lo+61001)},{"day",J::st(d.date)},{"state",J::obj({{"status",J::st("active")},{"app",J::st("Zed.exe")},{"domain",J{}},{"audible",J::bl(false)}})}});
 auto frame=canonical(r)+"\n{\"_reader\":{\"rows\":1,\"trailing_partial\":false}}\n";auto f=readerFrames(frame);auto rows=timeline(f,d);assert(rows.size()==1&&rows[0].end-rows[0].start==60001);count++;
 reject([&]{readerFrames(frame.substr(0,frame.size()-1));});reject([&]{readerFrames("{\"_reader\":{\"rows\":1,\"trailing_partial\":false}}\n");});
 reject([&]{timeline(Frames{{r,r}},d);});auto bad=r;bad.o["state"].o["app"]=J::st("C:\\private");reject([&]{timeline(Frames{{bad}},d);});
 bad=r;bad.o["state"].o["status"]=J::st("idle");reject([&]{timeline(Frames{{bad}},d);});
 auto both=rows;both.push_back({d.lo+2000,d.lo+62000,1,"screen","Browser","",false});auto t=unionTotals(both,d.lo,d.hi);assert(t.use[0]==60001&&t.use[1]==60000&&t.unionUse==61000&&t.overlap==59001);count++;
 assert(unionTotals(both,d.lo+3000,d.lo+4000).unionUse==1000);count++;
 assert(readerFrames("{\"_reader\":{\"rows\":0,\"trailing_partial\":true}}\n").trailing);count++;
 auto h=Parser("{\"at_ms\":"+std::to_string(d.lo)+",\"ac_power\":true,\"battery_percent\":null,\"remaining_battery_s\":null,\"cpu_percent\":10.5,\"memory_total_bytes\":100,\"memory_used_bytes\":50,\"network_rx_delta\":null,\"network_tx_delta\":0,\"network_hardware_interfaces\":1,\"disks\":[]}").parse();auto s=health(Frames{{h}},d);assert(s.size()==1&&!s[0].battery&&s[0].memory==50&&!s[0].rx&&s[0].tx==0);count++;
 h.o["memory_used_bytes"]=J::n(200);reject([&]{health(Frames{{h}},d);});
 std::cout<<count<<" native collector model tests PASS\n";
}
