$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
$c=(Get-Command aarch64-w64-mingw32-clang++.exe).Source
& $c -std=c++17 -O2 -static -D_WIN32_WINNT=0x0A00 -DNTDDI_VERSION=0x0A000006 -municode -mwindows observatory.cpp -o Observatory-Native.exe -lgdiplus -lcomctl32 -lshell32 -luser32 -lgdi32 -ldwmapi
if($LASTEXITCODE -ne 0){throw 'Build failed'}
