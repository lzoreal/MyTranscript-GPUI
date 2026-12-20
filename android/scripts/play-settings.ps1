param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 设置 → 播放：无缝接续（跳过片尾）开关对齐原型 gapless，并验证真实落盘/恢复/关闭。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-play-settings-ui.xml"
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
    Adb shell uiautomator dump /sdcard/play-settings-ui.xml
    & $AdbBin -s $Serial pull /sdcard/play-settings-ui.xml $ui | Out-Null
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
function Get-PrefsXml {
    return ((& $AdbBin -s $Serial shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml") -join "`n")
}
function Open-PlaySheet {
    Start-App
    Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
    Adb shell input tap 981 159; Start-Sleep -Milliseconds 700
    Tap-Text "播放"; Start-Sleep -Milliseconds 700
    return (Wait-Pattern "自动连播下一集" 8)
}

try {
    Clean-App
    $t = Open-PlaySheet
    Expect "play-sheet-opened" @("播放", "自动连播下一集", "无缝接续（跳过片尾）", "跳过片头", "默认倍速") $t

    $xml = Get-PrefsXml
    if ($xml -notmatch 'name="gapless"\s+value="true"') { $script:pass++; Write-Host "PASS  gapless-default-off" }
    else { $script:fail++; Write-Host "FAIL  gapless-default-off" }

    Tap-Text "无缝接续（跳过片尾）"; Start-Sleep -Milliseconds 600
    $xml = Get-PrefsXml
    if ($xml -match 'name="gapless"\s+value="true"') { $script:pass++; Write-Host "PASS  gapless-toggle-on-persisted" }
    else { $script:fail++; Write-Host "FAIL  gapless-toggle-on-persisted" }

    # 重启恢复：首选偏好仍为 true，且设置播放面板仍可进入
    $t = Open-PlaySheet
    $xml = Get-PrefsXml
    if (($xml -match 'name="gapless"\s+value="true"') -and ($t -contains "无缝接续（跳过片尾）")) { $script:pass++; Write-Host "PASS  gapless-survives-restart" }
    else { $script:fail++; Write-Host "FAIL  gapless-survives-restart" }

    Tap-Text "无缝接续（跳过片尾）"; Start-Sleep -Milliseconds 600
    $xml = Get-PrefsXml
    if ($xml -match 'name="gapless"\s+value="false"') { $script:pass++; Write-Host "PASS  gapless-toggle-off-persisted" }
    else { $script:fail++; Write-Host "FAIL  gapless-toggle-off-persisted" }
} finally {
    Clean-App
}

Write-Host ""
Write-Host "play-settings summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }