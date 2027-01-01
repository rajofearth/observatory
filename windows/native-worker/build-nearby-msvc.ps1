param([Parameter(Mandatory=$true)][string]$Output)
$ErrorActionPreference='Stop'
$repo=(Resolve-Path (Join-Path $PSScriptRoot '../..')).Path
$out=[IO.Path]::GetFullPath($Output)
New-Item -ItemType Directory -Force -Path $out | Out-Null
$vswhere=Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
$vs=(& $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath | Select-Object -First 1)
if(-not $vs){throw 'Hosted Visual Studio C++ tools unavailable'}
Import-Module (Join-Path $vs 'Common7\Tools\Microsoft.VisualStudio.DevShell.dll')
Enter-VsDevShell -VsInstallPath $vs -SkipAutomaticLocation -DevCmdArguments '-arch=x64 -host_arch=x64' | Out-Null
$cl=(Get-Command cl.exe -ErrorAction Stop).Source
$worker=Join-Path $repo 'windows/native-worker'
$flags=@('/nologo','/std:c++17','/EHsc','/bigobj','/Zc:__cplusplus','/O1','/utf-8','/DNOMINMAX','/DUNICODE','/D_UNICODE','/D_WIN32_WINNT=0x0A00','/DNTDDI_VERSION=0x0A000005',"/I$worker\include")
$common=@('encoding','wire','crypto_win','client','control','stats_transport','audio_journal','media_range_win','winhttp','local_win','worker_protocol','nearby_lan_win','nearby_socket_win') | ForEach-Object {Join-Path $worker "src/$_.cpp"}
$libs=@('bcrypt.lib','ncrypt.lib','crypt32.lib','winhttp.lib','shell32.lib','ole32.lib','uuid.lib','dnsapi.lib','iphlpapi.lib','ws2_32.lib')
function Build-Nearby($name,$sources,$defines,$linker){
 $obj=Join-Path $out "$name-obj"; New-Item -ItemType Directory -Force -Path $obj | Out-Null
 Push-Location $obj
 try { & $cl @flags @defines @sources "/Fe:$out\$name.exe" /link @linker; if($LASTEXITCODE -ne 0){throw "$name compile/link failed"} }
 finally { Pop-Location }
}
Build-Nearby 'Observatory-Nearby' ($common+@(Join-Path $worker 'src/nearby_window_win.cpp')) @() ($libs+@('user32.lib','gdi32.lib','comctl32.lib','/SUBSYSTEM:WINDOWS'))
Build-Nearby 'Observatory-Nearby-Agent' ($common+@(Join-Path $worker 'src/nearby_agent_win.cpp')+@(Join-Path $worker 'src/nearby_agent_host_win.cpp')+@(Join-Path $worker 'src/nearby_tailnet_win.cpp')) @() ($libs+@('user32.lib','advapi32.lib','/SUBSYSTEM:WINDOWS'))
Build-Nearby 'Observatory-Nearby-QA' ($common+@(Join-Path $worker 'test/nearby_storage_win_test.cpp')) @('/DOBS_NEARBY_TEST_FIXTURE') ($libs+@('/SUBSYSTEM:CONSOLE'))
Build-Nearby 'Observatory-Nearby-Java-QA' @((Join-Path $worker 'test/nearby_java_cross.cpp'),(Join-Path $worker 'src/encoding.cpp'),(Join-Path $worker 'src/wire.cpp'),(Join-Path $worker 'src/crypto_win.cpp')) @('/DOBSRELAY_TEST_FIXTURE') @('bcrypt.lib','ncrypt.lib','crypt32.lib','/SUBSYSTEM:CONSOLE')
# Existing dashboard candidate opens only the exact freshly-built sibling.
$sha=(Get-FileHash -LiteralPath (Join-Path $out 'Observatory-Nearby.exe') -Algorithm SHA256).Hash.ToLower()
$pin=Join-Path $out 'nearby-pin.h'; Set-Content -LiteralPath $pin -Value ('#define OBSERVATORY_NEARBY_SHA256 "'+$sha+'"') -Encoding ascii
$native=Join-Path $repo 'windows/native-ui'; $resource=Join-Path $out 'observatory.res'
Push-Location $native
try { & rc.exe /nologo "/fo$resource" native.rc; if($LASTEXITCODE -ne 0){throw 'Dashboard resource compile failed'} }
finally { Pop-Location }
Build-Nearby 'Observatory-Native' @((Join-Path $native 'observatory.cpp'),$resource) @('/DOBSERVATORY_NEARBY_CANDIDATE',"/FI$pin") @('gdiplus.lib','comctl32.lib','shell32.lib','user32.lib','gdi32.lib','dwmapi.lib','dwrite.lib','uxtheme.lib','bcrypt.lib','ole32.lib','uuid.lib','/SUBSYSTEM:WINDOWS')
Get-ChildItem -LiteralPath $out -Filter '*.exe' | ForEach-Object { Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256 }
