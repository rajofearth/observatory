$ErrorActionPreference='Stop'
Set-Location $PSScriptRoot
Add-Type -Assembly System.Drawing
Add-Type -Assembly UIAutomationClient
Add-Type -Assembly UIAutomationTypes
Add-Type @"
using System;using System.Runtime.InteropServices;
public static class ObsNativeCapture {
[StructLayout(LayoutKind.Sequential)] public struct Rect{public int Left,Top,Right,Bottom;}
[DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h,out Rect r);
[DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h,IntPtr dc,uint f); [DllImport("user32.dll")] public static extern IntPtr SendMessage(IntPtr h,uint m,IntPtr w,IntPtr l); [DllImport("user32.dll")] public static extern bool IsChild(IntPtr parent,IntPtr child);
}
"@
$dir=Join-Path $PSScriptRoot 'evidence';New-Item -ItemType Directory -Path $dir -Force|Out-Null
$sw=[Diagnostics.Stopwatch]::StartNew();$p=Start-Process -FilePath (Join-Path $PSScriptRoot 'build\Observatory-Native.exe') -WorkingDirectory $PSScriptRoot -PassThru
function Capture($name){$r=[ObsNativeCapture+Rect]::new();[ObsNativeCapture]::GetWindowRect($p.MainWindowHandle,[ref]$r)|Out-Null;$bmp=[Drawing.Bitmap]::new($r.Right-$r.Left,$r.Bottom-$r.Top);$g=[Drawing.Graphics]::FromImage($bmp);$dc=$g.GetHdc();$ok=[ObsNativeCapture]::PrintWindow($p.MainWindowHandle,$dc,2);$g.ReleaseHdc($dc);$g.Dispose();if(!$ok){$bmp.Dispose();throw 'PrintWindow failed'};$bmp.Save((Join-Path $dir ($name+'.png')),[Drawing.Imaging.ImageFormat]::Png);$bmp.Dispose()}
function Click($name){$b=$e.FindFirst([Windows.Automation.TreeScope]::Descendants,[Windows.Automation.PropertyCondition]::new([Windows.Automation.AutomationElement]::NameProperty,$name));if(!$b){throw "Missing $name"};$h=[IntPtr]$b.Current.NativeWindowHandle;if(!$h -or ![ObsNativeCapture]::IsChild($p.MainWindowHandle,$h)){throw "Not a child window"};[ObsNativeCapture]::SendMessage($h,0x00F5,[IntPtr]::Zero,[IntPtr]::Zero)|Out-Null}
try {while($sw.ElapsedMilliseconds -lt 10000){$p.Refresh();if($p.MainWindowHandle -ne 0){break};if($p.HasExited){throw 'Exited'};Start-Sleep -Milliseconds 20};$window=$sw.ElapsedMilliseconds;$e=[Windows.Automation.AutomationElement]::FromHandle($p.MainWindowHandle);$ready=$sw.ElapsedMilliseconds;Start-Sleep -Milliseconds 200;Capture 'dark-overview';$baseline=$p|Select CPU,WorkingSet64,PrivateMemorySize64;$tests=@();foreach($item in @('Timeline','Apps','Device health','Movement','Zoom in','Reset','Devices','Audio','Media and files','Video','Transfers','Load native transfer state','Privacy and access','Your day','Light theme')){$t=[Diagnostics.Stopwatch]::StartNew();Click $item;Start-Sleep -Milliseconds 120;Capture (($item -replace '[^a-zA-Z0-9]+','-').ToLower());$tests += [ordered]@{action=$item;uia_and_capture_ms=$t.ElapsedMilliseconds};};$p.Refresh();$post=$p|Select CPU,WorkingSet64,PrivateMemorySize64;Start-Sleep -Milliseconds 500;$p.Refresh();$a=$p.CPU;$timer=[Diagnostics.Stopwatch]::StartNew();Start-Sleep -Seconds 5;$p.Refresh();$result=[ordered]@{window_ms=$window;uia_tree_ms=$ready;baseline=$baseline;after_interaction=$post;idle_cpu_seconds=$p.CPU-$a;idle_wall=$timer.Elapsed.TotalSeconds;actions=$tests;note='Warm installed runtime; window polling, UIA+capture elapsed includes 120ms sleep and capture; not frame latency.'};$result|ConvertTo-Json -Depth 6|Tee-Object -FilePath (Join-Path $dir 'hardware.json')}finally{if(!$p.HasExited){$p.CloseMainWindow()|Out-Null;$p.WaitForExit(5000)|Out-Null}}


