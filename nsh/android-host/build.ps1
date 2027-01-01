# Builds the native host AAR and refreshes prebuilt/ used by `nsh package --target android`.
# Usage: pwsh -File build.ps1 [-Tests] [-SkipPrebuilt] [-Online]
param(
    [switch]$Tests,
    [switch]$SkipPrebuilt,
    [switch]$Online
)

$ErrorActionPreference = "Stop"

if (-not $env:JAVA_HOME) {
    $candidate = Get-ChildItem "C:\Program Files\Eclipse Adoptium" -Directory -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -like "jdk-*" } | Sort-Object Name | Select-Object -Last 1
    if ($candidate) { $env:JAVA_HOME = $candidate.FullName }
}
if (-not $env:JAVA_HOME) { throw "JAVA_HOME is not set and no Eclipse Adoptium JDK was found." }
$env:Path = "$env:JAVA_HOME\bin;$env:Path"

if (-not $env:ANDROID_HOME) {
    $sdk = if ($env:LOCALAPPDATA) { Join-Path $env:LOCALAPPDATA "Android\Sdk" } else { $null }
    if ($sdk -and (Test-Path $sdk)) { $env:ANDROID_HOME = $sdk }
}
if (-not $env:ANDROID_HOME) { throw "ANDROID_HOME is not set and %LOCALAPPDATA%\Android\Sdk was not found." }
$env:ANDROID_SDK_ROOT = $env:ANDROID_HOME

$tasks = @()
if ($Tests) { $tasks += ":host:testDebugUnitTest" }
if (-not $SkipPrebuilt) { $tasks += ":host:exportPrebuilt" }

Set-Location $PSScriptRoot
$arguments = @("--console=plain")
if (-not $Online) { $arguments = @("--offline") + $arguments }
if ($tasks.Count -gt 0) {
    & .\gradlew.bat @arguments @tasks
} else {
    & .\gradlew.bat @arguments :host:assembleRelease
}
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

if (-not $SkipPrebuilt) {
    Get-ChildItem (Join-Path $PSScriptRoot "prebuilt") | Select-Object Name, Length
}
