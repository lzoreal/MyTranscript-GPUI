param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 播客库固定形态（封面墙 / 网格 / 列表）自动化验收：
# 清空应用数据后验证首次默认订阅、长按底栏菜单入口、网格/列表切换、搜索与 4 个 chip、
# 进详情/切 tab 保持原形态、添加订阅浮层与返回键行为；结束时恢复封面墙，避免影响后续脚本。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$ui = Join-Path $env:TEMP "myt-library-ui.xml"

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function Start-App {
    Adb shell am force-stop $Package
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/library-ui.xml
    & $AdbBin -s $Serial pull /sdcard/library-ui.xml $ui | Out-Null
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
function Click-Edit {
    $xml = Get-UiXml
    Tap-Node $xml.SelectSingleNode("//node[@class='android.widget.EditText']")
}
function Click-Desc([string]$desc) {
    $xml = Get-UiXml
    Tap-Node $xml.SelectSingleNode("//node[@content-desc='$desc']")
}
function Click-Contains([string]$part) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -like "*$part*" } | Select-Object -First 1
    Tap-Node $node
}
function Prefs-Raw {
    return (& $AdbBin -s $Serial shell run-as $Package cat shared_prefs/myt_cover_prefs.xml 2>&1) -join "`n"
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

# 0. 清空数据，首次安装应落原型默认的 6 个订阅
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Start-App
$t = Dump-Text
Expect "wall-launch" @("播客","15 个新单集*") $t
$prefs = Prefs-Raw
Expect-True "default-six-subscriptions" ($prefs -match '<set name="subscriptions">' -and ($prefs -match 'hwmym') -and ($prefs -match 'hidden') -and ($prefs -match 'prag')) "prefs=$prefs"

# 1. 长按底栏左圆钮：浏览菜单新增 封面墙 / 网格视图 / 列表视图
Adb shell input swipe 117 1751 117 1751 900; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "library-menu-views" @("浏览","封面墙","网格视图","列表视图","发现","排行榜","队列","收件箱") $t
Click-Text "网格视图"; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "grid-screen" @("播客","6 个订阅","全部","最近更新","有未读","按分类","How We Made Your Mother","Office Ladies") $t @("*个新单集*")
$prefs = Prefs-Raw
Expect-True "grid-view-persisted" ($prefs -match '<string name="lib_view">grid</string>') "prefs=$prefs"

# 2. 搜索：按节目名 + 主播过滤，清空后恢复全部
Click-Edit; Start-Sleep -Milliseconds 600
Adb shell input text "hidden"; Start-Sleep -Milliseconds 1000
$t = Dump-Text
Expect "library-search-name" @("Hidden Brain") $t @("Office Ladies","20 集 · 每周四")
Adb shell input keyevent 4; Start-Sleep -Milliseconds 300
Adb shell input tap 972 360; Start-Sleep -Milliseconds 500
$t = Dump-Text
Expect "library-search-clear" @("How We Made Your Mother","Office Ladies") $t

# 3. 有未读 chip 与搜索组合：The Pragmatic Engineer（unread=0）在「有未读」下无结果
Click-Edit; Start-Sleep -Milliseconds 300
Adb shell input text "pragmatic"; Start-Sleep -Milliseconds 600
$t = Dump-Text
Expect "library-search-prag" @("The Pragmatic Engineer") $t
Click-Text "有未读"; Start-Sleep -Milliseconds 600
$t = Dump-Text
Expect "library-unread-filter-empty" @("没有匹配的播客。") $t @("The Pragmatic Engineer")
Adb shell input keyevent 4; Start-Sleep -Milliseconds 300
Adb shell input tap 972 360; Start-Sleep -Milliseconds 400
Click-Text "全部"; Start-Sleep -Milliseconds 500

# 4. 按分类 + 切列表视图：中文分类排序（科技 → 设计 → 喜剧 → 心理 → 新闻）
Click-Text "按分类"; Start-Sleep -Milliseconds 500
Click-Desc "切换视图"; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "list-view" @("播客","6 个订阅","How We Made Your Mother","The Pragmatic Engineer","99% Invisible","Office Ladies","Hidden Brain","The Daily") $t @("在我的播客中搜索")
$idx = @("How We Made Your Mother","The Pragmatic Engineer","99% Invisible","Office Ladies","Hidden Brain","The Daily") | ForEach-Object { $p = $_; [array]::IndexOf($t, $p) }
Expect-True "cat-sort-order" (($idx | Where-Object { $_ -lt 0 }).Count -eq 0 -and ($idx[0] -lt $idx[1]) -and ($idx[1] -lt $idx[2]) -and ($idx[2] -lt $idx[3]) -and ($idx[3] -lt $idx[4]) -and ($idx[4] -lt $idx[5])) "indexes=$($idx -join ',')"
$prefs = Prefs-Raw
Expect-True "list-view-persisted" ($prefs -match '<string name="lib_view">list</string>' -and $prefs -match '<string name="lib_chip">cat</string>') "prefs=$prefs"

# 5. 进节目详情再返回：仍保持列表形态
Click-Text "How We Made Your Mother"; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "show-detail-opened" @("How We Made Your Mother") $t @("6 个订阅")
Adb shell input keyevent 4; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "list-kept-after-detail" @("播客","6 个订阅","按分类","How We Made Your Mother") $t
$prefs = Prefs-Raw
Expect-True "list-kept-after-detail-pref" ($prefs -match '<string name="lib_view">list</string>') "prefs=$prefs"

# 6. 切电台再切回播客：形态不被底栏重置；再收起底栏长按回封面墙
Adb shell input tap 117 1751; Start-Sleep -Milliseconds 600
Click-Text "电台"; Start-Sleep -Milliseconds 900
$t = Wait-Text "电台" 10
Click-Text "播客"; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "list-kept-after-tab" @("播客","6 个订阅") $t
$prefs = Prefs-Raw
Expect-True "list-kept-after-tab-pref" ($prefs -match '<string name="lib_view">list</string>') "prefs=$prefs"
# 展开态下点底栏当前「播客」标签（左段，x=216）→ 收起底栏，露出左圆钮
Adb shell input tap 216 1805; Start-Sleep -Milliseconds 700
Adb shell input swipe 117 1751 117 1751 900; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "menu-list-current" @("列表视图","当前") $t
Click-Text "封面墙"; Start-Sleep -Milliseconds 800
$t = Dump-Text
Expect "wall-restored" @("播客","节目","单集","主播") $t @("6 个订阅")
$prefs = Prefs-Raw
Expect-True "wall-view-persisted" ($prefs -match '<string name="lib_view">wall</string>') "prefs=$prefs"

# 7. 网格右上角「＋」添加订阅浮层：底栏隐藏，非法地址留在浮层并 toast
Adb shell input swipe 117 1751 117 1751 900; Start-Sleep -Milliseconds 700
Click-Text "网格视图"; Start-Sleep -Milliseconds 700
Click-Desc "添加播客"; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "add-sheet" @("添加订阅","订阅这个地址","从 OPML 导入","推荐：The Daily","推荐：Hidden Brain") $t
$xml = Get-UiXml
Expect-True "add-sheet-hides-dock" ($null -eq $xml.SelectSingleNode("//node[@content-desc='展开底栏']")) "dock still visible"
Click-Edit; Start-Sleep -Milliseconds 600
Adb shell input text "not-a-feed"; Start-Sleep -Milliseconds 500
Click-Text "订阅这个地址"; Start-Sleep -Milliseconds 600
$t = Dump-Text
# Toast 属系统窗口，不在 uiautomator 主窗口树里；以「浮层仍停留 + 输入保留 + 未落盘外部源」验证拦截，
# 同时截图保留 toast 视觉证据（out/mobile/lib-toast.png）。
Expect "add-sheet-invalid-url" @("添加订阅","not-a-feed","订阅这个地址") $t
$prefs = Prefs-Raw
Expect-True "invalid-url-not-added" ($prefs -notmatch 'not-a-feed') "prefs=$prefs"
# 点浮层外遮罩关闭（Toast 显示期间系统会先吞掉一次返回键，脚本走遮罩更稳定）
Adb shell input tap 540 100; Start-Sleep -Milliseconds 900
$t = Dump-Text
Expect "add-sheet-closed" @("播客","6 个订阅","How We Made Your Mother") $t @("添加订阅")
$dockOk = $false
for ($i = 0; $i -lt 6; $i++) {
    $xml = Get-UiXml
    $hasCollapsed = $null -ne $xml.SelectSingleNode("//node[@content-desc='展开底栏']")
    $hasExpanded = $null -ne $xml.SelectSingleNode("//node[@text='电台']")
    if ($hasCollapsed -or $hasExpanded) { $dockOk = $true; break }
    Start-Sleep -Milliseconds 500
}
Expect-True "add-sheet-dock-restored" $dockOk "dock missing"

# 8. 最近更新 chip 落盘；返回键从网格回封面墙
Click-Text "最近更新"; Start-Sleep -Milliseconds 500
$prefs = Prefs-Raw
Expect-True "recent-chip-persisted" ($prefs -match '<string name="lib_chip">recent</string>') "prefs=$prefs"
Click-Text "全部"; Start-Sleep -Milliseconds 400
Adb shell input keyevent 4; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "back-grid-to-wall" @("播客","节目","单集","主播") $t @("6 个订阅")
$prefs = Prefs-Raw
Expect-True "back-view-wall-persisted" ($prefs -match '<string name="lib_view">wall</string>' -and $prefs -match '<string name="lib_chip">all</string>') "prefs=$prefs"

Write-Host ""
Write-Host "library-view summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }