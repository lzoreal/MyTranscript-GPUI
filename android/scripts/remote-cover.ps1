param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [string]$FeedUrl = "https://feeds.npr.org/510289/podcast.xml",
    [string]$ShowTitle = "Planet Money",
    [string]$ExpectedHostTag = "npr.org",
    [int]$TimeoutSeconds = 50
)

# 外链 RSS 远程封面 + 自动取色验收：
#   冷启动（或复用已订阅源）→ 播客库网格出现外部源卡片 → 远程封面落盘 files/covers/remote-<hash>.img
#   → 进入节目页顶部标注「外部源」→ 背景染色来自封面绿色主簇（非哈希调色板棕底）
#   → 冷启动复用磁盘封面缓存（不重复下载）→ 截图留档。
# 默认源为 NPR Planet Money（HTTPS + 绿色封面）。需要模拟器可访问外网；已订阅/已有缓存时幂等跳过添加。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-remote-cover-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function AdbText {
    return ((& $AdbBin -s $Serial @args) -join "`n")
}
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/remote-ui.xml
    & $AdbBin -s $Serial pull /sdcard/remote-ui.xml $ui | Out-Null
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
    if ($ok) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  $detail" }
}
function Find-Node([string]$text = "", [string]$desc = "") {
    $xml = Get-UiXml
    if ($text) { return ($xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $text } | Select-Object -First 1) }
    return ($xml.SelectNodes('//node') | Where-Object { $_.'content-desc' -eq $desc } | Select-Object -First 1)
}
function Tap-Bounds($node) {
    if ($null -eq $node) { throw "node not found" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) {
    $node = Find-Node -text $label
    if ($null -eq $node) { throw "node not found: $label" }
    Tap-Bounds $node
}
function Tap-Desc([string]$label) {
    $node = Find-Node -desc $label
    if ($null -eq $node) { throw "desc not found: $label" }
    Tap-Bounds $node
}
function Has-Desc([string]$label) {
    return ($null -ne (Find-Node -desc $label))
}
function Scroll-Find([string]$pattern, [int]$maxSwipes = 8) {
    for ($i = 0; $i -le $maxSwipes; $i++) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        if ($i -lt $maxSwipes) {
            Adb shell input swipe 540 1500 540 600 320
            Start-Sleep -Milliseconds 450
        }
    }
    return (Dump-Text)
}
function Ensure-Library {
    for ($i = 0; $i -lt 14; $i++) {
        if (Has-Desc "添加播客") { return }
        $t = Dump-Text
        # 「我的」页：浏览分组在下方，滚动到「播客库」入口后点进库网格
        if ($t -contains "播客库") {
            Tap-Text "播客库"
            Start-Sleep -Milliseconds 900
            continue
        }
        if (($t -contains "全部功能") -or ($t -contains "主题外观") -or ($t -contains "收听模式")) {
            Adb shell input swipe 540 1500 540 550 320
            Start-Sleep -Milliseconds 450
            continue
        }
        if (Has-Desc "我的") {
            # 封面墙右上角「我的」圆钮（仅 content-desc，无可见文本）
            Tap-Desc "我的"
            Start-Sleep -Milliseconds 900
            continue
        }
        Adb shell input swipe 540 1500 540 500 320
        Start-Sleep -Milliseconds 450
    }
    throw "无法进入播客库网格（未找到「添加播客」）"
}
function External-Feeds {
    $raw = AdbText shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml"
    if ($raw -match '<string name="external_feeds">([\s\S]*?)</string>') {
        return @([System.Net.WebUtility]::HtmlDecode($Matches[1]) -split "`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ })
    }
    if ($raw -match '<set name="external_feeds">([\s\S]*?)</set>') {
        return @([regex]::Matches($Matches[1], '<string>(.*?)</string>') | ForEach-Object { [System.Net.WebUtility]::HtmlDecode($_.Groups[1].Value) })
    }
    return @()
}
function Remote-Cover-Lines {
    $raw = AdbText shell "run-as $Package ls -l files/covers"
    return @($raw -split "`n" | Where-Object { $_ -match 'remote-[0-9a-f]+\.img$' } | ForEach-Object { $_.Trim() })
}
function Wait-Until([scriptblock]$probe, [int]$seconds) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $v = & $probe
        if ($v) { return $v }
        Start-Sleep -Milliseconds 900
    } while ((Get-Date) -lt $until)
    return $null
}

# 1. 冷启动并进入播客库网格
Start-App
Ensure-Library
$t = Dump-Text
Expect "library-grid-ready" @("播客", "*个订阅") $t

# 2. 若该源尚未登记则通过「添加播客」浮层真实添加
$feeds = External-Feeds
$already = @($feeds | Where-Object { $_ -eq $FeedUrl }).Count -gt 0
if (-not $already) {
    Tap-Desc "添加播客"
    Start-Sleep -Milliseconds 900
    $t = Dump-Text
    Expect "add-sheet-opened" @("添加订阅", "订阅这个地址", "从 OPML 导入") $t
    $xml = Get-UiXml
    $edit = $xml.SelectNodes('//node[@class="android.widget.EditText"]') | Select-Object -First 1
    if ($null -eq $edit) { throw "添加订阅输入框未找到" }
    Tap-Bounds $edit
    Start-Sleep -Milliseconds 350
    Adb shell input text $FeedUrl
    Start-Sleep -Milliseconds 400
    Tap-Text "订阅这个地址"
    Start-Sleep -Milliseconds 900
    Expect-True "feed-url-persisted" ($feeds -contains $FeedUrl -or (AdbText shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml") -like "*$FeedUrl*") "external_feeds 未写入 $FeedUrl"
    # 等待网络解析完成：订阅数应从添加前增加（或浮层自动关闭）
    for ($i = 0; $i -lt 30; $i++) {
        Start-Sleep -Milliseconds 700
        $t = Dump-Text
        if (-not ($t | Where-Object { $_ -eq "订阅这个地址" })) { break }
    }
    $stillOpen = @($t | Where-Object { $_ -eq "订阅这个地址" }).Count -gt 0
    Expect-True "add-sheet-closed" (-not $stillOpen) "订阅浮层未关闭（地址可能被拒绝或网络失败）"
    if ($stillOpen) { Adb shell input keyevent 4; Start-Sleep -Milliseconds 400 }
} else {
    Write-Host "INFO  feed already registered, skip add sheet"
    $script:pass++
    Write-Host "PASS  feed-already-registered"
}

# 3. 滚动到外部源卡片；等待 feed 解析与远程封面落盘
$t = Scroll-Find "*RSS 订阅*" 10
Expect "external-card-visible" @($ShowTitle, "*RSS 订阅*") $t
$coverLine = Wait-Until { $lines = @(Remote-Cover-Lines); if ($lines.Count -gt 0) { $lines[0] } else { $null } } $TimeoutSeconds
Expect-True "remote-cover-cached" ($null -ne $coverLine) "files/covers 未出现 remote-*.img（等待 ${TimeoutSeconds}s）"
$coverLinesBefore = @(Remote-Cover-Lines)
$size = 0L
if ($coverLine) {
    $parts = @($coverLine -split '\s+')
    if ($parts.Count -ge 6) { $size = [long]$parts[4] }
}
Expect-True "remote-cover-nonempty" ($size -gt 1024) "封面过小或格式异常: [$coverLine]"
# 给 Compose 一帧渲染图片
Start-Sleep -Milliseconds 900
& $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "remote-cover-grid.png")
$feedRaw = AdbText shell "run-as $Package ls -l files/feeds"
Expect-True "feed-json-cached" ($feedRaw -match 'feed-[0-9a-f]+\.xml') "files/feeds 无 feed 缓存"

# 4. 进入节目页：外部源标注 + 从远程封面取色（Planet Money 绿色封面 -> 背景绿主导）
Tap-Text $ShowTitle
Start-Sleep -Milliseconds 1100
$t = Dump-Text
Expect "external-show-page" @($ShowTitle, "*外部源*", "*$ExpectedHostTag*", "已订阅") $t
Start-Sleep -Seconds 4
$tintShot = Join-Path $outDir "remote-cover-tint.png"
& $AdbBin -s $Serial exec-out screencap -p > $tintShot
Add-Type -AssemblyName System.Drawing
$bmp = [System.Drawing.Bitmap]::new($tintShot)
try {
    $c = $bmp.GetPixel(15, 1000)
    Expect-True "auto-tint-green-background" (($c.G -gt ($c.R + 15)) -and ($c.G -gt ($c.B + 15))) "pixel(15,1000)=R$($c.R) G$($c.G) B$($c.B) 不是绿色主簇（可能回退棕色调色板）"
} finally {
    $bmp.Dispose()
}

# 5. 冷启动复用磁盘封面缓存：重启后 remote-*.img 集合与大小不变
Start-App
Ensure-Library
$t = Scroll-Find "*RSS 订阅*" 10
Expect "external-card-after-restart" @($ShowTitle, "*RSS 订阅*") $t
Start-Sleep -Milliseconds 1200
$coverLinesAfter = @(Remote-Cover-Lines)
Expect-True "remote-cover-reused-after-restart" (($coverLinesAfter -join "|") -eq ($coverLinesBefore -join "|")) "重启前=[$($coverLinesBefore -join '; ')] 重启后=[$($coverLinesAfter -join '; ')]"
& $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "remote-cover-cached.png")

Write-Host ""
Write-Host "remote-cover summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }