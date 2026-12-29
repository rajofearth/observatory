#pragma once
#include "client.hpp"
#include <filesystem>
namespace obsrelay {
// Paths come from explicitly owner-selected source/destination and private app-data storage.
// No recursive discovery, no original-file removal, no automatic routing.
std::unique_ptr<QueueSource> stageWindowsQueue(Crypto&,const Registry&,const Device&,const string& recipient,const string& kind,const string& mime,const std::filesystem::path& source,const std::filesystem::path& privateQueueRoot,Progress progress={});
std::unique_ptr<QueueSource> loadWindowsQueue(Crypto&,const Registry&,const Device&,const string& id,const std::filesystem::path& privateQueueRoot);
std::unique_ptr<Destination> windowsDestination(Crypto&,const std::filesystem::path& selectedFolder,const std::filesystem::path& privateReceiptRoot);
Registry loadProtectedRegistry(Crypto&,const OwnerPin&,const std::filesystem::path& privateRegistryPath,int64_t now);
void storeProtectedRegistry(Crypto&,const Registry& next,const std::filesystem::path& privateRegistryPath,int64_t now);
}
