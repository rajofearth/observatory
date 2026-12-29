[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$SourceDirectory)
$ErrorActionPreference = 'Stop'
$upstream = 'https://github.com/Ray-lea/Argus.git'
$commit = 'f0cda7251b279cfd0b834b9e2bd7defce933efb6'
$tree = '119b36a703067c388212c32ae7f75f77afb38642'
$dest = [IO.Path]::GetFullPath($SourceDirectory)
if (Test-Path $dest) { throw "Choose a new empty source path: $dest" }
& git clone --no-checkout --config core.autocrlf=false $upstream $dest
if ($LASTEXITCODE) { throw 'Argus clone failed' }
Push-Location $dest
try {
    & git checkout --detach $commit
    if ($LASTEXITCODE -or ((& git rev-parse HEAD).Trim() -ne $commit)) { throw 'Pinned source revision unavailable' }
    & git -c 'user.name=Observatory CI' -c 'user.email=ci@local.invalid' am (Join-Path $PSScriptRoot 'observatory-shell.patch')
    if ($LASTEXITCODE) { throw 'Could not apply Observatory source patches' }
    & git -c 'user.name=Observatory CI' -c 'user.email=ci@local.invalid' am (Join-Path $PSScriptRoot 'mobile-summaries.patch')
    if ($LASTEXITCODE) { throw 'Could not apply mobile summary integration' }
    if ((& git rev-parse 'HEAD^{tree}').Trim() -ne $tree) { throw 'Source tree verification failed' }
    if (& git status --porcelain) { throw 'Unexpected source modifications' }
    Write-Host "Verified Argus $commit with Observatory tree $tree"
} finally { Pop-Location }
