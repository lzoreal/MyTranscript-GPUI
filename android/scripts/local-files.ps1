param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 本地文件验收：空态 -> 注入本机音频与预置 Vosk 模型 -> 列表 -> 真实离线批量转写 -> 文字稿落盘 -> 重启保留 -> 移除清理。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-local-ui.xml"
$prefsTmp = Join-Path $env:TEMP "myt-local-prefs.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
$modelZip = Join-Path $repo "out\vosk-model-small-en-us-0.15.zip"
$speechWav = Join-Path $repo "out\probe\legacy\asr-test.wav"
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
    Adb shell uiautomator dump /sdcard/local-ui.xml
    & $AdbBin -s $Serial pull /sdcard/local-ui.xml $ui | Out-Null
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
function Tap-Text([string]$label) { Tap-Node (Find-Node $label) }
function Shot([string]$name) {
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir $name)
}
function Open-Local-Files {
    Adb shell input tap 828 156
    Start-Sleep -Milliseconds 900
    Tap-Text "全部功能"
    Start-Sleep -Milliseconds 900
    Tap-Text "本地文件"
    Start-Sleep -Milliseconds 1000
}
function Wait-Text([string]$pattern, [int]$seconds) {
    $deadline = (Get-Date).AddSeconds($seconds)
    while ((Get-Date) -lt $deadline) {
        $t = Dump-Text
        if (@($t | Where-Object { $_ -like $pattern }).Count -gt 0) { return $t }
        Start-Sleep -Milliseconds 700
    }
    return (Dump-Text)
}

if (-not (Test-Path -LiteralPath $modelZip)) { throw "missing cached model: $modelZip" }
if (-not (Test-Path -LiteralPath $speechWav)) { throw "missing speech fixture: $speechWav" }

# 1. 干净安装：我的 -> 全部功能 -> 本地文件空态
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Start-App
Open-Local-Files
$t = Dump-Text
Expect "local-empty" @("本地文件", "导入音频", "批量转写", "还没有导入本地文件。", "本地文件不经过服务器*") $t
Shot "local-empty.png"

# 2. 预置 Vosk 模型并把真实语音样例放入应用私有目录，注入一条待转写本地文件
Adb shell am force-stop $Package
& $AdbBin -s $Serial push $modelZip /data/local/tmp/vosk.zip | Out-Null
Adb shell "rm -rf /data/local/tmp/vosk-extract; mkdir -p /data/local/tmp/vosk-extract; cd /data/local/tmp/vosk-extract; unzip -q /data/local/tmp/vosk.zip"
Start-Sleep -Seconds 8
Adb shell "run-as $Package sh -c 'mkdir -p files/vosk/model files/local_audio files/local_transcripts && cp -r /data/local/tmp/vosk-extract/vosk-model-small-en-us-0.15/. files/vosk/model/'"
& $AdbBin -s $Serial push $speechWav /data/local/tmp/myt-local-speech.wav | Out-Null
Adb shell "run-as $Package cp /data/local/tmp/myt-local-speech.wav files/local_audio/local-seed.wav"
$audioPath = "/data/user/0/$Package/files/local_audio/local-seed.wav"
$txPath = "/data/user/0/$Package/files/local_transcripts/local-seed.json"
$nowMs = [DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()
$localJson = '[{"id":"local-seed","name":"离线转写测试.wav","path":"' + $audioPath + '","dur":8000,"done":false,"tx":"","at":' + $nowMs + '}]'
& $AdbBin -s $Serial exec-out run-as $Package cat shared_prefs/myt_cover_prefs.xml > $prefsTmp
$xml = Get-Content -Raw -Encoding UTF8 -LiteralPath $prefsTmp
$xml = $xml -replace '</map>', ('    <string name="local_files">' + [System.Security.SecurityElement]::Escape($localJson) + "</string>`n</map>")
Set-Content -LiteralPath $prefsTmp -Value $xml -Encoding UTF8 -NoNewline
& $AdbBin -s $Serial push $prefsTmp /data/local/tmp/myt-local-prefs.xml | Out-Null
Adb shell "run-as $Package cp /data/local/tmp/myt-local-prefs.xml shared_prefs/myt_cover_prefs.xml"
Start-App
Open-Local-Files
$t = Dump-Text
Expect "local-row-pending" @("离线转写测试.wav", "0 分钟 · 待转写") $t
Shot "local-pending.png"

# 3. 批量转写：真实 Vosk 产出文字稿，列表行变已转写
Tap-Text "批量转写"
$t = Wait-Text "*已转写*" 40
Expect "local-row-done" @("离线转写测试.wav", "*· 已转写") $t
Shot "local-done.png"
$tx = (& $AdbBin -s $Serial shell "run-as $Package cat files/local_transcripts/local-seed.json").Trim()
Expect-True "local-transcript-real-text" ($tx -match 'offline transcription engine' -and $tx -match 'welcome to the show') "tx=$($tx.Substring(0, [Math]::Min(120, $tx.Length)))"
$pref = ((& $AdbBin -s $Serial shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml") -join "`n")
Expect-True "local-done-persisted" ($pref -match '&quot;done&quot;:true' -and $pref -match 'local-seed\.json') "prefs missing done/transcript"

# 4. 重启后仍显示已转写
Start-App
Open-Local-Files
Expect "local-done-after-restart" @("离线转写测试.wav", "*· 已转写") (Dump-Text)

# 5. 点 × 移除：回到空态，音频与文字稿一并清理
Adb shell input tap 966 534
Start-Sleep -Milliseconds 1000
Expect "local-removed-empty" @("还没有导入本地文件。") (Dump-Text) @("离线转写测试.wav")
Shot "local-empty-after-remove.png"
$left = ("$((& $AdbBin -s $Serial shell "run-as $Package sh -c 'ls files/local_audio; ls files/local_transcripts'") -join ' ')").Trim()
Expect-True "local-files-cleaned" ([string]::IsNullOrWhiteSpace($left)) "left=$left"
Adb shell am force-stop $Package

Write-Host ""
Write-Host "SUMMARY local-files  pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }