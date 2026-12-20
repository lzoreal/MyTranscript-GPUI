param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 节目详情筛选与搜索入口验收（对齐原型 cover-tint-2026 showScreen）：
#   1) 筛选芯片含 最新 / 最早 / 未听 / 已听完 / 已下载 与搜索按钮；
#   2) 「已下载」在无下载时给出空态，不显示其他单集；
#   3) 预置一条本机已下载记录并重启后，「已下载」只显示该单集；
#   4) 搜索按钮打开全局搜索页。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-show-filters-ui.xml"
$epId = "smartless:5ed092a1-9148-4653-9112-288ddb9007da"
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
    Adb shell uiautomator dump /sdcard/show-filters-ui.xml
    & $AdbBin -s $Serial pull /sdcard/show-filters-ui.xml $ui | Out-Null
    return [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Dump-Raw {
    $xml = Get-UiXml
    return $xml.OuterXml
}
function Wait-Pattern([string]$pattern, [int]$seconds = 10) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        Start-Sleep -Milliseconds 600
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
function Tap-Desc([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node') | Where-Object { $_.'content-desc' -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "desc not found: $label" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Open-SmartLess {
    Start-App
    $t = Wait-Pattern "播客" 10
    Adb shell input tap 915 1110
    $t = Wait-Pattern "最新一集" 10
    return $t
}

try {
    Clean-App
    $t = Open-SmartLess
    Expect "show-opened" @("SmartLess", "最新一集", '"RE-RELEASE: Bill Hader"') $t
    Expect "show-filter-chips" @("最新", "最早", "未听", "已听完", "已下载") $t
    $raw = Dump-Raw
    if ($raw.Contains('content-desc="搜索节目与单集"')) { $script:pass++; Write-Host "PASS  show-search-entry" }
    else { $script:fail++; Write-Host "FAIL  show-search-entry" }

    # 无下载时「已下载」显示专属空态，且不显示最新一集卡片
    Tap-Text "已下载"; Start-Sleep -Milliseconds 800
    $t = Dump-Text
    Expect "offline-empty-state" @("还没有下载这一集的音频。") $t
    if (@($t | Where-Object { $_ -like "*RE-RELEASE: Bill Hader*" }).Count -eq 0) { $script:pass++; Write-Host "PASS  offline-filter-hides-undownloaded" }
    else { $script:fail++; Write-Host "FAIL  offline-filter-hides-undownloaded" }

    # 预置一条本机已下载记录（1 字节音频 + 侧车 id），重启后「已下载」只显示这一集
    Adb shell "run-as $Package mkdir -p files/downloads"
    Adb shell "run-as $Package sh -c 'printf x > files/downloads/seed.audio; printf $epId > files/downloads/seed.audio.id'"
    $t = Open-SmartLess
    Tap-Text "已下载"; Start-Sleep -Milliseconds 800
    $t = Dump-Text
    Expect "offline-filter-shows-downloaded" @('"RE-RELEASE: Bill Hader"') $t

    # 搜索按钮打开全局搜索页
    Tap-Desc "搜索节目与单集"; Start-Sleep -Milliseconds 900
    $t = Wait-Pattern "全部" 8
    Expect "show-search-opens-overlay" @("取消", "全部", "节目", "单集", "文字稿", "文字稿库") $t
    $raw = Dump-Raw
    if ($raw.Contains('content-desc="关闭搜索"')) { $script:pass++; Write-Host "PASS  show-search-close-entry" }
    else { $script:fail++; Write-Host "FAIL  show-search-close-entry" }
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 400
} finally {
    Clean-App
}

Write-Host ""
Write-Host "show-filters summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }