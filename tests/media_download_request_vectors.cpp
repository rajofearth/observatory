#include "../core/media_download_ui.hpp"
#include <iostream>
using namespace obsmedia;
int main(){Item i;i.id="2242804a-a955-4da2-8898-6606c493a6f6";i.revision=string(64,'a');i.bytes=4096;i.modified=12345;auto emit=[](const J&d){std::cout<<obs::canonical(d)<<"\n";};emit(downloadBegin(i,"C:\\Synthetic\\Receive"));for(auto s:{"media_download_status","media_download_next","media_download_pause","media_download_finalize","media_download_discard"})emit(obsui::request(s));}
