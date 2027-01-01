param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [int]$Port = 18082
)

# 下载时同步缓存文字稿验收（对齐原型「下载的单集会连文字稿一起存下来，离线也能读」）：
#   本地回环 mock RSS/音频/文字稿 → 添加订阅 → 从底栏菜单触发下载（不打开单集页，避免提前缓存）
#   → files/transcripts 出现缓存 → 断开 mock 并重启 → 单集页预览/阅读页仍能读到缓存文字稿。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-download-transcript-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$mockScript = Join-Path $PSScriptRoot "mock-podcast.py"
$FeedUrl = "http://127.0.0.1:$Port/feed.xml"
$ShowTitle = "离线文字稿测试"
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function AdbText {
    return ((& $AdbBin -s $Serial @args) -join "`n")
}
function Clean-App {
    Adb shell pm clear $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
}
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/dt-ui.xml
    & $AdbBin -s $Serial pull /sdcard/dt-ui.xml $ui | Out-Null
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
function Wait-Pattern([string]$pattern, [int]$seconds = 10) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    return (Dump-Text)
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
    if ($null -eq $node) { throw "text not found: $label" }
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
    for ($i = 0; $i -lt 18; $i++) {
        if (Has-Desc "添加播客") { return }
        $t = Dump-Text
        if ($t -contains "播客库") {
            Tap-Text "播客库"
            Start-Sleep -Milliseconds 900
            continue
        }
        # 「我的」页本身也有标题/返回区域，先根据页面特征滚动，避免在同页反复点右上角。
        if (($t -contains "全部功能") -or ($t -contains "订阅节目") -or ($t -contains "浏览")) {
            Adb shell input swipe 540 1500 540 500 320
            Start-Sleep -Milliseconds 450
            continue
        }
        if (Has-Desc "我的") {
            Tap-Desc "我的"
            Start-Sleep -Milliseconds 900
            continue
        }
        Adb shell input swipe 540 1500 540 500 320
        Start-Sleep -Milliseconds 450
    }
    throw "无法进入播客库网格（未找到「添加播客」）"
}
function Wait-Port([int]$port, [int]$seconds = 8) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        try {
            $c = [System.Net.Sockets.TcpClient]::new()
            $c.Connect("127.0.0.1", $port)
            $c.Close()
            return $true
        } catch { Start-Sleep -Milliseconds 200 }
    } while ((Get-Date) -lt $until)
    return $false
}

$server = $null
try {
    Clean-App
    $server = Start-Process -FilePath "python" -ArgumentList @($mockScript, "$Port") -PassThru -WindowStyle Hidden
    if (-not (Wait-Port $Port)) { throw "mock podcast server did not start on $Port" }
    Adb reverse "tcp:$Port" "tcp:$Port"

    Start-App
    $t = Wait-Pattern "播客" 10
    Expect "home-ready" @("播客") $t
    Ensure-Library
    $t = Dump-Text
    Expect "library-ready" @("播客", "*个订阅") $t

    # 添加本地回环订阅
    Tap-Desc "添加播客"
    Start-Sleep -Milliseconds 900
    $t = Wait-Pattern "添加订阅" 6
    Expect "add-sheet-opened" @("添加订阅", "订阅这个地址") $t
    $xml = Get-UiXml
    $edit = $xml.SelectNodes('//node[@class="android.widget.EditText"]') | Select-Object -First 1
    if ($null -eq $edit) { throw "添加订阅输入框未找到" }
    Tap-Bounds $edit
    Start-Sleep -Milliseconds 300
    Adb shell input text $FeedUrl
    Start-Sleep -Milliseconds 400
    Tap-Text "订阅这个地址"
    for ($i = 0; $i -lt 30; $i++) {
        Start-Sleep -Milliseconds 600
        $t = Dump-Text
        if (-not ($t | Where-Object { $_ -eq "订阅这个地址" })) { break }
    }
    $t = Scroll-Find $ShowTitle 10
    Expect "mock-feed-card-visible" @($ShowTitle, "*RSS 订阅*") $t

    # 进入外部节目页
    Tap-Text $ShowTitle
    Start-Sleep -Milliseconds 1100
    $t = Wait-Pattern "最新一集" 8
    Expect "mock-show-opened" @($ShowTitle, "最新一集", "*外部源*") $t

    # 确认此时尚未缓存文字稿（只播放并下载，不打开单集/阅读页）
    $before = AdbText shell "run-as $Package sh -c 'ls files/transcripts 2>/dev/null | wc -l'"
    Expect-True "transcript-cache-empty-before-download" (($before.Trim() -eq "0") -or ($before.Trim() -eq "")) "files/transcripts 初始不为空: [$before]"

    # 播放最新一集（不进入单集页），再从「我的 → 下载 → 下载当前单集」发起下载
    Tap-Text "最新一集"
    Start-Sleep -Milliseconds 1800
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 700
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 700
    # 连续返回后落回首页；从首页重新进「我的」页，此时未滚动，「下载」就在首屏。
    if (Has-Desc "我的") {
        Tap-Desc "我的"
        Start-Sleep -Milliseconds 900
    }
    $t = Wait-Pattern "下载" 8
    Expect "me-page-download-entry" @("下载", "全部功能") $t
    Tap-Text "下载"
    $t = Wait-Pattern "下载当前单集" 8
    Expect "downloads-screen-opened" @("下载", "下载当前单集") $t
    Tap-Text "下载当前单集"

    $downloaded = $false
    $cachedRaw = ""
    for ($i = 0; $i -lt 40; $i++) {
        Start-Sleep -Milliseconds 500
        $audio = AdbText shell "run-as $Package sh -c 'ls files/downloads/*.audio 2>/dev/null'"
        $cacheList = AdbText shell "run-as $Package sh -c 'ls files/transcripts 2>/dev/null'"
        if ($audio -match '\.audio' -and $cacheList -match '\.json') {
            $name = ($cacheList -split "`n" | Where-Object { $_ -match '\.json$' } | Select-Object -First 1).Trim()
            if ($name) {
                $cachedRaw = AdbText shell "run-as $Package cat files/transcripts/$name"
                if ($cachedRaw -match 'Offline transcript first line') { $downloaded = $true; break }
            }
        }
    }
    Expect-True "download-audio-saved" (($downloaded) -or ((AdbText shell "run-as $Package sh -c 'ls files/downloads/*.audio 2>/dev/null'") -match '\.audio')) "files/downloads 未出现 .audio"
    Expect-True "download-caches-remote-transcript" ($downloaded) "下载后 files/transcripts 未出现含 Offline transcript 的缓存: [$cachedRaw]"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "download-transcript-cached.png")

    # 断网（移除反向代理并停掉 mock）后重启，仍能读到缓存文字稿
    Adb reverse --remove "tcp:$Port"
    if ($server -and -not $server.HasExited) { Stop-Process -Id $server.Id -Force; $server = $null }
    Start-App
    Ensure-Library
    $t = Scroll-Find $ShowTitle 10
    Expect "offline-show-card-still-visible" @($ShowTitle) $t
    Tap-Text $ShowTitle
    Start-Sleep -Milliseconds 1100
    $t = Wait-Pattern "最新一集" 8
    Expect "offline-show-opened" @($ShowTitle, "最新一集", "缓存测试单集", "文字稿") $t
    Tap-Text "文字稿"
    $t = Wait-Pattern "已缓存的在线真实文字稿" 10
    Expect "offline-reader-uses-cached-transcript" @("文字稿", "*已缓存的在线真实文字稿*", "*Offline transcript first line.*", "*Second cached line.*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "download-transcript-offline-reader.png")
} finally {
    Adb reverse --remove "tcp:$Port" 2>$null
    if ($server -and -not $server.HasExited) { Stop-Process -Id $server.Id -Force -ErrorAction SilentlyContinue }
    Clean-App
}

Write-Host ""
Write-Host "download-transcript summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }