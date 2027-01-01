param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 下载页「只在 Wi-Fi 下下载」验收（对齐原型 dlwifi 默认开）：
#   默认拦截非 Wi-Fi（规则由 DownloadNetworkRulesTest 覆盖）；界面开关落盘 false/重启保留/再开回 true。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-download-wifi-ui.xml"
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
    Adb shell uiautomator dump /sdcard/download-wifi-ui.xml
    & $AdbBin -s $Serial pull /sdcard/download-wifi-ui.xml $ui | Out-Null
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
function Get-PrefsXml {
    return ((& $AdbBin -s $Serial shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml") -join "`n")
}
function Open-Downloads {
    Start-App
    $t = Wait-Pattern "播客" 10
    Adb shell input tap 834 159; Start-Sleep -Milliseconds 700
    $t = Wait-Pattern "下载" 8
    Tap-Text "下载"
    return (Wait-Pattern "下载当前单集" 8)
}

try {
    Clean-App
    $t = Open-Downloads
    Expect "downloads-opened-with-wifi-toggle" @("下载", "下载当前单集", "只在 Wi-Fi 下下载", "*移动网络下拒绝发起新下载*") $t

    $xml = Get-PrefsXml
    if ($xml -notmatch 'name="wifi_only_download"\s+value="false"') { $script:pass++; Write-Host "PASS  wifi-only-default-on" }
    else { $script:fail++; Write-Host "FAIL  wifi-only-default-on" }

    Tap-Text "只在 Wi-Fi 下下载"; Start-Sleep -Milliseconds 600
    $xml = Get-PrefsXml
    if ($xml -match 'name="wifi_only_download"\s+value="false"') { $script:pass++; Write-Host "PASS  wifi-only-toggle-off-persisted" }
    else { $script:fail++; Write-Host "FAIL  wifi-only-toggle-off-persisted" }

    $t = Open-Downloads
    $xml = Get-PrefsXml
    if (($xml -match 'name="wifi_only_download"\s+value="false"') -and ($t -contains "只在 Wi-Fi 下下载")) { $script:pass++; Write-Host "PASS  wifi-only-off-survives-restart" }
    else { $script:fail++; Write-Host "FAIL  wifi-only-off-survives-restart" }

    Tap-Text "只在 Wi-Fi 下下载"; Start-Sleep -Milliseconds 600
    $xml = Get-PrefsXml
    if ($xml -match 'name="wifi_only_download"\s+value="true"') { $script:pass++; Write-Host "PASS  wifi-only-toggle-on-persisted" }
    else { $script:fail++; Write-Host "FAIL  wifi-only-toggle-on-persisted" }
} finally {
    Clean-App
}

Write-Host ""
Write-Host "download-wifi summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }