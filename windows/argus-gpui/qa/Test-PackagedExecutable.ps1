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
    [DllImport("user32")] static extern bool EnumChildWindows(IntPtr parent, EnumWindowProc callback, IntPtr lParam);
    [DllImport("user32")] static extern bool IsChild(IntPtr parent,IntPtr child);
    [DllImport("user32")] static extern IntPtr GetParent(IntPtr hwnd);
    [DllImport("user32")] static extern int GetDlgCtrlID(IntPtr hwnd);
    [DllImport("user32",EntryPoint="SendMessageTimeoutW",CharSet=CharSet.Unicode,SetLastError=true)]
    static extern IntPtr SendText(IntPtr hwnd,uint msg,UIntPtr wParam,string value,uint flags,uint timeout,out UIntPtr result);
    [DllImport("user32",EntryPoint="SendMessageTimeoutW",CharSet=CharSet.Unicode,SetLastError=true)]
    static extern IntPtr ReadText(IntPtr hwnd,uint msg,UIntPtr wParam,StringBuilder value,uint flags,uint timeout,out UIntPtr result);
    [DllImport("user32",EntryPoint="SendMessageTimeoutW",SetLastError=true)]
    static extern IntPtr SendControl(IntPtr hwnd,uint msg,UIntPtr wParam,IntPtr lParam,uint flags,uint timeout,out UIntPtr result);
    static bool OwnedByPid(IntPtr hwnd,int processId){
        uint pid;return GetWindowThreadProcessId(hwnd,out pid)!=0 && pid==(uint)processId;
    }
    static string ClassOf(IntPtr hwnd){
        var text=new StringBuilder(128);GetClassName(hwnd,text,text.Capacity);return text.ToString();
    }
    public class ControlInfo {
        public IntPtr Handle;
        public int Id, ParentId;
        public string ClassName, ParentClass;
        public bool Visible, Enabled, PathEdit, ConfirmButton;
    }
    static bool HasPathAncestor(IntPtr hwnd,IntPtr dialog,int processId){
        var parent=GetParent(hwnd);
        for(int i=0;i<16 && parent!=IntPtr.Zero && parent!=dialog;i++){
            if(!OwnedByPid(parent,processId))return false;
            if(GetDlgCtrlID(parent)==1148)return true;
            parent=GetParent(parent);
        }
        return false;
    }
    static bool IsPathEdit(IntPtr hwnd,IntPtr dialog,int processId){
        return ClassOf(hwnd)=="Edit" && ((GetDlgCtrlID(hwnd)==1152 && GetParent(hwnd)==dialog) || GetDlgCtrlID(hwnd)==1148 || HasPathAncestor(hwnd,dialog,processId));
    }
    static void RequireDialog(IntPtr dialog,IntPtr main,int processId){
        if(!OwnedByPid(main,processId)||IsWindowEnabled(main))throw new InvalidOperationException("Main window is not disabled by a modal");
        var matches=Array.FindAll(GetProcessWindows(processId,main),w=>w.Handle!=main&&w.Visible&&w.Enabled&&w.OwnedByMain&&w.ClassName=="#32770"&&w.Title=="Select Folder");
        if(matches.Length!=1||matches[0].Handle!=dialog)throw new InvalidOperationException("Folder dialog identity changed");
    }
    public static ControlInfo[] GetDialogControls(IntPtr dialog,IntPtr main,int processId){
        RequireDialog(dialog,main,processId);
        var list=new List<ControlInfo>();
        EnumChildWindows(dialog,(hwnd,_)=>{
            if(!OwnedByPid(hwnd,processId)||!IsChild(dialog,hwnd))return true;
            var parent=GetParent(hwnd); var cls=ClassOf(hwnd); var id=GetDlgCtrlID(hwnd);
            list.Add(new ControlInfo{Handle=hwnd,Id=id,ParentId=OwnedByPid(parent,processId)?GetDlgCtrlID(parent):0,ClassName=cls,
                ParentClass=OwnedByPid(parent,processId)?ClassOf(parent):"",Visible=IsWindowVisible(hwnd),Enabled=IsWindowEnabled(hwnd),
                PathEdit=IsPathEdit(hwnd,dialog,processId),ConfirmButton=cls=="Button"&&id==1});
            return list.Count<256;
        },IntPtr.Zero);
        return list.ToArray();
    }
    static void RequireControl(IntPtr hwnd,IntPtr dialog,IntPtr main,int processId,bool path){
        var list=GetDialogControls(dialog,main,processId);
        var candidates=Array.FindAll(list,c=>c.Visible&&c.Enabled&&(path?c.PathEdit:c.ConfirmButton));
        if(candidates.Length!=1||candidates[0].Handle!=hwnd)throw new InvalidOperationException("Ambiguous or changed exact dialog control");
    }
    public static void SetFolderPath(IntPtr edit,IntPtr dialog,IntPtr main,int processId,string value){
        RequireControl(edit,dialog,main,processId,true);
        if(value.Length<3||value.Length>2048)throw new ArgumentException("Unexpected synthetic path length");
        UIntPtr result;
        if(SendText(edit,0x000C,UIntPtr.Zero,value,0x0003,2000,out result)==IntPtr.Zero||result==UIntPtr.Zero)
            throw new InvalidOperationException("Exact path control rejected WM_SETTEXT");
        RequireControl(edit,dialog,main,processId,true);
        var text=new StringBuilder(4096);
        if(ReadText(edit,0x000D,(UIntPtr)(uint)text.Capacity,text,0x0003,2000,out result)==IntPtr.Zero||text.ToString()!=value)
            throw new InvalidOperationException("Exact path control readback did not match synthetic folder");
    }
    public static void ConfirmFolder(IntPtr button,IntPtr dialog,IntPtr main,int processId){
        RequireControl(button,dialog,main,processId,false);
        UIntPtr result;
        // BM_CLICK on the exact visible enabled IDOK child, never a global
        // keystroke or direct dispatch to the application's data model.
        if(SendControl(button,0x00F5,UIntPtr.Zero,IntPtr.Zero,0x0003,2000,out result)==IntPtr.Zero)
            throw new InvalidOperationException("Native confirmation control did not accept BM_CLICK");
    }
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
if (-not $manifest.headless_journal_workflow_verified -or -not $manifest.headless_signed_phone_projection_verified) {throw 'Headless DPAPI and signed phone projection gates must pass first.'}
foreach ($entry in $manifest.files) {
    if ($entry.name -cnotin @('Observatory.exe','Observatory-Dashboard-Bridge-arm64.exe','obs-journal-read.exe','Observatory-Relay-Worker-arm64.exe','Observatory-Paired-Bridge.exe')) {
        throw 'Unexpected executable in package manifest.'
    }
    if ($entry.architecture -ne 'x64' -or (Get-FileHash -LiteralPath (Join-Path $package $entry.name) -Algorithm SHA256).Hash.ToLowerInvariant() -ne $entry.sha256) {
        throw "Package PE/hash mismatch: $($entry.name)"
    }
}
if (@($manifest.files).Count -ne 5) {throw 'Expected exactly five packaged executables.'}
if (($manifest.files | Where-Object name -eq 'Observatory-Relay-Worker-arm64.exe').sha256 -ne $manifest.native_worker_sha256) {throw 'Worker pin manifest mismatch.'}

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
    $owner=@($windows | Where-Object {$_.Handle -eq $handle -and $_.Visible -and -not $_.Enabled})
    if($owner.Count -ne 1){return $null}
    $candidates=@($windows | Where-Object {$_.Handle -ne $handle -and $_.Visible -and $_.Enabled -and $_.ClassName -eq '#32770' -and $_.Title -ceq 'Select Folder' -and $_.OwnedByMain})
    if($candidates.Count -gt 1){throw 'Ambiguous visible owned Select Folder dialogs in launched process.'}
    if($candidates.Count -eq 1){return $candidates[0]}
    return $null
}
function Get-RawOwnedElements($dialog) {
    if(-not $dialog){return}
    Assert-Owned $dialog
    $walker=[Windows.Automation.TreeWalker]::RawViewWalker
    $queue=New-Object 'System.Collections.Generic.Queue[System.Windows.Automation.AutomationElement]'
    $first=$walker.GetFirstChild($dialog)
    if($first){$queue.Enqueue($first)}
    $visited=0
    while($queue.Count -gt 0 -and $visited -lt 160){
        $node=$queue.Dequeue();$visited++
        try {
            if($node.Current.ProcessId -eq $p.Id){
                $node
                $child=$walker.GetFirstChild($node)
                if($child){$queue.Enqueue($child)}
            }
            $next=$walker.GetNextSibling($node)
            if($next){$queue.Enqueue($next)}
        } catch [System.Windows.Automation.ElementNotAvailableException] {}
    }
}
function Write-NativeControlDiagnostics([IntPtr]$dialogHandle){
    Write-Host 'Native owned dialog child metadata (no field values):'
    foreach($c in @([ObservatoryQADesktop]::GetDialogControls($dialogHandle,$handle,$p.Id)) | Select-Object -First 80){
        Write-Host ("  class={0}; id={1}; parent_class={2}; parent_id={3}; visible={4}; enabled={5}; path_candidate={6}; confirm_candidate={7}" -f $c.ClassName,$c.Id,$c.ParentClass,$c.ParentId,$c.Visible,$c.Enabled,$c.PathEdit,$c.ConfirmButton)
    }
}
function Find-PathUia($dialog){
    if(-not $dialog){return $null}
    $raw=@(Get-RawOwnedElements $dialog)
    $matches=@($raw | Where-Object {
        $_.Current.ControlType -in @([Windows.Automation.ControlType]::Edit,[Windows.Automation.ControlType]::ComboBox) -and
        ($_.Current.AutomationId -eq '1148' -or $_.Current.Name -cin @('Folder:','Folder','File name:','File name'))
    })
    foreach($item in $matches){
        $pattern=$null
        if($item.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern,[ref]$pattern) -and -not $pattern.Current.IsReadOnly){return $item}
    }
    return $null
}
function Find-ConfirmUia($dialog){
    if(-not $dialog){return $null}
    $raw=@(Get-RawOwnedElements $dialog)
    $matches=@($raw | Where-Object {
        $_.Current.ControlType -eq [Windows.Automation.ControlType]::Button -and $_.Current.IsEnabled -and
        ($_.Current.AutomationId -eq '1' -or $_.Current.Name -cin @('Select the local Observatory journal directory','Select Folder'))
    })
    foreach($item in $matches){
        $pattern=$null
        if($item.TryGetCurrentPattern([Windows.Automation.InvokePattern]::Pattern,[ref]$pattern)){return $item}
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
    # Native window identity is independent from UIA provider success.
    $dialogHandle=$dialog.Handle
    Write-Host ("Recognized real owned modal: class={0}; title={1}; owned_by_main={2}; main_disabled=True" -f $dialog.ClassName,$dialog.Title,$dialog.OwnedByMain)
    Pass 'Actual native Select Folder modal identified by Win32 ownership'
    $dialogUia=$null
    try {
        $dialogUia=[Windows.Automation.AutomationElement]::FromHandle($dialogHandle)
        Assert-Owned $dialogUia
    } catch {
        $dialogUia=$null
        Write-Host 'Folder dialog UIA provider unavailable; exact Win32 control fallback eligible.'
    }
    Write-NativeControlDiagnostics $dialogHandle
    if($dialogUia){
        try {Write-DialogDiagnostics $dialogUia} catch {Write-Host 'Dialog ControlView diagnostic unavailable.'}
        try {
            Write-Host 'Bounded RawView dialog controls (types and IDs only):'
            foreach($node in @(Get-RawOwnedElements $dialogUia) | Select-Object -First 48){
                Write-Host ("  type={0}; id={1}; class={2}" -f $node.Current.ControlType.ProgrammaticName,$node.Current.AutomationId,$node.Current.ClassName)
            }
        } catch {Write-Host 'Dialog RawView diagnostic unavailable.'}
    }
    $pathEntered=$false
    $pathMethod=$null
    $confirmMethod=$null
    $field=$null
    if($dialogUia){
        try {$field=Find-PathUia $dialogUia} catch {Write-Host 'Dialog UIA path control unavailable.'}
        if($field){
            Assert-Owned $field
            $value=$null
            if($field.TryGetCurrentPattern([Windows.Automation.ValuePattern]::Pattern,[ref]$value) -and -not $value.Current.IsReadOnly){
                try {
                    $value.SetValue($journal)
                    if($value.Current.Value -ceq $journal){$pathEntered=$true;$pathMethod='uia-value';Write-Host 'Synthetic folder path entered and read back using UIA ValuePattern.'}
                } catch {Write-Host 'UIA ValuePattern failed; exact native path control fallback eligible.'}
            }
        }
    }
    if(-not $pathEntered){
        $nativeEdit=Wait-Until 'unique exact native folder-path Edit child' {
            $matches=@([ObservatoryQADesktop]::GetDialogControls($dialogHandle,$handle,$p.Id) | Where-Object {$_.Visible -and $_.Enabled -and $_.PathEdit})
            if($matches.Count -gt 1){throw 'Ambiguous native folder path Edit children.'}
            if($matches.Count -eq 1){return $matches[0]}
        } 10
        [ObservatoryQADesktop]::SetFolderPath($nativeEdit.Handle,$dialogHandle,$handle,$p.Id,$journal)
    $pathMethod='win32-edit';Write-Host 'Synthetic folder path entered and read back using exact native Edit child.'
    }
    $select=$null
    if($dialogUia){
        try {$select=Find-ConfirmUia $dialogUia} catch {Write-Host 'Dialog UIA confirm control unavailable.'}
    }
    if($select){
        Invoke-Control $select
        $confirmMethod='uia-invoke';Write-Host 'Confirmed actual native folder picker through UIA Invoke.'
    } else {
        $nativeButton=Wait-Until 'unique exact native IDOK button' {
            $matches=@([ObservatoryQADesktop]::GetDialogControls($dialogHandle,$handle,$p.Id) | Where-Object {$_.Visible -and $_.Enabled -and $_.ConfirmButton})
            if($matches.Count -gt 1){throw 'Ambiguous native IDOK buttons.'}
            if($matches.Count -eq 1){return $matches[0]}
        } 10
        [ObservatoryQADesktop]::ConfirmFolder($nativeButton.Handle,$dialogHandle,$handle,$p.Id)
        $confirmMethod='win32-idok-bm-click';Write-Host 'Confirmed actual native folder picker through exact IDOK button BM_CLICK.'
    }
    try {
        $null=Wait-Until 'native folder dialog closed and main window enabled' {
            $windows=@([ObservatoryQADesktop]::GetProcessWindows($p.Id,$handle))
            $modal=@($windows | Where-Object {$_.Handle -eq $dialogHandle -and $_.Visible})
            $ready=@($windows | Where-Object {$_.Handle -eq $handle -and $_.Visible -and $_.Enabled})
            return ($modal.Count -eq 0 -and $ready.Count -eq 1)
        } 15
        Pass 'Actual native folder modal closed; main window reenabled'
    } catch {Write-WindowDiagnostics;throw}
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
    $report=[ordered]@{kind='hosted-windows-native-uia-win32-controls';status='passed';fixture='synthetic-only';picker_path_method=$pathMethod;picker_confirm_method=$confirmMethod;exe_sha256=(Get-FileHash -LiteralPath $exe -Algorithm SHA256).Hash.ToLowerInvariant();source_tree=$manifest.tree;checks=@($checks.ToArray());physical_hardware_verified=$false} | ConvertTo-Json -Depth 4
    [IO.File]::WriteAllText((Join-Path $package 'native-executable-qa.json'),$report,(New-Object Text.UTF8Encoding($false)))
    $manifest | Add-Member -NotePropertyName hosted_native_gui_verified -NotePropertyValue $true -Force
    $manifestJson=$manifest | ConvertTo-Json -Depth 8
    [IO.File]::WriteAllText($manifestPath,$manifestJson,(New-Object Text.UTF8Encoding($false)))
} finally {
    if ($null -ne $p -and -not $p.HasExited) {$p.Kill();$null=$p.WaitForExit(5000)}
    if ($null -ne $p) {$p.Dispose()}
    if (Test-Path -LiteralPath $root) {Remove-Item -LiteralPath $root -Recurse -Force}
}
