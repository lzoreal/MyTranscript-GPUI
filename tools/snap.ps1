param(
  [string]$Out = "",
  [string]$Page = "home",
  [string]$Theme = "prototype",
  [string]$At = "",
  [switch]$Player,
  [switch]$Pause,
  [string]$Sheet = "",
  [string]$Station = "",
  [string]$Sec = "",
  [string]$Off = "",
  [int]$SettleMs = 6000,
  [int]$W = 2160,
  [int]$H = 1350,
  [string]$Query = "",
  [string[]]$Set = @(),
  [string]$Extra = "",
  [int]$Scroll = 0,
  [string]$Click = "",
  [string]$Click2 = "",
  [string]$Click3 = "",
  [int]$Click2Wait = 0,
  [string]$DragFrom = "",
  [string]$DragTo = "",
  [int]$DragSteps = 12,
  [string]$HoverAt = "",
  [string]$Keys = "",
  [string]$VKeys = "",
[string]$ScrollAt = "",
[switch]$ScrollFirst,
[switch]$Enter,
[int]$EnterWait = 1500,
  [int]$ClickWait = 2500
)

$Repo = Split-Path -Parent $PSScriptRoot
if (-not $Out) { $Out = Join-Path $Repo 'snap.png' }
$App = if ($env:CARGO_TARGET_DIR) { Join-Path $env:CARGO_TARGET_DIR 'debug\app.exe' } else { Join-Path $Repo 'target\debug\app.exe' }

# 无交互桌面时（用户切到手机、会话锁屏）屏幕捕获还能用，
# 但 Start-Process 起 GUI 会卡。这里直接用 .NET 起进程 + PrintWindow 抓窗口。
Add-Type -AssemblyName System.Drawing
Add-Type @"
using System; using System.Runtime.InteropServices;
public class Snap {
  [StructLayout(LayoutKind.Sequential)] public struct RECT { public int Left,Top,Right,Bottom; }
  [DllImport("user32.dll")] public static extern bool GetClientRect(IntPtr h, out RECT r);
  [DllImport("user32.dll")] public static extern bool GetWindowRect(IntPtr h, out RECT r);
  [StructLayout(LayoutKind.Sequential)] public struct POINT { public int X, Y; }
  [DllImport("user32.dll")] public static extern bool ClientToScreen(IntPtr h, ref POINT p);
  [DllImport("user32.dll")] public static extern bool SetWindowPos(IntPtr h, IntPtr after, int x, int y, int cx, int cy, uint flags);
  [DllImport("user32.dll")] public static extern bool PrintWindow(IntPtr h, IntPtr hdc, uint flags);
  [DllImport("user32.dll")] public static extern bool SetProcessDPIAware();
  [DllImport("user32.dll")] public static extern bool PostMessage(IntPtr h, uint msg, IntPtr w, IntPtr l);
  [DllImport("user32.dll")] public static extern bool ScreenToClient(IntPtr h, ref POINT p);
  [DllImport("user32.dll")] public static extern bool ShowWindow(IntPtr h, int cmd);
  [DllImport("user32.dll")] public static extern bool SetForegroundWindow(IntPtr h);
  [DllImport("user32.dll")] public static extern bool SetCursorPos(int x, int y);
}
"@

[void][Snap]::SetProcessDPIAware()
Get-Process app -ErrorAction SilentlyContinue | Stop-Process -Force -ErrorAction SilentlyContinue
Start-Sleep -Milliseconds 400

$env:MYT_NO_GLOBAL_KEYS = "1"
$env:MYT_PAGE = $Page
$env:MYT_THEME = $Theme
if ($At -ne "") { $env:MYT_AT = $At } else { Remove-Item Env:MYT_AT -ErrorAction SilentlyContinue }
if ($Sheet -ne "") { $env:MYT_SHEET = $Sheet } else { Remove-Item Env:MYT_SHEET -ErrorAction SilentlyContinue }
if ($Station -ne "") { $env:MYT_STATION = $Station } else { Remove-Item Env:MYT_STATION -ErrorAction SilentlyContinue }
if ($Off -ne "") { $env:MYT_OFF = $Off } else { Remove-Item Env:MYT_OFF -ErrorAction SilentlyContinue }
if ($Sec -ne "") { $env:MYT_SEC = $Sec } else { Remove-Item Env:MYT_SEC -ErrorAction SilentlyContinue }
if ($Player) { $env:MYT_PLAYER = "1" } else { Remove-Item Env:MYT_PLAYER -ErrorAction SilentlyContinue }
# 窗口尺寸交给 app 自己开（MYT_SIZE 是逻辑像素），Win32 改尺寸在 1.5 缩放下对不上
$env:MYT_SIZE = "$([int]($W / 1.5))x$([int]($H / 1.5))"
# 附加注入（在线搜索 / 订阅 feed / 导出 opml 等一次性验收开关）
foreach ($k in @("MYT_QUERY","MYT_GO","MYT_FEED","MYT_OPML_EXPORT","MYT_OPML_OUT","MYT_FIELD")) {
  Remove-Item "Env:$k" -ErrorAction SilentlyContinue
}
if ($Query -ne "") { $env:MYT_QUERY = $Query }
foreach ($kv in $Set) {
  $i = $kv.IndexOf("=")
  if ($i -gt 0) { Set-Item "Env:$($kv.Substring(0,$i))" $kv.Substring($i+1) }
}
# 多个开关用分号串起来传（-File 传参不能带哈希表 / 逗号数组）
if ($Extra -ne "") {
  foreach ($kv in $Extra.Split(";")) {
    $i = $kv.IndexOf("=")
    if ($i -gt 0) { Set-Item "Env:$($kv.Substring(0,$i).Trim())" $kv.Substring($i+1).Trim() }
  }
}

$psi = New-Object System.Diagnostics.ProcessStartInfo $App
$psi.UseShellExecute = $false
$psi.WorkingDirectory = $Repo
# 不重定向 stdout/stderr：调用方用 `2> file` 继承句柄即可拿到日志门面的输出。
$proc = [System.Diagnostics.Process]::Start($psi)

$deadline = (Get-Date).AddSeconds(20)
$h = [IntPtr]::Zero
while ((Get-Date) -lt $deadline) {
  Start-Sleep -Milliseconds 200
  $proc.Refresh()
  if ($proc.HasExited) { throw "process exited with $($proc.ExitCode)" }
  if ($proc.MainWindowHandle -ne 0) { $h = $proc.MainWindowHandle; break }
}
if ($h -eq [IntPtr]::Zero) { throw "no main window" }

[void][Snap]::ShowWindow($h, 5)
[void][Snap]::SetForegroundWindow($h)

Start-Sleep -Milliseconds $SettleMs

# GPU 合成偶尔还没把首帧推进窗口 DC，PrintWindow 会得到一张纯白。重试到有内容为止。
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

# 点一下客户区坐标（逻辑像素，会按 1.5 倍缩放换算），用于交互验收：
# `-Click "700,300"` 点单词、点按钮；`-ClickWait` 点完再等多久出结果。
# `-Click2` 是第二段点击（在 Click 之后）：复习流程要先「显示答案」再点档位，一步一次点不到位。
function Send-ClickAt([IntPtr]$handle, [string]$xy, [int]$wait) {
  $parts = $xy.Split(",")
  $cxpx = [int]([double]$parts[0] * 1.5)
  $cypx = [int]([double]$parts[1] * 1.5)
  $lp2 = [IntPtr](($cypx -shl 16) -bor ($cxpx -band 0xFFFF))
  [void][Snap]::PostMessage($handle, 0x200, [IntPtr]1, $lp2)  # WM_MOUSEMOVE
  Start-Sleep -Milliseconds 80
  [void][Snap]::PostMessage($handle, 0x201, [IntPtr]1, $lp2)  # WM_LBUTTONDOWN
  Start-Sleep -Milliseconds 60
  [void][Snap]::PostMessage($handle, 0x202, [IntPtr]0, $lp2)  # WM_LBUTTONUP
  Start-Sleep -Milliseconds $wait
}
function Send-DragAt([IntPtr]$handle, [string]$from, [string]$to, [int]$steps) {
  $a = $from.Split(",")
  $b = $to.Split(",")
  $x0 = [int]([double]$a[0] * 1.5); $y0 = [int]([double]$a[1] * 1.5)
  $x1 = [int]([double]$b[0] * 1.5); $y1 = [int]([double]$b[1] * 1.5)
  $lp0 = [IntPtr](($y0 -shl 16) -bor ($x0 -band 0xFFFF))
  [void][Snap]::PostMessage($handle, 0x200, [IntPtr]0, $lp0)
  Start-Sleep -Milliseconds 60
  [void][Snap]::PostMessage($handle, 0x201, [IntPtr]1, $lp0)
  Start-Sleep -Milliseconds 50
  for ($i = 1; $i -le $steps; $i++) {
    $t = $i / [double]$steps
    $px = [int]($x0 + ($x1 - $x0) * $t); $py = [int]($y0 + ($y1 - $y0) * $t)
    $lp = [IntPtr](($py -shl 16) -bor ($px -band 0xFFFF))
    [void][Snap]::PostMessage($handle, 0x200, [IntPtr]1, $lp)
    Start-Sleep -Milliseconds 24
  }
  $lp1 = [IntPtr](($y1 -shl 16) -bor ($x1 -band 0xFFFF))
  [void][Snap]::PostMessage($handle, 0x202, [IntPtr]0, $lp1)
  Start-Sleep -Milliseconds 700
}
if ($HoverAt -ne "") {
  $parts = $HoverAt.Split(",")
  $hx = [int]([double]$parts[0] * 1.5)
  $hy = [int]([double]$parts[1] * 1.5)
  # 先移到窗口左上角再进目标点：GPUI 会丢弃“坐标与上次相同”的 WM_MOUSEMOVE，
  # 连续两次体检同一位置时若不先清位，悬停/展开就不会触发。
  [void][Snap]::SetCursorPos(2, 2)
  [void][Snap]::PostMessage($h, 0x200, [IntPtr]0, [IntPtr]((10 -shl 16) -bor 10))
  Start-Sleep -Milliseconds 80
  $pt = New-Object Snap+POINT
  $pt.X = $hx; $pt.Y = $hy
  [void][Snap]::ClientToScreen($h, [ref]$pt)
  [void][Snap]::SetCursorPos($pt.X, $pt.Y)
  Start-Sleep -Milliseconds 80
  $hlp = [IntPtr](($hy -shl 16) -bor ($hx -band 0xFFFF))
  [void][Snap]::PostMessage($h, 0x200, [IntPtr]0, $hlp)  # WM_MOUSEMOVE（只悬停不点击）
  Start-Sleep -Milliseconds 900
}
# 先暂停（空格）：作答类验收要求当前句不变
if ($Pause) {
  [void][Snap]::PostMessage($h, 0x100, [IntPtr]0x20, [IntPtr]0x00390001)  # WM_KEYDOWN VK_SPACE
  Start-Sleep -Milliseconds 60
  [void][Snap]::PostMessage($h, 0x101, [IntPtr]0x20, [IntPtr]0xC0390001)  # WM_KEYUP
  Start-Sleep -Milliseconds 900
}
# 滚轮：把鼠标放到 (x,y)（逻辑像素）后滚 times 次。长列表里的按钮要先滚再点，
# 所以抽成函数：-ScrollFirst 在点击前滚，-Scroll 在最后滚。
function Invoke-Scroll($h, $times, $at) {
  $cr = New-Object Snap+RECT
  [void][Snap]::GetClientRect($h, [ref]$cr)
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
    [void][Snap]::PostMessage($h, 0x20A, [IntPtr](-120 -shl 16), $lp)
    Start-Sleep -Milliseconds 60
  }
  Start-Sleep -Milliseconds 500
}
if ($ScrollFirst -and $Scroll -gt 0) { Invoke-Scroll $h $Scroll $ScrollAt }
if ($Click -ne "") { Send-ClickAt $h $Click $ClickWait }
if ($Click2 -ne "") {
  $w2 = if ($Click2Wait -gt 0) { $Click2Wait } else { $ClickWait }
  Send-ClickAt $h $Click2 $w2
}
if ($DragFrom -ne "" -and $DragTo -ne "") { Send-DragAt $h $DragFrom $DragTo $DragSteps }

# 往刚点中的输入框打字（WM_CHAR，逐字符）：验收填空 / 听写 / 问答要能真敲进去。
if ($Keys -ne "") {
  foreach ($ch in $Keys.ToCharArray()) {
    [void][Snap]::PostMessage($h, 0x102, [IntPtr][int]$ch, [IntPtr]1)
    Start-Sleep -Milliseconds 25
  }
  Start-Sleep -Milliseconds 300
}
# 回车键：验收「Enter 提交」（问答提问 / 练习检查）。WM_KEYDOWN + WM_KEYUP，
# 中间隔 60ms，让 gpui 把 keystroke 派发成一次正常的按键。
if ($Enter) {
  [void][Snap]::PostMessage($h, 0x100, [IntPtr]13, [IntPtr]1)
  Start-Sleep -Milliseconds 60
  [void][Snap]::PostMessage($h, 0x101, [IntPtr]13, [IntPtr]1)
  Start-Sleep -Milliseconds $EnterWait
}
if ($Click3 -ne "") { Send-ClickAt $h $Click3 $ClickWait }
# 方向键 / Esc 等虚拟键：`-VKeys "right,down,enter,esc"`（逗号分隔，按顺序发 WM_KEYDOWN + WM_KEYUP）
if ($VKeys -ne "") {
  $vmap = @{
    left = 0x25; up = 0x26; right = 0x27; down = 0x28
    enter = 0x0D; esc = 0x1B; escape = 0x1B; space = 0x20
  }
  foreach ($name in $VKeys.Split(',')) {
    $k = $name.Trim().ToLower()
    if (-not $vmap.ContainsKey($k)) { continue }
    $vk = [IntPtr]$vmap[$k]
    [void][Snap]::PostMessage($h, 0x100, $vk, [IntPtr]1)
    Start-Sleep -Milliseconds 70
    [void][Snap]::PostMessage($h, 0x101, $vk, [IntPtr]1)
    Start-Sleep -Milliseconds 140
  }
  Start-Sleep -Milliseconds 700
}

# 滚到指定位置（截图看首屏之外的内容）；-ScrollFirst 已经在点击前滚过
if ($Scroll -gt 0 -and -not $ScrollFirst) { Invoke-Scroll $h $Scroll $ScrollAt }

# PrintWindow 画的是整扇窗（含标题栏），按客户区偏移裁掉外框
$c = New-Object Snap+RECT
$wr = New-Object Snap+RECT
[void][Snap]::GetClientRect($h, [ref]$c)
[void][Snap]::GetWindowRect($h, [ref]$wr)
$w = $c.Right - $c.Left
$hh = $c.Bottom - $c.Top
$pt = New-Object Snap+POINT
[void][Snap]::ClientToScreen($h, [ref]$pt)
$ox = $pt.X - $wr.Left
$oy = $pt.Y - $wr.Top
$full = New-Object System.Drawing.Bitmap ($wr.Right - $wr.Left), ($wr.Bottom - $wr.Top)
$ok = $false
for ($try = 0; $try -lt 4; $try++) {
  $g = [System.Drawing.Graphics]::FromImage($full)
  $hdc = $g.GetHdc()
  $ok = [Snap]::PrintWindow($h, $hdc, 2)
  $g.ReleaseHdc($hdc)
  $g.Dispose()
  if (-not (Test-Blank $full)) { break }
  if ($try -lt 3) { Start-Sleep -Milliseconds 1500 }
}
$crop = New-Object System.Drawing.Rectangle $ox, $oy, $w, $hh
$bmp = $full.Clone($crop, $full.PixelFormat)
$bmp.Save($Out, [System.Drawing.Imaging.ImageFormat]::Png)
$bmp.Dispose(); $full.Dispose()
$proc.Refresh()
$mem = [math]::Round($proc.WorkingSet64 / 1MB, 1)

Stop-Process -Id $proc.Id -Force -ErrorAction SilentlyContinue
"$Page/$Theme ${w}x${hh} pw=$ok ws=${mem}MB -> $Out"
