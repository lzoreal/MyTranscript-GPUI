param(
  [string]$Exe = "",
  [string]$Out = "",
  [int]$SettleMs = 2000,
  [int]$ClickX = -1,
  [int]$ClickY = -1,
  [int]$AfterClickMs = 700,
  [int]$DragX1 = -1,
  [int]$DragY1 = -1,
  [int]$DragX2 = -1,
  [int]$DragY2 = -1,
  [int]$AfterDragMs = 900,
  [string]$Keys = "",
  [int]$AfterKeysMs = 600,
  [switch]$DragRel,
  [int]$DragSteps = 14,
  [int]$DragStepMs = 45,
  [switch]$KeepOpen,
  [switch]$KillFirst
)

$Repo = Split-Path -Parent $PSScriptRoot
if (-not $Exe) {
  $Exe = if ($env:CARGO_TARGET_DIR) { Join-Path $env:CARGO_TARGET_DIR 'debug\app.exe' } else { Join-Path $Repo 'target\debug\app.exe' }
}
if (-not $Out) { $Out = Join-Path $Repo 'shot.png' }

Add-Type -AssemblyName System.Drawing
Add-Type @"
using System;
using System.Runtime.InteropServices;
public class Win32 {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left, Top, Right, Bottom; }
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X, Y; }
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr hWnd, out RECT r);
  [DllImport("user32.dll")] public static extern bool ClientToScreen(IntPtr hWnd, ref POINT p);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr hWnd);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr hWnd, int nCmdShow);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr hWnd, IntPtr hAfter, int x, int y, int cx, int cy, uint flags);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern void mouse_event(uint f, int dx, int dy, uint data, UIntPtr extra);
  [DllImport("user32.dll")] public static extern void keybd_event(byte bVk, byte bScan, uint dwFlags, UIntPtr dwExtraInfo);
}
"@

[void][Win32]::SetProcessDPIAware()

if ($KillFirst) {
  Get-Process -Name ([IO.Path]::GetFileNameWithoutExtension($Exe)) -ErrorAction SilentlyContinue | Stop-Process -Force
  Start-Sleep -Milliseconds 400
}
$existing = Get-Process -Name ([IO.Path]::GetFileNameWithoutExtension($Exe)) -ErrorAction SilentlyContinue | Where-Object { $_.MainWindowHandle -ne 0 }
if ($existing) {
  $p = $existing[0]
  $h = $p.MainWindowHandle
} else {
  $p = Start-Process -FilePath $Exe -PassThru
  $deadline = (Get-Date).AddSeconds(25)
  $h = [IntPtr]::Zero
  while ((Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 200
    $p.Refresh()
    if ($p.HasExited) { throw "process exited early with code $($p.ExitCode)" }
    if ($p.MainWindowHandle -ne 0) { $h = $p.MainWindowHandle; break }
  }
  if ($h -eq [IntPtr]::Zero) { throw "no main window appeared" }
}

[void][Win32]::ShowWindow($h, 5)
[void][Win32]::SetForegroundWindow($h)
[void][Win32]::SetWindowPos($h, [IntPtr](-1), 0, 0, 0, 0, 0x0001 -bor 0x0002 -bor 0x0040)
Start-Sleep -Milliseconds $SettleMs
[void][Win32]::SetWindowPos($h, [IntPtr](-2), 0, 0, 0, 0, 0x0001 -bor 0x0002)

$r = New-Object Win32+RECT
[void][Win32]::GetClientRect($h, [ref]$r)
$origin = New-Object Win32+POINT
[void][Win32]::ClientToScreen($h, [ref]$origin)
$w = $r.Right - $r.Left
$hh = $r.Bottom - $r.Top

if ($ClickX -ge 0 -and $ClickY -ge 0) {
  [void][Win32]::SetCursorPos($origin.X + $ClickX, $origin.Y + $ClickY)
  Start-Sleep -Milliseconds 120
  [Win32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)  # left down
  Start-Sleep -Milliseconds 60
  [Win32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)  # left up
  Start-Sleep -Milliseconds $AfterClickMs
}

if ($DragX1 -ge 0 -and $DragY1 -ge 0 -and $DragX2 -ge 0 -and $DragY2 -ge 0) {
  [void][Win32]::SetCursorPos($origin.X + $DragX1, $origin.Y + $DragY1)
  Start-Sleep -Milliseconds 700
  [Win32]::mouse_event(0x0002, 0, 0, 0, [UIntPtr]::Zero)   # left down
  $steps = $DragSteps
  for ($i = 1; $i -le $steps; $i++) {
    if ($DragRel) {
      $dx = [int](($DragX2 - $DragX1) / $steps)
      $dy = [int](($DragY2 - $DragY1) / $steps)
      [Win32]::mouse_event(0x0001, $dx, $dy, 0, [UIntPtr]::Zero)
    } else {
      $nx = [int]($origin.X + $DragX1 + ($DragX2 - $DragX1) * $i / $steps)
      $ny = [int]($origin.Y + $DragY1 + ($DragY2 - $DragY1) * $i / $steps)
      [void][Win32]::SetCursorPos($nx, $ny)
    }
    Start-Sleep -Milliseconds $DragStepMs
  }
  Start-Sleep -Milliseconds 180
  [Win32]::mouse_event(0x0004, 0, 0, 0, [UIntPtr]::Zero)   # left up
  Start-Sleep -Milliseconds $AfterDragMs
}

if ($Keys -ne "") {
  foreach ($k in $Keys.Split(",")) {
    $vk = switch ($k.Trim()) { "space" { 0x20 } "left" { 0x25 } "right" { 0x27 } "esc" { 0x1B } default { 0 } }
    if ($vk -ne 0) {
      [Win32]::keybd_event([byte]$vk, 0, 0, [UIntPtr]::Zero)
      Start-Sleep -Milliseconds 60
      [Win32]::keybd_event([byte]$vk, 0, 2, [UIntPtr]::Zero)
      Start-Sleep -Milliseconds 400
    }
  }
  Start-Sleep -Milliseconds $AfterKeysMs
}

$bmp = New-Object System.Drawing.Bitmap $w, $hh
$g = [System.Drawing.Graphics]::FromImage($bmp)
$g.CopyFromScreen($origin.X, $origin.Y, 0, 0, $bmp.Size)
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$g.Dispose(); $bmp.Dispose()

$p.Refresh()
$mem = if ($p.WorkingSet64) { [math]::Round($p.WorkingSet64 / 1MB, 1) } else { 0 }
"pid=$($p.Id) client=${w}x${hh} at $($origin.X),$($origin.Y) ws=${mem}MB -> $Out"
if (-not $KeepOpen) { }

