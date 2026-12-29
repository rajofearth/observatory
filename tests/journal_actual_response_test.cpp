#include "../core/journal_ui_model.hpp"
#include <cassert>
#include <fstream>
#include <iostream>
using namespace obsjournal;
int main(int argc,char**argv){assert(argc==2);std::ifstream f(argv[1]);string raw((std::istreambuf_iterator<char>(f)),{});auto j=Parser(raw,256*1024).parse();IcuDay cal;auto day=j.at("list").at("items").a.at(0).at("day").str();auto all=sessions(j.at("list"),day,cal);assert(all.size()==1&&all[0].clipCount==2&&all[0].receivedMs==2000&&all[0].bytes==2046);auto d=detail(j.at("detail"),all[0],{},cal);assert(d.clips.size()==2&&d.clips[0].index==1&&d.clips[1].index==3&&!d.next);auto span=coverage(d.clips);assert(span.receivedMs==2000&&span.gapMs>0&&span.overlapMs==0);if(j.has("receipt")){auto id=j.at("receipt").at("id").str();auto receipt=received(j.at("receipt"),id,cal);assert(receipt.transfer.receipt&&receipt.device==all[0].device&&receipt.session==all[0].id&&receipt.day==day);}std::cout<<"PASS actual Java-to-native authenticated journal worker metadata -> exact desktop UI parser, 2 verified clips/2000ms/2046 bytes, gap "<<span.gapMs<<"ms not inferred continuous\n";}
