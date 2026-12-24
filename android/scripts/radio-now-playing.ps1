param(
    [string]$Adb = "D:\JDK\platform-tools\adb.exe",
    [string]$Serial = "emulator-5554",
    [string]$Package = "com.myt.cover",
    [string]$OutDir = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "out\mobile")
)

# 电台「正在播放」元数据验收：
#   1) ICY 流内元数据：NPO 3FM 的 StreamTitle 带台名前缀，应去掉台名后展示，并标来源「ICY 流内元数据」；
#   2) SomaFM 官方 channels.json：显示 lastPlaying 并标「SomaFM」；
#   3) Radio Paradise 官方 now_playing：显示曲目/艺人/专辑并标「Radio Paradise」；
#   4) Sveriges Radio 官方 playlists/rightnow：显示当前 song 并标「Sveriges Radio」；
#   5) 收起播放器后，电台面板与底部播放条同步显示当前曲目，不跨台串数据。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-radio-now-ui.xml"
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 5
}
function Clean-App {
    Adb shell pm clear $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
}
function Get-UiXml {
    # 写到 /data/local/tmp 再 pull：/sdcard 走 FUSE，MuMu 偶发配额错误会写出 0 字节 XML。
    for ($i = 0; $i -lt 8; $i++) {
        if (Test-Path -LiteralPath $ui) { Remove-Item -LiteralPath $ui -Force -ErrorAction SilentlyContinue }
        Adb shell "rm -f /data/local/tmp/myt-radio-now-ui.xml; uiautomator dump /data/local/tmp/myt-radio-now-ui.xml >/dev/null 2>&1"
        & $AdbBin -s $Serial pull /data/local/tmp/myt-radio-now-ui.xml $ui 2>$null | Out-Null
        if ((Test-Path -LiteralPath $ui) -and ((Get-Item -LiteralPath $ui).Length -gt 50)) {
            try {
                $xml = [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
                if ($null -ne $xml.SelectSingleNode('/hierarchy')) { return $xml }
            } catch { }
        }
        Start-Sleep -Milliseconds 400
    }
    throw "uiautomator dump failed"
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Dump-Desc {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@content-desc]') | ForEach-Object { $_.'content-desc' } | Where-Object { $_ })
}
function Wait-Pattern([string]$pattern, [int]$seconds = 15) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        try {
            $t = Dump-Text
            if ($t | Where-Object { $_ -like $pattern }) { return $t }
        } catch { }
        Start-Sleep -Milliseconds 600
    } while ((Get-Date) -lt $until)
    try { return (Dump-Text) } catch { return @() }
}
function Wait-Desc([string]$pattern, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        try {
            $d = Dump-Desc
            if ($d | Where-Object { $_ -like $pattern }) { return $d }
        } catch { }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    try { return (Dump-Desc) } catch { return @() }
}
function Expect([string]$name, [string[]]$patterns, [string[]]$all) {
    $missing = @($patterns | Where-Object { $p = $_; -not ($all | Where-Object { $_ -like $p }) })
    if ($missing.Count -eq 0) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  missing=[$($missing -join ', ')]" }
}
function Tap-Node($node) {
    if ($null -eq $node) { throw "node is null" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "text not found: $label" }
    Tap-Node $node
}
function Tap-Desc([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@content-desc]') | Where-Object { $_.'content-desc' -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "desc not found: $label" }
    Tap-Node $node
}
function Capture([string]$name) {
    Adb shell screencap -p /sdcard/radio-now.png
    & $AdbBin -s $Serial pull /sdcard/radio-now.png (Join-Path $OutDir $name) 2>$null | Out-Null
}
function Open-RadioWall {
    Start-App
    for ($i = 0; $i -lt 7; $i++) {
        $xml = Get-UiXml
        $texts = @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
        if ($texts | Where-Object { $_ -like "*个台 · 直播*" }) { return }
        $dockRadio = $xml.SelectNodes('//node[@text="电台"]') | Where-Object {
            if ($_.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') { [int]$Matches[2] -gt 1500 } else { $false }
        } | Select-Object -First 1
        if ($null -ne $dockRadio) { Tap-Node $dockRadio; Start-Sleep -Seconds 7; continue }
        $expand = $xml.SelectNodes('//node[@content-desc="展开底栏"]') | Select-Object -First 1
        if ($null -ne $expand) { Tap-Node $expand; Start-Sleep -Milliseconds 900; continue }
        Adb shell input keyevent 4
        Start-Sleep -Milliseconds 900
    }
    throw "radio wall not reachable"
}
function Reset-ToRadioWall {
    # 新目录近千台后墙按行顺序铺排；重开 Activity 可直接回到墙顶（缓存命中秒开），避免回滑过度。
    Open-RadioWall
    $h = Wait-Pattern "*个台 · 直播*" 25
    if (-not ($h | Where-Object { $_ -like "*个台 · 直播*" })) { throw "radio wall header missing after reset" }
}
function Open-Station([string]$name) {
    for ($i = 0; $i -lt 48; $i++) {
        $xml = Get-UiXml
        $node = $xml.SelectNodes('//node[@content-desc]') | Where-Object {
            $d = $_.'content-desc'
            ($d -eq $name -or $d -like "$name，*" -or $d -like "$name (*") -and
            ($_.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]' -and
                ([int]$Matches[2] -ge 390) -and ([int]$Matches[4] -le 1410) -and
                (([int]$Matches[4] - [int]$Matches[2]) -ge 160))
        } | Select-Object -First 1
        if ($null -ne $node) { Tap-Node $node; Start-Sleep -Milliseconds 900; return }
        Adb shell input swipe 540 1320 540 430 350
        Start-Sleep -Milliseconds 450
    }
    $xml = Get-UiXml
    $names = @($xml.SelectNodes('//node[@content-desc]') | ForEach-Object { $_.'content-desc' } | Where-Object { $_ } | Select-Object -First 12)
    $texts = @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ } | Select-Object -First 16)
    throw "station not found on radio wall: $name  visible=[$($names -join ' | ')] texts=[$($texts -join ' | ')]"
}
function Back-To-Wall {
    Reset-ToRadioWall
}
function Open-LivePlayer([string]$name) {
    Open-Station $name
    $sheet = Wait-Pattern "收听直播" 8
    if (-not ($sheet | Where-Object { $_ -eq "收听直播" })) {
        # 面板内容较长时底部的「收听直播」可能需滚到底部
        for ($i = 0; $i -lt 5; $i++) { Adb shell input swipe 540 1550 540 700 300; Start-Sleep -Milliseconds 300 }
        $sheet = Wait-Pattern "收听直播" 5
    }
    Tap-Text "收听直播"
    $desc = Wait-Desc "收起播放器" 10
    if (-not ($desc | Where-Object { $_ -like "*收起播放器*" })) { throw "live player did not open for $name" }
    Start-Sleep -Milliseconds 800
}

try {
    Clean-App
    $t = Open-RadioWall
    $t = Wait-Pattern "*个台 · 直播*" 10
    Expect "radio-wall-loaded" @("*个台 · 直播*") $t

    # 1) ICY 流内元数据（无台方 now_playing API）：NPO 3FM
    Open-LivePlayer "NPO 3FM"
    $t = Wait-Pattern "*正在播放*" 20
    $t = Wait-Pattern "*ICY 流内元数据*" 20
    Expect "icy-npo3fm-shows-now-playing" @("正在播放", "*ICY 流内元数据*") $t
    $descs = Wait-Desc "正在播放 *" 5
    $icyDesc = @($descs | Where-Object { $_ -like "正在播放 *" } | Select-Object -First 1)
    if ($icyDesc.Count -gt 0 -and $icyDesc[0] -notlike "正在播放 NPO 3FM -*") {
        $script:pass++; Write-Host "PASS  icy-npo3fm-strips-station-prefix"
    } else {
        $script:fail++; Write-Host "FAIL  icy-npo3fm-strips-station-prefix  [$($icyDesc -join ' | ')]"
    }
    Capture "radio-now-icy.png"
    Tap-Desc "收起播放器"
    Start-Sleep -Milliseconds 900

    # 2) SomaFM channels.json：Groove Salad
    Back-To-Wall
    Open-LivePlayer "SomaFM Groove Salad"
    $t = Wait-Pattern "*· SomaFM*" 25
    Expect "somafm-groovesalad-now-playing" @("正在播放", "*· SomaFM*") $t
    Start-Sleep -Milliseconds 2200
    Capture "radio-now-somafm.png"
    Tap-Desc "收起播放器"
    Start-Sleep -Milliseconds 900

    # 3) Radio Paradise now_playing：Main Mix
    Back-To-Wall
    Open-LivePlayer "Radio Paradise Main Mix"
    $t = Wait-Pattern "*· Radio Paradise*" 25
    Expect "radioparadise-now-playing" @("正在播放", "*· Radio Paradise*") $t
    Start-Sleep -Milliseconds 2500
    Capture "radio-now-radioparadise.png"
    Tap-Desc "收起播放器"
    Start-Sleep -Milliseconds 900

    # 4) Sveriges Radio playlists/rightnow：P2（纯音乐台，song 字段通常非空；边界时等下一轮 30s 轮询）
    Back-To-Wall
    Open-LivePlayer "Sveriges Radio P2"
    $t = Wait-Pattern "*· Sveriges Radio*" 45
    Expect "sr-p2-now-playing" @("正在播放", "*· Sveriges Radio*") $t
    Start-Sleep -Milliseconds 1500
    Capture "radio-now-sr-p2.png"

    # 5) 收起播放器 → 电台墙底栏显示正在播放 → 打开当前直播台面板，面板内也显示当前曲目
    Tap-Desc "收起播放器"
    Start-Sleep -Milliseconds 900
    $dockNow = Wait-Pattern "*正在播放 · *" 10
    Expect "dock-shows-now-playing" @("*正在播放 · *") $dockNow
    Capture "radio-now-dock.png"
    Open-Station "Sveriges Radio P2"
    $sheetNow = Wait-Pattern "*· Sveriges Radio*" 10
    Expect "station-sheet-shows-now-playing" @("正在播放", "*· Sveriges Radio*") $sheetNow
    Capture "radio-now-sheet.png"
} finally {
    Clean-App
}

Write-Host ""
Write-Host "radio-now-playing summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }
