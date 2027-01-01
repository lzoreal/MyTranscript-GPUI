param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [string]$TestKey = "AIzaSyTestKey1234567890abcd",
    [int]$TimeoutSeconds = 75,
    [switch]$KeepData
)

# 设置 → AI 接口 → 在线模型（Gemini）验收（不依赖真实 API Key）：
#   1) 冷启动进入在线模型面板，密码框掩码输入，不在 UI 树泄露明文；
#   2) 格式非法的 Key 被拒绝且不落盘；
#   3) 保存假 Key 后只显示「已配置 · …末四位」，shared_prefs 只出现 AES-GCM 密文；
#   4) 冷启动后可解密恢复状态（仍只显示末四位）；
#   5) 模型切换写盘并可切回；
#   6) 点「测试连接」走真实 Gemini 端点请求（假 Key 预期失败，展示中文失败提示、不崩、不泄露 Key）；
#   7) 清除密钥后回「未配置」，密文清空。
# 模拟器需要能访问公网（或失败也应给出网络错误提示）。脚本默认清理应用数据，便于之后跑 state-matrix。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-ai-settings-ui.xml"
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
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 6
}
function Clean-App {
    Adb shell pm clear $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
}
function Get-UiRaw {
    Adb shell uiautomator dump /sdcard/ai-ui.xml
    & $AdbBin -s $Serial pull /sdcard/ai-ui.xml $ui | Out-Null
    return (Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
}
function Get-UiXml {
    return [xml](Get-UiRaw)
}
function Dump-Text {
    $xml = Get-UiXml
    return @($xml.SelectNodes('//node[@text]') | ForEach-Object { $_.text } | Where-Object { $_ })
}
function Expect-True([string]$name, [bool]$ok, [string]$detail = "") {
    if ($ok) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  $detail" }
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
    Tap-Bounds (Find-Node -text $label)
}
function Tap-Desc([string]$label) {
    Tap-Bounds (Find-Node -desc $label)
}
function Tap-Edit {
    $xml = Get-UiXml
    $edit = $xml.SelectNodes('//node[@class="android.widget.EditText"]') | Select-Object -First 1
    Tap-Bounds $edit
}
function Wait-Pattern([string]$pattern, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        Start-Sleep -Milliseconds 800
    } while ((Get-Date) -lt $until)
    return (Dump-Text)
}
function Wait-GoneText([string]$label, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if (-not ($t | Where-Object { $_ -eq $label })) { return $true }
        Start-Sleep -Milliseconds 500
    } while ((Get-Date) -lt $until)
    return $false
}
function Prefs-Raw {
    return (AdbText shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml")
}
function Pref-Value([string]$name) {
    $raw = Prefs-Raw
    if ($raw -match "<string name=`"$([regex]::Escape($name))`">([^<]*)</string>") {
        return [System.Net.WebUtility]::HtmlDecode($Matches[1])
    }
    return $null
}
function Open-AiSheet {
    # 从封面墙冷启动位置进入：设置 → AI 接口 → 在线模型服务
    Start-Sleep -Milliseconds 600
    if (-not (Find-Node -desc "设置")) {
        Start-Sleep -Milliseconds 1000
    }
    Tap-Desc "设置"
    $t = Wait-Pattern "AI 接口" 8
    if (-not ($t | Where-Object { $_ -eq "AI 接口" })) { throw "设置页未找到 AI 接口" }
    Tap-Text "AI 接口"
    $t = Wait-Pattern "在线模型服务" 8
    if (-not ($t | Where-Object { $_ -eq "在线模型服务" })) { throw "AI 接口面板未找到在线模型服务" }
    Tap-Text "在线模型服务"
    $t = Wait-Pattern "在线模型 · Gemini" 8
    if (-not ($t | Where-Object { $_ -eq "在线模型 · Gemini" })) { throw "在线模型面板未打开" }
    Start-Sleep -Milliseconds 500
    return (Dump-Text)
}
function Scroll-Sheet-Find([string]$pattern, [int]$maxSwipes = 6) {
    for ($i = 0; $i -le $maxSwipes; $i++) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        if ($i -lt $maxSwipes) {
            Adb shell input swipe 540 1500 540 650 320
            Start-Sleep -Milliseconds 550
        }
    }
    return (Dump-Text)
}

$exitCode = 0
try {
    if (-not $KeepData) { Clean-App }
    Start-App

    # 1. 冷启动默认态：设置 → AI 接口 摘要显示未配置
    $t = Dump-Text
    Expect "wall-launch" @("播客") $t
    Tap-Desc "设置"
    $t = Wait-Pattern "AI 接口" 8
    Expect "settings-ai-row-unconfigured" @("AI 接口", "*在线模型 未配置*") $t

    # 2. 打开在线模型面板：密码输入框 + 未配置态
    Tap-Text "AI 接口"
    $t = Wait-Pattern "在线模型服务" 8
    Expect "study-sheet-unconfigured" @("在线模型服务", "未配置", "本地 ASR 模型", "AI 学习卡片") $t
    Tap-Text "在线模型服务"
    $t = Wait-Pattern "在线模型 · Gemini" 8
    Expect "gemini-sheet-opened" @("在线模型 · Gemini", "API Key", "未配置在线模型", "gemini-2.5-flash", "gemini-2.5-pro", "gemini-2.0-flash") $t
    $xml = Get-UiXml
    $edit = $xml.SelectNodes('//node[@class="android.widget.EditText"]') | Select-Object -First 1
    Expect-True "key-input-password-mask" ($null -ne $edit -and $edit.password -eq "true") "找不到 password=true 的 EditText"
    $rawUi = Get-UiRaw
    Expect-True "initial-ui-has-no-key" (-not $rawUi.Contains($TestKey)) "初始界面出现明文 Key"

    # 3. 非法 Key 被拒绝：不写盘、不变成已配置
    Tap-Edit
    Start-Sleep -Milliseconds 300
    Adb shell input text "abc"
    Start-Sleep -Milliseconds 300
    Tap-Text "保存"
    Start-Sleep -Milliseconds 600
    $t = Dump-Text
    Expect-True "invalid-key-rejected-still-unconfigured" (@($t | Where-Object { $_ -eq "未配置在线模型" }).Count -gt 0) "非法 Key 保存后不应变为已配置"
    $prefCipherBad = Pref-Value "ai_key_cipher"
    Expect-True "invalid-key-not-persisted" ([string]::IsNullOrEmpty($prefCipherBad)) "非法 Key 写入了 ai_key_cipher=[$prefCipherBad]"
    # 清空 abc（3 个删除键）
    Tap-Edit
    Start-Sleep -Milliseconds 250
    1..3 | ForEach-Object { Adb shell input keyevent 67; Start-Sleep -Milliseconds 120 }
    Start-Sleep -Milliseconds 250

    # 4. 输入测试 Key：界面仅显示圆点；保存后只显示末四位
    Adb shell input text $TestKey
    Start-Sleep -Milliseconds 400
    $xml = Get-UiXml
    $edit = $xml.SelectNodes('//node[@class="android.widget.EditText"]') | Select-Object -First 1
    $editText = if ($edit) { [string]$edit.text } else { "" }
    $rawUi = Get-UiRaw
    Expect-True "input-field-masked-dots" ($editText -match '^[•●*\.]+$' -and $editText.Length -gt 4) "EditText text=[$editText]"
    Expect-True "input-ui-not-leak-key" (-not $rawUi.Contains($TestKey)) "UI XML 出现明文 Key"
    Tap-Text "保存"
    $last4 = $TestKey.Substring($TestKey.Length - 4)
    $mask = "已配置 · …$last4"
    $t = Wait-Pattern "*$mask*" 6
    Expect "saved-masked-status" @("*$mask*", "*gemini-2.5-flash*") $t
    $rawUi = Get-UiRaw
    Expect-True "saved-ui-not-leak-key" (-not $rawUi.Contains($TestKey) -and -not $rawUi.Contains($TestKey.Substring(0, 12))) "保存后 UI 泄露了 Key 片段"
    $cipher = Pref-Value "ai_key_cipher"
    Expect-True "cipher-persisted" (($null -ne $cipher) -and $cipher.Length -ge 32) "ai_key_cipher 长度不足或为空: [$cipher]"
    Expect-True "cipher-not-plaintext" ($cipher -ne $TestKey -and -not $cipher.Contains("AIza") -and -not $cipher.Contains($TestKey.Substring(0, 12))) "ai_key_cipher 疑似明文"
    $prefsRaw = Prefs-Raw
    Expect-True "prefs-no-plaintext-key" (-not $prefsRaw.Contains($TestKey) -and -not $prefsRaw.Contains("AIza")) "shared_prefs 中出现明文 Key 前缀"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-settings.png")

    # 5. 冷启动后仍能从 Keystore 解密恢复（界面仍只显示末四位）
    Start-App
    $t = Open-AiSheet
    Expect "restart-restores-config" @("*$mask*", "*gemini-2.5-flash*") $t
    $xml = Get-UiXml
    $edit = $xml.SelectNodes('//node[@class="android.widget.EditText"]') | Select-Object -First 1
    Expect-True "restart-key-input-empty" ($null -ne $edit -and [string]::IsNullOrEmpty([string]$edit.text)) "重启后输入框仍残留内容"
    $rawUi = Get-UiRaw
    Expect-True "restart-ui-not-leak-key" (-not $rawUi.Contains($TestKey)) "重启后 UI 出现明文 Key"

    # 6. 模型切换写盘，再切回默认
    Tap-Text "gemini-2.5-pro"
    Start-Sleep -Milliseconds 600
    Expect-True "switch-model-pro-persisted" ((Pref-Value "ai_model") -eq "gemini-2.5-pro") "ai_model=[$(Pref-Value 'ai_model')]"
    $t = Dump-Text
    $statusLine = @($t | Where-Object { $_ -match '^已配置 · …' }) | Select-Object -First 1
    Expect-True "switch-model-ui-updated" (($null -ne $statusLine) -and ($statusLine -like "*gemini-2.5-pro*")) "切换后状态行未显示新模型: [$statusLine]"
    Tap-Text "gemini-2.5-flash"
    Start-Sleep -Milliseconds 600
    Expect-True "switch-model-flash-persisted" ((Pref-Value "ai_model") -eq "gemini-2.5-flash") "ai_model=[$(Pref-Value 'ai_model')]"

    # 7. 滚动到连接测试：用假 Key 走真实 Gemini 端点，预期失败提示且不泄露 Key
    $t = Scroll-Sheet-Find "测试连接" 5
    Expect "connection-test-row-visible" @("测试连接", "测试", "*连接测试*") $t
    Tap-Text "测试连接"
    Start-Sleep -Milliseconds 500
    $t = Dump-Text
    $sawTesting = @($t | Where-Object { $_ -like "测试中*" }).Count -gt 0
    $end = (Get-Date).AddSeconds($TimeoutSeconds)
    $done = $false
    while ((Get-Date) -lt $end) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like "连接成功*" -or $_ -like "连接失败*" }) { $done = $true; break }
        Start-Sleep -Milliseconds 1200
    }
    Expect-True "connection-test-finishes" ($done -or $sawTesting) "测试连接在 ${TimeoutSeconds}s 内没有结束且未见测试中状态"
    $resultLine = @($t | Where-Object { $_ -like "连接失败*" -or $_ -like "连接成功*" }) | Select-Object -First 1
    Expect-True "fake-key-rejected-with-readable-error" (($resultLine -like "连接失败*") -and ($resultLine -match 'Gemini')) "测试结果: [$resultLine]"
    $rawUi = Get-UiRaw
    Expect-True "connection-error-not-leak-key" (-not $rawUi.Contains($TestKey)) "连接测试错误文本泄露了 Key"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-settings-test.png")

    # 8. 清除密钥：回到未配置，密文清空
    Adb shell input swipe 540 700 540 1600 320
    Start-Sleep -Milliseconds 450
    $t = Scroll-Sheet-Find "清除密钥" 3
    if (-not ($t | Where-Object { $_ -eq "清除密钥" })) {
        Adb shell input swipe 540 700 540 1650 320
        Start-Sleep -Milliseconds 450
    }
    Tap-Text "清除密钥"
    $t = Wait-Pattern "未配置在线模型" 6
    Expect "clear-key-ui-unconfigured" @("未配置在线模型") $t
    $rawUi = Get-UiRaw
    Expect-True "clear-key-masked-gone" (-not ($rawUi.Contains($mask))) "清除后界面仍显示已配置掩码"
    $prefsRaw = Prefs-Raw
    $cipherAfterClear = Pref-Value "ai_key_cipher"
    Expect-True "clear-key-cipher-empty" ([string]::IsNullOrEmpty($cipherAfterClear) -and -not ($prefsRaw -match '<string name="ai_key_cipher">[^<]+</string>')) "清除后仍有密文残留: [$cipherAfterClear]"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-settings-cleared.png")

    # 9. 返回设置页：AI 接口摘要也显示未配置
    Adb shell input keyevent 4
    $t = Wait-Pattern "*在线模型 未配置*" 6
    Expect "settings-after-clear-unconfigured" @("AI 接口", "*在线模型 未配置*") $t
    Expect-True "settings-after-clear-no-mask" (-not ($t | Where-Object { $_ -like "*已配置 · …*" })) "设置页仍显示已配置掩码"
} finally {
    if (-not $KeepData) { Clean-App }
}
Write-Host ""
Write-Host "ai-settings summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { $exitCode = 1 }
exit $exitCode