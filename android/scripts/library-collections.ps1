param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 资料库验收：我的「资料」三段入口、收藏页取消收藏、书签引用卡与阅读跳句、笔记引用卡与打开阅读页。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-libcol-ui.xml"
$prefsTmp = Join-Path $env:TEMP "myt-libcol-prefs.xml"
$outDir = Join-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/libcol-ui.xml
    & $AdbBin -s $Serial pull /sdcard/libcol-ui.xml $ui | Out-Null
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
function Find-Node([string]$label) {
    $xml = Get-UiXml
    return $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -Last 1
}
function Tap-Node([System.Xml.XmlNode]$node) {
    if ($null -eq $node) { throw "node not found" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) { Tap-Node (Find-Node $label) }
function Wait-Text([string]$pattern, [int]$seconds = 20) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if ($t -match $pattern) { return $t }
        Start-Sleep -Milliseconds 800
    } while ((Get-Date) -lt $until)
    return (Dump-Text)
}
function Open-Me {
    Adb shell input tap 834 159
    Start-Sleep -Milliseconds 900
}
function Shot([string]$name) { & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir $name) }

# 1. 首装建 prefs，再注入收藏 / 书签 / 笔记（保持真实 JSON 编解码形状）
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Start-App
Adb shell am force-stop $Package
& $AdbBin -s $Serial exec-out run-as $Package cat shared_prefs/myt_cover_prefs.xml > $prefsTmp
$ep = "smartless:5ed092a1-9148-4653-9112-288ddb9007da"
$title = "RE-RELEASE: Bill Hader"
$bm = '[{"id":"bm1","episodeId":"' + $ep + '","episodeTitle":"' + $title + '","showName":"SmartLess","en":"We couldn''t be happier.","zh":"我们别提多高兴了。","startSec":48.84,"at":1797767800000}]'
$nt = '[{"episodeId":"' + $ep + '","title":"' + $title + '","body":"They met under a table at a wedding.\n他们是在婚礼的桌子底下认识的。","at":1797767800000}]'
$xml = Get-Content -Raw -Encoding UTF8 -LiteralPath $prefsTmp
$ins = '    <set name="favorites">' + "`n" + '        <string>' + $ep + '</string>' + "`n" + '    </set>' + "`n" +
    '    <string name="bookmarks">' + [System.Security.SecurityElement]::Escape($bm) + '</string>' + "`n" +
    '    <string name="notes">' + [System.Security.SecurityElement]::Escape($nt) + '</string>' + "`n</map>"
$xml = $xml -replace '</map>', $ins
Set-Content -LiteralPath $prefsTmp -Value $xml -Encoding UTF8 -NoNewline
& $AdbBin -s $Serial push $prefsTmp /data/local/tmp/myt-libcol-prefs.xml | Out-Null
Adb shell "run-as $Package cp /data/local/tmp/myt-libcol-prefs.xml shared_prefs/myt_cover_prefs.xml"
Start-App

# 2. 我的：资料三段 + 收藏单集行
Open-Me
Expect "me-library-section" @("资料","收藏","书签","笔记","收藏单集 · 1","*RE-RELEASE: Bill Hader*") (Dump-Text)
Shot "me-library-section.png"

# 3. 收藏页：行显示 + 点 ✕ 取消收藏 -> 空态
Tap-Text "收藏"
Start-Sleep -Milliseconds 900
Expect "favorites-row" @("收藏","*RE-RELEASE: Bill Hader*","SmartLess") (Dump-Text)
Shot "favorites-screen.png"
Adb shell input tap 976 351
Start-Sleep -Milliseconds 900
Expect "favorites-removed-empty" @("收藏","还没有收藏*") (Dump-Text)
Shot "favorites-empty-after-remove.png"
Adb shell input keyevent 4; Start-Sleep -Milliseconds 500

# 4. 书签页：引用卡英文 + 中文译句 + 出处；点卡进阅读页并跳到第 48.84 秒那一句附近（SmartLess 内置稿，离线可验）
Open-Me
Tap-Text "书签"
Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "bookmarks-card" @("书签",'“We couldn''t be happier.”',"我们别提多高兴了。","SmartLess · 第 48 秒") $t
Shot "bookmarks-screen.png"
Adb shell input tap 400 400
$t = Wait-Text "本地真实文字稿" 15
Expect "bookmark-jump-reader" @("*本地真实文字稿*","We couldn't be happier.") $t @("Are you prepared to have your mind expanded*")
Shot "bookmark-jump-reader.png"
Adb shell input keyevent 4; Start-Sleep -Milliseconds 500
Adb shell input keyevent 4; Start-Sleep -Milliseconds 500

# 5. 笔记页：引用卡标题 + 正文 + 出处日期；点卡进阅读页
Open-Me
Tap-Text "笔记"
Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "notes-card" @("笔记","*RE-RELEASE: Bill Hader*","*They met under a table at a wedding.*","*他们是在婚礼的桌子底下认识的。*","SmartLess · *月*日*") $t
Shot "notes-screen.png"
Adb shell input tap 400 400
$t = Wait-Text "本地真实文字稿" 15
Expect "notes-open-reader" @("*本地真实文字稿*","文字稿","笔记","书签") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 400
Adb shell am force-stop $Package

Write-Host ""
Write-Host "SUMMARY library-collections  pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }