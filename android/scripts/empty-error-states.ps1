param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 空态 / 错误态自动化断言：先清空应用数据保证空态可复现；错误页只在 DEBUG 构建下用
# `--es myt_error <msg>` 注入一次载入失败，再点「重试」验证能恢复封面墙。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$ui = Join-Path $env:TEMP "myt-empty-ui.xml"

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function Start-App {
    Adb shell am force-stop $Package
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/empty-ui.xml
    & $AdbBin -s $Serial pull /sdcard/empty-ui.xml $ui | Out-Null
    return [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Expect([string]$name, [string[]]$texts, [string[]]$all, [string[]]$absent = @()) {
    $missing = @($texts | Where-Object { $p = $_; -not ($all | Where-Object { $_ -like $p }) })
    $unexpected = @($absent | Where-Object { $_ -in $all })
    if ($missing.Count -eq 0 -and $unexpected.Count -eq 0) {
        $script:pass++
        Write-Host "PASS  $name"
    } else {
        $script:fail++
        Write-Host "FAIL  $name  missing=[$($missing -join ', ')] unexpected=[$($unexpected -join ', ')]"
    }
}
function Click-Text([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectSingleNode("//node[@text='$label']")
    if ($null -eq $node) { throw "text not found: $label" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds for $label" }
}

$AdbBin = $Adb
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

# 0. 清空应用数据，保证队列/摘录/下载都处于空态
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Start-App

# 1. 搜索无结果空态（收起态底栏右侧搜索圆钮 → 自动聚焦输入 → 输入不存在的词）
Adb shell input tap 977 1751; Start-Sleep -Milliseconds 700
Adb shell input text "zzzzzz"; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "search-no-results" @("*没有匹配*zzzzzz*") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 500
# 可能第一下只收起输入法，搜索页还在；仍在搜索页时再按一次返回。
if ((Dump-Text) -contains "文字稿库") {
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 500
}

# 2. 我的 → 播放队列空态
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Click-Text "队列"; Start-Sleep -Milliseconds 600
$t = Dump-Text
Expect "queue-empty" @("队列","接下来 0 集","队列是空的*") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 500

# 3. 全部功能 → 摘录与笔记空态
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Adb shell input tap 540 860; Start-Sleep -Milliseconds 600
Click-Text "摘录与笔记"; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "excerpts-empty" @("摘录本 · 0/*","还没有摘录*") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 500

# 4. 全部功能 → 下载管理空态
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Adb shell input tap 540 860; Start-Sleep -Milliseconds 600
Click-Text "下载管理"; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "downloads-empty" @("下载","还没有下载*") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 400

# 5. 错误页 + 重试恢复（DEBUG 构建 intent 注入）
Adb shell am force-stop $Package
Adb shell am start -n "$Package/.MainActivity" --es myt_error "模拟目录读取失败：catalog.json 无法解析" | Out-Null
Start-Sleep -Seconds 3
$t = Dump-Text
Expect "error-screen" @("MyTranscript","数据载入失败：*模拟目录读取失败*","重试") $t
Click-Text "重试"
Start-Sleep -Seconds 7
$t = Dump-Text
Expect "error-retry-recovers" @("播客") $t @("*数据载入失败*", "重试")

Write-Host ""
Write-Host "empty/error summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }