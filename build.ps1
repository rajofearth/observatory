$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$c=(Get-Command aarch64-w64-mingw32-clang++.exe).Source
$cc=(Get-Command aarch64-w64-mingw32-clang.exe).Source
$rc=(Get-Command aarch64-w64-mingw32-windres.exe -ErrorAction Stop).Source
New-Item -ItemType Directory -Path build -Force|Out-Null
& $rc -i native.rc -O coff -o build/native-res.o
if($LASTEXITCODE -ne 0){throw 'Resource compile failed'}
& $c -std=c++17 -O2 -static -D_WIN32_WINNT=0x0A00 -DNTDDI_VERSION=0x0A000006 -municode -mwindows observatory.cpp build/native-res.o -o build/Observatory-Native.exe -lgdiplus -lcomctl32 -lshell32 -luser32 -lgdi32 -ldwmapi -ldwrite -luxtheme -lbcrypt -lole32 -luuid
if($LASTEXITCODE -ne 0){throw 'Native UI build failed'}
& $cc -O2 -municode reader/journal_reader.c reader/journal_codec.c -o build/obs-journal-read.exe -lcrypt32
if($LASTEXITCODE -ne 0){throw 'Reader build failed'}
& $c -std=c++17 -O2 -static -D_WIN32_WINNT=0x0A00 -DNTDDI_VERSION=0x0A000006 -municode tests/windows_reader_qa.cpp -o build/obs-reader-qa.exe
if($LASTEXITCODE -ne 0){throw 'Reader QA build failed'}
& $c -std=c++17 -O2 -static -D_WIN32_WINNT=0x0A00 -DNTDDI_VERSION=0x0A000006 tests/stats_test.cpp -o build/obs-stats-qa.exe
if($LASTEXITCODE -ne 0){throw 'Stats QA build failed'}
