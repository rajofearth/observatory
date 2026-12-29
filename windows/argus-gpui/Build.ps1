[CmdletBinding()]
param(
    [ValidateSet('x64','arm64')][string]$Architecture = 'x64',
    [Parameter(Mandatory=$true)][string]$SourceDirectory,
    [Parameter(Mandatory=$true)][string]$OutputDirectory,
    [ValidateRange(1,8)][int]$Jobs = 3
)
$ErrorActionPreference = 'Stop'
$src = [IO.Path]::GetFullPath($SourceDirectory)
$out = [IO.Path]::GetFullPath($OutputDirectory)
if (Test-Path $out) { throw "Choose a new output path: $out" }
$expected = 'aa24199b1ed6a7b910c22532f359583b24efd185'
if ((& git -C $src rev-parse 'HEAD^{tree}').Trim() -ne $expected -or (& git -C $src status --porcelain)) { throw 'Run Prepare-Source.ps1 to obtain the exact source tree' }
$target = if ($Architecture -eq 'arm64') {'aarch64-pc-windows-msvc'} else {'x86_64-pc-windows-msvc'}
$hostArch = if ($env:PROCESSOR_ARCHITECTURE -eq 'ARM64') {'arm64'} else {'x64'}
$vswhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
$vs = & $vswhere -latest -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath
if (-not $vs) { throw 'Visual Studio C++ build tools unavailable' }
$devcmd = Join-Path $vs 'Common7\Tools\VsDevCmd.bat'
$lines = & cmd.exe /d /c ('call "{0}" -no_logo -arch={1} -host_arch={2} >nul && set' -f $devcmd,$Architecture,$hostArch)
if ($LASTEXITCODE) { throw 'MSVC toolchain initialization failed' }
foreach ($line in $lines) {
  $i = $line.IndexOf('=')
  if ($i -gt 0) { [Environment]::SetEnvironmentVariable($line.Substring(0,$i),$line.Substring($i+1),'Process') }
}
if (-not (Get-Command cl.exe -ErrorAction SilentlyContinue)) { throw 'MSVC compiler unavailable' }
$fxc = Get-Command fxc.exe -ErrorAction SilentlyContinue
if (-not $fxc) {
    $sdkBin = Join-Path ${env:ProgramFiles(x86)} 'Windows Kits\10\bin'
    $fxc = Get-ChildItem $sdkBin -Recurse -File -Filter fxc.exe | Where-Object { $_.Directory.Name -eq $hostArch } | Sort-Object FullName -Descending | Select-Object -First 1
    if (-not $fxc) { throw 'Windows SDK fxc.exe is required for genuine D3D11 shaders' }
    $env:GPUI_FXC_PATH = $fxc.FullName
} else { $env:GPUI_FXC_PATH = $fxc.Source }
& rustup toolchain install 1.100.0 --profile minimal --target $target
if ($LASTEXITCODE) { throw 'Pinned Rust toolchain setup failed' }
New-Item -ItemType Directory $out | Out-Null
Push-Location $src
try {
    & rustup run 1.100.0 cargo build --locked -p observatory-gpui --release --target $target --jobs $Jobs
    if ($LASTEXITCODE) { throw 'GPUI build failed' }
    Copy-Item (Join-Path $src "target\$target\release\observatory-gpui.exe") (Join-Path $out 'Observatory.exe')
    Push-Location $out
    try {
      $backend = Join-Path $src 'src-observatory\backend'
      & cl.exe /nologo /DNOMINMAX /O2 /EHsc /std:c++17 (Join-Path $backend 'bridge.cpp') /Fe:Observatory-Dashboard-Bridge-arm64.exe
      if ($LASTEXITCODE) { throw 'Dashboard bridge build failed' }
      & cl.exe /nologo /O2 /TC /std:c11 (Join-Path $backend 'reader\journal_reader.c') (Join-Path $backend 'reader\journal_codec.c') /Fe:obs-journal-read.exe /link Crypt32.lib
      if ($LASTEXITCODE) { throw 'Journal reader build failed' }
      Get-ChildItem -LiteralPath $out -Filter '*.obj' -File | Remove-Item
      & cl.exe /nologo /O2 /EHsc /std:c++17 (Join-Path $backend 'test.cpp') /Fe:obs-model-test.exe
      if ($LASTEXITCODE) { throw 'Model test build failed' }
      if ($Architecture -eq $hostArch) {
        & .\obs-model-test.exe
        if ($LASTEXITCODE) { throw 'Model test failed' }
      } else { Write-Host 'Cross-compiled model test not executed on different CPU architecture.' }
      $headlessJournalVerified = $false
      if ($Architecture -eq $hostArch) {
        $qaRoot = Join-Path ([IO.Path]::GetTempPath()) ('observatory-synthetic-'+[Guid]::NewGuid().ToString('N'))
        try {
          & (Join-Path $src 'src-observatory\tests\Make-SyntheticJournal.ps1') -Root $qaRoot
          $env:OBS_QA_SCOPE = Join-Path $qaRoot 'journal'
          $env:OBS_QA_EMPTY_SCOPE = Join-Path $qaRoot 'empty'
          $env:OBS_QA_BRIDGE = Join-Path $out 'Observatory-Dashboard-Bridge-arm64.exe'
          Push-Location $src
          try {
            & rustup run 1.100.0 cargo test --locked -p observatory-gpui --target $target --jobs $Jobs -- --nocapture
            if ($LASTEXITCODE) { throw 'Headless GPUI navigation/actual DPAPI journal QA failed' }
            $headlessJournalVerified = $true
          } finally { Pop-Location }
        } finally {
          Remove-Item Env:OBS_QA_SCOPE,Env:OBS_QA_EMPTY_SCOPE,Env:OBS_QA_BRIDGE -ErrorAction SilentlyContinue
          if (Test-Path -LiteralPath $qaRoot) {Remove-Item -LiteralPath $qaRoot -Recurse -Force}
        }
      } else { Write-Host 'Headless journal integration test requires matching host architecture.' }
      Remove-Item -LiteralPath (Join-Path $out 'obs-model-test.exe')
      Get-ChildItem -LiteralPath $out -Filter '*.obj' -File | Remove-Item
      Copy-Item (Join-Path $PSScriptRoot 'LICENSE') $out
      Copy-Item (Join-Path $PSScriptRoot 'THIRD-PARTY-NOTICES.txt') $out
      Copy-Item (Join-Path $PSScriptRoot 'observatory-shell.patch') $out
      $sourceArchive = Join-Path $out 'Observatory-Argus-corresponding-source.zip'
      & git -C $src archive --format=zip --prefix=Observatory-Argus/ -o $sourceArchive HEAD
      if ($LASTEXITCODE) { throw 'Corresponding source archive failed' }
      $sourceInfo = [ordered]@{name=(Split-Path $sourceArchive -Leaf); bytes=(Get-Item $sourceArchive).Length; sha256=(Get-FileHash -Algorithm SHA256 $sourceArchive).Hash.ToLowerInvariant()}
      $machine = if ($Architecture -eq 'arm64') {0xAA64} else {0x8664}
      $manifest = foreach ($exe in Get-ChildItem -LiteralPath $out -Filter '*.exe' -File) {
         $bytes = [IO.File]::ReadAllBytes($exe.FullName)
         if ($bytes.Length -lt 64 -or $bytes[0] -ne 77 -or $bytes[1] -ne 90) { throw "Invalid PE: $($exe.Name)" }
         $pe = [BitConverter]::ToInt32($bytes,0x3c)
         if ($pe -lt 0 -or $pe+6 -gt $bytes.Length -or [BitConverter]::ToUInt32($bytes,$pe) -ne 0x4550 -or [BitConverter]::ToUInt16($bytes,$pe+4) -ne $machine) { throw "Wrong PE architecture: $($exe.Name)" }
         [ordered]@{name=$exe.Name; bytes=$exe.Length; sha256=(Get-FileHash -Algorithm SHA256 $exe.FullName).Hash.ToLowerInvariant(); architecture=$Architecture}
      }
      [ordered]@{upstream='f0cda7251b279cfd0b834b9e2bd7defce933efb6';tree=$expected;files=@($manifest);corresponding_source=$sourceInfo;headless_journal_workflow_verified=$headlessJournalVerified;hardware_runtime_verified=$false} | ConvertTo-Json -Depth 4 | Set-Content -Encoding utf8 'build-manifest.json'
    } finally { Pop-Location }
} finally { Pop-Location }
