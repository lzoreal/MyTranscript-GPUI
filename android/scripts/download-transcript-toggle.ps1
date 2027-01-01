param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 下载页「连文字稿一起存」验收（对齐原型 dlsub 默认开）：
#   界面开关 + 说明可见、默认开启、关闭落盘 download_transcript=false、重启保留、再开回 true。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-download-sub-ui.xml"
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
    Adb shell uiautomator dump /sdcard/download-sub-ui.xml
    & $AdbBin -s $Serial pull /sdcard/download-sub-ui.xml $ui | Out-Null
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
    Expect "downloads-opened-with-transcript-toggle" @("下载", "下载当前单集", "连文字稿一起存", "*下载完成后把在线文字稿一并缓存*") $t

    $xml = Get-PrefsXml
    if ($xml -notmatch 'name="download_transcript"\s+value="false"') { $script:pass++; Write-Host "PASS  download-transcript-default-on" }
    else { $script:fail++; Write-Host "FAIL  download-transcript-default-on" }

    Tap-Text "连文字稿一起存"; Start-Sleep -Milliseconds 600
    $xml = Get-PrefsXml
    if ($xml -match 'name="download_transcript"\s+value="false"') { $script:pass++; Write-Host "PASS  download-transcript-toggle-off-persisted" }
    else { $script:fail++; Write-Host "FAIL  download-transcript-toggle-off-persisted" }

    $t = Open-Downloads
    $xml = Get-PrefsXml
    if (($xml -match 'name="download_transcript"\s+value="false"') -and ($t -contains "连文字稿一起存")) { $script:pass++; Write-Host "PASS  download-transcript-off-survives-restart" }
    else { $script:fail++; Write-Host "FAIL  download-transcript-off-survives-restart" }

    Tap-Text "连文字稿一起存"; Start-Sleep -Milliseconds 600
    $xml = Get-PrefsXml
    if ($xml -match 'name="download_transcript"\s+value="true"') { $script:pass++; Write-Host "PASS  download-transcript-toggle-on-persisted" }
    else { $script:fail++; Write-Host "FAIL  download-transcript-toggle-on-persisted" }
} finally {
    Clean-App
}

Write-Host ""
Write-Host "download-transcript-toggle summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }