param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [int]$Port = 18081,
    [string]$Python = "python",
    [string]$TestKey = "AIzaSyTestKey1234567890abcd",
    [switch]$KeepData
)

# Gemini 成功响应端到端验收（本地 mock Gemini + debug-only 回环镜像）：
#   1) 设置 → 订阅与 RSS → 代理与镜像 填 http://127.0.0.1:PORT 并保存（自动启用自建镜像）；
#   2) 设置 → AI 接口 → 在线模型服务 保存测试 Key → 测试连接 → 成功（GeminiProtocol 真实解析 mock 响应）；
#   3) 单集页「AI 语义扫描」→ mock 返回 ads JSON → 列表出现「AI 模拟：开场赞助口播」并落盘 ai_ads；
#   4) 单集页「AI 生成章节」→ mock 返回 chapters JSON → 章节列表出现「开场寒暄 / 嘉宾趣谈 / 幕后花絮」并落盘 ai_chapters；
#   5) 本集问答输入 funny → 「AI 回答」→ 显示带 [0:05] 引用的模拟回答。
# 脚本结束停止 mock 服务并默认清理应用数据；不访问真实 Google，也不使用真实 API Key。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-ai-success-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$logPath = Join-Path $outDir "ai-mock-gemini.jsonl"
$mockScript = Join-Path $PSScriptRoot "mock-gemini.py"
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }
if (-not (Test-Path -LiteralPath $mockScript)) { throw "mock server not found: $mockScript" }

function Adb { & $AdbBin -s $Serial @args | Out-Null }
function AdbText { return ((& $AdbBin -s $Serial @args) -join "`n") }
function Start-App {
    Adb shell am force-stop $Package
    Adb shell am start -n "$Package/.MainActivity"
    Start-Sleep -Seconds 7
}
function Clean-App {
    Adb shell pm clear $Package
    Adb shell pm grant $Package android.permission.POST_NOTIFICATIONS
}
function Get-UiRaw {
    Adb shell uiautomator dump /sdcard/ai-success-ui.xml
    & $AdbBin -s $Serial pull /sdcard/ai-success-ui.xml $ui | Out-Null
    return (Get-Content -Raw -Encoding UTF8 -LiteralPath $ui)
}
function Get-UiXml { return [xml](Get-UiRaw) }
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
    if ($missing.Count -eq 0 -and $unexpected.Count -eq 0) { $script:pass++; Write-Host "PASS  $name" }
    else { $script:fail++; Write-Host "FAIL  $name  missing=[$($missing -join ', ')] unexpected=[$($unexpected -join ', ')]" }
}
function Find-Node([string]$text = "", [string]$desc = "") {
    $xml = Get-UiXml
    if ($text) { return ($xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $text } | Select-Object -First 1) }
    return ($xml.SelectNodes('//node') | Where-Object { $_.'content-desc' -eq $desc } | Select-Object -First 1)
}
function Find-NodeRegex([string]$pattern) {
    $xml = Get-UiXml
    return ($xml.SelectNodes('//node[@text]') | Where-Object { $_.text -match $pattern } | Select-Object -First 1)
}
function Tap-Bounds($node) {
    if ($null -eq $node) { throw "node not found" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) { Tap-Bounds (Find-Node -text $label) }
function Tap-Desc([string]$label) { Tap-Bounds (Find-Node -desc $label) }
function Tap-EditNth([int]$n) {
    $xml = Get-UiXml
    $edits = @($xml.SelectNodes('//node[@class="android.widget.EditText"]'))
    if ($edits.Count -le $n) { throw "EditText #$n not found (count=$($edits.Count))" }
    Tap-Bounds $edits[$n]
}
function Wait-Pattern([string]$pattern, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        Start-Sleep -Milliseconds 700
    } while ((Get-Date) -lt $until)
    return (Dump-Text)
}
function Wait-Contains([string]$needle, [int]$seconds = 12) {
    $until = (Get-Date).AddSeconds($seconds)
    do {
        $t = Dump-Text
        if (($t -join "`n").Contains($needle)) { return $t }
        Start-Sleep -Milliseconds 700
    } while ((Get-Date) -lt $until)
    return (Dump-Text)
}
function Swipe-Up { Adb shell input swipe 540 1550 540 600 320; Start-Sleep -Milliseconds 450 }
function Swipe-Down { Adb shell input swipe 540 600 540 1550 320; Start-Sleep -Milliseconds 450 }
function Scroll-Sheet-Find([string]$pattern, [int]$max = 6) {
    for ($i = 0; $i -le $max; $i++) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        if ($i -lt $max) { Swipe-Up }
    }
    return (Dump-Text)
}
function Scroll-Sheet-FindRegex([string]$pattern, [int]$max = 6) {
    for ($i = 0; $i -le $max; $i++) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -match $pattern }) { return $t }
        if ($i -lt $max) { Swipe-Up }
    }
    return (Dump-Text)
}
function Prefs-Raw { return (AdbText shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml") }
function Pref-Value([string]$name) {
    $raw = Prefs-Raw
    if ($raw -match "<string name=`"$([regex]::Escape($name))`">([^<]*)</string>") {
        return [System.Net.WebUtility]::HtmlDecode($Matches[1])
    }
    return $null
}
function Log-Kinds {
    if (-not (Test-Path -LiteralPath $logPath)) { return @() }
    return @(Get-Content -Encoding UTF8 -LiteralPath $logPath | Where-Object { $_.Trim() } | ForEach-Object { $_ | ConvertFrom-Json })
}

$server = $null
$exitCode = 0
try {
    if (-not $KeepData) { Clean-App }
    Remove-Item -LiteralPath $logPath -ErrorAction SilentlyContinue
    $server = Start-Process -FilePath $Python -ArgumentList @($mockScript, "$Port", $logPath, $TestKey) -PassThru -WindowStyle Hidden
    $ready = $false
    for ($i = 0; $i -lt 25; $i++) {
        Start-Sleep -Milliseconds 400
        if (Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue) { $ready = $true; break }
        if ($server.HasExited) { break }
    }
    if (-not $ready) { throw "mock Gemini server did not listen on 127.0.0.1:$Port" }
    Adb reverse "tcp:$Port" "tcp:$Port"
    Start-App

    # 1. 配置回环自建镜像（路径前缀写法，保存即启用）
    Tap-Desc "设置"
    $t = Wait-Pattern "订阅与 RSS" 8
    if (-not ($t | Where-Object { $_ -eq "订阅与 RSS" })) { Swipe-Up; $t = Wait-Pattern "订阅与 RSS" 5 }
    Tap-Text "订阅与 RSS"
    $t = Wait-Pattern "代理与镜像" 8
    if (-not ($t | Where-Object { $_ -eq "代理与镜像" })) { $t = Scroll-Sheet-Find "代理与镜像" 4 }
    Tap-Text "代理与镜像"
    $t = Wait-Pattern "自建镜像网关" 6
    Expect "proxy-sheet-opened" @("代理与镜像", "直连", "走系统代理", "自建镜像", "自建镜像网关") $t
    Tap-EditNth 0
    Start-Sleep -Milliseconds 250
    Adb shell input text "http://127.0.0.1:$Port"
    Start-Sleep -Milliseconds 400
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 250
    Tap-Text "保存"
    $t = Wait-Pattern "*当前路由：自建镜像 · http://127.0.0.1:$Port*" 8
    Expect "mirror-saved-and-enabled" @("*当前路由：自建镜像 · http://127.0.0.1:$Port*") $t
    $prefsRaw = Prefs-Raw
    Expect-True "mirror-prefs-persisted" (($prefsRaw -match 'name="net_mode">mirror<') -and ($prefsRaw -match 'name="mirror_base">http://127\.0\.0\.1:')) "mirror 偏好未落盘"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-mock-proxy.png")

    # 2. 配置测试 Key 并测试连接成功
    Start-App
    Tap-Desc "设置"
    $t = Wait-Pattern "AI 接口" 8
    Tap-Text "AI 接口"
    $t = Wait-Pattern "在线模型服务" 8
    Tap-Text "在线模型服务"
    $t = Wait-Pattern "在线模型 · Gemini" 8
    Expect "gemini-sheet-opened" @("在线模型 · Gemini", "API Key", "未配置在线模型") $t
    Tap-EditNth 0
    Start-Sleep -Milliseconds 300
    Adb shell input text $TestKey
    Start-Sleep -Milliseconds 400
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 250
    Tap-Text "保存"
    $last4 = $TestKey.Substring($TestKey.Length - 4)
    $t = Wait-Pattern "*已配置 · …$last4*" 6
    Expect "test-key-saved-masked" @("*已配置 · …$last4*") $t
    $t = Scroll-Sheet-Find "测试连接" 5
    Tap-Text "测试连接"
    $t = Wait-Pattern "连接成功 · gemini-2.5-flash 可用" 20
    Expect "connection-test-success" @("连接成功 · gemini-2.5-flash 可用") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-mock-connection-success.png")
    $entries = Log-Kinds
    $testEntry = $entries | Where-Object { $_.kind -eq "test" } | Select-Object -Last 1
    Expect-True "mock-received-test-request" ($null -ne $testEntry -and $testEntry.status -eq 200 -and $testEntry.model -eq "gemini-2.5-flash" -and $testEntry.decodedPath -like "*generativelanguage.googleapis.com/v1beta/models/gemini-2.5-flash:generateContent*") "mock 日志: $($entries | ConvertTo-Json -Compress)"
    Expect-True "mock-key-validated" (@($entries | Where-Object { $_.authOk -eq $false }).Count -eq 0) "存在 authOk=false 的请求"
    $rawUi = Get-UiRaw
    Expect-True "connection-success-not-leak-key" (-not $rawUi.Contains($TestKey) -and -not $rawUi.Contains("AIza")) "UI 泄露了 Key"

    # 3. 单集页 AI 语义扫描成功
    Start-App
    Adb shell input tap 915 1110
    $t = Wait-Pattern "最新一集" 8
    Expect "smartless-opened" @("SmartLess", "最新一集", '"RE-RELEASE: Bill Hader"') $t
    Adb shell input tap 350 1182
    Start-Sleep -Seconds 2
    $t = Wait-Pattern "AI 生成章节" 8
    $t = Scroll-Sheet-Find "AI 语义扫描" 3
    Expect "episode-opened-configured" @("AI 语义扫描") $t @("需先在 设置 → AI 接口 配置 Gemini")
    Start-Sleep -Seconds 2
    Tap-Text "AI 语义扫描"
    $t = Wait-Pattern "*规则 + AI*" 15
    Expect "ai-adscan-summary-indicates-ai" @("*规则 + AI*") $t
    Swipe-Up
    $t = Wait-Pattern "*AI 模拟：开场赞助口播*" 8
    Expect "ai-adscan-success-visible" @("*AI 模拟：开场赞助口播*", "*自我推广 · AI*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-mock-adscan-success.png")
    $epId = "smartless:5ed092a1-9148-4653-9112-288ddb9007da"
    $adsJson = Pref-Value "ai_ads"
    Expect-True "ai-adscan-persisted" (($null -ne $adsJson) -and $adsJson.Contains($epId) -and $adsJson.Contains("AI 模拟") -and $adsJson.Contains('"ai":true')) "ai_ads=[$adsJson]"
    $entries = Log-Kinds
    Expect-True "mock-received-ads-request" (($entries | Where-Object { $_.kind -eq "ads" -and $_.status -eq 200 }).Count -ge 1) "mock 日志: $($entries | ConvertTo-Json -Compress)"

    # 4. AI 生成章节成功
    Swipe-Down
    Swipe-Down
    $t = Wait-Pattern "*AI 生成*" 8
    $chBtn = Find-NodeRegex '^AI (重新)?生成(章节)?$'
    if (-not $chBtn) { $t = Scroll-Sheet-FindRegex '^AI (重新)?生成(章节)?$' 4; $chBtn = Find-NodeRegex '^AI (重新)?生成(章节)?$' }
    Expect-True "ai-chapters-button-visible" ($null -ne $chBtn) "未找到 AI 生成章节按钮；当前文本: $((Dump-Text) -join ' | ')"
    Tap-Bounds $chBtn
    $t = Wait-Pattern "开场寒暄" 15
    Expect "ai-chapters-success-visible" @("开场寒暄", "嘉宾趣谈", "*AI 章节 · 3 段*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-mock-chapters-success.png")
    Swipe-Up
    $t = Wait-Pattern "幕后花絮" 5
    Expect "ai-chapters-third-row-visible" @("幕后花絮") $t
    $chJson = Pref-Value "ai_chapters"
    Expect-True "ai-chapters-persisted" (($null -ne $chJson) -and $chJson.Contains($epId) -and $chJson.Contains("开场寒暄") -and $chJson.Contains("嘉宾趣谈")) "ai_chapters=$chJson"
    $entries = Log-Kinds
    Expect-True "mock-received-chapters-request" (($entries | Where-Object { $_.kind -eq "chapters" -and $_.status -eq 200 }).Count -ge 1) "mock 日志: $($entries | ConvertTo-Json -Compress)"

    # 5. 本集问答 AI 回答成功
    $t = Scroll-Sheet-Find "本集问答" 6
    Expect-True "ask-section-visible" (@($t | Where-Object { $_ -eq "本集问答" }).Count -gt 0) "未滚动到本集问答"
    $edits = @((Get-UiXml).SelectNodes('//node[@class="android.widget.EditText"]'))
    $askEdit = $edits | Where-Object { $_.bounds -match '\[(\d+),(\d+)\]' } | Select-Object -Last 1
    if ($null -eq $askEdit) { throw "未找到问答输入框" }
    Tap-Bounds $askEdit
    Start-Sleep -Milliseconds 300
    Adb shell input text "funny"
    Start-Sleep -Milliseconds 800
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 350
    Start-Sleep -Milliseconds 700
    $t = Scroll-Sheet-Find "AI 回答" 3
    Tap-Text "AI 回答"
    $answer = "AI 模拟回答：相关内容出现在 [0:05]，嘉宾正在聊有趣的事。"
    $t = Wait-Contains $answer 15
    Expect-True "ai-answer-success-visible" (($t -join "`n").Contains($answer)) "当前文本: $($t -join ' | ')"
    Expect "ai-answer-citation-chip" @("跳到 0:05") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-mock-ask-success.png")
    $entries = Log-Kinds
    Expect-True "mock-received-ask-request" (($entries | Where-Object { $_.kind -eq "ask" -and $_.status -eq 200 }).Count -ge 1) "mock 日志: $($entries | ConvertTo-Json -Compress)"

    # 6. 阅读页查词 → 点英文单词 → 用 Gemini 释义（mock 返回 word JSON 填入可编辑释义框）
    for ($i = 0; $i -lt 8; $i++) { Swipe-Down }
    $t = Wait-Pattern "读文字稿" 6
    Tap-Text "读文字稿"
    $t = Wait-Pattern "查词" 12
    Expect-True "reader-opened" (@($t | Where-Object { $_ -eq "查词" }).Count -gt 0) "未进入阅读页: $($t -join ' | ')"
    Start-Sleep -Seconds 2
    Tap-Text "查词"
    $t = Wait-Pattern "查词中 · 点单词" 5
    Expect "reader-word-lookup-mode" @("查词中 · 点单词") $t
    $xml = Get-UiXml
    $lineNode = $null
    $lineX = 0; $lineY = 0
    foreach ($n in $xml.SelectNodes('//node[@text]')) {
        $txt = [string]$n.text
        if ($txt -notmatch '^[A-Za-z]' -or $txt.Length -lt 20) { continue }
        if ($n.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
            $left = [int]$Matches[1]; $top = [int]$Matches[2]; $bottom = [int]$Matches[4]
            if ($top -gt 380 -and $bottom -lt 1680) {
                $lineNode = $txt; $lineX = $left + 70; $lineY = $top + 24
                break
            }
        }
    }
    Expect-True "reader-english-line-found" ($null -ne $lineNode) "未找到可点的英文稿行"
    Adb shell input tap $lineX $lineY
    $t = Wait-Pattern "用 Gemini 释义" 6
    Expect "word-lookup-sheet-opened" @("查词", "用 Gemini 释义", "释义 / 笔记", "加入生词本") $t
    Tap-Text "用 Gemini 释义"
    $meaning = "adj. 有趣的；本句指让人发笑的趣事"
    $t = Wait-Contains $meaning 15
    Expect-True "ai-word-definition-filled" (($t -join "`n").Contains($meaning)) "当前文本: $($t -join ' | ')"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "ai-mock-word-success.png")
    $entries = Log-Kinds
    $wordEntry = $entries | Where-Object { $_.kind -eq "word" -and $_.status -eq 200 } | Select-Object -Last 1
    Expect-True "mock-received-word-request" ($null -ne $wordEntry -and $wordEntry.model -eq "gemini-2.5-flash") "mock 日志: $($entries | ConvertTo-Json -Compress)"
} finally {
    Adb reverse "--remove" "tcp:$Port"
    if ($server -and -not $server.HasExited) { Stop-Process -Id $server.Id -Force -ErrorAction SilentlyContinue }
    if (-not $KeepData) { Clean-App }
}
Write-Host ""
Write-Host "ai-success summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { $exitCode = 1 }
exit $exitCode