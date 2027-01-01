param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 收听模式验收：全部功能入口 -> 收听模式说明 + 当前单集播放键/进度 + 回到播客；无当前单集时给出空态。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-listening-ui.xml"
$outDir = Join-Path (Split-Path (Split-Path $PSScriptRoot -Parent) -Parent) "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Get-UiXml {
    Adb shell uiautomator dump /sdcard/listening-ui.xml
    & $AdbBin -s $Serial pull /sdcard/listening-ui.xml $ui | Out-Null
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
function Open-Listening {
    Adb shell input tap 828 156
    Start-Sleep -Milliseconds 900
    Tap-Text "全部功能"
    Start-Sleep -Milliseconds 900
    Adb shell input swipe 540 1500 540 700 300
    Start-Sleep -Milliseconds 500
    Tap-Text "收听模式"
    Start-Sleep -Milliseconds 1000
}

# 1. 有上次选中单集：显示标题、节目名、时间与播放键，点击返回播客
Start-App
Open-Listening
$t = Dump-Text
Expect "listening-current" @("收听模式", "收听模式：只留播放键与进度，其余界面收起，适合走路或通勤时听。", "How We Met Under the Table*", "How We Made Your Mother", "回到播客", "0:00") $t
Shot "listening-mode.png"
Tap-Text "回到播客"
Start-Sleep -Milliseconds 1000
Expect "listening-back-to-wall" @("播客", "节目") (Dump-Text) @("收听模式")

# 2. 返回后不残留收听模式页
Expect "listening-back-once" @("播客", "节目") (Dump-Text) @("收听模式")
Adb shell am force-stop $Package

Write-Host ""
Write-Host "SUMMARY listening-mode  pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }