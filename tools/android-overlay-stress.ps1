param(
  [string]$Device = '127.0.0.1:16384',
  [int]$Cycles = 5,
  [string]$Adb = 'D:\Android\Sdk\platform-tools\adb.exe',
  [string]$Package = 'com.myt.cover',
  [string]$Component = 'com.myt.cover/.MainActivity',
  [string]$OutDir = '',
  [string]$Only = ''
)

# 根层浮层循环开关回归：
# - 覆盖 ExOverlaySheet（排行榜/榜单节目预览/年度节目预览/本地文件子浮层）、
#   ExSheetHost（全部功能/队列/电台详情/分享/阅读页更多）、ExDockMenuLayer（浏览/正在播放菜单）；
# - 每个场景重复开关 $Cycles 次，校验进程 PID 不变；
# - 结束后汇总 logcat 中属于 com.myt.cover 的原生/Java 崩溃证据。

$ErrorActionPreference = 'Continue'
if (-not (Test-Path $Adb)) {
  $cmd = Get-Command adb -ErrorAction SilentlyContinue
  if ($cmd) { $Adb = $cmd.Source } else { throw "未找到 adb：$Adb" }
}
if (-not $OutDir) { $OutDir = Join-Path (Split-Path -Parent $PSScriptRoot) 'out\overlay-stress-2026-12-28' }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
$script:xmlPath = Join-Path $OutDir 'current.xml'
$script:adb = $Adb
$script:dev = $Device

function A {
  & $script:adb -s $script:dev @args 2>$null
}

function Connect-Device {
  & $script:adb connect $script:dev | Out-Null
  $state = (& $script:adb -s $script:dev get-state 2>$null | Out-String).Trim()
  if ($state -ne 'device') { throw "设备未就绪：$script:dev ($state)" }
}

function Get-AppPid {
  $raw = (A shell pidof $Package | Out-String).Trim()
  if ($raw -match '^\d+') { return $raw.Split(' ')[0] }
  return ''
}

function LongPress([int]$x, [int]$y, [int]$ms = 750) {
  A shell input swipe $x $y $x $y $ms | Out-Null
}

function Swipe([int]$x1, [int]$y1, [int]$x2, [int]$y2, [int]$ms = 350) {
  A shell input swipe $x1 $y1 $x2 $y2 $ms | Out-Null
}

function PressBack {
  A shell input keyevent 4 | Out-Null
}

function Get-Nodes {
  A shell uiautomator dump /sdcard/ui.xml | Out-Null
  A pull /sdcard/ui.xml $script:xmlPath | Out-Null
  if (-not (Test-Path $script:xmlPath)) { return @() }
  [xml]$doc = [IO.File]::ReadAllText($script:xmlPath, [Text.Encoding]::UTF8)
  $list = New-Object System.Collections.Generic.List[object]
  foreach ($n in $doc.SelectNodes('//node')) {
    $t = [string]$n.text
    $d = [string]$n.'content-desc'
    if (-not $t -and -not $d) { continue }
    $mm = [regex]::Matches([string]$n.bounds, '(\d+),(\d+)')
    if ($mm.Count -lt 2) { continue }
    $x1 = [int]$mm[0].Groups[1].Value; $y1 = [int]$mm[0].Groups[2].Value
    $x2 = [int]$mm[1].Groups[1].Value; $y2 = [int]$mm[1].Groups[2].Value
    $list.Add([pscustomobject]@{
      text = $t; desc = $d
      x1 = $x1; y1 = $y1; x2 = $x2; y2 = $y2
      cx = [int](($x1 + $x2) / 2); cy = [int](($y1 + $y2) / 2)
    })
  }
  return $list.ToArray()
}

function Tap-Node($n) {
  A shell input tap $n.cx $n.cy | Out-Null
}

function Find-Desc([string]$desc, [switch]$Prefix, [switch]$Contains) {
  $all = @(Get-Nodes)
  return @($all | Where-Object {
    if ($Prefix) { $_.desc.StartsWith($desc) }
    elseif ($Contains) { $_.desc.Contains($desc) }
    else { $_.desc -eq $desc }
  } | Select-Object -First 1)
}

function Find-Text([string]$text, [switch]$Prefix, [switch]$Contains) {
  $all = @(Get-Nodes)
  return @($all | Where-Object {
    if ($Prefix) { $_.text.StartsWith($text) }
    elseif ($Contains) { $_.text.Contains($text) }
    else { $_.text -eq $text }
  } | Select-Object -First 1)
}

function Tap-Desc([string]$desc, [switch]$Prefix, [switch]$Contains) {
  $hit = @(Find-Desc $desc -Prefix:$Prefix -Contains:$Contains)
  if ($hit.Count -eq 0) { return $false }
  Tap-Node $hit[0]
  return $true
}

function Tap-Text([string]$text, [switch]$Prefix, [switch]$Contains) {
  $hit = @(Find-Text $text -Prefix:$Prefix -Contains:$Contains)
  if ($hit.Count -eq 0) { return $false }
  Tap-Node $hit[0]
  return $true
}

function Wait-Until([scriptblock]$predicate, [int]$timeoutMs = 3000) {
  $deadline = (Get-Date).AddMilliseconds($timeoutMs)
  while ((Get-Date) -lt $deadline) {
    if (& $predicate) { return $true }
    Start-Sleep -Milliseconds 180
  }
  return $false
}

function Has-Desc([string]$desc, [switch]$Prefix) {
  return (@(Get-Nodes | Where-Object {
    if ($Prefix) { $_.desc.StartsWith($desc) } else { $_.desc -eq $desc }
  }).Count -gt 0)
}

function Has-Text([string]$text) {
  return (@(Get-Nodes | Where-Object { $_.text -eq $text }).Count -gt 0)
}

function Require-Desc([string]$desc, [int]$timeoutMs = 3000) {
  if (-not (Wait-Until { Has-Desc $desc } $timeoutMs)) { throw "未出现节点 [$desc]" }
}

function Require-Text([string]$text, [int]$timeoutMs = 3000) {
  if (-not (Wait-Until { Has-Text $text } $timeoutMs)) { throw "未出现文本「$text」" }
}

function Reset-App {
  A shell am force-stop $Package | Out-Null
  Start-Sleep -Milliseconds 350
  A shell am start -n $Component | Out-Null
  $appPid = ''
  $deadline = (Get-Date).AddSeconds(8)
  while ((Get-Date) -lt $deadline) {
    Start-Sleep -Milliseconds 300
    $appPid = Get-AppPid
    if ($appPid) { break }
  }
  if (-not $appPid) { throw '应用启动后未取得 PID' }
  Start-Sleep -Milliseconds 1800
  return $appPid
}

function Go-Home {
  # 重置后默认在首页；若当前不在首页，点底栏「播客」返回。
  $nodes = @(Get-Nodes)
  if (@($nodes | Where-Object { $_.text -eq '我的' }).Count -gt 0) { return }
  $pod = @($nodes | Where-Object { $_.desc -like '播客*' } | Select-Object -First 1)
  if ($pod.Count -gt 0) { Tap-Node $pod[0]; Start-Sleep -Milliseconds 500 }
}

function Go-Me {
  Go-Home
  if (-not (Tap-Desc '我的')) { throw '找不到首页左上角[我的]' }
  Start-Sleep -Milliseconds 600
}

function Me-Scroll-Tools {
  Swipe 540 1500 540 600 320
  Start-Sleep -Milliseconds 450
  Swipe 540 1500 540 600 320
  Start-Sleep -Milliseconds 450
}

function Go-Discover {
  if (-not (Tap-Desc '发现')) { throw '找不到底栏[发现]' }
  Start-Sleep -Milliseconds 800
}

function Tap-Discover-Cover {
  $hit = @(Find-Desc '排行榜第 1 名：' -Prefix)
  if ($hit.Count -eq 0) { throw '发现页找不到排行榜第 1 名封面' }
  $n = $hit[0]
  # 封面上半部避开迷你条遮挡区
  A shell input tap ($n.x1 + 100) ($n.y1 + 85) | Out-Null
}

function Tap-First-Chart-Row {
  $nodes = @(Get-Nodes)
  $row = @($nodes | Where-Object {
    $_.text -and $_.cx -gt 360 -and $_.cy -gt 650 -and $_.cy -lt 760
  } | Select-Object -First 1)
  if ($row.Count -gt 0) { Tap-Node $row[0] }
  else { A shell input tap 500 705 | Out-Null }
}

function Go-Transcript {
  LongPress 500 1590 800
  Start-Sleep -Milliseconds 500
  if (-not (Tap-Text '看文字稿')) { throw '播放菜单找不到「看文字稿」' }
  Require-Desc '更多' 3500
  Start-Sleep -Milliseconds 250
}

# ---------------- 场景定义 ----------------

function Scenario-ChartSheet {
  Go-Discover
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Desc '打开在线榜单')) { throw '第' + $i + '次：找不到[打开在线榜单]' }
    Require-Desc '关闭排行榜'
    if (-not (Tap-Desc '关闭排行榜')) { throw '第' + $i + '次：找不到[关闭排行榜]' }
    Require-Desc '打开在线榜单'
  }
}

function Scenario-ChartRowPreview {
  Go-Discover
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Desc '打开在线榜单')) { throw '第' + $i + '次：找不到[打开在线榜单]' }
    Require-Desc '关闭排行榜'
    Tap-First-Chart-Row
    Require-Desc '关闭节目预览'
    if (-not (Tap-Desc '关闭节目预览')) { throw '第' + $i + '次：找不到[关闭节目预览]' }
    Require-Desc '关闭排行榜'
    if (-not (Tap-Desc '关闭排行榜')) { throw '第' + $i + '次：找不到[关闭排行榜]' }
    Require-Desc '打开在线榜单'
  }
}

function Scenario-CoverPreviewOnly {
  Go-Discover
  for ($i = 1; $i -le $Cycles; $i++) {
    Tap-Discover-Cover
    Require-Desc '关闭节目预览'
    if (Has-Desc '关闭排行榜') { throw '第' + $i + '次：封面卡同时弹出了排行榜浮层' }
    if (-not (Tap-Desc '关闭节目预览')) { throw '第' + $i + '次：找不到[关闭节目预览]' }
    Require-Desc '打开在线榜单'
  }
}

function Scenario-YearEndPreview {
  Go-Discover
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Desc '年度榜单节目：' -Prefix)) { throw '第' + $i + '次：找不到年度榜单节目卡' }
    Require-Desc '关闭节目预览' 4000
    if (-not (Tap-Desc '关闭节目预览')) { throw '第' + $i + '次：找不到[关闭节目预览]' }
    Require-Desc '打开在线榜单'
  }
}

function Scenario-DockLibraryMenu {
  Go-Home
  for ($i = 1; $i -le $Cycles; $i++) {
    LongPress 190 1800 800
    Require-Desc '关闭菜单'
    if (-not (Tap-Desc '关闭菜单')) { throw '第' + $i + '次：找不到[关闭菜单]' }
    if (-not (Wait-Until { -not (Has-Desc '关闭菜单') } 2000)) { throw '第' + $i + '次：浏览菜单未收起' }
  }
}

function Scenario-DockPlayerMenu {
  Go-Home
  for ($i = 1; $i -le $Cycles; $i++) {
    LongPress 500 1590 800
    Require-Desc '关闭菜单'
    if (-not (Has-Text '正在播放')) { throw '第' + $i + '次：未出现正在播放菜单标题' }
    if (-not (Tap-Desc '关闭菜单')) { throw '第' + $i + '次：找不到[关闭菜单]' }
    if (-not (Wait-Until { -not (Has-Desc '关闭菜单') } 2000)) { throw '第' + $i + '次：正在播放菜单未收起' }
  }
}

function Scenario-FeaturesSheet {
  Go-Me
  Me-Scroll-Tools
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Text '全部功能')) { throw '第' + $i + '次：找不到「全部功能」' }
    Require-Desc '关闭全部功能'
    if (-not (Tap-Desc '关闭全部功能')) { throw '第' + $i + '次：找不到[关闭全部功能]' }
    Require-Text '全部功能'
  }
}

function Scenario-QueueSheet {
  Go-Me
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Text '队列')) { throw '第' + $i + '次：找不到「队列」' }
    Require-Desc '关闭播放队列'
    if (-not (Tap-Desc '关闭播放队列')) { throw '第' + $i + '次：找不到[关闭播放队列]' }
    Require-Text '队列'
  }
}

function Scenario-StationSheet {
  if (-not (Tap-Desc '电台')) { throw '找不到底栏[电台]' }
  Start-Sleep -Milliseconds 1200
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Desc '打开详情' -Contains)) { throw '第' + $i + '次：找不到电台详情入口' }
    Require-Desc '关闭电台详情' 3500
    if (-not (Tap-Desc '关闭电台详情')) { throw '第' + $i + '次：找不到[关闭电台详情]' }
    Require-Text '换台' 3000
  }
}

function Scenario-ShareSheet {
  Go-Home
  for ($i = 1; $i -le $Cycles; $i++) {
    LongPress 500 1590 800
    Require-Desc '关闭菜单'
    if (-not (Tap-Text '分享这一集')) { throw '第' + $i + '次：找不到「分享这一集」' }
    Require-Desc '关闭分享'
    if (-not (Tap-Desc '关闭分享')) { throw '第' + $i + '次：找不到[关闭分享]' }
    if (-not (Wait-Until { -not (Has-Desc '关闭分享') } 2000)) { throw '第' + $i + '次：分享浮层未收起' }
  }
}

function Scenario-ReaderMoreSheet {
  Go-Home
  for ($i = 1; $i -le $Cycles; $i++) {
    Go-Transcript
    if (-not (Tap-Desc '更多')) { throw '第' + $i + '次：找不到[更多]' }
    Require-Desc '关闭更多'
    if (-not (Tap-Desc '关闭更多')) { throw '第' + $i + '次：找不到[关闭更多]' }
    Require-Desc '更多'
    PressBack
    Start-Sleep -Milliseconds 700
    if (-not (Wait-Until { Has-Desc '播客' -Prefix } 3000)) { throw '第' + $i + '次：返回首页失败' }
  }
}

function Scenario-LocalImportSheet {
  Go-Me
  Me-Scroll-Tools
  if (-not (Tap-Text '本地文件')) { throw '找不到「本地文件」' }
  Require-Text '导入音频'
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Text '导入音频')) { throw '第' + $i + '次：找不到「导入音频」' }
    Require-Desc '关闭'
    if (-not (Tap-Desc '关闭')) { throw '第' + $i + '次：找不到[关闭]' }
    Require-Text '导入音频'
  }
}

function Scenario-LocalLinkSheet {
  Go-Me
  Me-Scroll-Tools
  if (-not (Tap-Text '本地文件')) { throw '找不到「本地文件」' }
  Require-Text '导入音频'
  for ($i = 1; $i -le $Cycles; $i++) {
    if (-not (Tap-Text '导入音频')) { throw '第' + $i + '次：找不到「导入音频」' }
    Require-Desc '关闭'
    if (-not (Tap-Text '从链接导入')) { throw '第' + $i + '次：找不到「从链接导入」' }
    Require-Desc '粘贴音频直链'
    PressBack
    Start-Sleep -Milliseconds 650
    Require-Text '导入音频'
  }
}

# ---------------- 执行与结果 ----------------

$scenarios = @(
  @{ name = '发现·排行榜列表'; fn = { Scenario-ChartSheet } },
  @{ name = '发现·榜单行内节目预览'; fn = { Scenario-ChartRowPreview } },
  @{ name = '发现·封面直达节目预览（不叠榜单）'; fn = { Scenario-CoverPreviewOnly } },
  @{ name = '发现·年度榜单节目预览'; fn = { Scenario-YearEndPreview } },
  @{ name = '底栏·浏览菜单'; fn = { Scenario-DockLibraryMenu } },
  @{ name = '底栏·正在播放菜单'; fn = { Scenario-DockPlayerMenu } },
  @{ name = '我的·全部功能 Sheet'; fn = { Scenario-FeaturesSheet } },
  @{ name = '我的·播放队列 Sheet'; fn = { Scenario-QueueSheet } },
  @{ name = '电台·详情 Sheet'; fn = { Scenario-StationSheet } },
  @{ name = '正在播放·分享 Sheet'; fn = { Scenario-ShareSheet } },
  @{ name = '阅读页·更多 Sheet'; fn = { Scenario-ReaderMoreSheet } },
  @{ name = '本地文件·导入音频 Sheet'; fn = { Scenario-LocalImportSheet } },
  @{ name = '本地文件·链接导入 Sheet'; fn = { Scenario-LocalLinkSheet } }
)
if ($Only) { $scenarios = @($scenarios | Where-Object { $_.name -match $Only }) }
if ($scenarios.Count -eq 0) { throw "没有匹配的场景：$Only" }

Connect-Device
A logcat -c | Out-Null
$results = New-Object System.Collections.Generic.List[object]
$failed = 0

foreach ($sc in $scenarios) {
  $name = $sc.name
  $start = Get-Date
  $err = $null
  $pid0 = ''
  $pid1 = ''
  try {
    $pid0 = Reset-App
    & $sc.fn
    $pid1 = Get-AppPid
    if (-not $pid1) { throw '场景结束后应用进程消失' }
    if ($pid0 -ne $pid1) { throw "进程 PID 变化：$pid0 -> $pid1" }
  } catch {
    $err = $_.Exception.Message
    $pid1 = Get-AppPid
  }
  $elapsed = [int]((Get-Date) - $start).TotalSeconds
  if ($err) {
    $failed++
    $results.Add([pscustomobject]@{ 场景 = $name; 结果 = 'FAIL'; 循环 = $Cycles; 秒 = $elapsed; 备注 = $err })
    Write-Output ("FAIL  {0}  ({1}s)  {2}" -f $name, $elapsed, $err)
  } else {
    $results.Add([pscustomobject]@{ 场景 = $name; 结果 = 'PASS'; 循环 = $Cycles; 秒 = $elapsed; 备注 = "PID $pid0 稳定" })
    Write-Output ("PASS  {0}  ({1}s)  PID {2}" -f $name, $elapsed, $pid0)
  }
}

# 汇总属于 com.myt.cover 的崩溃证据（排除 uiautomator 自身 Shutdown thread SIGSEGV）
$logLines = @(A logcat -d -v time | Out-String -Stream)
$crash = New-Object System.Collections.Generic.List[string]
for ($i = 0; $i -lt $logLines.Count; $i++) {
  $line = $logLines[$i]
  if ($line -match 'Fatal signal|FATAL EXCEPTION|ANR in com\.myt\.cover') {
    $end = [Math]::Min($i + 35, $logLines.Count - 1)
    $block = ($logLines[$i..$end] -join "`n")
    if ($block -match 'Cmdline: com\.myt\.cover|Process: com\.myt\.cover|ANR in com\.myt\.cover') {
      $crash.Add($line)
    }
  }
}

$summaryPath = Join-Path $OutDir 'overlay-stress-summary.txt'
$lines = New-Object System.Collections.Generic.List[string]
$lines.Add("设备：$Device  循环次数：$Cycles  时间：$(Get-Date -Format 'yyyy-MM-dd HH:mm:ss')")
$lines.Add('')
foreach ($r in $results) {
  $lines.Add(("{0}`t{1}`t循环{2}`t{3}s`t{4}" -f $r.结果, $r.场景, $r.循环, $r.秒, $r.备注))
}
$lines.Add('')
$lines.Add("失败场景：$failed / $($scenarios.Count)")
$lines.Add("应用崩溃证据：$($crash.Count) 条")
if ($crash.Count -gt 0) {
  $lines.Add('--- 崩溃日志节选 ---')
  foreach ($c in $crash | Select-Object -First 20) { $lines.Add($c) }
}
$lines | Set-Content -Path $summaryPath -Encoding UTF8

Write-Output ''
Write-Output ("RESULT failed={0} total={1} crash_evidence={2}" -f $failed, $scenarios.Count, $crash.Count)
Write-Output ("SUMMARY {0}" -f $summaryPath)
if ($failed -gt 0 -or $crash.Count -gt 0) { exit 1 }