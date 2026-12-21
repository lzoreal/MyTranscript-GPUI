param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [string]$OutDir = "D:\gpui-probe\out\mobile"
)

# 电台真实节目单验收：
#   1) SWR3 官方导播页 → 电台详情「今天节目单」出现真实节目、状态与剩余分钟；
#   2) 节目单按天落到 cache/radio-schedule-cache/swr3.json；
#   3) 直播播放页显示「正在播出 · 节目名 / 还有 N 分钟 / 接下来」；
#   4) 未适配的普通电台明确提示没有公开节目单，不伪造时间。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-radio-schedule-ui.xml"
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
    for ($i = 0; $i -lt 6; $i++) {
        if (Test-Path -LiteralPath $ui) { Remove-Item -LiteralPath $ui -Force -ErrorAction SilentlyContinue }
        Adb shell "rm -f /sdcard/radio-schedule-ui.xml; uiautomator dump /sdcard/radio-schedule-ui.xml >/dev/null 2>&1"
        & $AdbBin -s $Serial pull /sdcard/radio-schedule-ui.xml $ui 2>$null | Out-Null
        if (Test-Path -LiteralPath $ui) {
            try {
                $xml = [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
                if ($null -ne $xml.SelectSingleNode('/hierarchy')) { return $xml }
            } catch { }
        }
        Start-Sleep -Milliseconds 500
    }
    throw "uiautomator dump failed"
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Wait-Pattern([string]$pattern, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        try {
            $t = Dump-Text
            if ($t | Where-Object { $_ -like $pattern }) { return $t }
        } catch { }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    try { return (Dump-Text) } catch { return @() }
}
function Expect([string]$name, [string[]]$texts, [string[]]$all) {
    $missing = @($texts | Where-Object { $p = $_; -not ($all | Where-Object { $_ -like $p }) })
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
function Run-As([string]$cmd) {
    return ((& $AdbBin -s $Serial shell "run-as $Package sh -c '$cmd'") -join "`n")
}
function Capture([string]$name) {
    Adb shell screencap -p /sdcard/radio-schedule.png
    & $AdbBin -s $Serial pull /sdcard/radio-schedule.png (Join-Path $OutDir $name) 2>$null | Out-Null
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
function Open-Station([string]$name) {
    for ($i = 0; $i -lt 9; $i++) {
        $xml = Get-UiXml
        $node = $xml.SelectNodes('//node[@content-desc]') | Where-Object {
            $d = $_.'content-desc'
            $d -eq $name -or $d -like "$name，*"
        } | Select-Object -First 1
        if ($null -ne $node) { Tap-Node $node; Start-Sleep -Milliseconds 900; return }
        Adb shell input swipe 540 1350 540 650 500
        Start-Sleep -Milliseconds 800
    }
    throw "station not found on radio wall: $name"
}

try {
    Clean-App
    $t = Open-RadioWall
    $t = Wait-Pattern "*个台 · 直播*" 10
    Expect "radio-wall-loaded" @("*个台 · 直播*") $t

    # 1) 真实节目单：SWR3 官方导播页
    Open-Station "SWR3"
    $t = Wait-Pattern "*官方节目单*" 25
    if (-not ($t | Where-Object { $_ -like "*官方节目单*" })) {
        # 首次网络慢时给一次点击重试/刷新机会；仍失败则输出当前文案供排查。
        $t = Wait-Pattern "*SWR3*" 5
    }
    Expect "swr3-schedule-header" @("SWR3", "今天节目单", "*SWR3 官方节目单 · 德国时间*") $t
    Expect "swr3-schedule-real-rows" @("*正在播出*", "*还有*", "POPNACHT", "Die Morningshow") $t
    Expect "swr3-schedule-row-statuses" @("*– *", "NOW", "Sabrina Kemmer", "Nicola Müntefering") $t
    Capture "radio-schedule-swr3.png"
    # 向下滚到面板底部核对来源说明，再回到顶部继续点「收听直播」。
    for ($i = 0; $i -lt 4; $i++) { Adb shell input swipe 540 1550 540 650 350; Start-Sleep -Milliseconds 350 }
    $tail = Wait-Pattern "*官方页面*" 4
    Expect "swr3-schedule-source-footer" @("*官方页面*", "*德国时间*", "*直播可能临时调整*") $tail
    for ($i = 0; $i -lt 4; $i++) { Adb shell input swipe 540 750 540 1650 350; Start-Sleep -Milliseconds 350 }

    $cache = Run-As "ls cache/radio-schedule-cache"
    if ($cache -match "swr3\.json") { $script:pass++; Write-Host "PASS  swr3-schedule-cache-written" }
    else { $script:fail++; Write-Host "FAIL  swr3-schedule-cache-written  [$cache]" }

    # 2) 直播播放页显示当前/下一档
    Tap-Text "收听直播"
    Start-Sleep -Seconds 2
    $live = Wait-Pattern "*正在播出 · *" 10
    Expect "live-player-real-program" @("*正在播出 · *", "*还有*", "*接下来*") $live
    Capture "radio-schedule-live.png"
    Tap-Desc "收起播放器"
    Start-Sleep -Milliseconds 900

    # 3) 未适配的普通电台：不编造节目单，明确说明没有公开数据源
    $xml = Get-UiXml
    $candidate = $xml.SelectNodes('//node[@content-desc]') | Where-Object {
        $d = $_.'content-desc'
        $d -and ($d -notmatch '^(SWR3|Deutschlandfunk|NPO Radio 1|SomaFM Specials)($|，)') -and
        ($d -notmatch '^(展开|收起|播放|暂停|下一集|设置|我的|书签|搜索|返回|收藏|分享)') -and
        ($_.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]' -and ([int]$Matches[2] -gt 400) -and ([int]$Matches[2] -lt 1400))
    } | Select-Object -First 1
    if ($null -eq $candidate) { throw "no unsupported station tile visible" }
    Tap-Node $candidate
    Start-Sleep -Milliseconds 900
    $t = Wait-Pattern "*没有已适配的公开节目单*" 8
    Expect "unsupported-station-honest-empty" @("今天节目单", "*没有已适配的公开节目单*", "*NPO Radio 1*", "*SWR3*", "*不编造节目时间*") $t
    Capture "radio-schedule-unsupported.png"
} finally {
    Clean-App
}

Write-Host ""
Write-Host "radio-schedule summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }