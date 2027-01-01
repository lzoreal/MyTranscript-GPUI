param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 收听日志验收：空态 -> 注入本机收听日志 -> 我的月卡 -> 历史页 -> 统计页（本月/7 天柱/点柱/月榜）-> 落盘保留。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-listen-ui.xml"
$prefsTmp = Join-Path $env:TEMP "myt-listen-prefs.xml"
$outDir = Join-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function Start-App {
    Adb shell am force-stop $Package
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/listen-ui.xml
    & $AdbBin -s $Serial pull /sdcard/listen-ui.xml $ui | Out-Null
    return [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Expect([string]$name, [string[]]$texts, [string[]]$all, [string[]]$absent = @()) {
    $missing = @($texts | Where-Object { $p = $_; -not ($all | Where-Object { $_ -like $p }) })
    $unexpected = @($absent | Where-Object { $p = $_; $all | Where-Object { $_ -like $p } })
    if ($missing.Count -eq 0 -and $unexpected.Count -eq 0) {
        $script:pass++
        Write-Host "PASS  $name"
    } else {
        $script:fail++
        Write-Host "FAIL  $name  missing=[$($missing -join ', ')] unexpected=[$($unexpected -join ', ')]"
    }
}
function Expect-True([string]$name, [bool]$ok, [string]$detail = "") {
    if ($ok) {
        $script:pass++
        Write-Host "PASS  $name"
    } else {
        $script:fail++
        Write-Host "FAIL  $name  $detail"
    }
}
function Find-Node([string]$label) {
    $xml = Get-UiXml
    return $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -First 1
}
function Tap-Node([System.Xml.XmlNode]$node) {
    if ($null -eq $node) { throw "node not found" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) {
    Tap-Node (Find-Node $label)
}
function Shot([string]$name) {
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir $name)
}

# 1. 清数据，空态：我的没有月卡但有历史入口；历史页显示空态
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Start-App
Adb shell input tap 834 159
Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "me-empty-no-month-card" @("订阅节目","历史","统计","下载") $t @("本月收听")
Adb shell input keyevent 4
Start-Sleep -Milliseconds 500
Adb shell input tap 834 159
Start-Sleep -Milliseconds 700
Tap-Text "历史"
Start-Sleep -Milliseconds 800
Expect "history-empty" @("收听历史","还没有收听历史*") (Dump-Text)

# 2. 注入本机收听日志（今天 45s + 昨天 180s；最近收听 hwmym 首集听到 0:45）
Adb shell am force-stop $Package
& $AdbBin -s $Serial exec-out run-as $Package cat shared_prefs/myt_cover_prefs.xml > $prefsTmp
$today = (& $AdbBin -s $Serial shell date +%Y-%m-%d).Trim()
$todayDate = [datetime]::ParseExact($today, "yyyy-MM-dd", $null)
$yday = $todayDate.AddDays(-1).ToString("yyyy-MM-dd")
$epId = "hwmym:9268d9d4-a541-11f0-8e9d-f74e745694ad"
$nowMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
$prevMonthDate = ([datetime]::ParseExact(($todayDate.ToString("yyyy-MM") + "-01"), "yyyy-MM-dd", $null)).AddMonths(-1)
$prevMonth = $prevMonthDate.ToString("yyyy-MM")
$prevDay = $prevMonth + "-05"
$prevMonthLabel = "$($prevMonthDate.Month) 月"
$curMonthLabel = "$($todayDate.Month) 月"
$logJson = '{"days":{"' + $today + '":{"total":45000,"shows":{"hwmym":45000},"epms":{"' + $epId + '":45000}},"' + $yday + '":{"total":180000,"shows":{"hwmym":180000},"epms":{"' + $epId + '":180000}},"' + $prevDay + '":{"total":180000,"shows":{"hwmym":180000,"smartless":60000},"eps":["smartless:e1","smartless:e2"],"epms":{"smartless:e1":120000,"smartless:e2":60000}}},"last":{' + '"' + $epId + '":{"title":"How We Met Under the Table | S4E6 \"Happily Ever After\"","showId":"hwmym","showName":"How We Made Your Mother","pos":45000,"dur":3030491,"at":' + $nowMs + '}},"finished":{},"read":{}}'
$progressJson = '{"' + $epId + '":45000}'
$xml = Get-Content -Raw -Encoding UTF8 -LiteralPath $prefsTmp
$xml = $xml -replace '</map>', ('    <string name="listen_log">' + [System.Security.SecurityElement]::Escape($logJson) + "</string>`n    <string name=`"progress`">" + [System.Security.SecurityElement]::Escape($progressJson) + "</string>`n</map>")
Set-Content -LiteralPath $prefsTmp -Value $xml -Encoding UTF8 -NoNewline
& $AdbBin -s $Serial push $prefsTmp /data/local/tmp/myt-listen-prefs.xml | Out-Null
Adb shell "run-as $Package cp /data/local/tmp/myt-listen-prefs.xml shared_prefs/myt_cover_prefs.xml"
Start-App

# 3. 我的：月卡出现（0 小时 4 分，听完 0 / 连续 2 / 读过 0），历史徽标 1
Adb shell input tap 834 159
Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "me-month-card" @("本月收听","小时","4","分","听完的集","连续天数","读过文字稿","2","历史") $t
Shot "me-month-card.png"

# 4. 历史页：显示标题 / 节目 · 听到 0:45
Tap-Text "历史"
Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "history-row" @("收听历史","How We Met Under the Table*","How We Made Your Mother · 听到 0:45") $t
Shot "history-screen.png"

# 5. 历史点行 -> 单集页含该集
Tap-Text "How We Met Under the Table | S4E6 `"Happily Ever After`""
Start-Sleep -Milliseconds 1000
$t = Dump-Text
Expect "history-open-episode" @("How We Made Your Mother*","How We Met Under the Table*","继续播放","读文字稿") $t
Adb shell input keyevent 4
Start-Sleep -Milliseconds 500

# 6. 统计页：本月 4 分钟 / 最近 7 天 / 月榜及点柱当天合计
Adb shell input keyevent 4
Start-Sleep -Milliseconds 500
Adb shell input tap 834 159
Start-Sleep -Milliseconds 900
Tap-Text "统计"
Start-Sleep -Milliseconds 1000
$t = Dump-Text
Expect "stats-month" @("收听统计","本月时长","4","分钟","最近 7 天","点柱子看当天合计","本月听最多的节目","How We Made Your Mother") $t
$dowLabels = @("日","一","二","三","四","五","六")
$todayLabel = $dowLabels[[int]$todayDate.DayOfWeek]
Tap-Text $todayLabel
Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "stats-day-today" @("$($todayDate.Day) 日 · 1 分钟", "$($todayDate.Day) 日明细", "How We Met Under the Table*", "1 分钟", "收起") $t
Shot "stats-month-week.png"
Tap-Text "收起"
Start-Sleep -Milliseconds 500
Expect "stats-day-collapsed" @("点柱子看当天合计") (Dump-Text) @("* 日明细")
Tap-Text "一"
Start-Sleep -Milliseconds 500
# 周一不一定是昨天，按日期动态判断空/有数据
if ($todayDate.DayOfWeek -eq [DayOfWeek]::Tuesday) {
    Expect "stats-day-yesterday" @("$($todayDate.AddDays(-1).Day) 日 · 3 分钟") (Dump-Text)
} else {
    Expect "stats-day-empty" @("* 日 · 没有收听") (Dump-Text)
}

# 6b. 年度回顾：12 个月横滑卡 + 当月与上月真实汇总
Adb shell input swipe 540 1550 540 500 300
Start-Sleep -Milliseconds 500
Adb shell input swipe 540 1550 540 500 300
Start-Sleep -Milliseconds 600
$t = Dump-Text
Expect "stats-year-head" @("年度回顾","$($todayDate.Year) ›","1 月") $t
Shot "stats-year.png"
# 横滑到当年末尾，看到 11 月（注入 2 集）与 12 月（当月）
1..5 | ForEach-Object { Adb shell input swipe 950 1250 150 1250 250; Start-Sleep -Milliseconds 350 }
Start-Sleep -Milliseconds 500
$t2 = Dump-Text
Expect-True "stats-year-scrolled" (($t -join '|') -ne ($t2 -join '|')) "after horizontal scroll texts unchanged"
Expect "stats-year-prev" @("$prevMonthLabel","$curMonthLabel","*听了 2 集*","*平均每天 1 分钟*") $t2
Expect "stats-year-current" @("*听了 1 集*") $t2
Shot "stats-year-scrolled.png"

# 7. 重启后仍保留月卡与历史（落盘）
Start-App
Adb shell input tap 834 159
Start-Sleep -Milliseconds 900
Expect "listen-log-persisted" @("本月收听","历史") (Dump-Text)
Adb shell am force-stop $Package

Write-Host ""
Write-Host "SUMMARY listen-stats  pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }