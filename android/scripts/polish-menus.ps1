param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 原型挂点补齐验收：播放底栏菜单分享、电台菜单「播客库」强制网格、插件面板「文字稿库」行。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$ui = Join-Path $env:TEMP "myt-polish-ui.xml"
$outDir = Join-Path (Split-Path $PSScriptRoot -Parent | Split-Path -Parent) "out\mobile"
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
    Adb shell uiautomator dump /sdcard/polish-ui.xml
    & $AdbBin -s $Serial pull /sdcard/polish-ui.xml $ui | Out-Null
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
function Tap-Node([System.Xml.XmlNode]$node) {
    if ($null -eq $node) { throw "node not found" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Click-Text([string]$label) {
    $xml = Get-UiXml
    Tap-Node $xml.SelectSingleNode("//node[@text='$label']")
}
function Prefs-Raw {
    return (& $AdbBin -s $Serial shell run-as $Package cat shared_prefs/myt_cover_prefs.xml 2>&1) -join "`n"
}
function Capture([string]$file) {
    & $AdbBin -s $Serial exec-out screencap -p > $file
}
function Wait-Text([string]$pattern, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if ($t -match $pattern) { return $t }
        Start-Sleep -Milliseconds 700
    } while ((Get-Date) -lt $until)
    return (Dump-Text)
}

$AdbBin = $Adb
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

# 0. 清数据首装
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Start-App
$t = Dump-Text
Expect "wall-launch" @("播客","15 个新单集*") $t

# 1. 长按底栏胶囊：播放菜单按原型补齐「分享这一集」
Adb shell input swipe 540 1751 540 1751 900; Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "player-menu-share" @("正在播放","睡眠定时","播放速度","看文字稿","分享这一集","下载这一集","单集详情") $t
Capture (Join-Path $outDir "polish-player-menu.png")
Click-Text "分享这一集"; Start-Sleep -Milliseconds 900
$t = Wait-Text "复制单集链接" 8
Expect "share-sheet-rows" @("分享","复制单集链接","复制当前位置*","系统分享","生成分享卡") $t
Capture (Join-Path $outDir "polish-share-sheet.png")
Click-Text "系统分享"; Start-Sleep -Milliseconds 900
$resumed = (& $AdbBin -s $Serial shell dumpsys activity activities 2>&1 | Select-String 'topResumedActivity|mResumedActivity' | Select-Object -First 1) -join ''
Expect-True "share-chooser-opened" ($resumed -notmatch 'com\.myt\.cover') "resumed=$resumed"
Capture (Join-Path $outDir "polish-share-chooser.png")
Adb shell input keyevent 4; Start-Sleep -Milliseconds 800
$t = Wait-Text "15 个新单集*" 8
Expect "back-after-share" @("播客") $t

# 2. 先选列表视图，再从电台菜单点「播客库」应切回网格（原型 library → libView=grid）
Adb shell input swipe 117 1751 117 1751 900; Start-Sleep -Milliseconds 800
Click-Text "列表视图"; Start-Sleep -Milliseconds 800
$prefs = Prefs-Raw
Expect-True "list-view-before-radio" ($prefs -match '<string name="lib_view">list</string>') "prefs=$prefs"
Adb shell input tap 117 1751; Start-Sleep -Milliseconds 700
Click-Text "电台"; Start-Sleep -Milliseconds 900
$t = Wait-Text "个台 · 直播" 18
Expect "radio-wall" @("电台","全部*") $t
Adb shell input swipe 540 1805 540 1805 900; Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "radio-menu-library" @("电台","播客库","发现","排行榜","下载管理") $t
Capture (Join-Path $outDir "polish-radio-menu.png")
Click-Text "播客库"; Start-Sleep -Milliseconds 1000
$t = Dump-Text
Expect "library-from-radio-grid" @("播客","6 个订阅","全部","最近更新","有未读","按分类","How We Made Your Mother","Office Ladies") $t
$prefs = Prefs-Raw
Expect-True "radio-library-forces-grid" ($prefs -match '<string name="lib_view">grid</string>') "prefs=$prefs"

# 3. 回封面墙 → 设置 → 插件面板：新增「文字稿库 内置 · 已启用」真实入口
Adb shell input swipe 117 1751 117 1751 900; Start-Sleep -Milliseconds 800
Click-Text "封面墙"; Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "wall-back" @("播客","15 个新单集*") $t
Adb shell input tap 981 159; Start-Sleep -Milliseconds 800
Adb shell input swipe 540 1500 540 500 350; Start-Sleep -Milliseconds 700
Click-Text "插件"; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "plugin-pane-transcript-row" @("插件","文字稿库","内置 · 已启用","悬浮字幕","学习卡片","打开学习卡片") $t
Capture (Join-Path $outDir "polish-plugin-pane.png")
Click-Text "文字稿库"; Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "plugin-transcript-opens-reader" @("文字稿","笔记","书签","生词") $t @("打开学习卡片")
Capture (Join-Path $outDir "polish-plugin-reader.png")

# 4. 收尾：清数据回到首装封面墙，避免影响后续脚本
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Start-App
$t = Dump-Text
Expect "clean-restore-wall" @("播客","15 个新单集*") $t

Write-Host ""
Write-Host "polish summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }
