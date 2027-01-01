#pragma once
namespace obswinui {
enum class StartupState { Off, Registered, Stale, Conflict, Unavailable };
struct StartupStatus {StartupState state=StartupState::Unavailable;bool registered=false,canChange=false;};
// Current-user Startup folder only. No network/collector operations, no
// global service, no registry changes, no executable launch.
StartupStatus startupStatus() noexcept;
StartupStatus setStartup(bool enable) noexcept;
// Tests only: uses a new disposable directory and copied pinned host.
// Never accesses or changes the actual Windows Startup folder.
bool startupRegistrationSelfTest() noexcept;
}
