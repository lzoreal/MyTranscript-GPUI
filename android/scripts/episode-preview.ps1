param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 单集页文字稿预览对齐原型 episodeScreen：章节下方显示「文字稿 + 读全文」与前三句真实稿，
# 点「读全文」进入阅读页。使用内置 SmartLess 真实稿，离线可复现。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-episode-preview-ui.xml"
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
    Adb shell uiautomator dump /sdcard/episode-preview-ui.xml
    & $AdbBin -s $Serial pull /sdcard/episode-preview-ui.xml $ui | Out-Null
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
    Adb shell input tap 915 1110; Start-Sleep -Milliseconds 1200
    $t = Wait-Pattern "最新一集" 10
    Expect "show-opened" @("SmartLess", "最新一集") $t

    # 第一张单集卡片（SmartLess 最新一集）
    Adb shell input tap 350 1182
    $t = Wait-Pattern "读全文" 10
    Expect "episode-page-opened" @("单集", "文字稿") $t
    Expect "episode-transcript-preview" @("文字稿", "读全文", "Are you prepared to have your mind expanded*") $t

    Tap-Text "读全文"; Start-Sleep -Milliseconds 1200
    $t = Wait-Pattern "本地真实文字稿" 10
    Expect "reader-opened-from-preview" @("文字稿", "SmartLess · 本地真实文字稿", "Are you prepared to have your mind expanded*") $t

    Adb shell input keyevent 4; Start-Sleep -Milliseconds 500
    $t = Wait-Pattern "读全文" 6
    Expect "back-to-episode-keeps-preview" @("文字稿", "读全文") $t
} finally {
    Clean-App
}

Write-Host ""
Write-Host "episode-preview summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }