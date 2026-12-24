param(
    [string]$Adb = "D:\Program Files\Netease\MuMu\nx_main\adb.exe",
    [string]$Serial = "127.0.0.1:16384",
    [string]$Package = "com.myt.cover",
    [string]$OutDir = (Join-Path (Split-Path -Parent (Split-Path -Parent $PSScriptRoot)) "out\mobile"),
    [string]$VmManager = "D:\Program Files\Netease\MuMu\nx_main\MuMuManager.exe"
)

# 本地文件导入面板验收（对齐原型 SHEETS.import + localScreen）：
#   导入音频三行 → 从链接导入真实下载 WAV 并读取时长 → HTML 页面拒绝保存 → 录一段（有模型时边录边转写）保存 WAV → 取消不残留。
# 默认走 MuMu adb；若 adb 暂时 offline，则自动回退到 MuMuManager sh（root）完成同样的界面断言与截图。
$ErrorActionPreference = "Stop"
$script:pass = 0
$script:fail = 0
$AdbBin = $Adb
$repo = Split-Path (Split-Path $PSScriptRoot -Parent) -Parent
$modelZip = Join-Path $repo "out\vosk-model-small-en-us-0.15.zip"
$mock = Join-Path $PSScriptRoot "mock-local-import.py"
$mockProc = $null
if (-not (Test-Path -LiteralPath $AdbBin)) { throw "adb not found: $AdbBin" }
New-Item -ItemType Directory -Force -Path $OutDir | Out-Null

$adbState = ((& $AdbBin -s $Serial get-state 2>&1) -join " ").Trim()
$script:UseManager = ($adbState -notmatch '^device$')
if ($script:UseManager -and -not (Test-Path -LiteralPath $VmManager)) { throw "adb offline and MuMuManager not found: $VmManager" }
$script:DeviceHome = "/data/user/0/$Package"
$script:MockBase = if ($script:UseManager) { "http://10.0.2.2:18083" } else { "http://127.0.0.1:18083" }

function Dev-Sh([string]$cmd) {
    if ($script:UseManager) {
        return ((& $VmManager sh -v 0 --cmd $cmd 2>&1 | Out-String).TrimEnd())
    }
    return ((& $AdbBin -s $Serial shell $cmd 2>&1 | Out-String).TrimEnd())
}
function App-Sh([string]$cmd) {
    if ($script:UseManager) { return (Dev-Sh "cd $script:DeviceHome && $cmd") }
    return (Dev-Sh "run-as $Package sh -c '$cmd'")
}
function Start-App {
    Dev-Sh "am force-stop $Package" | Out-Null
    Dev-Sh "pm grant $Package android.permission.POST_NOTIFICATIONS" | Out-Null
    Dev-Sh "pm grant $Package android.permission.RECORD_AUDIO" | Out-Null
    Dev-Sh "am start -n $Package/.MainActivity" | Out-Null
    Start-Sleep -Seconds 6
}
function Clean-App {
    Dev-Sh "pm clear $Package" | Out-Null
    Dev-Sh "pm grant $Package android.permission.POST_NOTIFICATIONS" | Out-Null
    Dev-Sh "pm grant $Package android.permission.RECORD_AUDIO" | Out-Null
}
function Get-UiXml {
    $raw = Dev-Sh "uiautomator dump /data/local/tmp/local-import-ui.xml >/dev/null 2>&1; cat /data/local/tmp/local-import-ui.xml"
    if ($raw -match '(?s)<\?xml.*</hierarchy>') { $raw = $Matches[0] }
    else { throw "uiautomator dump failed: $($raw.Substring(0, [Math]::Min(200, $raw.Length)))" }
    return [xml]$raw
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
function Tap-Node([System.Xml.XmlNode]$node) {
    if ($null -eq $node) { throw "node not found" }
    if ($node.bounds -match '\[(\d+),(\d+)\]\[(\d+),(\d+)\]') {
        $x = [int](([int]$Matches[1] + [int]$Matches[3]) / 2)
        $y = [int](([int]$Matches[2] + [int]$Matches[4]) / 2)
        Dev-Sh "input tap $x $y" | Out-Null
    } else { throw "bad bounds: $($node.bounds)" }
}
function Tap-Text([string]$label) {
    $xml = Get-UiXml
    Tap-Node ($xml.SelectNodes('//node[@text]') | Where-Object { $_.text -eq $label } | Select-Object -First 1)
}
function Tap-Pattern([string]$pattern) {
    $xml = Get-UiXml
    Tap-Node ($xml.SelectNodes('//node[@text]') | Where-Object { $_.text -like $pattern } | Select-Object -First 1)
}
function Capture([string]$name) {
    if ($script:UseManager) {
        $b64 = Dev-Sh "screencap -p /data/local/tmp/local-import.png >/dev/null 2>&1; base64 /data/local/tmp/local-import.png"
        $clean = $b64 -replace '\s', ''
        [IO.File]::WriteAllBytes((Join-Path $OutDir $name), [Convert]::FromBase64String($clean))
    } else {
        Dev-Sh "screencap -p /data/local/tmp/local-import.png" | Out-Null
        & $AdbBin -s $Serial pull /data/local/tmp/local-import.png (Join-Path $OutDir $name) | Out-Null
    }
}
function Open-Local-Files {
    Start-App
    Wait-Pattern "播客" 10 | Out-Null
    Dev-Sh "input tap 828 156" | Out-Null
    Start-Sleep -Milliseconds 900
    Tap-Text "全部功能"
    Start-Sleep -Milliseconds 900
    Tap-Text "本地文件"
    Start-Sleep -Milliseconds 1000
    return (Wait-Pattern "导入音频" 8)
}
function Open-ImportSheet {
    Tap-Text "导入音频"; Start-Sleep -Milliseconds 700
    return (Wait-Pattern "从链接导入" 6)
}
function Tap-EditText {
    $xml = Get-UiXml
    Tap-Node ($xml.SelectNodes('//node') | Where-Object { $_.class -eq 'android.widget.EditText' } | Select-Object -First 1)
}
function Open-LinkSheet {
    Tap-Text "从链接导入"; Start-Sleep -Milliseconds 800
    return (Dump-Text)
}
function Type-Link([string]$url) {
    Tap-EditText
    Start-Sleep -Milliseconds 600
    Dev-Sh "input text '$url'" | Out-Null
    Start-Sleep -Milliseconds 600
    # 收起输入法，避免键盘遮住「导入」按钮
    Dev-Sh "input keyevent 4" | Out-Null
    Start-Sleep -Milliseconds 600
}
function List-Audio {
    $out = App-Sh "ls files/local_audio"
    return @($out -split "`n" | ForEach-Object { $_.Trim() } | Where-Object { $_ })
}
function Seed-Model {
    if ($script:UseManager) {
        $has = Dev-Sh "test -d /data/local/tmp/vosk-extract/vosk-model-small-en-us-0.15 && echo yes"
        if ($has -notmatch 'yes') { return $false }
        Dev-Sh "rm -rf $script:DeviceHome/files/vosk/model; mkdir -p $script:DeviceHome/files/vosk/model; cp -r /data/local/tmp/vosk-extract/vosk-model-small-en-us-0.15/. $script:DeviceHome/files/vosk/model/" | Out-Null
        return $true
    }
    if (-not (Test-Path -LiteralPath $modelZip)) { return $false }
    Dev-Sh "am force-stop $Package" | Out-Null
    & $AdbBin -s $Serial push $modelZip /data/local/tmp/vosk.zip | Out-Null
    Dev-Sh "rm -rf /data/local/tmp/vosk-extract; mkdir -p /data/local/tmp/vosk-extract; cd /data/local/tmp/vosk-extract; unzip -q /data/local/tmp/vosk.zip" | Out-Null
    Start-Sleep -Seconds 8
    Dev-Sh "run-as $Package sh -c 'mkdir -p files/vosk/model && cp -r /data/local/tmp/vosk-extract/vosk-model-small-en-us-0.15/. files/vosk/model/'" | Out-Null
    return $true
}

try {
    Write-Host "mode: $(if ($script:UseManager) { 'MuMuManager sh (adb offline fallback)' } else { 'adb' })"
    & $AdbBin -s $Serial reverse tcp:18083 tcp:18083 2>$null | Out-Null
    $mockProc = Start-Process -FilePath "python" -ArgumentList @($mock) -PassThru -WindowStyle Hidden
    Start-Sleep -Seconds 2
    if ($script:UseManager) { Dev-Sh "svc wifi enable" | Out-Null; Start-Sleep -Seconds 2 }

    Clean-App
    $t = Open-Local-Files
    $t = Open-ImportSheet
    Expect "import-sheet-rows" @("导入音频", "从文件选择", "mp3 / m4a / wav", "从链接导入", "直链或分享链接", "录一段", "边录边转写", "*导入的文件只存在本机*") $t
    Capture "local-import-sheet.png"

    $t = Open-LinkSheet
    Expect "link-sheet-opened" @("从链接导入", "*指向音频文件*", "导入", "*只接受 http/https 音频直链*") $t
    Type-Link "$($script:MockBase)/test.wav"
    Tap-Text "导入"
    $t = Wait-Pattern "test.wav" 12
    Expect "link-import-row" @("本地文件", "test.wav", "*待转写*") $t
    Capture "local-import-link.png"
    $ls = App-Sh "ls -l files/local_audio"
    Expect-True "link-import-file-on-disk" (($ls -match "\.wav") -and ($ls -match "38444")) "ls=$ls"
    $prefs = App-Sh "cat shared_prefs/myt_cover_prefs.xml"
    Expect-True "link-import-persisted" ($prefs -match "test\.wav") "prefs missing test.wav"
    $filesAfterLink = List-Audio

    # HTML 分享页不是音频直链：拒绝保存并内联显示错误
    $t = Open-ImportSheet
    $t = Open-LinkSheet
    Type-Link "$($script:MockBase)/page"
    Tap-Text "导入"
    $t = Wait-Pattern "导入失败：*" 8
    Expect "link-rejects-html-page" @("从链接导入", "导入失败：链接不是音频直链*text/html*") $t
    Capture "local-import-html-error.png"
    $filesAfterError = List-Audio
    Expect-True "html-error-no-extra-file" ($filesAfterError.Count -eq $filesAfterLink.Count) "before=$($filesAfterLink.Count) after=$($filesAfterError.Count)"
    Dev-Sh "input keyevent 4" | Out-Null
    Start-Sleep -Milliseconds 900

    # 注入 Vosk 模型以验证「边录边转写」会话打开；录音全部走真实 AudioRecord + WAV 封装
    $modelSeeded = Seed-Model
    Write-Host "model-seeded: $modelSeeded"
    $t = Open-Local-Files
    $t = Open-ImportSheet
    $filesBeforeRec = List-Audio
    Tap-Text "录一段"; Start-Sleep -Milliseconds 1800
    $t = Wait-Pattern "*正在录音*" 8
    if ($modelSeeded) {
        Expect "recording-sheet-live" @("录一段", "*正在录音*边录边转写*", "停止并保存", "取消") $t
    } else {
        Expect "recording-sheet-no-model" @("录一段", "*正在录音*未下载*", "停止并保存", "取消") $t
    }
    Capture "local-recording-live.png"
    Start-Sleep -Seconds 2
    $t = Dump-Text
    Expect-True "recording-timer-advances" (@($t | Where-Object { $_ -match '^00:0[1-9]$' }).Count -gt 0) ("texts=" + ($t -join '|'))
    Tap-Text "停止并保存"
    $t = Wait-Pattern "录音 *" 12
    Expect "recording-saved-row" @("本地文件", "录音 *", "*待转写*") $t
    Capture "local-recording-saved.png"
    $filesAfterRec = List-Audio
    $newAudio = @($filesAfterRec | Where-Object { $_ -notin $filesBeforeRec })
    Expect-True "recording-wav-on-disk" ($newAudio.Count -eq 1 -and $newAudio[0] -match '\.wav$' -and -not ($filesAfterRec -match '\.pcm$')) "new=$($newAudio -join ',') all=$($filesAfterRec -join ',')"
    $recName = if ($newAudio.Count -gt 0) { $newAudio[0] } else { "" }
    if ($recName) {
        $magic = App-Sh "head -c 4 files/local_audio/$recName"
        Expect-True "recording-wav-riff-header" ($magic -match "RIFF") "magic=$magic file=$recName"
    }
    $countAfterRec = $filesAfterRec.Count

    # 取消录音：不保存文件
    $t = Open-ImportSheet
    Tap-Text "录一段"; Start-Sleep -Milliseconds 1200
    Wait-Pattern "取消" 6 | Out-Null
    Tap-Text "取消"; Start-Sleep -Milliseconds 1200
    $filesAfterCancel = List-Audio
    Expect-True "recording-cancel-no-file" ($filesAfterCancel.Count -eq $countAfterRec) "before=$countAfterRec after=$($filesAfterCancel.Count)"
    $t = Wait-Pattern "本地文件" 6
    Expect "recording-cancel-back-to-list" @("本地文件", "导入音频", "批量转写") $t
} finally {
    if ($mockProc -ne $null) { Stop-Process -Id $mockProc.Id -Force -ErrorAction SilentlyContinue }
    & $AdbBin -s $Serial reverse --remove tcp:18083 2>$null | Out-Null
    Clean-App
}

Write-Host ""
Write-Host "local-import summary: pass=$($script:pass) fail=$($script:fail)"
if ($script:fail -gt 0) { exit 1 }