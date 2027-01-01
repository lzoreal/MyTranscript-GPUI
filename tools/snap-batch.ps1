param(
  [Parameter(Mandatory = $true)][string]$Jobs,
  [string]$App = "",
  [string]$WorkDir = ""
)

$Repo = Split-Path -Parent $PSScriptRoot
if (-not $WorkDir) { $WorkDir = $Repo }
if (-not $App) {
  $App = if ($env:CARGO_TARGET_DIR) { Join-Path $env:CARGO_TARGET_DIR 'debug\app.exe' } else { Join-Path $Repo 'target\debug\app.exe' }
}

# 批量截图：和 snap.ps1 同一套 .NET 起进程 + PrintWindow 抓帧逻辑，
# 但整个批次只起一个 pwsh 进程（每个门禁项省掉 ~0.6s 启动 + Add-Type 编译）。
# 输入 JSON 数组，每项字段：id, out, page, theme, settle, sec, sheet, player,
# env（"K=V;K2=V2"）, scroll, scrollAt。输出每项状态到 stdout 最后一行 JSON。
$ErrorActionPreference = "Stop"
Add-Type -AssemblyName System.Drawing
if (-not ("Snap" -as [type])) {
  Add-Type @"
using System; using System.Runtime.InteropServices;
public class Snap {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X, Y; }
  [DllImport("user32.dll")] public static extern bool ClientToScreen(IntPtr h, ref POINT p);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint msg, IntPtr w, IntPtr l);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
  [DllImport("user32.dll")] public static extern int GetSystemMetrics(int nIndex);
}
"@
}
[void][Snap]::SetProcessDPIAware()

function Test-Blank([System.Drawing.Bitmap]$bmp) {
  $step = 40
  $white = 0; $total = 0
  for ($y = 0; $y -lt $bmp.Height; $y += $step) {
    for ($x = 0; $x -lt $bmp.Width; $x += $step) {
      $c = $bmp.GetPixel($x, $y)
      if ($c.R -gt 245 -and $c.G -gt 245 -and $c.B -gt 245) { $white++ }
      $total++
    }
  }
  return ($white / [double]$total) -gt 0.98
}

function Invoke-Scroll([IntPtr]$handle, [int]$times, [string]$at) {
  $cr = New-Object Snap+RECT
  [void][Snap]::GetClientRect($handle, [ref]$cr)
  $cp = New-Object Snap+POINT
  if ($at -ne "") {
    $sp = $at.Split(',')
    $cp.X = [int]([double]$sp[0] * 1.5)
    $cp.Y = [int]([double]$sp[1] * 1.5)
  } else {
    $cp.X = [int](($cr.Right - $cr.Left) / 2)
    $cp.Y = [int](($cr.Bottom - $cr.Top) / 2)
  }
  $lp = [IntPtr](($cp.Y -shl 16) -bor ($cp.X -band 0xFFFF))
  for ($i = 0; $i -lt $times; $i++) {
    [void][Snap]::PostMessage($handle, 0x20A, [IntPtr](-120 -shl 16), $lp)
    Start-Sleep -Milliseconds 60
  }
  Start-Sleep -Milliseconds 500
}

function Stop-App {
  Get-Process app -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
}

$list = Get-Content -LiteralPath $Jobs -Raw -Encoding UTF8 | ConvertFrom-Json
$results = @()
Stop-App
Start-Sleep -Milliseconds 150

foreach ($item in $list) {
  $id = [string]$item.id
  $out = [string]$item.out
  $page = if ($null -ne $item.page) { [string]$item.page } else { "home" }
  $theme = if ($null -ne $item.theme) { [string]$item.theme } else { "console" }
  $settle = if ($null -ne $item.settle) { [int]$item.settle } else { 1600 }
  $w = if ($null -ne $item.w) { [int]$item.w } else { 1680 }
  $h = if ($null -ne $item.h) { [int]$item.h } else { 1050 }
  $proc = $null
  try {
    Stop-App
    # 每一项都从干净环境开始，避免上一项注入的 MYT_* 串到下一项
    Get-ChildItem Env: | Where-Object { $_.Name -like 'MYT_*' } | ForEach-Object { Remove-Item "Env:$($_.Name)" -ErrorAction SilentlyContinue }
    $env:MYT_NO_GLOBAL_KEYS = "1"
    $env:MYT_PAGE = $page
    $env:MYT_THEME = $theme
    if ($item.sec -ne $null -and [string]$item.sec -ne "") { $env:MYT_SEC = [string]$item.sec }
    if ($item.sheet -ne $null -and [string]$item.sheet -ne "") { $env:MYT_SHEET = [string]$item.sheet }
    if ($item.player -eq $true) { $env:MYT_PLAYER = "1" }
    $env:MYT_SIZE = "$([int]($w / 1.5))x$([int]($h / 1.5))"
    if ($item.env -ne $null -and [string]$item.env -ne "") {
      foreach ($kv in ([string]$item.env).Split(";")) {
        $i = $kv.IndexOf("=")
        if ($i -gt 0) { Set-Item "Env:$($kv.Substring(0, $i).Trim())" $kv.Substring($i + 1).Trim() }
      }
    }

    $psi = [System.Diagnostics.ProcessStartInfo]::new($App)
    $psi.UseShellExecute = $false
    $psi.WorkingDirectory = $WorkDir
    $proc = [System.Diagnostics.Process]::Start($psi)

    $deadline = (Get-Date).AddSeconds(20)
    $handle = [IntPtr]::Zero
    while ((Get-Date) -lt $deadline) {
      Start-Sleep -Milliseconds 50
      $proc.Refresh()
      if ($proc.HasExited) { throw "process exited with $($proc.ExitCode)" }
      if ($proc.MainWindowHandle -ne 0) { $handle = $proc.MainWindowHandle; break }
    }
    if ($handle -eq [IntPtr]::Zero) { throw "no main window" }

    [void][Snap]::ShowWindow($handle, 5)
    [void][Snap]::SetForegroundWindow($handle)
    # 把真实指针挪到屏幕右下角（窗口外）：指针若停在左缘热区会唤出浮侧栏、
    # 停在瓦片上会产生悬停洗底，门禁帧不该取决于操作者当下鼠标在哪。
    [void][Snap]::SetCursorPos([Snap]::GetSystemMetrics(0) - 4, [Snap]::GetSystemMetrics(1) - 4)
    Start-Sleep -Milliseconds 120
    if ($settle -gt 0) { Start-Sleep -Milliseconds $settle }

    if ($item.scroll -ne $null -and [int]$item.scroll -gt 0) {
      Invoke-Scroll $handle ([int]$item.scroll) ([string]$item.scrollAt)
    }

    $c = New-Object Snap+RECT
    $wr = New-Object Snap+RECT
    [void][Snap]::GetClientRect($handle, [ref]$c)
    [void][Snap]::GetWindowRect($handle, [ref]$wr)
    $cw = $c.Right - $c.Left
    $ch = $c.Bottom - $c.Top
    $pt = New-Object Snap+POINT
    [void][Snap]::ClientToScreen($handle, [ref]$pt)
    $ox = $pt.X - $wr.Left
    $oy = $pt.Y - $wr.Top
    $full = New-Object System.Drawing.Bitmap ($wr.Right - $wr.Left), ($wr.Bottom - $wr.Top)
    $ok = $false
    for ($try = 0; $try -lt 4; $try++) {
      $g = [System.Drawing.Graphics]::FromImage($full)
      $hdc = $g.GetHdc()
      $ok = [Snap]::PrintWindow($handle, $hdc, 2)
      $g.ReleaseHdc($hdc)
      $g.Dispose()
      if (-not (Test-Blank $full)) { break }
      if ($try -lt 3) { Start-Sleep -Milliseconds 1200 }
    }
    $crop = [System.Drawing.Rectangle]::new($ox, $oy, $cw, $ch)
    $bmp = $full.Clone($crop, $full.PixelFormat)
    $bmp.Save($out, [System.Drawing.Imaging.ImageFormat]::Png)
    $bmp.Dispose(); $full.Dispose()
    $results += [pscustomobject]@{ id = $id; ok = $true }
  } catch {
    $results += [pscustomobject]@{ id = $id; ok = $false; error = "$_" }
  } finally {
    if ($null -ne $proc) {
      try { Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue } catch {}
    }
  }
}
Stop-App
Write-Output ("SNAP_BATCH_RESULT " + ($results | ConvertTo-Json -Compress -Depth 4))
if ($results | Where-Object { -not $_.ok }) { exit 1 }