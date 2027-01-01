#include "../dashboard_windows.hpp"
int main(){obsdash::WindowsConfig cfg;cfg.readerSha256=std::string(64,'a');auto p=obsdash::makeWindowsProvider(cfg);return p?0:1;}
