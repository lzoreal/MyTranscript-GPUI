param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 状态矩阵冒烟：按原型关键交互逐屏校验可见文本（不依赖手工截图）。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$ui = Join-Path $env:TEMP "myt-matrix-ui.xml"

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Dump-Text {
    Adb shell uiautomator dump /sdcard/matrix-ui.xml
    & $AdbBin -s $Serial pull /sdcard/matrix-ui.xml $ui | Out-Null
    [xml]$xml = Get-Content -Raw -Encoding UTF8 -LiteralPath $ui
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
function Tap-Text([string]$label) {
    Adb shell uiautomator dump /sdcard/matrix-ui.xml
    & $AdbBin -s $Serial pull /sdcard/matrix-ui.xml $ui | Out-Null
    [xml]$xml = Get-Content -Raw -Encoding UTF8 -LiteralPath $ui
    $node = $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "node not found: $label" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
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

# 1. 启动 + 封面墙
Start-App
$t = Dump-Text
Expect "wall-launch" @("播客") $t

# 2. 我的 → 设置：11 组（先看首屏 8 组，再滚动看后 3 组）
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Adb shell input tap 981 159; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "settings-first-8" @("播放","文字稿与字幕","外观","模块开关","本地模型","自动刷新","订阅与 RSS","AI 接口") $t
Adb shell input swipe 540 1500 540 500 350; Start-Sleep -Milliseconds 600
$t = Dump-Text
Expect "settings-last-3" @("插件","数据管理","关于") $t

# 3. 重启回首页并展开底栏三段标签（避免设置二级浮层返回栈干扰）
Adb shell am force-stop $Package
Adb shell am start -n "$Package/.MainActivity" | Out-Null
Start-Sleep -Seconds 6
Adb shell input tap 117 1751; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "dock-expanded-tabs" @("播客","电台","搜索") $t

# 4. 电台顶层封面墙
Adb shell input tap 540 1805; Start-Sleep -Milliseconds 500
$t = Wait-Text "个台 · 直播" 18
Expect "radio-wall" @("电台","全部*","收藏*","新闻","音乐","谈话") $t

# 5. 浏览菜单去重：含队列/收件箱，不含与底栏重复的电台
Adb shell input tap 216 1805; Start-Sleep -Milliseconds 500
Adb shell input swipe 117 1751 117 1751 900; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "dock-library-menu" @("浏览","封面墙","发现","排行榜","队列","收件箱","下载管理") $t
if (@($t | Where-Object { $_ -eq "电台" }).Count -gt 1) { $script:fail++; Write-Host "FAIL  dock-library-menu-radio-dedupe (电台重复)" } else { $script:pass++; Write-Host "PASS  dock-library-menu-radio-dedupe" }
Adb shell input tap 540 120; Start-Sleep -Milliseconds 400

# 6. 搜索 5 作用域与最近搜索（底栏此时仍是展开态）
Adb shell input tap 864 1805; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "search-scopes" @("全部","节目","单集","文字稿","文字稿库") $t
# 搜索菜单去重：不再出现当前屏已有的「搜索节目与单集」和底栏「电台」
Adb shell input swipe 864 1805 864 1805 900; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "dock-search-menu" @("搜索","清空最近搜索","收件箱","队列","下载管理") $t @("搜索节目与单集")

# 7. 关闭搜索，重置到首页
Adb shell input keyevent 4; Start-Sleep -Milliseconds 300
Adb shell input keyevent 4; Start-Sleep -Milliseconds 300
Adb shell am force-stop $Package
Adb shell am start -n "$Package/.MainActivity" | Out-Null
Start-Sleep -Seconds 6

# 8. 我的快捷入口 + 队列空态 / 收件箱
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
$t = Dump-Text
Expect "me-quick-links" @("下载","电台","摘录","队列","收件箱") $t
Start-Sleep -Milliseconds 300
# 原型「浏览 / 工具 / 应用」分组入口必须在「我的」页可达
Adb shell input swipe 540 1500 540 500 350; Start-Sleep -Milliseconds 500
$t = Dump-Text
Expect "me-sections" @("浏览","首页","播客库","发现","工具","本地文件","收听模式","应用","主题外观","设置") $t
for ($i = 0; $i -lt 2; $i++) { Adb shell input swipe 540 500 540 1500 300; Start-Sleep -Milliseconds 300 }
Tap-Text "队列"; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "queue-screen" @("队列") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 400
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Tap-Text "收件箱"; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "inbox-screen" @("收件箱") $t

# 9. 全部功能面板 → 发现页 → 排行榜面板
Adb shell am force-stop $Package
Adb shell am start -n "$Package/.MainActivity" | Out-Null
Start-Sleep -Seconds 6
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Tap-Text "全部功能"; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "all-functions-sheet" @("全部功能","快捷","浏览","收听","资料与工具","收听历史","收藏","本地文件","收听模式") $t
Adb shell input tap 669 940; Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "discover-screen" @("发现","排行榜") $t
Adb shell input tap 852 690; Start-Sleep -Milliseconds 700
$t = Wait-Text "The Daily" 12
Expect "discover-chart" @("排行榜","美国","总榜","科技","设计","Apple Podcasts 公开榜*","The Daily") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 300
Adb shell input swipe 540 1500 540 500 350; Start-Sleep -Milliseconds 500
$t = Dump-Text
Expect "discover-catalog" @("本站目录") $t
Adb shell input keyevent 4; Start-Sleep -Milliseconds 300

# 9b. 全部功能底部：插件分组与添加 RSS 入口
Adb shell am force-stop $Package
Adb shell am start -n "$Package/.MainActivity" | Out-Null
Start-Sleep -Seconds 6
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Tap-Text "全部功能"; Start-Sleep -Milliseconds 700
for ($i = 0; $i -lt 4; $i++) { Adb shell input swipe 540 1500 540 450 300; Start-Sleep -Milliseconds 350 }
$t = Dump-Text
Expect "all-functions-bottom" @("内置插件","学习卡片页","＋ 添加 RSS") $t
Tap-Text "＋ 添加 RSS"; Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "all-functions-add-rss" @("添加订阅","订阅这个地址","从 OPML 导入") $t

# 10. 全部功能 → 设置分组深链（模块开关）
Adb shell am force-stop $Package
Adb shell am start -n "$Package/.MainActivity" | Out-Null
Start-Sleep -Seconds 6
Adb shell input tap 834 159; Start-Sleep -Milliseconds 600
Tap-Text "全部功能"; Start-Sleep -Milliseconds 700
Adb shell input swipe 540 1500 540 350 350; Start-Sleep -Milliseconds 500
Tap-Text "模块开关"; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "all-functions-settings-pane" @("模块开关","悬浮字幕") $t

Write-Host ""
Write-Host "matrix summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }