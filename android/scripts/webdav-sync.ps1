param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [int]$Port = 18080,
    [string]$Python = "python",
    [switch]$KeepData
)

# WebDAV 跨设备同步成功路径端到端验收（debug 包允许回环明文 HTTP）：
#   1) 宿主机启动 mock-webdav.py，经 `adb reverse tcp:PORT tcp:PORT` 暴露给模拟器 127.0.0.1；
#   2) App 设置 WebDAV（http://127.0.0.1:PORT/dav，alice/secret123），密码只存密文；
#   3) 开启「跨设备同步」→ 远端 404 → 上传本机快照，store 文件出现合法同步 JSON，last_sync_at 写盘；
#   4) 模拟第二台设备往远端写入一条进度 → 点「立即同步」→ 合并远端与本机并上传，本机 progress 落盘该进度；
#   5) 把密码改成错误值再同步 → 真实 401 认证失败提示且不泄露密码。
# 脚本结束停止 mock server、移除 adb reverse，并默认清理应用数据。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$ui = Join-Path $env:TEMP "myt-webdav-sync-ui.xml"
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$outDir = Join-Path $repo "out\mobile"
New-Item -ItemType Directory -Force -Path $outDir | Out-Null
$storePath = Join-Path $outDir "webdav-mock-store.json"
$logPath = "$storePath.log"
$mockScript = Join-Path $PSScriptRoot "mock-webdav.py"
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
    Adb shell uiautomator dump /sdcard/wd-ui.xml
    & $AdbBin -s $Serial pull /sdcard/wd-ui.xml $ui | Out-Null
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
function Pref-Long([string]$name) {
    $raw = Prefs-Raw
    if ($raw -match "<long name=`"$([regex]::Escape($name))`" value=`"(\d+)`"") { return [long]$Matches[1] }
    return 0L
}
function Pref-SetContains([string]$name, [string]$member) {
    $raw = Prefs-Raw
    if ($raw -match "<set name=`"$([regex]::Escape($name))`">([\s\S]*?)</set>") {
        return $Matches[1].Contains(">$member<")
    }
    return $false
}
function Swipe-Up { Adb shell input swipe 540 1550 540 600 320; Start-Sleep -Milliseconds 450 }
function Scroll-Sheet-Find([string]$pattern, [int]$max = 8) {
    for ($i = 0; $i -le $max; $i++) {
        $t = Dump-Text
        if ($t | Where-Object { $_ -like $pattern }) { return $t }
        if ($i -lt $max) { Swipe-Up }
    }
    return (Dump-Text)
}
function Open-DataWebDav {
    $t = Dump-Text
    if (-not ($t | Where-Object { $_ -eq "设置" -or $_ -eq "播客" })) { Start-Sleep -Seconds 2 }
    if (Find-Node -desc "设置") { Tap-Desc "设置" } else { Tap-Text "设置" }
    $t = Wait-Pattern "AI 接口" 8
    Swipe-Up
    $t = Wait-Pattern "数据管理" 5
    Tap-Text "数据管理"
    $t = Wait-Pattern "WebDAV 配置" 6
    Tap-Text "WebDAV 配置"
    $t = Wait-Pattern "跨设备同步 · WebDAV" 6
    return $t
}
function Save-WebDav([string]$url, [string]$user, [string]$pwd) {
    Tap-EditNth 0
    Start-Sleep -Milliseconds 200
    Adb shell input text $url
    Start-Sleep -Milliseconds 300
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 200
    Tap-EditNth 1
    Start-Sleep -Milliseconds 200
    Adb shell input text $user
    Start-Sleep -Milliseconds 250
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 200
    Tap-EditNth 2
    Start-Sleep -Milliseconds 200
    Adb shell input text $pwd
    Start-Sleep -Milliseconds 300
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 250
    Tap-Text "保存"
}

$server = $null
$exitCode = 0
try {
    if (-not $KeepData) { Clean-App }
    Remove-Item -LiteralPath $storePath, $logPath -ErrorAction SilentlyContinue
    $server = Start-Process -FilePath $Python -ArgumentList @($mockScript, "$Port", $storePath) -PassThru -WindowStyle Hidden
    Start-Sleep -Seconds 1
    if ($server.HasExited) { throw "mock WebDAV server exited early" }
    Adb reverse "tcp:$Port" "tcp:$Port"
    Start-App

    # 1. 配置回环 mock WebDAV 地址并保存
    $t = Open-DataWebDav
    Save-WebDav "http://127.0.0.1:$Port/dav" "alice" "secret123"
    $t = Wait-Pattern "当前：http://127.0.0.1:*/dav/*" 6
    Expect "webdav-loopback-config-saved" @("*127.0.0.1:*", "*用户 alice*", "*密码已保存*") $t
    $prefsRaw = Prefs-Raw
    $cipher1 = Pref-Value "webdav_password_cipher"
    Expect-True "webdav-password-still-encrypted" (($null -ne $cipher1) -and $cipher1.Length -ge 32 -and -not $prefsRaw.Contains("secret123")) "密码未加密或出现明文"

    # 2. 开启跨设备同步：远端为空 → 上传本机快照
    $t = Scroll-Sheet-Find "启用跨设备同步" 5
    $xml = Get-UiXml
    $checks = @($xml.SelectNodes('//node[@checkable="true"]'))
    if ($checks.Count -gt 0) { Tap-Bounds $checks[$checks.Count - 1] } else { Tap-Text "启用跨设备同步" }
    $t = Wait-Pattern "远端为空，已上传本机数据" 15
    Expect "sync-first-upload-success" @("*远端为空，已上传本机数据*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-webdav-success.png")
    Expect-True "sync-enabled-persisted" ((Prefs-Raw) -match '<boolean name="sync_enabled" value="true"') "sync_enabled 未写入 true"
    $lastSync1 = Pref-Long "last_sync_at"
    Expect-True "last-sync-at-persisted" ($lastSync1 -gt 0) "last_sync_at=[$lastSync1]"
    $storeJson1 = if (Test-Path -LiteralPath $storePath) { Get-Content -Raw -Encoding UTF8 -LiteralPath $storePath } else { "" }
    Expect-True "mock-store-received-full-snapshot" ($storeJson1.Contains('"app":"MyTranscript-Android"') -and $storeJson1.Contains('"prefs"')) "远端快照内容不完整: $($storeJson1.Substring(0, [Math]::Min(120, $storeJson1.Length)))"
    $log1 = if (Test-Path -LiteralPath $logPath) { Get-Content -Raw -Encoding UTF8 -LiteralPath $logPath } else { "" }
    Expect-True "mock-store-saw-get-then-put" ($log1 -match 'GET /dav/mytranscript-sync\.json 404' -and $log1 -match 'PUT /dav/mytranscript-sync\.json 201') "请求日志: [$log1]"

    # 3. 模拟第二台设备写入远端进度，点立即同步 → 合并并上传，本机应用远端进度
    $epId = "99pi:7ad3e14f-f99c-4988-a755-44af989cfd74"
    $remoteObj = $storeJson1 | ConvertFrom-Json
    $remoteObj.progress | Add-Member -NotePropertyName $epId -NotePropertyValue 12345 -Force
    if (-not $remoteObj.favorites) { $remoteObj | Add-Member -NotePropertyName favorites -NotePropertyValue @($epId) -Force } else { $remoteObj.favorites = @($remoteObj.favorites) + @($epId) }
    $remoteJson = $remoteObj | ConvertTo-Json -Depth 12 -Compress
    [IO.File]::WriteAllText($storePath, $remoteJson, [Text.UTF8Encoding]::new($false))
    Start-Sleep -Milliseconds 300
    $t = Scroll-Sheet-Find "立即同步" 2
    Tap-Text "立即同步"
    $t = Wait-Pattern "已合并远端与本机数据并上传" 15
    Expect "sync-merge-success" @("*已合并远端与本机数据并上传*") $t
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-webdav-merged.png")
    $progressRaw = Pref-Value "progress"
    Expect-True "remote-progress-applied-locally" (($null -ne $progressRaw) -and $progressRaw.Contains($epId) -and $progressRaw.Contains("12345")) "本机 progress=[$progressRaw]"
    Expect-True "remote-favorite-merged-locally" (Pref-SetContains "favorites" $epId) "本机 favorites 集合未包含 $epId"
    $storeJson2 = Get-Content -Raw -Encoding UTF8 -LiteralPath $storePath
    $log2 = Get-Content -Raw -Encoding UTF8 -LiteralPath $logPath
    Expect-True "mock-store-saw-second-get-put" ($log2 -match 'GET /dav/mytranscript-sync\.json 200' -and ([regex]::Matches($log2, 'PUT /dav/mytranscript-sync\.json 201')).Count -ge 2) "请求日志: [$log2]"
    Expect-True "merged-upload-still-valid-snapshot" ($storeJson2.Contains('"app":"MyTranscript-Android"') -and $storeJson2.Contains($epId)) "合并上传内容不含应保留进度"
    $rawUi = Get-UiRaw
    Expect-True "sync-ui-not-leak-password" (-not $rawUi.Contains("secret123")) "UI 泄露了 WebDAV 密码"

    # 4. 重启后配置仍在；错误密码触发真实 401 可读提示
    Start-App
    $t = Open-DataWebDav
    Expect "webdav-config-restored-after-restart" @("*当前：http://127.0.0.1:*", "*用户 alice*", "*密码已保存*") $t
    $xml = Get-UiXml
    $edits = @($xml.SelectNodes('//node[@class="android.widget.EditText"]'))
    Expect-True "webdav-password-input-empty-after-restart" ($edits.Count -ge 3 -and [string]::IsNullOrEmpty([string]$edits[2].text)) "重启后密码框残留内容"
    Tap-EditNth 2
    Start-Sleep -Milliseconds 250
    Adb shell input text "wrongpass"
    Start-Sleep -Milliseconds 300
    Adb shell input keyevent 4
    Start-Sleep -Milliseconds 250
    Tap-Text "保存"
    $t = Wait-Pattern "当前：http://127.0.0.1:*" 6
    $cipher2 = Pref-Value "webdav_password_cipher"
    Expect-True "wrong-password-reencrypted" (($null -ne $cipher2) -and $cipher2.Length -ge 32 -and $cipher2 -ne $cipher1 -and -not (Prefs-Raw).Contains("wrongpass")) "错误密码未加密或与旧密文相同"
    $t = Scroll-Sheet-Find "立即同步" 5
    Tap-Text "立即同步"
    $t = Wait-Pattern "同步失败：WebDAV 认证失败*" 15
    $authLine = @($t | Where-Object { $_ -like "同步失败：WebDAV 认证失败*" }) | Select-Object -First 1
    Expect-True "webdav-401-readable-ui" (($null -ne $authLine) -and $authLine -like "*HTTP 401*") "401 提示: [$authLine]"
    $rawUi = Get-UiRaw
    Expect-True "webdav-401-not-leak-password" (-not $rawUi.Contains("wrongpass") -and -not $rawUi.Contains("secret123")) "401 错误文本泄露密码"
    & $AdbBin -s $Serial exec-out screencap -p > (Join-Path $outDir "settings-webdav-401.png")
} finally {
    Adb reverse "--remove" "tcp:$Port"
    if ($server -and -not $server.HasExited) { Stop-Process -Id $server.Id -Force -ErrorAction SilentlyContinue }
    if (-not $KeepData) { Clean-App }
}
Write-Host ""
Write-Host "webdav-sync summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { $exitCode = 1 }
exit $exitCode