#pragma once
#include <cstdint>
#include <string>
namespace obsrelay {
enum class State{unpaired,ready,queued,reserving,uploading,waiting_for_receiver,receiving,delivered,offline_keep_local,conflict,error};
struct RelaySnapshot{State state=State::unpaired;std::uint64_t byte_count=0;std::string verified_sha256;bool receipt_verified=false;std::string error_kind;};
}
