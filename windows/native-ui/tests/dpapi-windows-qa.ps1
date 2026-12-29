$ErrorActionPreference='Stop'
$PSNativeCommandUseErrorActionPreference=$false
Set-Location (Split-Path $PSScriptRoot)
$root=Join-Path (Get-Location) 'fixture-state'
$dir=Join-Path $root ([guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $dir -Force|Out-Null
$lo=[DateTimeOffset]::Parse('2026-12-28T00:00:00+05:30').ToUnixTimeMilliseconds()
$records=@(
 @{start_ms=$lo+450*60000;end_ms=$lo+475*60000;day='2026-12-28';state=@{status='active';app='Brave.exe';domain='github.com';audible=$false}},
 @{start_ms=$lo+475*60000;end_ms=$lo+500*60000;day='2026-12-28';state=@{status='idle';app=$null;domain=$null;audible=$false}},
 @{start_ms=$lo+500*60000;end_ms=$lo+570*60000;day='2026-12-28';state=@{status='active';app='Zed.exe';domain=$null;audible=$false}}
)
$health=@(@{at_ms=$lo+450*60000;ac_power=$false;battery_percent=80;remaining_battery_s=$null;cpu_percent=12.5;memory_total_bytes=16000000000;memory_used_bytes=7650000000;network_rx_delta=$null;network_tx_delta=$null;network_hardware_interfaces=1;disks=@()})
function Seed($name,$rows){$lines=@($rows|ForEach-Object {$b=[Text.Encoding]::UTF8.GetBytes((ConvertTo-Json -InputObject $_ -Depth 8 -Compress));$enc=[Security.Cryptography.ProtectedData]::Protect($b,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser);[Convert]::ToHexString($enc).ToLowerInvariant()});[IO.File]::WriteAllText((Join-Path $dir $name),($lines -join "`n")+"`n",[Text.UTF8Encoding]::new($false))}
Seed 'timeline-2026-12-28.journal' $records
Seed 'health-2026-12-28.journal' $health
$r=& .\build\obs-reader-qa.exe $dir '2026-12-28';if($LASTEXITCODE -ne 0 -or $r -notmatch 'timeline=3 health=1 .*exact_active_ms=5700000'){throw "Native DPAPI QA not passed: $r"};$r
$r=& .\build\obs-reader-qa.exe $dir '2026-12-27';if($LASTEXITCODE -ne 0 -or $r -notmatch 'missing=1'){throw 'Missing day check failed'};$r
$path=Join-Path $dir 'timeline-2026-12-28.journal';$raw=[IO.File]::ReadAllText($path)
try{
 [IO.File]::WriteAllText($path,$raw+'a1b2',[Text.UTF8Encoding]::new($false))
 $r=& .\build\obs-reader-qa.exe $dir '2026-12-28';if($LASTEXITCODE -ne 0 -or $r -notmatch 'trailing=1'){throw 'Partial append check failed'};$r
 [IO.File]::WriteAllText($path,$raw+"a1b2`n",[Text.UTF8Encoding]::new($false))
 & .\build\obs-reader-qa.exe $dir '2026-12-28';if($LASTEXITCODE -eq 0){throw 'Malformed record accepted'}
}finally{[IO.File]::WriteAllText($path,$raw,[Text.UTF8Encoding]::new($false))}
& .\build\obs-stats-qa.exe;if($LASTEXITCODE -ne 0){throw 'Windows OS ICU stats parity failed'}
Write-Output "Synthetic-only QA data remains under $dir. No existing data touched. To manually test actual reader UI: build\Observatory-Native.exe --collector-scope APPROVED_SYNTHETIC_DIR 2026-12-28"
