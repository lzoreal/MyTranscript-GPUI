param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [string]$OutDir = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "out\mobile\perf")
)

# 可重复的 gfxinfo 性能基线：分别测封面墙滚动、设置滚动、搜索开关、底栏展开，
# 输出帧数 / janky / 分位耗时 / 输入延迟与 UI 线程阻塞计数。
$ErrorActionPreference = "Stop"
$AdbBin = $Adb
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }
if (-not (Test-Path -LiteralPath $OutDir)) { New-Item -ItemType Directory -Path $OutDir | Out-Null }
$report = Join-Path $OutDir "gfxinfo-report.txt"

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function Read-Stats {
    $o = & $AdbBin -s $Serial shell dumpsys gfxinfo $Package
    $map = [ordered]@{}
    foreach ($line in $o) {
        $s = $line.Trim()
        if ($s -match '^Total frames rendered:\s*(\d+)') { $map['frames'] = $Matches[1] }
        elseif ($s -match '^Janky frames:\s*(\d+)\s*\(([\d.]+)%\)') { $map['janky'] = $Matches[1]; $map['janky_pct'] = $Matches[2] }
        elseif ($s -match '^(50th|90th|95th|99th) percentile:\s*(\d+)ms') { $map["p$($Matches[1].Replace('th',''))"] = $Matches[2] }
        elseif ($s -match '^Number Missed Vsync:\s*(\d+)') { $map['missed_vsync'] = $Matches[1] }
        elseif ($s -match '^Number High input latency:\s*(\d+)') { $map['high_input_latency'] = $Matches[1] }
        elseif ($s -match '^Number Slow UI thread:\s*(\d+)') { $map['slow_ui_thread'] = $Matches[1] }
        elseif ($s -match '^Number Slow issue draw commands:\s*(\d+)') { $map['slow_draw'] = $Matches[1] }
    }
    return $map
}
function Measure-Scenario([string]$label, [scriptblock]$actions) {
    Adb shell dumpsys gfxinfo $Package reset
    & $actions
    Start-Sleep -Milliseconds 700
    $s = Read-Stats
    $line = "{0,-20} frames={1} janky={2}({3}%) p50={4}ms p90={5}ms p95={6}ms p99={7}ms inputLatency={8} slowUi={9} missedVsync={10} slowDraw={11}" -f `
        $label, $s['frames'], $s['janky'], $s['janky_pct'], $s['p50'], $s['p90'], $s['p95'], $s['p99'], `
        $s['high_input_latency'], $s['slow_ui_thread'], $s['missed_vsync'], $s['slow_draw']
    Write-Host $line
    Add-Content -LiteralPath $report -Value $line -Encoding UTF8
}

Set-Content -LiteralPath $report -Value "MyTranscript Android gfxinfo baseline $(Get-Date -Format 'yyyy-MM-dd HH:mm:ss') (MuMu 1080x1920)" -Encoding UTF8
Adb shell am force-stop $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Adb shell am start -n "$Package/.MainActivity"
Start-Sleep -Seconds 7

Measure-Scenario "wall-scroll" {
    Adb shell input swipe 540 1400 540 500 300; Start-Sleep -Milliseconds 350
    Adb shell input swipe 540 1400 540 500 300; Start-Sleep -Milliseconds 350
    Adb shell input swipe 540 1400 540 500 300
}

Adb shell input swipe 540 500 540 1400 250; Start-Sleep -Milliseconds 300
Measure-Scenario "search-open-close" {
    Adb shell input tap 977 1751; Start-Sleep -Milliseconds 700
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 500
}

Measure-Scenario "dock-expand" {
    Adb shell input tap 117 1751; Start-Sleep -Milliseconds 800
    Adb shell input tap 216 1805; Start-Sleep -Milliseconds 500
}

Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Adb shell input tap 981 159; Start-Sleep -Milliseconds 700
Measure-Scenario "settings-scroll" {
    Adb shell input swipe 540 1400 540 500 300; Start-Sleep -Milliseconds 350
    Adb shell input swipe 540 1400 540 500 300; Start-Sleep -Milliseconds 350
    Adb shell input swipe 540 1400 540 500 300
}
Adb shell input keyevent 4; Start-Sleep -Milliseconds 400

Write-Host "report: $report"