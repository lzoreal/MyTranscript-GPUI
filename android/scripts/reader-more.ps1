param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 阅读页「更多文字稿操作」验收：对齐原型 rdmore（阅读设置 / 离线转写 / 复制全文 / 导出文字稿 / 书签列表）
#   1) SmartLess 内置真实稿进入阅读页，更多面板列齐 6 项；
#   2) 复制全文真正写入剪贴板（在查找框粘贴验证）；
#   3) 导出 SRT / JSON 经系统保存器真实落盘，文件头/JSON 字段正确。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-reader-more-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$exportSrt = "/sdcard/Download/_RE-RELEASE_ Bill Hader_.srt"
$exportJson = "/sdcard/Download/_RE-RELEASE_ Bill Hader_.json"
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
    Adb shell uiautomator dump /sdcard/reader-more-ui.xml
    & $AdbBin -s $Serial pull /sdcard/reader-more-ui.xml $ui | Out-Null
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
function Wait-NodeDesc([string]$label, [int]$seconds = 8) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        if ($null -ne (Find-Node -desc $label)) { return $true }
        Start-Sleep -Milliseconds 400
    } while ((Get-Date) -lt $until)
    return $false
}
function Open-Reader {
    Start-App
    $t = Wait-Pattern "播客" 10
    Adb shell input tap 915 1110
    Start-Sleep -Milliseconds 1200
    $t = Wait-Pattern "最新一集" 10
    Adb shell input tap 350 1182
    $t = Wait-Pattern "读文字稿" 10
    Tap-Text "读文字稿"
    return (Wait-Pattern "本地真实文字稿" 10)
}
function Save-Export([string]$formatLabel) {
    Tap-Desc "更多文字稿操作"
    $t = Wait-Pattern "导出文字稿" 6
    Tap-Text "导出文字稿"
    $t = Wait-Pattern "选择格式" 6
    Expect "export-sheet-for-$formatLabel" @("导出文字稿", "选择格式", "SRT 字幕", "JSON 数据") $t
    Tap-Text $formatLabel
    Start-Sleep -Seconds 2
    $pickerText = Dump-Text
    if ($pickerText -contains "保存") {
        Tap-Text "保存"
        Start-Sleep -Seconds 2
    }
}

try {
    Clean-App
    Adb shell "rm -f '$exportSrt' '$exportJson'"
    $t = Open-Reader
    Expect "reader-opened" @("文字稿", "*本地真实文字稿*", "Are you prepared to have your mind expanded*") $t

    # 0. 迷你播放条：上一集 / 回退 15 秒 / 播放暂停 / 下一集 + 进度与时间轨道
    $miniXml = Get-UiXml
    $miniDesc = @($miniXml.SelectNodes('//node[@content-desc]') | ForEach-Object { $_.'content-desc' })
    $miniText = @($miniXml.SelectNodes('//node[@text]') | ForEach-Object { $_.text })
    Expect-True "reader-mini-transport" (
        ($miniDesc -contains "迷你播放条") -and
        ($miniDesc -contains "上一集") -and
        ($miniDesc -contains "回退 15 秒") -and
        ($miniDesc -contains "下一集") -and
        (($miniDesc -contains "播放") -or ($miniDesc -contains "暂停"))
    ) "desc=[$($miniDesc -join ', ')]"
    Expect-True "reader-mini-track" ([bool]($miniText | Where-Object { $_ -match '^\d+:\d+(:\d+)? / \d+:\d+(:\d+)?$' })) "texts=[$($miniText -join ', ')]"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "reader-mini-player.png")

    # 1. 二级工具行可收起/展开：收起后只留入口，再展开恢复工具 chips
    Expect "reader-tools-expanded" @("工具 · 收起", "精听", "查词", "摘录当前句") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "reader-tools-expanded.png")
    Tap-Text "工具 · 收起"
    Start-Sleep -Milliseconds 500
    $t = Wait-Pattern "工具 · 展开" 5
    Expect "reader-tools-collapsed" @("工具 · 展开", "文字稿", "*本地真实文字稿*") $t @("精听", "查词", "摘录当前句", "复读当前句")
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "reader-tools-collapsed.png")
    Tap-Text "工具 · 展开"
    Start-Sleep -Milliseconds 500
    $t = Wait-Pattern "工具 · 收起" 5
    Expect "reader-tools-reexpanded" @("工具 · 收起", "精听", "查词", "摘录当前句") $t

    # 1. 更多面板：原型 rdmore 六项全部到位
    $ok = Wait-NodeDesc "更多文字稿操作" 6
    Expect-True "reader-more-button-visible" $ok "找不到 content-desc=更多文字稿操作"
    Tap-Desc "更多文字稿操作"
    $t = Wait-Pattern "复制全文" 6
    Expect "reader-more-sheet" @(
        "文字稿", "本集文字稿", "复制全文", "*段 · *", "导出文字稿", "SRT 字幕 / JSON 数据",
        "书签列表", "*条", "阅读设置", "离线转写（Vosk）", "重新加载文字稿"
    ) $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "reader-more.png")

    # 2. 复制全文：真实写入系统剪贴板，在查找框粘贴验证首句
    Tap-Text "复制全文"
    Start-Sleep -Milliseconds 600
    Tap-Desc "在本集里查找"
    Start-Sleep -Milliseconds 800
    $xml = Get-UiXml
    $edit = $xml.SelectNodes('//node[@class="android.widget.EditText"]') | Select-Object -First 1
    if ($null -eq $edit) { throw "阅读页查找输入框未找到" }
    Tap-Bounds $edit
    Start-Sleep -Milliseconds 300
    Adb shell input keyevent 279
    Start-Sleep -Milliseconds 700
    $t = Wait-Pattern "Are you prepared to have your mind expanded*" 6
    Expect "copy-all-clipboard-pasted-first-line" @("Are you prepared to have your mind expanded*") $t
    Tap-Text "关闭"
    Start-Sleep -Milliseconds 500

    # 3. 导出 SRT：系统保存器真实落盘 + 标准 cue 头
    Save-Export "SRT 字幕"
    $srtHead = AdbText shell "head -c 160 '$exportSrt'"
    Expect-True "srt-export-saved" ($srtHead -match '^1\r?\n00:00:01,040 --> 00:00:14,380\r?\nAre you prepared') "SRT 文件头: [$srtHead]"
    $srt = Wait-Pattern "文字稿" 8
    Expect "back-to-reader-after-srt" @("文字稿", "*本地真实文字稿*") $srt

    # 4. 导出 JSON：系统保存器真实落盘 + JSON 字段
    Save-Export "JSON 数据"
    $jsonHead = AdbText shell "head -c 360 '$exportJson'"
    Expect-True "json-export-saved" (($jsonHead -match '"version":\s*1') -and ($jsonHead -match '"bilingual":\s*true') -and ($jsonHead -match '"text":\s*"Are you prepared')) "JSON 文件头: [$jsonHead]"
    $json = Wait-Pattern "文字稿" 8
    Expect "back-to-reader-after-json" @("文字稿", "*本地真实文字稿*") $json
} finally {
    Adb shell "rm -f '$exportSrt' '$exportJson'" 2>$null
    Clean-App
}

Write-Host ""
Write-Host "reader-more summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }