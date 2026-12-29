# Actual release executable smoke test. Only intended for a disposable hosted
# Windows runner; never discovers or opens a machine's existing journals.
[CmdletBinding()]
param([Parameter(Mandatory=$true)][string]$PackageDirectory)
$ErrorActionPreference='Stop'
Set-StrictMode -Version 2.0
if ($env:GITHUB_ACTIONS -ne 'true' -or $env:RUNNER_ENVIRONMENT -ne 'github-hosted') {
    throw 'This desktop QA is restricted to GitHub-hosted disposable Windows runners.'
}
Add-Type -AssemblyName UIAutomationClient,UIAutomationTypes,WindowsBase,System.Security
Add-Type -TypeDefinition @'
using System;
using System.Collections.Generic;
using System.Runtime.InteropServices;
using System.Text;
public static class ObservatoryQADesktop {
    [DllImport("user32",SetLastError=true)] static extern IntPtr OpenInputDesktop(uint flags,bool inherit,uint access);
    [DllImport("user32",SetLastError=true)] static extern bool CloseDesktop(IntPtr desktop);
    delegate bool EnumWindowProc(IntPtr hwnd, IntPtr lParam);
    [DllImport("user32")] static extern bool EnumWindows(EnumWindowProc callback, IntPtr lParam);
    [DllImport("user32")] static extern uint GetWindowThreadProcessId(IntPtr hwnd, out uint pid);
    [DllImport("user32")] static extern bool IsWindowVisible(IntPtr hwnd);
    [DllImport("user32")] static extern bool IsWindowEnabled(IntPtr hwnd);
    [DllImport("user32")] static extern IntPtr GetWindow(IntPtr hwnd, uint command);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern int GetClassName(IntPtr hwnd,StringBuilder value,int count);
    [DllImport("user32",CharSet=CharSet.Unicode)] static extern int GetWindowText(IntPtr hwnd,StringBuilder value,int count);
    public class WindowInfo {
        public IntPtr Handle, Owner;
        public string ClassName, Title;
        public bool Visible, Enabled, OwnedByMain;
    }
    public static bool HasDesktop() {
        IntPtr h=OpenInputDesktop(0,false,0x0001); // DESKTOP_READOBJECTS only
        if(h==IntPtr.Zero) return false;
        CloseDesktop(h); return true;
    }
    public static WindowInfo[] GetProcessWindows(int processId, IntPtr main) {
        var result=new List<WindowInfo>();
        EnumWindows((hwnd,_)=>{
            uint pid; GetWindowThreadProcessId(hwnd,out pid);
            if(pid!=(uint)processId) return true; // Never inspect other processes' names.
            var cls=new StringBuilder(128); var title=new StringBuilder(128);
            GetClassName(hwnd,cls,cls.Capacity); GetWindowText(hwnd,title,title.Capacity);
            var owner=GetWindow(hwnd,4); // GW_OWNER
            var next=owner; bool owned=false;
            for(int n=0;n<16&&next!=IntPtr.Zero;n++){
                if(next==main){owned=true;break;}
                uint ownerPid;GetWindowThreadProcessId(next,out ownerPid);
                if(ownerPid!=(uint)processId)break;
                next=GetWindow(next,4);
            }
            result.Add(new WindowInfo{Handle=hwnd,Owner=owner,ClassName=cls.ToString(),Title=title.ToString(),
                Visible=IsWindowVisible(hwnd),Enabled=IsWindowEnabled(hwnd),OwnedByMain=owned});
            return true;
        },IntPtr.Zero);
        return result.ToArray();
    }
}
'@
if ([Diagnostics.Process]::GetCurrentProcess().SessionId -eq 0 -or -not [ObservatoryQADesktop]::HasDesktop()) {
    throw 'Hosted desktop unavailable: session 0 or inaccessible input desktop. No GUI verification performed.'
}
$package=[IO.Path]::GetFullPath($PackageDirectory)
$exe=Join-Path $package 'Observatory.exe'
$manifestPath=Join-Path $package 'build-manifest.json'
if (-not (Test-Path -LiteralPath $exe -PathType Leaf) -or -not (Test-Path -LiteralPath $manifestPath -PathType Leaf)) {
    throw 'Verified release package is missing.'
}
$manifest=Get-Content -LiteralPath $manifestPath -Raw | ConvertFrom-Json
if (-not $manifest.headless_journal_workflow_verified) {throw 'Existing headless DPAPI gate must pass first.'}
foreach ($entry in $manifest.files) {
    if ($entry.name -cnotin @('Observatory.exe','Observatory-Dashboard-Bridge-arm64.exe','obs-journal-read.exe')) {
        throw 'Unexpected executable in package manifest.'
    }
    if ($entry.architecture -ne 'x64' -or (Get-FileHash -LiteralPath (Join-Path $package $entry.name) -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256) {
        throw "Package PE/hash mismatch: $($entry.name)"
    }
}
if (@($manifest.files).Count -ne 3) {throw 'Expected exactly three packaged executables.'}

$root=Join-Path ([IO.Path]::GetTempPath()) ('observatory-native-gui-qa-'+[Guid]::NewGuid().ToString('N'))
$journal=Join-Path $root 'journal'
$isolatedLocal=Join-Path $root 'localappdata'
$null=New-Item -ItemType Directory -Path $journal,$isolatedLocal
$p=$null
$checks=New-Object System.Collections.Generic.List[string]
function Pass([string]$name) {$checks.Add($name);Write-Host "PASS: $name"}
function Wait-Until([string]$label,[scriptblock]$query,[int]$seconds=20) {
    $watch=[Diagnostics.Stopwatch]::StartNew()
    do {
        if ($null -ne $p -and $p.HasExited) {throw "Packaged Observatory exited before $label (code $($p.ExitCode))."}
        try {
            $result=& $query
            if ($null -ne $result -and $result -ne $false) {return $result}
        } catch [System.Windows.Automation.ElementNotAvailableException] { }
        Start-Sleep -Milliseconds 200
    } while ($watch.Elapsed.TotalSeconds -lt $seconds)
    throw "Timed out waiting for $label. Actual native GUI workflow was not verified."
}
function Find-Name($parent,[string]$name) {
    $condition=[Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::NameProperty,$name)
    $parent.FindFirst([Windows.Automation.TreeScope]::Descendants,$condition)
}
function Find-Id($parent,[string]$id) {
    $condition=[Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::AutomationIdProperty,$id)
    $parent.FindFirst([Windows.Automation.TreeScope]::Descendants,$condition)
}
function Assert-Owned($element) {
    if ($null -eq $element -or $element.Current.ProcessId -ne $p.Id) {throw 'UIA target is not owned by the launched test process.'}
}
function Invoke-Control($element) {
    Assert-Owned $element
    $pattern=$null
    if ($element.TryGetCurrentPattern([Windows.Automation.InvokePattern]::Pattern,[ref]$pattern)) {
        $pattern.Invoke();return
    }
    throw 'The target does not expose UIA Invoke. No unrelated click or keyboard fallback was attempted.'
}
function Write-WindowDiagnostics {
    Write-Host 'Owned process window diagnostics (no other PID, no field values):'
    $windows=@([ObservatoryQADesktop]::GetProcessWindows($p.Id,$handle))
    foreach($w in $windows | Select-Object -First 24) {
        Write-Host ("  class={0}; title={1}; visible={2}; enabled={3}; owned_by_main={4}; ownerless={5}" -f $w.ClassName,$w.Title,$w.Visible,$w.Enabled,$w.OwnedByMain,($w.Owner -eq [IntPtr]::Zero))
    }
}
function Write-DialogDiagnostics($dialog) {
    Assert-Owned $dialog
    Write-Host 'Recognized owned dialog controls (no values):'
    $nodes=$dialog.FindAll([Windows.Automation.TreeScope]::Descendants,[Windows.Automation.Condition]::TrueCondition)
    for($i=0;$i -lt [Math]::Min(48,$nodes.Count);$i++){
        try {
            $node=$nodes.Item($i)
            if($node.Current.ProcessId -ne $p.Id){continue}
            # Suppress arbitrary list/text names; only report control names for
            # edit, button, combo box, and IDs/classes for structural nodes.
            $label=''
            if($node.Current.ControlType -in @([Windows.Automation.ControlType]::Edit,[Windows.Automation.ControlType]::Button,[Windows.Automation.ControlType]::ComboBox)){$label=$node.Current.Name}
            Write-Host ("  type={0}; id={1}; class={2}; name={3}" -f $node.Current.ControlType.ProgrammaticName,$node.Current.AutomationId,$node.Current.ClassName,$label)
        } catch [System.Windows.Automation.ElementNotAvailableException] {}
    }
}
function Find-OwnedFolderDialog {
    $windows=@([ObservatoryQADesktop]::GetProcessWindows($p.Id,$handle))
    $candidates=@($windows | Where-Object {$_.Handle -ne $handle -and $_.Visible -and $_.ClassName -eq '#32770' -and ($_.OwnedByMain -or $_.Owner -eq [IntPtr]::Zero)})
    if($candidates.Count -gt 1){throw 'Ambiguous visible folder dialog candidates in launched process.'}
    if($candidates.Count -eq 1){
        $candidate=$candidates[0]
        $el=[Windows.Automation.AutomationElement]::FromHandle($candidate.Handle)
        Assert-Owned $el
        # A modal must present an exact expected confirmation button before
        # the test may interact. This excludes unrelated #32770 dialogs.
        $ok=Find-Name $el 'Select the local Observatory journal directory'
        if(-not $ok){$ok=Find-Id $el '1'}
        if($ok -and $ok.Current.ControlType -eq [Windows.Automation.ControlType]::Button){
            Write-Host ("Recognized native dialog: class={0}; title={1}; owned_by_main={2}" -f $candidate.ClassName,$candidate.Title,$candidate.OwnedByMain)
            return $el
        }
    }
    return $null
}
function Select-Tab([string]$name) {
    $tab=Wait-Until "tab $name" {
        $condition=[Windows.Automation.AndCondition]::new([Windows.Automation.Condition[]]@(
            ([Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::NameProperty,$name)),
            ([Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::ControlTypeProperty,[Windows.Automation.ControlType]::TabItem))))
        $main.FindFirst([Windows.Automation.TreeScope]::Descendants,$condition)
    }
    Assert-Owned $tab
    $selection=$null
    if ($tab.TryGetCurrentPattern([Windows.Automation.SelectionItemPattern]::Pattern,[ref]$selection)) {$selection.Select()}
    else {Invoke-Control $tab}
    # Reacquire UIA reference after controlled selection rerenders the app.
    $null=Wait-Until "selected $name" {
        $condition=[Windows.Automation.AndCondition]::new([Windows.Automation.Condition[]]@(
            ([Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::NameProperty,$name)),
            ([Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::ControlTypeProperty,[Windows.Automation.ControlType]::TabItem))))
        $el=$main.FindFirst([Windows.Automation.TreeScope]::Descendants,$condition)
        if ($el) {$pat=$null;if ($el.TryGetCurrentPattern([Windows.Automation.SelectionItemPattern]::Pattern,[ref]$pat)) {return $pat.Current.IsSelected}}
        return $false
    }
}
function Expect-Name([string]$name) {
    $el=Wait-Until "expected UI label $name" {Find-Name $main $name}
    Assert-Owned $el
}
function Encrypt-Records($records,[string]$file) {
    $lines=foreach($record in $records) {
        $bytes=[Text.Encoding]::UTF8.GetBytes(($record | ConvertTo-Json -Compress -Depth 10))
        $cipher=[Security.Cryptography.ProtectedData]::Protect($bytes,$null,[Security.Cryptography.DataProtectionScope]::CurrentUser)
        ([BitConverter]::ToString($cipher)).Replace('-','').ToLowerInvariant()
    }
    [IO.File]::WriteAllText($file,($lines -join "`n")+"`n",(New-Object Text.UTF8Encoding($false)))
}
try {
    # Date matches the release's UTC+05:30 civil day. No command-line scope or
    # date injection, allowing a true first-run flow from disconnected UI.
    $date=[DateTimeOffset]::UtcNow.ToOffset([TimeSpan]::FromMinutes(330)).ToString('yyyy-MM-dd',[Globalization.CultureInfo]::InvariantCulture)
    $lo=[DateTimeOffset]::ParseExact($date+'T00:00:00+05:30','yyyy-MM-ddTHH:mm:sszzz',[Globalization.CultureInfo]::InvariantCulture).ToUnixTimeMilliseconds()
    $timeline=@(
        [ordered]@{start_ms=$lo;end_ms=$lo+120000;day=$date;state=[ordered]@{status='active';app='Synthetic Editor';domain=$null;audible=$false}}
        [ordered]@{start_ms=$lo+120000;end_ms=$lo+180000;day=$date;state=[ordered]@{status='active';app='Synthetic Browser';domain='example.test';audible=$false}}
        [ordered]@{start_ms=$lo+180000;end_ms=$lo+240000;day=$date;state=[ordered]@{status='idle';app=$null;domain=$null;audible=$false}}
    )
    $health=@([ordered]@{at_ms=$lo+240000;ac_power=$false;battery_percent=75;remaining_battery_s=$null;cpu_percent=12.5;memory_total_bytes=8589934592L;memory_used_bytes=4294967296L;network_rx_delta=0;network_tx_delta=0;network_hardware_interfaces=0;disks=@()})
    Encrypt-Records $timeline (Join-Path $journal "timeline-$date.journal")
    Encrypt-Records $health (Join-Path $journal "health-$date.journal")
    $journalHashes=@(Get-ChildItem -LiteralPath $journal -File | Sort-Object Name | ForEach-Object {(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash})
    $start=New-Object Diagnostics.ProcessStartInfo
    $start.FileName=$exe
    $start.WorkingDirectory=$package
    $start.UseShellExecute=$false
    $start.EnvironmentVariables['LOCALAPPDATA']=$isolatedLocal
    $p=[Diagnostics.Process]::Start($start)
    if ($null -eq $p) {throw 'Release executable failed to start.'}
    $handle=Wait-Until 'actual main window' {$p.Refresh();if ($p.MainWindowHandle -ne [IntPtr]::Zero) {return $p.MainWindowHandle}} 30
    $main=[Windows.Automation.AutomationElement]::FromHandle($handle)
    Assert-Owned $main
    Expect-Name 'No journal connected. Overview metrics are unknown.'
    Pass 'Clean release launch; disconnected Overview'
    Select-Tab 'Applications'
    Expect-Name 'No journal connected. Application activity is unavailable.'
    Pass 'Native UIA Applications selection, disconnected panel'
    Select-Tab 'Timeline'
    Expect-Name 'No journal connected. Recorded intervals are unavailable.'
    Pass 'Native UIA Timeline selection, disconnected panel'
    Select-Tab 'Overview'
    $choose=Wait-Until 'Choose another folder action' {Find-Name $main 'Choose another folder'}
    Invoke-Control $choose
    # GPUI's IFileOpenDialog is on a dedicated COM STA thread. Owned modal
    # HWNDs need not be root UIA children; enumerate only this exact PID.
    try {
        $dialog=Wait-Until 'native folder-picker dialog owned by Observatory' {
            if(Find-Name $main 'Folder picker could not open. Try again.'){throw 'Application reported native folder picker failure.'}
            if(Find-Name $main 'Folder selection cancelled.'){throw 'Application reported unexpected folder picker cancellation.'}
            Find-OwnedFolderDialog
        } 30
    } catch {
        Write-WindowDiagnostics
        foreach($name in @('Opening folder picker...','Folder picker could not open. Try again.','Folder selection cancelled.')){
            if(Find-Name $main $name){Write-Host "App picker status: $name"}
        }
        throw
    }
    Assert-Owned $dialog
    try {
      $field=Wait-Until 'folder-picker path edit' {
        $entry=Find-Id $dialog '1148'
        if ($entry) {
          $editType=[Windows.Automation.ControlType]::Edit
          if($entry.Current.ControlType -eq $editType){return $entry}
          $inside=$entry.FindFirst([Windows.Automation.TreeScope]::Descendants,[Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::ControlTypeProperty,$editType))
          if($inside){return $inside}
        }
        foreach($name in @('Folder:','Folder','File name:','File name')) {
            $entry=Find-Name $dialog $name
            if ($entry -and $entry.Current.ControlType -eq [Windows.Automation.ControlType]::Edit) {return $entry}
        }
      }
    } catch {Write-DialogDiagnostics $dialog;throw}
    Assert-Owned $field
    $value=$null
    if (-not $field.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern,[ref]$value) -or $value.Current.IsReadOnly) {
        throw 'Native dialog path field is not editable by UIA.'
    }
    $value.SetValue($journal)
    $select=Wait-Until 'folder-picker confirmation button' {
        $entry=Find-Id $dialog '1'
        if ($entry -and $entry.Current.ControlType -eq [Windows.Automation.ControlType]::Button) {return $entry}
        foreach($name in @('Select the local Observatory journal directory','Select Folder','Open')) {
            $entry=Find-Name $dialog $name
            if ($entry -and $entry.Current.ControlType -eq [Windows.Automation.ControlType]::Button) {return $entry}
        }
    }
    Invoke-Control $select
    Expect-Name 'Active: 0h 03m'
    Expect-Name 'Observed: 0h 04m'
    Expect-Name ('CPU '+[char]0x00B7+' last: 12.5%')
    Expect-Name ('RAM '+[char]0x00B7+' last: 50.0%')
    Expect-Name ('Battery '+[char]0x00B7+' last: 75.0%')
    Pass 'Actual folder-picker selection, encrypted journal read, known Overview values'
    Select-Tab 'Applications'
    Expect-Name 'Synthetic Editor: 0h 02m'
    Expect-Name 'Synthetic Browser: 0h 01m'
    Pass 'Actual Applications values'
    Select-Tab 'Timeline'
    Expect-Name ('00:00 '+[char]0x2013+' 00:02 active Synthetic Editor')
    Expect-Name ('00:02 '+[char]0x2013+' 00:03 active Synthetic Browser')
    Pass 'Actual Timeline intervals'
    Select-Tab 'Overview'
    Expect-Name 'Active: 0h 03m'
    Pass 'Navigation back to Overview, real values retained'
    $after=@(Get-ChildItem -LiteralPath $journal -File | Sort-Object Name | ForEach-Object {(Get-FileHash -LiteralPath $_.FullName -Algorithm SHA256).Hash})
    if (($after -join ',') -ne ($journalHashes -join ',')) {throw 'Synthetic input journal bytes changed.'}
    Pass 'Encrypted fixture unchanged by application'
    # Close only the launched application, not any other process.
    if (-not $p.CloseMainWindow()) {throw 'Actual window did not accept close request.'}
    if (-not $p.WaitForExit(5000)) {throw 'Actual executable did not exit cleanly.'}
    Pass 'Actual window closed cleanly'
    $report=[ordered]@{kind='hosted-windows-native-uia';status='passed';fixture='synthetic-only';exe_sha256=(Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash.ToLowerInvariant();source_tree=$manifest.tree;checks=@($checks.ToArray());physical_hardware_verified=$false} | ConvertTo-Json -Depth 4
    [IO.File]::WriteAllText((Join-Path $package 'native-executable-qa.json'),$report,(New-Object Text.UTF8Encoding($false)))
    $manifest | Add-Member -NotePropertyName hosted_native_gui_verified -NotePropertyValue $true -Force
    $manifestJson=$manifest | ConvertTo-Json -Depth 8
    [IO.File]::WriteAllText($manifestPath,$manifestJson,(New-Object Text.UTF8Encoding($false)))
} finally {
    if ($null -ne $p -and -not $p.HasExited) {$p.Kill();$null=$p.WaitForExit(5000)}
    if ($null -ne $p) {$p.Dispose()}
    if (Test-Path -LiteralPath $root) {Remove-Item -LiteralPath $root -Recurse -Force}
}
