#include "../core/journal_ui_model.hpp"
#include <iostream>
int main(){using namespace obsjournal;string day="2026-12-28",device="2242804a-a955-4da2-8898-6606c493a6f6",session="1798396200000-dddddddddddddddddddddddddddddddd";for(auto d:{listRequest(day),inboxRequest(),inboxRequest(device),receiveRequest(device),sessionRequest(device,session,day),sessionRequest(device,session,day,0)})std::cout<<canonical(d)<<"\n";}
