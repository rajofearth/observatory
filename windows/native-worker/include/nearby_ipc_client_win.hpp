#pragma once
#include "nearby_ipc.hpp"
namespace obsnearby {
// Run these blocking functions on the WinUI background executor; never dispatcher.
// Host path is the exact expected installed sibling, verified by release packaging.
J nearbyControl(const std::filesystem::path& expectedHost,const J& request);
J nearbyWatch(const std::filesystem::path& expectedHost,int64_t after);
}
