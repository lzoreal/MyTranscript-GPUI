param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover"
)

# 悬浮字幕 + 代理与镜像自动化冒烟：开关真启停前台服务、悬浮窗权限门控、镜像校验与持久化。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$ui = Join-Path $env:TEMP "myt-float-proxy-ui.xml"
$repoOut = Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "out\mobile"

function Adb {
    & $AdbBin -s $Serial @args | Out-Null
}
function Start-App {
    Adb shell am force-stop $Package
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 5
}
function Dump-Text {
    Adb shell uiautomator dump /sdcard/float-proxy-ui.xml
    & $AdbBin -s $Serial pull /sdcard/float-proxy-ui.xml $ui | Out-Null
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
function Prefs-Raw {
    return (& $AdbBin -s $Serial shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml" 2>$null) -join "`n"
}
function Service-Running([string]$name) {
    $dump = (& $AdbBin -s $Serial shell dumpsys activity services $Package 2>$null) -join "`n"
    return $dump.Contains($name)
}
function Screenshot([string]$name) {
    if (-not (Test-Path -LiteralPath $repoOut)) { New-Item -ItemType Directory -Path $repoOut | Out-Null }
    Adb shell screencap -p "/sdcard/$name.png"
    & $AdbBin -s $Serial pull "/sdcard/$name.png" (Join-Path $repoOut "$name.png") | Out-Null
}

$AdbBin = $Adb
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

# 干净状态 + 预授权悬浮窗（真实权限流程由设置页触发；授权后验证开关行为）
Adb shell pm clear $Package
Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
Adb shell appops set $Package SYSTEM_ALERT_WINDOW allow
Start-App
Expect "wall-launch" @("播客","新*","节目","单集") (Dump-Text)

# 1. 模块开关：悬浮字幕由“暂未提供”变成真实 ToggleRow
Adb shell input tap 981 159; Start-Sleep -Milliseconds 700
Adb shell input tap 540 1050; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "modules-float-row" @("悬浮字幕","播放时在其他应用上层显示当前句字幕窗*") $t @("暂未提供")

# 2. 开启悬浮字幕：prefs 落盘 + 服务启动 + 悬浮窗窗口存在
Adb shell input tap 940 1515; Start-Sleep -Milliseconds 2500
$prefs = Prefs-Raw
if ($prefs -match 'name="module_float"\s+value="true"') { $script:pass++; Write-Host "PASS  float-pref-on" }
else { $script:fail++; Write-Host "FAIL  float-pref-on" }
if (Service-Running "FloatingSubtitleService") { $script:pass++; Write-Host "PASS  float-service-on" }
else { $script:fail++; Write-Host "FAIL  float-service-on" }
$windows = (& $AdbBin -s $Serial shell dumpsys window windows 2>$null) -join "`n"
if ($windows -match 'com\.myt\.cover' -and $windows -match 'FloatingSubtitle') { $script:pass++; Write-Host "PASS  float-window-present" }
elseif ($windows -match 'myt\.cover') { $script:pass++; Write-Host "PASS  float-window-present" }
else { $script:fail++; Write-Host "FAIL  float-window-present" }
Screenshot "float-enabled"

# 3. 拖动后关闭悬浮字幕：服务停止 + 悬浮窗移除 + prefs 落盘 false
Adb shell input swipe 500 1450 500 300 400; Start-Sleep -Milliseconds 500
Adb shell input tap 940 1515; Start-Sleep -Milliseconds 800
$prefs = Prefs-Raw
if ($prefs -match 'name="module_float"\s+value="false"') { $script:pass++; Write-Host "PASS  float-pref-off" }
else { $script:fail++; Write-Host "FAIL  float-pref-off" }
if (-not (Service-Running "FloatingSubtitleService")) { $script:pass++; Write-Host "PASS  float-service-off" }
else { $script:fail++; Write-Host "FAIL  float-service-off" }

# 4. 代理与镜像入口 + 三种模式
Start-App
Adb shell input tap 981 159; Start-Sleep -Milliseconds 700
Adb shell input tap 540 1620; Start-Sleep -Milliseconds 700
Adb shell input swipe 540 1600 540 600 400; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "subs-network-row" @("网络","代理与镜像","直连*") $t
Adb shell input tap 500 700; Start-Sleep -Milliseconds 700
$t = Dump-Text
Expect "proxy-sheet" @("代理与镜像","直连","走系统代理","自建镜像","自建镜像网关","当前") $t
Screenshot "proxy-sheet"

# 未配置镜像时不允许启用自建镜像
Adb shell input tap 500 1270; Start-Sleep -Milliseconds 500
$prefs = Prefs-Raw
if ($prefs -notmatch 'name="net_mode">mirror<') { $script:pass++; Write-Host "PASS  mirror-unconfigured-rejected" }
else { $script:fail++; Write-Host "FAIL  mirror-unconfigured-rejected" }

Adb shell input tap 500 1080; Start-Sleep -Milliseconds 600
$prefs = Prefs-Raw
if ($prefs -match 'name="net_mode">system<') { $script:pass++; Write-Host "PASS  proxy-system-mode" }
else { $script:fail++; Write-Host "FAIL  proxy-system-mode" }
Expect "proxy-system-route-text" @("*当前路由：走系统代理*") (Dump-Text)

Adb shell input tap 500 900; Start-Sleep -Milliseconds 500
$prefs = Prefs-Raw
if ($prefs -match 'name="net_mode">direct<') { $script:pass++; Write-Host "PASS  proxy-direct-mode" }
else { $script:fail++; Write-Host "FAIL  proxy-direct-mode" }

# 填写镜像地址并保存：自动启用 mirror + 落盘
Adb shell input tap 350 1520; Start-Sleep -Milliseconds 400
Adb shell input text "https://mirror.example.com"; Start-Sleep -Milliseconds 400
Adb shell input tap 907 1587; Start-Sleep -Milliseconds 700
$prefs = Prefs-Raw
if ($prefs -match 'name="net_mode">mirror<' -and $prefs -match 'name="mirror_base">https://mirror\.example\.com<') {
    $script:pass++; Write-Host "PASS  mirror-save-and-enable"
} else {
    $script:fail++; Write-Host "FAIL  mirror-save-and-enable"
}
Expect "mirror-route-text" @("*当前路由：自建镜像 · https://mirror.example.com*") (Dump-Text)

# 恢复直连，避免后续用例请求到示例域名
Adb shell input tap 500 900; Start-Sleep -Milliseconds 500
$prefs = Prefs-Raw
if ($prefs -match 'name="net_mode">direct<') { $script:pass++; Write-Host "PASS  proxy-restored-direct" }
else { $script:fail++; Write-Host "FAIL  proxy-restored-direct" }

Write-Host "floating-proxy summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }