param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 单集分享面板验收（对齐原型 SHEETS.share）：
# 复制单集链接 → 剪贴板可粘贴真实音频 URL；复制当前位置 → 带 t=秒；生成分享卡 → 真实 PNG 落盘并拉起系统分享。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-share-sheet-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Clean-App { Adb shell pm clear $Package }
function Start-App {
    Clean-App
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/share-sheet-ui.xml
    & $AdbBin -s $Serial pull /sdcard/share-sheet-ui.xml $ui | Out-Null
    return [xml](Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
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
function Expect([string]$name, [string[]]$texts, [string[]]$all) {
    $missing = @($texts | Where-Object { $p = $_; -not ($all | Where-Object { $_ -like $p }) })
    if ($missing.Count -eq 0) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  missing=[$($missing -join ', ')]" }
}
function Expect-True([string]$name, [bool]$ok, [string]$detail = "") {
    if ($ok) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  $detail" }
}
function Capture([string]$name) {
    $remote = "/sdcard/myt-share-sheet.png"
    $local = Join-Path $outDir $name
    Adb shell screencap -p $remote
    & $AdbBin -s $Serial pull $remote $local | Out-Null
}
function Tap-Node([string]$attr, [string]$value, [bool]$pattern = $false) {
    $xml = Get-UiXml
    $nodes = $xml.SelectNodes("//node[@$attr]")
    $node = $nodes | Where-Object {
        if ($pattern) { $_.$attr -like $value } else { $_.$attr -eq $value }
    } | Select-Object -First 1
    if ($null -eq $node) { throw "$attr not found: $value" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Click-Text([string]$label) { Tap-Node "text" $label $false }
function Click-TextLike([string]$label) { Tap-Node "text" $label $true }
function Paste-Into-Search([string]$expectPattern, [string]$name) {
    Tap-Node "content-desc" "搜索*" $true
    Start-Sleep -Milliseconds 900
    $t = Wait-Pattern "搜索节目、单集、文字稿" 6
    if (-not ($t | Where-Object { $_ -like "搜索节目、单集、文字稿" })) {
        $t = Wait-Pattern "搜索节目、单集*" 4
    }
    Adb shell input keyevent 279; Start-Sleep -Milliseconds 900
    $t = Wait-Pattern $expectPattern 5
    Expect $name @($expectPattern) $t
    Tap-Node "content-desc" "关闭搜索" $false
    Start-Sleep -Milliseconds 900
    $t = Wait-Pattern "继续收听" 8
}
function Open-Share-Sheet {
    Adb shell input swipe 540 1751 540 1751 900
    $t = Wait-Pattern "查看节目" 8
    Start-Sleep -Milliseconds 400
    Click-Text "分享这一集"
    $t = Wait-Pattern "复制单集链接" 8
    return $t
}

try {
    Start-App
    $t = Wait-Pattern "播客" 10
    Expect "home-ready" @("播客") $t
    Adb shell input tap 915 1110; Start-Sleep -Milliseconds 1200
    $t = Wait-Pattern "最新一集" 10
    Expect "show-opened" @("SmartLess", "最新一集") $t
    Start-Sleep -Milliseconds 400
    Adb shell input tap 350 1182; Start-Sleep -Milliseconds 1500
    $t = Wait-Pattern "单集" 8
    Expect "episode-opened" @("单集", "播放", "读文字稿") $t
    Start-Sleep -Milliseconds 400
    Click-Text "播放"; Start-Sleep -Milliseconds 1800
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 800
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 1100
    $t = Wait-Pattern "继续收听" 8
    Expect "home-playing" @("播客", "继续收听") $t
    Start-Sleep -Milliseconds 400

    # 1. 分享面板四行齐全
    $t = Open-Share-Sheet
    Expect "share-sheet-rows" @("分享", "复制单集链接", "复制当前位置（*）", "系统分享", "生成分享卡") $t
    Start-Sleep -Milliseconds 400
    Capture "share-sheet.png"

    # 2. 复制单集链接 → 粘贴到搜索框可读到真实 http(s) 音频地址
    Click-Text "复制单集链接"; Start-Sleep -Milliseconds 800
    Paste-Into-Search "*simplecastaudio.com*" "copy-episode-link"

    # 3. 复制当前位置 → 链接带 t=秒 参数
    $t = Open-Share-Sheet
    Click-TextLike "复制当前位置（*）"; Start-Sleep -Milliseconds 800
    Paste-Into-Search "*t=*" "copy-position-with-timestamp"

    # 4. 生成分享卡 → PNG 落盘 + 拉起系统分享
    $t = Open-Share-Sheet
    Click-Text "生成分享卡"; Start-Sleep -Milliseconds 2200
    $resumed = (& $AdbBin -s $Serial shell dumpsys activity activities 2>&1 | Select-String 'topResumedActivity|mResumedActivity' | Select-Object -First 1) -join ''
    Expect-True "share-card-chooser-opened" ($resumed -notmatch 'com\.myt\.cover') "resumed=$resumed"
    Start-Sleep -Milliseconds 500
    Capture "share-card-chooser.png"
    Adb shell input keyevent 4; Start-Sleep -Milliseconds 800

    $listing = (& $AdbBin -s $Serial shell run-as $Package ls cache/share-cards 2>&1) -join "`n"
    $name = $null
    if ($listing -match '(share-[^\r\n]+\.png)') { $name = $Matches[1] }
    Expect-True "share-card-file-created" ($null -ne $name) "listing=$listing"
    if ($null -ne $name) {
        $sizeRaw = (& $AdbBin -s $Serial shell run-as $Package wc -c "cache/share-cards/$name" 2>&1) -join ' '
        $size = 0
        if ($sizeRaw -match '(\d+)') { $size = [int]$Matches[1] }
        Expect-True "share-card-png-size" ($size -gt 20000) "size=$size raw=$sizeRaw"
        $localCard = Join-Path $outDir "share-card.png"
        & $AdbBin -s $Serial exec-out run-as $Package cat "cache/share-cards/$name" > $localCard
        $raw = [System.IO.File]::ReadAllBytes($localCard)
        $valid = $raw.Length -gt 8 -and $raw[0] -eq 0x89 -and $raw[1] -eq 0x50 -and $raw[2] -eq 0x4E -and $raw[3] -eq 0x47
        Expect-True "share-card-valid-png" $valid "bytes=$($raw.Length)"
    }
} finally {
    Clean-App
}

Write-Host ""
Write-Host "share-sheet summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }