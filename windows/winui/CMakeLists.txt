cmake_minimum_required(VERSION 3.23)
project(ObservatoryWinUI LANGUAGES CXX)
set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
if(NOT WIN32 OR NOT MSVC)
  message(FATAL_ERROR "Official WinUI 3 requires the hosted Windows/MSVC build")
endif()
find_program(WINAPP_CLI winapp REQUIRED)
if(NOT EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/.winapp/include")
  message(FATAL_ERROR "Run pinned winapp restore in windows/winui before configuring")
endif()
set(WORKER "${CMAKE_CURRENT_SOURCE_DIR}/../native-worker")
set(SRC "${WORKER}/src")
add_library(obs-backend STATIC
  nearby_controller.cpp
  "${SRC}/encoding.cpp" "${SRC}/wire.cpp" "${SRC}/crypto_win.cpp" "${SRC}/client.cpp"
  "${SRC}/control.cpp" "${SRC}/stats_transport.cpp" "${SRC}/audio_journal.cpp"
  "${SRC}/media_range_win.cpp" "${SRC}/winhttp.cpp" "${SRC}/local_win.cpp"
  "${SRC}/worker_protocol.cpp" "${SRC}/nearby_lan_win.cpp" "${SRC}/nearby_socket_win.cpp")
# The existing transport uses C++17 std::filesystem::path::u8string byte
# semantics. Keep it in its existing language mode; C++/WinRT shell is C++20.
set_target_properties(obs-backend PROPERTIES CXX_STANDARD 17 CXX_STANDARD_REQUIRED ON)
target_compile_definitions(obs-backend PRIVATE UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN NTDDI_VERSION=0x0A000005)
target_compile_options(obs-backend PRIVATE /bigobj /utf-8 /EHsc)
target_include_directories(obs-backend PRIVATE "${WORKER}/include")
add_executable(Observatory-WinUI WIN32 main.cpp app.manifest)
target_compile_definitions(Observatory-WinUI PRIVATE UNICODE _UNICODE NOMINMAX WIN32_LEAN_AND_MEAN NTDDI_VERSION=0x0A000005)
target_compile_options(Observatory-WinUI PRIVATE /bigobj /utf-8 /EHsc)
target_include_directories(Observatory-WinUI PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/.winapp/include" "${WORKER}/include")
if(CMAKE_GENERATOR_PLATFORM MATCHES "^[Aa][Rr][Mm]64$")
  set(ARCH arm64)
else()
  set(ARCH x64)
endif()
target_link_directories(Observatory-WinUI PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/.winapp/lib/${ARCH}")
target_link_libraries(Observatory-WinUI PRIVATE obs-backend WindowsApp.lib OneCoreUap.lib Microsoft.WindowsAppRuntime.Bootstrap.lib bcrypt ncrypt crypt32 winhttp shell32 ole32 uuid dnsapi iphlpapi ws2_32 user32)
if(EXISTS "${CMAKE_CURRENT_SOURCE_DIR}/.winapp/bin/${ARCH}")
  add_custom_command(TARGET Observatory-WinUI POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy_directory "${CMAKE_CURRENT_SOURCE_DIR}/.winapp/bin/${ARCH}" "$<TARGET_FILE_DIR:Observatory-WinUI>")
endif()
