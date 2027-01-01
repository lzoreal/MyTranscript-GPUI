param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [string]$OutDir = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "out\mobile")
)

# 设置 → AI 接口 → 缓存面板验收（对齐原型 SHEETS.cache）：
#   展示文字稿/译文缓存与封面临时文件的真实占用；清空缓存真实删除两类文件并保留下载音频。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-cache-panel-ui.xml"
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Clean-App {
    Adb shell pm clear $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/cache-panel-ui.xml
    & $AdbBin -s $Serial pull /sdcard/cache-panel-ui.xml $ui | Out-Null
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
function Tap-Text([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "text not found: $label" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Desc([string]$label) {
    $xml = Get-UiXml
    $node = $xml.SelectNodes('//node[@content-desc]') | Where-Object { $_.'content-desc' -eq $label } | Select-Object -First 1
    if ($null -eq $node) { throw "desc not found: $label" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Run-As([string]$cmd) {
    return ((& $AdbBin -s $Serial shell "run-as $Package sh -c '$cmd'") -join "`n")
}
function Capture([string]$name) {
    Adb shell screencap -p /sdcard/cache-panel.png
    & $AdbBin -s $Serial pull /sdcard/cache-panel.png (Join-Path $OutDir $name) | Out-Null
}
function Open-CacheSheet {
    Start-App
    $t = Wait-Pattern "播客" 10
    Tap-Desc "设置"; Start-Sleep -Milliseconds 800
    $t = Wait-Pattern "AI 接口" 8
    Tap-Text "AI 接口"; Start-Sleep -Milliseconds 600
    $t = Wait-Pattern "本地能力" 8
    Tap-Text "缓存"; Start-Sleep -Milliseconds 800
    return (Wait-Pattern "清空缓存" 8)
}

try {
    Clean-App
    # 先启动一次让仓库建好 files 子目录，再种入可精确断言大小的缓存文件与一份“已下载音频”。
    Start-App
    Adb shell am force-stop $Package
    $seed = Run-As "mkdir -p files/transcripts files/transcripts_asr files/covers files/downloads; head -c 2048 /dev/zero > files/transcripts/t1.json; head -c 1024 /dev/zero > files/transcripts_asr/a1.json; head -c 3072 /dev/zero > files/covers/remote-abc.img; head -c 999 /dev/zero > files/covers/remote-tmp.img.tmp; head -c 777 /dev/zero > files/downloads/keep.bin; echo seeded"
    if ($seed -notmatch "seeded") { throw "seed failed: $seed" }

    $t = Open-CacheSheet
    Expect "cache-sheet-opened" @("缓存", "磁盘占用", "文字稿 / 译文缓存", "封面临时文件", "清空缓存") $t
    Expect "cache-real-sizes" @("2 个 · 3.0 KB", "1 张 · 3.0 KB", "*真实文件统计*") $t
    Capture "settings-cache.png"

    $before = Run-As "ls files/transcripts files/transcripts_asr files/covers"
    if (($before -match "t1\.json") -and ($before -match "a1\.json") -and ($before -match "remote-abc\.img")) {
        $script:pass++; Write-Host "PASS  cache-files-seeded-before-clear"
    } else { $script:fail++; Write-Host "FAIL  cache-files-seeded-before-clear  [$before]" }

    Tap-Text "清空缓存"; Start-Sleep -Milliseconds 1500
    $t = Wait-Pattern "0 个 · 0 B" 6
    Expect "cache-cleared-shows-zero" @("0 个 · 0 B", "0 张 · 0 B", "清空缓存") $t

    $after = Run-As "ls files/transcripts files/transcripts_asr files/covers"
    if (($after -notmatch "t1\.json") -and ($after -notmatch "a1\.json") -and ($after -notmatch "remote-abc\.img") -and ($after -notmatch "remote-tmp")) {
        $script:pass++; Write-Host "PASS  cache-files-deleted"
    } else { $script:fail++; Write-Host "FAIL  cache-files-deleted  [$after]" }

    $keep = Run-As "cat files/downloads/keep.bin | wc -c"
    if ($keep -match "777") { $script:pass++; Write-Host "PASS  downloaded-audio-preserved" }
    else { $script:fail++; Write-Host "FAIL  downloaded-audio-preserved  [$keep]" }
    Capture "settings-cache-cleared.png"
} finally {
    Clean-App
}

Write-Host ""
Write-Host "cache-panel summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }