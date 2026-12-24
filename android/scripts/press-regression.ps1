param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [string]$OutDir = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "out\mobile\press")
)

# 全页面按压回归：进入各页面状态，按住控件记录 normal/pressed 成对截图并统计区域平均亮度。
# 使用 adb input motionevent DOWN/CANCEL，按住 260ms（低于 450ms 长按阈值），验证缩放 + brightness 1.14。
$ErrorActionPreference = "Stop"
$AdbBin = $Adb
$uiFile = Join-Path $env:TEMP "myt-press-ui.xml"
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null
Add-Type -AssemblyName System.Drawing
$results = [System.Collections.Generic.List[object]]::new()

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Dump([string]$name) {
    Adb shell uiautomator dump /sdcard/press-ui.xml
    $local = Join-Path $OutDir "ui-$name.xml"
    & $AdbBin -s $Serial pull /sdcard/press-ui.xml $local | Out-Null
    [xml]$xml = Get-Content -Raw -Encoding UTF8 -LiteralPath $local
    return @($xml.SelectNodes('//node[@text]') | Where-Object { $_.text })
}
function Bounds([string]$b) {
    if ($b -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        return @([int]$Matches[1], [int]$Matches[2], [int]$Matches[3], [int]$Matches[4])
    }
    return @(0, 0, 1080, 1920)
}
function Find-Node($nodes, [string]$pattern) {
    return $nodes | Where-Object { $_.text -match $pattern } | Select-Object -First 1
}
function Tap([int]$x, [int]$y, [int]$waitMs = 600) {
    Adb shell input tap $x $y
    Start-Sleep -Milliseconds $waitMs
}
function Wait-Node([string]$pattern, [int]$seconds = 15) {
    $end = (Get-Date).AddSeconds($seconds)
    do {
        $n = Dump "wait"
        $hit = Find-Node $n $pattern
        if ($hit) { return $n }
        Start-Sleep -Milliseconds 700
    } while ((Get-Date) -lt $end)
    return (Dump "wait-timeout")
}
function AvgBrightness([string]$path, [int]$x1, [int]$y1, [int]$x2, [int]$y2) {
    $bmp = [System.Drawing.Bitmap]::FromFile($path)
    try {
        $sum = 0.0; $cnt = 0
        $step = 3
        for ($y = $y1; $y -lt $y2; $y += $step) {
            for ($x = $x1; $x -lt $x2; $x += $step) {
                $c = $bmp.GetPixel($x, $y)
                $sum += ($c.R + $c.G + $c.B) / 3.0
                $cnt++
            }
        }
        if ($cnt -eq 0) { return 0.0 }
        return $sum / $cnt
    } finally { $bmp.Dispose() }
}
function Capture([string]$file) {
    & $AdbBin -s $Serial exec-out screencap -p > $file
}
function PressPair([string]$name, [int]$x, [int]$y, [int]$x1, [int]$y1, [int]$x2, [int]$y2) {
    # 居中取 70% 区域，减少边缘背景干扰
    $w = $x2 - $x1; $h = $y2 - $y1
    $cx1 = [int]($x1 + $w * 0.15); $cx2 = [int]($x2 - $w * 0.15)
    $cy1 = [int]($y1 + $h * 0.15); $cy2 = [int]($y2 - $h * 0.15)
    $normal = Join-Path $OutDir "$name-normal.png"
    $pressed = Join-Path $OutDir "$name-pressed.png"
    Capture $normal
    Adb shell input motionevent DOWN $x $y
    Start-Sleep -Milliseconds 260
    Capture $pressed
    Adb shell input motionevent CANCEL $x $y
    Start-Sleep -Milliseconds 180
    $n = AvgBrightness $normal $cx1 $cy1 $cx2 $cy2
    $p = AvgBrightness $pressed $cx1 $cy1 $cx2 $cy2
    $ratio = if ($n -gt 0) { $p / $n } else { 0 }
    $status = if ($ratio -ge 1.03) { "PASS" } else { "CHECK" }
    $results.Add([pscustomobject]@{
        State = $name; Center = "$x,$y"; Box = "$x1,$y1,$x2,$y2"
        Normal = [math]::Round($n, 2); Pressed = [math]::Round($p, 2)
        Ratio = [math]::Round($ratio, 3); Status = $status
    })
    Write-Host ("{0,-22} normal={1,6} pressed={2,6} ratio={3,5}  {4}" -f $name, [math]::Round($n,2), [math]::Round($p,2), [math]::Round($ratio,3), $status)
}

# 1. 封面墙瓦片
Start-App
PressPair "wall-tile" 150 480 60 400 240 572

# 2. 展开底栏的三段标签（按住电台标签后松手会切到电台）
Tap 117 1751 550
$n = Dump "dock"
$radioTab = Find-Node $n '^电台$'
$b = Bounds $radioTab.bounds
$rx = [int](($b[0] + $b[2]) / 2); $ry = [int](($b[1] + $b[3]) / 2)
PressPair "dock-tab" $rx $ry ($b[0] - 8) ($b[1] - 8) ($b[2] + 8) ($b[3] + 8)
Tap $rx $ry 700

# 3. 电台封面墙瓦片
Start-Sleep -Milliseconds 500
$n = Wait-Node '个台 · 直播' 18
$wallShot = Join-Path $OutDir "radio-loaded.png"
Capture $wallShot
PressPair "radio-tile" 300 560 16 420 700 760

# 4. 回封面墙 → 单集页主按钮与芯片
Tap 216 1805 500
Start-Sleep -Milliseconds 600
Tap 150 480 900
$n = Dump "episode"
if (-not (Find-Node $n '加入队列|已在队列')) {
    # 若瓦片先进入节目详情，再点最新一集卡片进入单集页
    $ep = Find-Node $n '最新|播放|RE-RELEASE|Dustin'
    if ($ep) { $b = Bounds $ep.bounds; Tap ([int](($b[0] + $b[2]) / 2)) ([int](($b[1] + $b[3]) / 2)) 900 }
    $n = Dump "episode2"
}
if (-not (Find-Node $n '加入队列|已在队列')) {
    $card = Find-Node $n '^\d+: |^The Story|^"|^RE-RELEASE'
    if ($card) {
        $cb = Bounds $card.bounds
        Tap ([int](($cb[0] + $cb[2]) / 2)) ([int](($cb[1] + $cb[3]) / 2)) 900
        $n = Dump "episode3"
    }
}
$btn = Find-Node $n '^继续播放$|^从头播放$|^读文字稿$|^播放$'
if ($btn) {
    $b = Bounds $btn.bounds
    PressPair "episode-action" ([int](($b[0] + $b[2]) / 2)) ([int](($b[1] + $b[3]) / 2)) ($b[0] - 6) ($b[1] - 8) ($b[2] + 6) ($b[3] + 8)
}
$chip = Find-Node $n '^加入队列$'
if ($chip) {
    $b = Bounds $chip.bounds
    PressPair "episode-chip" ([int](($b[0] + $b[2]) / 2)) ([int](($b[1] + $b[3]) / 2)) ($b[0] - 4) ($b[1] - 6) ($b[2] + 4) ($b[3] + 6)
}

# 5. 播放页芯片（单集页 → 节目页 → 封面墙，再点底栏胶囊打开播放页）
Adb shell input keyevent 4; Start-Sleep -Milliseconds 450
Adb shell input keyevent 4; Start-Sleep -Milliseconds 500
Adb shell input tap 540 1751; Start-Sleep -Milliseconds 900
$n = Dump "player"
$pc = Find-Node $n '^\d+(\.\d+)?×$|^睡眠$|^章节$'
if ($pc) {
    $b = Bounds $pc.bounds
    PressPair "player-chip" ([int](($b[0] + $b[2]) / 2)) ([int](($b[1] + $b[3]) / 2)) ($b[0] - 12) ($b[1] - 10) ($b[2] + 12) ($b[3] + 10)
    $more = Find-Node $n '^更多$|^\.\.\.$'
    # 播放器右上角更多按钮
    Tap 960 165 700
    $menu = Dump "player-more"
    $read = Find-Node $menu '看文字稿|打开文字稿|文字稿'
    if ($read) {
        $rb = Bounds $read.bounds
        Tap ([int](($rb[0] + $rb[2]) / 2)) ([int](($rb[1] + $rb[3]) / 2)) 900
        $rn = Wait-Node '查词|文字稿' 10
        Start-Sleep -Seconds 4
        $rn = Dump "reader"
        $chip = Find-Node $rn '^查词$|^查词中 · 点单词$|^文字稿$'
        if ($chip) {
            $cb = Bounds $chip.bounds
            PressPair "reader-chip" ([int](($cb[0] + $cb[2]) / 2)) ([int](($cb[1] + $cb[3]) / 2)) ($cb[0] - 4) ($cb[1] - 6) ($cb[2] + 4) ($cb[3] + 6)
        }
    }
}

# 6. 搜索页作用域 chip
Start-App
Tap 117 1751 500
Tap 864 1805 800
$n = Dump "search"
$chip = Find-Node $n '^节目$'
if ($chip) {
    $b = Bounds $chip.bounds
    PressPair "search-scope" ([int](($b[0] + $b[2]) / 2)) ([int](($b[1] + $b[3]) / 2)) ($b[0] - 4) ($b[1] - 6) ($b[2] + 4) ($b[3] + 6)
}

# 7. 设置分组行
Start-App
Tap 834 159 550
$me = Dump "me"
$set = Find-Node $me '^设置$'
Tap 981 159 650
$n = Dump "settings"
$row = Find-Node $n '^模块开关$'
if ($row) {
    $b = Bounds $row.bounds
    PressPair "settings-row" ([int](($b[0] + $b[2]) / 2)) ([int](($b[1] + $b[3]) / 2)) ($b[0] - 8) ($b[1] - 8) ($b[2] + 8) ($b[3] + 8)
}

$report = Join-Path $OutDir "report.txt"
$results | Format-Table -AutoSize | Out-String -Width 200 | Set-Content -LiteralPath $report -Encoding UTF8
Write-Host ""
Write-Host "saved: $report"
$check = @($results | Where-Object { $_.Status -ne 'PASS' }).Count
if ($check -gt 0) { Write-Host "pairs needing visual check: $check" }