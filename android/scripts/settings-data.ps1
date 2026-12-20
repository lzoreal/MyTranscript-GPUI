param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [switch]$KeepData
)

# 设置 → 数据管理 / 插件 验收（第三方插件声明式清单、自动备份、CSV 导出、WebDAV 配置、清除数据二次确认）：
#   1) 冷启动自动备份写入 files/backups 且偏好记录 last_backup_date；
#   2) 设置摘要显示「内置插件」「自动备份 开 · 跨设备同步 未配置」；
#   3) 数据管理面板包含自动备份 / 跨设备同步 / WebDAV 配置 / 导出全部数据 / 导入 / 清除本地数据；
#   4) 自动备份开关写盘；导出 sheet 三种格式齐全，CSV 经系统保存器真实落盘；
#   5) WebDAV 非法地址被拒、合法地址保存后密码只存 AES-GCM 密文且不回显、同步失败展示可读错误；
#   6) 插件面板内置项 + 安装入口；从 files/plugins 目录恢复外部清单，可停用、可移除并清理文件；
#   7) 清除本地数据需二次确认：取消返回；确认清除全部后偏好/插件/WebDAV 被清空并留存 broken 备份。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-settings-data-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }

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
    Adb shell uiautomator dump /sdcard/sd-ui.xml
    & $AdbBin -s $Serial pull /sdcard/sd-ui.xml $ui | Out-Null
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
function Tap-Bounds($node) {
    if ($null -eq $node) { throw "node not found" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap $x $y
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) { Tap-Bounds (Find-Node -text $label) }
function Tap-TextLast([string]$label) {
    $xml = Get-UiXml
    $nodes = @($xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label })
    if ($nodes.Count -eq 0) { throw "text not found: $label" }
    Tap-Bounds $nodes[$nodes.Count - 1]
}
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
function Prefs-Raw { return (AdbText shell "run-as $Package cat shared_prefs/myt_cover_prefs.xml") }
function Pref-Value([string]$name) {
    $raw = Prefs-Raw
    if ($raw -match "<string name=`"$([regex]::Escape($name))`">([^<]*)</string>") {
        return [System.Net.WebUtility]::HtmlDecode($Matches[1])
    }
    return $null
}
function Swipe-Up { Adb shell input swipe 540 1550 540 600 320; Start-Sleep -Milliseconds 450 }
function Swipe-Down { Adb shell input swipe 540 650 540 1550 320; Start-Sleep -Milliseconds 450 }
function Find-And-ScrollSettings([string]$pattern, [int]$max = 5) {
    for ($i = 0; $i -le $max; $i++) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -eq $pattern -or $_ -like $pattern }) { return $t }
        if ($i -lt $max) { Swipe-Up }
    }
    return (Dump-Text)
}
function Scroll-Sheet-Find([string]$pattern, [int]$max = 6) {
    for ($i = 0; $i -le $max; $i++) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        if ($i -lt $max) { Swipe-Up }
    }
    return (Dump-Text)
}
function Open-Settings {
    $t = Dump-Text
    if (($t | Where-Object { $_ -eq "AI 接口" }) -and ($t | Where-Object { $_ -eq "自动刷新" })) { return $t }
    if (-not ($t | Where-Object { $_ -eq "设置" -or $_ -eq "播客" })) { Start-Sleep -Seconds 2 }
    if (Find-Node -desc "设置") { Tap-Desc "设置" } else { Tap-Text "设置" }
    $t = Wait-Pattern "AI 接口" 8
    if (-not ($t | Where-Object { $_ -eq "AI 接口" })) { throw "设置页未打开" }
    return $t
}

$exitCode = 0
try {
    if (-not $KeepData) { Clean-App }
    Adb shell "rm -f /sdcard/Download/myt-listen-log.csv"
    Start-App

    # 1. 冷启动自动备份
    $todayKey = Pref-Value "last_backup_date"
    $backups = AdbText shell "run-as $Package ls files/backups 2>&1"
    Expect-True "auto-backup-date-recorded" (-not [string]::IsNullOrEmpty($todayKey)) "last_backup_date=[$todayKey]"
    Expect-True "auto-backup-file-exists" ($backups -match "backup-\d{4}-\d{2}-\d{2}\.json") "files/backups=[$backups]"
    $backupText = AdbText shell "run-as $Package cat files/backups/backup-$todayKey.json 2>&1"
    Expect-True "auto-backup-is-valid-sync-json" ($backupText -match '"app":"MyTranscript-Android"') "备份内容不含有 app 标识"
    $t = Dump-Text
    Expect "wall-launch" @("播客") $t

    # 2. 设置摘要与数据管理面板
    $t = Open-Settings
    $t = Find-And-ScrollSettings "数据管理"
    Expect "settings-plugin-data-summaries" @("插件", "内置插件 · 学习卡片已启用", "数据管理", "*自动备份 开 · 跨设备同步 未配置*") $t
    Tap-Text "数据管理"
    $t = Wait-Pattern "自动备份" 8
    Expect "data-sheet-prototype-rows" @("备份与同步", "自动备份", "跨设备同步", "WebDAV 配置", "导出 / 导入", "导出全部数据", "导入数据并合并") $t
    Expect "data-sheet-backup-supporting" @("*保留最近 7 份*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-data.png")

    # 3. 自动备份开关写盘
    $xml = Get-UiXml
    $toggles = @($xml.SelectNodes('//node[@checkable="true"]'))
    Expect-True "data-sheet-two-toggles" ($toggles.Count -ge 2) "checkable count=$($toggles.Count)"
    Tap-Bounds $toggles[0]
    Start-Sleep -Milliseconds 500
    Expect-True "auto-backup-toggle-off-persisted" ((Prefs-Raw) -match '<boolean name="auto_backup" value="false"') "关闭开关未写入 auto_backup=false"
    Tap-Bounds $toggles[0]
    Start-Sleep -Milliseconds 700
    Expect-True "auto-backup-toggle-on-persisted" ((Prefs-Raw) -match '<boolean name="auto_backup" value="true"') "打开开关未写入 auto_backup=true"

    # 4. 导出 sheet 与 CSV 真实保存
    $t = Scroll-Sheet-Find "导出全部数据" 3
    Tap-Text "导出全部数据"
    $t = Wait-Pattern "导出数据" 6
    Expect "export-sheet-three-formats" @("导出数据", "*全部数据（JSON）*", "*收听记录（CSV）*", "*笔记与书签（Markdown）*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-export.png")
    Tap-TextLast "收听记录（CSV）"
    Start-Sleep -Seconds 2
    $pickerText = Dump-Text
    if ($pickerText | Where-Object { $_ -eq "保存" }) {
        Tap-Text "保存"
        Start-Sleep -Seconds 2
    }
    $csvHead = AdbText shell "head -c 200 /sdcard/Download/myt-listen-log.csv 2>&1"
    Expect-True "csv-export-saved" ($csvHead -match '^date,total_seconds,total_minutes,episodes,shows') "CSV 文件头: [$csvHead]"
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 600

    # 5. WebDAV 配置：非法地址被拒 → 合法地址保存密文 → 同步失败可读
    $t = Open-Settings
    Tap-Text "数据管理"
    $t = Wait-Pattern "WebDAV 配置" 8
    Tap-Text "WebDAV 配置"
    $t = Wait-Pattern "跨设备同步 · WebDAV" 8
    Expect "webdav-sheet-opened" @("跨设备同步 · WebDAV", "目录地址", "用户名", "应用密码", "保存", "当前：未配置*", "*订阅与 RSS → 代理与镜像*") $t
    Tap-EditNth 0
    Start-Sleep -Milliseconds 250
    Adb shell input text "ftp://bad"
    Start-Sleep -Milliseconds 300
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 200
    Tap-Text "保存"
    Start-Sleep -Milliseconds 600
    $t = Dump-Text
    Expect-True "webdav-invalid-url-rejected" (@($t | Where-Object { $_ -like "当前：未配置*" }).Count -gt 0 -and [string]::IsNullOrEmpty((Pref-Value "webdav_url"))) "非法地址未拒绝"
    Tap-EditNth 0
    Start-Sleep -Milliseconds 250
    1..10 | ForEach-Object { Adb shell input keyevent 67; Start-Sleep -Milliseconds 60 }
    Adb shell input text "https://dav.example.com/dir"
    Start-Sleep -Milliseconds 350
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 200
    Tap-EditNth 1
    Start-Sleep -Milliseconds 250
    Adb shell input text "alice"
    Start-Sleep -Milliseconds 300
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 200
    Tap-EditNth 2
    Start-Sleep -Milliseconds 250
    Adb shell input text "secret123"
    Start-Sleep -Milliseconds 350
    $xml = Get-UiXml
    $edits = @($xml.SelectNodes('//node[@class="android.widget.EditText"]'))
    $pwdText = if ($edits.Count -ge 3) { [string]$edits[2].text } else { "" }
    $rawUi = Get-UiRaw
    Expect-True "webdav-password-masked" ($edits.Count -ge 3 -and $edits[2].password -eq "true" -and $pwdText -match '^[•●*\.]+$' -and -not $rawUi.Contains("secret123")) "密码框 text=[$pwdText]"
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 250
    $saveNode = Find-Node -text "保存"
    Tap-Bounds $saveNode
    $t = Wait-Pattern "当前：https://dav.example.com/dir/*" 6
    Expect "webdav-saved-status" @("*https://dav.example.com/dir/*", "*用户 alice*", "*密码已保存*") $t
    $cipher = Pref-Value "webdav_password_cipher"
    $prefsRaw = Prefs-Raw
    Expect-True "webdav-url-user-persisted" ((Pref-Value "webdav_url") -eq "https://dav.example.com/dir/" -and (Pref-Value "webdav_user") -eq "alice") "url=[$(Pref-Value 'webdav_url')] user=[$(Pref-Value 'webdav_user')]"
    Expect-True "webdav-password-encrypted-only" (($null -ne $cipher) -and $cipher.Length -ge 32 -and -not $prefsRaw.Contains("secret123")) "密文长度不足或出现明文"
    $rawUi = Get-UiRaw
    Expect-True "webdav-ui-not-leak-password" (-not $rawUi.Contains("secret123")) "UI 出现明文密码"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-webdav.png")
    $t = Scroll-Sheet-Find "立即同步" 4
    Tap-Text "立即同步"
    $t = Wait-Pattern "同步失败*" 25
    $syncLine = @($t | Where-Object { $_ -like "同步失败*" }) | Select-Object -First 1
    Expect-True "webdav-sync-failure-readable" (($null -ne $syncLine) -and $syncLine -like "*WebDAV*") "同步失败文案: [$syncLine]"
    $rawUi = Get-UiRaw
    Expect-True "webdav-sync-error-not-leak-password" (-not $rawUi.Contains("secret123")) "同步错误泄露密码"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-webdav-failed.png")

    # 6. 插件面板：内置项 + 安装入口；目录清单恢复、停用、移除
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 600
    $t = Open-Settings
    $t = Find-And-ScrollSettings "插件"
    Tap-Text "插件"
    $t = Wait-Pattern "内置插件" 6
    Expect "plugin-sheet-builtin-and-install" @("内置插件", "文字稿库", "内置 · 已启用", "悬浮字幕", "学习卡片", "安装插件", "从文件") $t
    Expect-True "plugin-sheet-empty-external-initially" (-not ($t | Where-Object { $_ -like "已安装的外部插件*" })) "初始不应有外部插件"
    $manifest = '{"id":"demo.cards","name":"例句卡片","version":"1.2.0","author":"演示作者","description":"从文字稿挑例句，只读取当前单集文字稿与笔记。","capabilities":["ui.page","transcript.read","notes.read"]}'
    $b64 = [Convert]::ToBase64String([Text.UTF8Encoding]::new($false).GetBytes($manifest))
    Adb shell "run-as $Package sh -c 'mkdir -p files/plugins && echo $b64 | base64 -d > files/plugins/demo.cards.json'"
    Start-App
    $t = Open-Settings
    $t = Find-And-ScrollSettings "插件"
    Tap-Text "插件"
    $t = Wait-Pattern "内置插件" 6
    $t = Scroll-Sheet-Find "例句卡片*" 4
    Expect "plugin-dir-manifest-restored" @("已安装的外部插件（1）", "例句卡片 · v1.2.0", "*渲染插件页面 / 读取当前单集文字稿 / 读取笔记与书签*", "id: demo.cards · 已启用", "移除") $t
    $xml = Get-UiXml
    $row = @($xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq "例句卡片 · v1.2.0" })[0]
    if ($row.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $ry = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Adb shell input tap 540 $ry
    }
    Start-Sleep -Milliseconds 700
    $pluginsJson = Pref-Value "plugins"
    Expect-True "plugin-toggle-disabled-persisted" ($pluginsJson -match '"id":"demo\.cards".*"enabled":false') "plugins=[$pluginsJson]"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-plugins.png")
    Tap-Text "移除"
    Start-Sleep -Milliseconds 700
    $t = Dump-Text
    $pluginFiles = AdbText shell "run-as $Package ls files/plugins 2>&1"
    Expect-True "plugin-remove-clears-prefs-and-file" (-not ($t | Where-Object { $_ -like "已安装的外部插件*" -or $_ -like "例句卡片*" }) -and [string]::IsNullOrWhiteSpace($pluginFiles)) "UI 仍有插件或目录残留: [$pluginFiles]"

    # 7. 清除本地数据：二次确认 → 取消返回 → 确认清空并重置
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 600
    $t = Open-Settings
    Tap-Text "数据管理"
    $t = Scroll-Sheet-Find "清除本地数据" 5
    Tap-Text "清除本地数据"
    $t = Wait-Pattern "破坏性操作，均需二次确认后才执行。" 6
    Expect "wipe-sheet-requires-confirm" @("清除本地数据", "破坏性操作，均需二次确认后才执行。", "清除收听记录", "清除全部数据", "*需二次确认*") $t
    Tap-Text "清除收听记录"
    $t = Wait-Pattern "即将清除全部收听进度*" 6
    Expect "wipe-listen-confirm-step" @("即将清除全部收听进度*", "确认清除收听记录", "取消") $t
    Tap-Text "取消"
    $t = Wait-Pattern "清除全部数据" 6
    Expect-True "wipe-cancel-returns" (@($t | Where-Object { $_ -eq "清除全部数据" }).Count -gt 0) "取消后未回到清除选项"
    Tap-Text "清除全部数据"
    $t = Wait-Pattern "确认清除全部数据" 6
    Expect "wipe-all-confirm-step" @("即将清空全部本地数据*", "确认清除全部数据", "取消") $t
    Tap-Text "确认清除全部数据"
    Start-Sleep -Seconds 8
    $prefsAfter = Prefs-Raw
    $broken = AdbText shell "run-as $Package ls files/broken 2>&1"
    $pluginAfter = AdbText shell "run-as $Package ls files/plugins 2>&1"
    Expect-True "wipe-all-clears-prefs" (-not $prefsAfter.Contains("webdav_url") -and $prefsAfter.Contains('<string name="plugins">[]</string>')) "偏好未清空"
    Expect-True "wipe-all-keeps-broken-backup" ($broken -match 'prefs-bad-\d+\.json') "files/broken=[$broken]"
    Expect-True "wipe-all-clears-plugin-files" ([string]::IsNullOrWhiteSpace($pluginAfter)) "files/plugins=[$pluginAfter]"
    $t = Wait-Pattern "播客" 10
    Expect "wipe-all-relaunches-to-fresh-wall" @("播客") $t

    # 8. 关于：开源许可与项目主页入口（对齐原型）
    $t = Open-Settings
    $t = Find-And-ScrollSettings "关于" 6
    Expect-True "about-row-visible" (@($t | Where-Object { $_ -eq "关于" }).Count -gt 0) "设置页未找到关于行"
    Tap-Text "关于"
    $t = Wait-Pattern "关于 MyTranscript" 6
    Expect "about-sheet-license-and-homepage" @("关于 MyTranscript", "开源许可", "MIT", "项目主页", "github.com/lzoreal/MyTranscript", "在浏览器打开") $t
    Tap-Text "开源许可"
    $t = Wait-Pattern "本项目" 6
    Expect "licenses-sheet-opened" @("开源许可", "本项目", "MIT License*", "第三方依赖", "*Vosk*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-wipe-done.png")
} finally {
    if (-not $KeepData) { Clean-App }
}
Write-Host ""
Write-Host "settings-data summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { $exitCode = 1 }
exit $exitCode