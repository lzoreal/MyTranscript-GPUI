#Requires -Version 7.0
<#
.SYNOPSIS
  Install and smoke-test a MyTranscript nsh Android APK on an already reachable
  emulator or device, and capture diagnostic output.

.DESCRIPTION
  This script never kills processes, uninstalls other apps, or clears user data.
  If no adb device is online it only reports the environment (and optionally
  attempts `adb connect` to MuMu endpoints, including the port reported by
  MuMuManager on MuMu 15). Exit codes:
    0 = smoke test completed (or dry run succeeded)
    2 = blocked: no online adb device and/or no APK found
    1 = an adb/install/launch step failed

.PARAMETER ApkPath
  Explicit APK path. Otherwise the script searches worktree/local dist folders.

.PARAMETER Serial
  adb device serial when multiple devices are connected.

.PARAMETER ConnectMuMu
  Try `adb connect` to MuMu endpoints (MuMuManager-reported port, 16384, 7555) before listing devices.

.PARAMETER OutDir
  Output folder for screenshots/logcat/dumps. Default: artifacts/android-verify.

.PARAMETER DryRun
  Validate environment and print planned commands without installing/launching.
#>
[CmdletBinding()]
param(
  [string]$ApkPath,
  [string]$Serial,
  [switch]$ConnectMuMu,
  [string]$OutDir = "artifacts/android-verify",
  [switch]$DryRun,
  [int]$LaunchWaitSeconds = 6
)

$ErrorActionPreference = "Stop"
$PackageId = "com.myt.cover.nsh"

function Write-Info([string]$Message) { Write-Host "[android-verify] $Message" }
function Write-Blocked([string]$Message) { Write-Host "[blocked] $Message" }

function Find-Adb {
  $candidates = New-Object System.Collections.Generic.List[string]
  foreach ($path in @("D:\Android\Sdk\platform-tools\adb.exe")) {
    if ($path -and (Test-Path -LiteralPath $path)) { $candidates.Add($path) }
  }
  foreach ($root in @($env:ANDROID_HOME, $env:ANDROID_SDK_ROOT)) {
    if (-not $root) { continue }
    $path = Join-Path $root "platform-tools\adb.exe"
    if (Test-Path -LiteralPath $path) { $candidates.Add($path) }
  }
  if ($candidates.Count -gt 0) { return $candidates[0] }
  $cmd = Get-Command adb -ErrorAction SilentlyContinue
  if ($cmd) { return $cmd.Source }
  return $null
}

function Find-Apk([string]$explicit) {
  if ($explicit) {
    if (Test-Path -LiteralPath $explicit) { return (Resolve-Path -LiteralPath $explicit).Path }
    throw "APK not found: $explicit"
  }
  $roots = @(
    (Get-Location).Path,
    "D:\gpui-worktrees\r12-android",
    "D:\gpui-probe\nsh\dist\android",
    "D:\gpui-probe\android\app\build\outputs\apk\release",
    (Join-Path (Get-Location).Path "apks")
  ) | Where-Object { $_ -and (Test-Path -LiteralPath $_) } | Select-Object -Unique
  $hits = foreach ($root in $roots) {
    Get-ChildItem -LiteralPath $root -File -Filter "*.apk" -Recurse -ErrorAction SilentlyContinue |
      Where-Object { $_.Name -match "MyTranscript|universal|arm64|x86_64" }
  }
  # Prefer arm64/universal for real devices, x86_64 for emulators.
  $best = $hits | Sort-Object `
    @{ Expression = { if ($_.Name -match "x86_64") { 0 } elseif ($_.Name -match "arm64") { 1 } else { 2 } }; Ascending = $true }, `
    @{ Expression = { $_.LastWriteTime }; Descending = $true } |
    Select-Object -First 1
  return $best
}

function Invoke-Adb([string[]]$Arguments, [switch]$AllowFail) {
  $output = & $script:Adb @Arguments 2>&1
  $code = $LASTEXITCODE
  if ($code -ne 0 -and -not $AllowFail) {
    $text = ($output | Out-String).Trim()
    throw "adb $($Arguments -join ' ') failed (exit $code): $text"
  }
  return @{ Output = ($output | Out-String).Trim(); Code = $code }
}

$adb = Find-Adb
if (-not $adb) {
  Write-Blocked "adb not found (looked in Android SDK and PATH)."
  exit 2
}
$script:Adb = $adb

if ($ConnectMuMu) {
  $endpoints = New-Object System.Collections.Generic.List[string]
  $mumuManager = "D:\Program Files\Netease\MuMu\nx_main\MuMuManager.exe"
  if (Test-Path -LiteralPath $mumuManager) {
    foreach ($mgrArgs in @(@("info", "-v", "0"), @("info", "-v", "all"))) {
      try {
        $raw = (& $mumuManager @mgrArgs 2>$null | Out-String).Trim()
        if (-not $raw.StartsWith("{")) { continue }
        $parsed = $raw | ConvertFrom-Json
        $items = @()
        if ($parsed.PSObject.Properties.Name -contains "adb_port") {
          $items = @($parsed)
        } else {
          $items = @($parsed.PSObject.Properties | ForEach-Object { $_.Value })
        }
        foreach ($item in $items) {
          if ($item.adb_host_ip -and $item.adb_port) {
            $endpoints.Add("$($item.adb_host_ip):$($item.adb_port)")
          }
        }
      } catch {
        # MuMuManager may not be running; fall back to the well-known ports below.
      }
    }
  }
  foreach ($fallback in @("127.0.0.1:16384", "127.0.0.1:7555")) {
    $endpoints.Add($fallback)
  }
  foreach ($endpoint in ($endpoints | Select-Object -Unique)) {
    Write-Info "Trying MuMu adb endpoint $endpoint ..."
    $r = Invoke-Adb @("connect", $endpoint) -AllowFail
    Write-Info $r.Output
  }
}

$devices = (Invoke-Adb @("devices")).Output -split "`r?`n" |
  Select-Object -Skip 1 | Where-Object { $_ -match "^\S+\s+device$" } |
  ForEach-Object { ($_ -split "\s+")[0] }

if ($Serial) {
  if ($devices -notcontains $Serial) {
    Write-Blocked "Requested device '$Serial' is not online. Online: $($devices -join ', ')"
    exit 2
  }
  $targetSerial = $Serial
} elseif ($devices.Count -gt 0) {
  $targetSerial = $devices[0]
} else {
  Write-Blocked "No online adb device. Start MuMu and re-run with -ConnectMuMu, or connect a real device with USB debugging."
  Write-Info ("adb: " + (Invoke-Adb @("version")).Output.Split("`n")[0].Trim())
  exit 2
}

$apk = Find-Apk $ApkPath
if (-not $apk) {
  Write-Blocked "No MyTranscript APK found (pass -ApkPath)."
  exit 2
}

Write-Info "adb=$adb"
Write-Info "device=$targetSerial"
Write-Info "apk=$apk"
if ($DryRun) {
  Write-Info "DryRun: would run adb -s $targetSerial install -r `"$apk`""
  Write-Info "DryRun: would launch $PackageId, wait $LaunchWaitSeconds s, capture logcat + dumpsys + screenshot in $OutDir"
  exit 0
}

$resolvedOut = if ([IO.Path]::IsPathRooted($OutDir)) { $OutDir } else { Join-Path (Get-Location).Path $OutDir }
New-Item -ItemType Directory -Path $resolvedOut -Force | Out-Null

$r = Invoke-Adb @("-s", $targetSerial, "install", "-r", $apk)
Write-Info $r.Output
if ($r.Output -notmatch "Success") {
  throw "adb install did not report Success"
}

$resolve = Invoke-Adb @("-s", $targetSerial, "shell", "cmd", "package", "resolve-activity", "--brief", $PackageId) -AllowFail
$component = (($resolve.Output -split "`r?`n") | Where-Object { $_ -match "/" } | Select-Object -Last 1)
if (-not $component) {
  $component = "$PackageId/.MainActivity"
  Write-Info "resolve-activity failed; falling back to $component"
}
Write-Info "activity=$component"

Invoke-Adb @("-s", $targetSerial, "logcat", "-c") -AllowFail | Out-Null
$start = Invoke-Adb @("-s", $targetSerial, "shell", "am", "start", "-W", "-n", $component.Trim()) -AllowFail
Write-Info $start.Output
if ($start.Code -ne 0 -or $start.Output -match "Error") {
  throw "Failed to start $component"
}
Start-Sleep -Seconds $LaunchWaitSeconds

$pidText = (Invoke-Adb @("-s", $targetSerial, "shell", "pidof", $PackageId) -AllowFail).Output
if (-not $pidText.Trim()) {
  throw "Process $PackageId is not running after launch"
}

$logcat = Invoke-Adb @("-s", $targetSerial, "logcat", "-d", "-t", "1500")
Set-Content -LiteralPath (Join-Path $resolvedOut "logcat.txt") -Value $logcat.Output -Encoding utf8

$dumpsys = Invoke-Adb @("-s", $targetSerial, "shell", "dumpsys", "activity", "activities") -AllowFail
Set-Content -LiteralPath (Join-Path $resolvedOut "dumpsys-activities.txt") -Value $dumpsys.Output -Encoding utf8

$shotTarget = "/sdcard/myt-verify-home.png"
Invoke-Adb @("-s", $targetSerial, "shell", "screencap", "-p", $shotTarget) -AllowFail | Out-Null
$pull = Invoke-Adb @("-s", $targetSerial, "pull", $shotTarget, (Join-Path $resolvedOut "home.png")) -AllowFail
Write-Info $pull.Output

$fatal = @($logcat.Output -split "`r?`n" | Where-Object { $_ -match "FATAL EXCEPTION|AndroidRuntime:.*(FATAL|Process: $([regex]::Escape($PackageId)))" })
$result = [ordered]@{
  package = $PackageId
  serial = $targetSerial
  apk = $apk
  component = $component.Trim()
  pid = $pidText.Trim()
  fatalLines = $fatal.Count
  screenshot = (Join-Path $resolvedOut "home.png")
  capturedAt = (Get-Date).ToString("o")
}
[IO.File]::WriteAllText((Join-Path $resolvedOut "result.json"), ($result | ConvertTo-Json -Depth 5), [Text.UTF8Encoding]::new($false))
Write-Info ("Done. PID=$($pidText.Trim()) fatalLines=$($fatal.Count) out=$resolvedOut")
if ($fatal.Count -gt 0) {
  Write-Blocked "logcat contains fatal lines; inspect logcat.txt"
  exit 1
}
exit 0
