#pragma once
#include <string>
namespace obsnearby {
// Use the OS-owned mDNS host when it is a DNS label. The opaque service name
// and application label are independent; this never renames the machine.
inline std::wstring dnsSdLocalHost(const std::wstring& name,const std::wstring& fallback){
    auto alnum=[](wchar_t c){return (c>=L'a'&&c<=L'z')||(c>=L'A'&&c<=L'Z')||(c>=L'0'&&c<=L'9');};
    if(name.empty()||name.size()>63||!alnum(name.front())||!alnum(name.back()))return fallback+L".local";
    for(auto c:name)if(!alnum(c)&&c!=L'-')return fallback+L".local";
    return name+L".local";
}
}
