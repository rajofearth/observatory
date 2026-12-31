// Compile/link gate only. Never advertises, listens or reaches outside the process.
#include "nearby_socket_win.hpp"
#include "nearby_engine.hpp"
#include <type_traits>
static_assert(!std::is_copy_constructible_v<obsnearby::WindowsLan>);
static_assert(!std::is_copy_constructible_v<obsnearby::WindowsSocketServer>);
int main(){return obsnearby::localPeerIPv4(0xc0a80102,0xc0a80103,24)?0:1;}
