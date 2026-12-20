param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 播放菜单「查看节目」验收（对齐原型 pcmore）：播放中长按底栏胶囊 → 点「查看节目」→ 进入当前节目详情页。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-player-show-jump-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Clean-App {
    Adb shell pm clear $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/player-show-jump-ui.xml
    & $AdbBin -s $Serial pull /sdcard/player-show-jump-ui.xml $ui | Out-Null
    return [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Wait-Pattern([string]$pattern, [int]$seconds = 10) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    return (Dump-Text)
}
function Expect([string]$name, [string[]]$texts, [string[]]$all) {
    $missing = @($texts | Where-Object { $p = $_; -not ($all | Where-Object { $_ -like $p }) })
    if ($missing.Count -eq 0) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  missing=[$($missing -join ', ')]" }
}
function Capture([string]$name) {
    $remote = "/sdcard/myt-player-show-jump.png"
    $local = Join-Path $outDir $name
    Adb shell screencap -p $remote
    & $AdbBin -s $Serial pull $remote $local | Out-Null
}

function Tap-Text([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "text not found: $label" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}

try {
    Clean-App
    Start-App
    $t = Wait-Pattern "播客" 10
    Expect "home-ready" @("播客") $t
    Adb shell input tap 915 1110; Start-Sleep -Milliseconds 1200
    $t = Wait-Pattern "最新一集" 10
    Expect "show-opened" @("SmartLess", "最新一集") $t
    Adb shell input tap 350 1182; Start-Sleep -Milliseconds 1500
    $t = Wait-Pattern "播放" 8
    Expect "episode-opened" @("单集", "播放", "读文字稿") $t
    Tap-Text "播放"; Start-Sleep -Milliseconds 1500
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 800
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 1000
    $t = Wait-Pattern "继续收听" 8
    Expect "home-playing-again" @("播客", "继续收听") $t
    Adb shell input swipe 540 1751 540 1751 900
    $t = Wait-Pattern "查看节目" 8
    Expect "player-menu-has-view-show" @("正在播放", "查看节目", "SmartLess", "单集详情") $t
    Start-Sleep -Milliseconds 500
    Capture "player-menu-view-show.png"
    Tap-Text "查看节目"
    Start-Sleep -Milliseconds 1500
    $t = Wait-Pattern "已下载" 8
    Expect "jump-to-show-detail" @("SmartLess", "最新一集", "已下载", "暂停") $t
    Start-Sleep -Milliseconds 600
    Capture "player-show-jump.png"
} finally {
    Clean-App
}

Write-Host ""
Write-Host "player-show-jump summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }