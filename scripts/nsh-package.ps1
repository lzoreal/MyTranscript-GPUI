#!/usr/bin/env pwsh
#Requires -Version 7.0
<#
.SYNOPSIS
Builds MyTranscript packages for one or more nsh targets, with explicit signing, checksums and
a machine-readable package-info.json.

.DESCRIPTION
Wraps `nsh package` for windows / android / web / linux / macos / ios / ios-simulator and adds
the steps nsh leaves to the app:

- Windows: compiles the generated Inno Setup script with ISCC.exe (when Inno Setup 6 is
  installed) and optionally signs the exe / installer with signtool.exe.
- Android: signs with a release keystore when keystore secrets are configured; otherwise keeps
  nsh's default debug key and records that explicitly.
- Web: fills CC/AR wasm toolchain defaults when clang is on PATH.
- Linux / macOS / iOS: only run on a host of that OS (nsh builds those hosts there). Signing and
  notarization happen only when the corresponding secrets are present; otherwise the script
  records the skipped step and builds the unsigned / ad-hoc variant instead of faking a signed
  artifact.

Every target writes <out>/package-info.json and <out>/SHA256SUMS.txt. When running in GitHub
Actions the script also appends a short summary to $GITHUB_STEP_SUMMARY.

.PARAMETER Target
One or more targets: windows, android, web, linux, macos, ios, ios-simulator.

.PARAMETER OutRoot
Output root (default: <repo>/nsh/dist). Each target writes to <OutRoot>/<target>.

.PARAMETER SkipSign
Never sign, even when signing secrets are present. Skipped signing is recorded.

.PARAMETER SkipInstaller
Windows only: do not compile the Inno Setup installer (keep the portable folder + zip).

.PARAMETER DryRun
Print the planned commands without running them. Host checks are relaxed; nothing is written.
#>
[CmdletBinding()]
param(
    [string[]]$Target = @("windows"),

    [string]$OutRoot,

    [string]$Entry = "nsh",

    [string]$Icon = "assets/icon.svg",

    [string]$LinuxFormat,

    [ValidateSet("arm64", "x86_64", "universal")]
    [string]$MacArch = "universal",

    [switch]$SkipSign,

    [switch]$SkipInstaller,

    [switch]$DryRun
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$validTargets = @("windows", "android", "web", "linux", "macos", "ios", "ios-simulator")
$expandedTargets = @()
foreach ($item in $Target) {
    foreach ($part in ($item -split ",")) {
        $name = $part.Trim().ToLowerInvariant()
        if (-not $name) { continue }
        if ($validTargets -notcontains $name) {
            throw "unknown target '$name' (expected one of: $($validTargets -join ', '))"
        }
        if ($expandedTargets -notcontains $name) { $expandedTargets += $name }
    }
}
if ($expandedTargets.Count -eq 0) { throw "no targets given" }
$Target = $expandedTargets

$script:RepoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
if (-not $OutRoot) { $OutRoot = Join-Path $script:RepoRoot "nsh/dist" }
$script:OutRootFull = [IO.Path]::GetFullPath($OutRoot)
$script:EntryFull = [IO.Path]::GetFullPath((Join-Path $script:RepoRoot $Entry))
$script:NshJson = Join-Path $script:EntryFull "nsh.json"

if (-not (Test-Path -LiteralPath $script:NshJson)) {
    throw "nsh.json not found at $($script:NshJson); pass -Entry pointing at the nsh app directory"
}

# CI release 调用时通过环境变量注入版本号（只改 runner 的工作区文件，不提交回仓库）；
# 本地调试不设这两个变量，保持仓库里的 nsh.json 版本号不变。
$releaseVersion = [Environment]::GetEnvironmentVariable("NSH_RELEASE_VERSION")
$releaseBuild = [Environment]::GetEnvironmentVariable("NSH_RELEASE_BUILD")
if ($releaseVersion -and $releaseVersion.Trim()) {
    $normalizedVersion = $releaseVersion.Trim().TrimStart("v", "V")
    if ($normalizedVersion -notmatch '^[0-9]+\.[0-9]+\.[0-9]+$') {
        throw "NSH_RELEASE_VERSION '$releaseVersion' is not a valid x.y.z version"
    }
    $config = Get-Content -LiteralPath $script:NshJson -Raw | ConvertFrom-Json
    $config.version = $normalizedVersion
    if ($releaseBuild -and $releaseBuild.Trim()) {
        $normalizedBuild = $releaseBuild.Trim()
        if ($normalizedBuild -notmatch '^[0-9]+$') {
            throw "NSH_RELEASE_BUILD '$releaseBuild' is not an integer"
        }
        $config.build = [int]$normalizedBuild
    }
    $json = $config | ConvertTo-Json -Depth 20
    [IO.File]::WriteAllText($script:NshJson, $json, [Text.UTF8Encoding]::new($false))
    Write-Host "Injected release version $normalizedVersion (build $($config.build)) into $($script:NshJson)"
}

$appConfig = Get-Content -LiteralPath $script:NshJson -Raw | ConvertFrom-Json
$script:AppName = [string]$appConfig.name
$script:AppVersion = [string]$appConfig.version
$script:AppId = [string]$appConfig.id

$script:Results = New-Object System.Collections.Generic.List[object]
$script:Skipped = New-Object System.Collections.Generic.List[string]
$script:TempDirs = New-Object System.Collections.Generic.List[string]

function Get-HostOsName {
    if ($IsWindows) { return "windows" }
    if ($IsMacOS) { return "macos" }
    if ($IsLinux) { return "linux" }
    return "unknown"
}

function Write-Section([string]$Message) {
    Write-Host ""
    Write-Host "== $Message" -ForegroundColor Cyan
}

function Add-Skip([string]$Message) {
    $script:Skipped.Add($Message)
    Write-Host "[skip] $Message" -ForegroundColor Yellow
}

function New-TempDir {
    $dir = Join-Path ([IO.Path]::GetTempPath()) ("myt-package-" + [Guid]::NewGuid().ToString("N"))
    New-Item -ItemType Directory -Path $dir | Out-Null
    $script:TempDirs.Add($dir)
    return $dir
}

function Resolve-CommandPath {
    param([string[]]$Names, [string[]]$Candidates = @())
    foreach ($name in $Names) {
        $cmd = Get-Command $name -ErrorAction SilentlyContinue
        if ($cmd) { return $cmd.Source }
    }
    foreach ($candidate in $Candidates) {
        if ($candidate -and (Test-Path -LiteralPath $candidate)) { return $candidate }
    }
    return $null
}

function Resolve-Iscc {
    $candidates = @()
    if ($IsWindows) {
        $candidates += @(
            (Join-Path ${env:ProgramFiles(x86)} "Inno Setup 6\ISCC.exe"),
            (Join-Path $env:ProgramFiles "Inno Setup 6\ISCC.exe")
        ) | Where-Object { $_ }
    }
    return Resolve-CommandPath -Names @("ISCC.exe", "iscc", "iscc.exe") -Candidates $candidates
}

function Resolve-Signtool {
    $candidates = @()
    if ($IsWindows) {
        $kits = Join-Path ${env:ProgramFiles(x86)} "Windows Kits\10\bin"
        if (Test-Path -LiteralPath $kits) {
            $candidates += Get-ChildItem -LiteralPath $kits -Directory -ErrorAction SilentlyContinue |
                Sort-Object Name -Descending |
                ForEach-Object { Join-Path $_.FullName "x64\signtool.exe" }
        }
    }
    return Resolve-CommandPath -Names @("signtool.exe", "signtool") -Candidates $candidates
}

function Resolve-SecretFile {
    <#
    Resolves a binary secret from either <PathVar> (a path on this machine) or <Base64Var>
    (base64 of the file contents), writing the latter to a temp file. Returns $null when
    neither is set.
    #>
    param([string]$Base64Var, [string]$PathVar, [string]$FileName)
    if ($PathVar) {
        $pathFromEnv = [Environment]::GetEnvironmentVariable($PathVar)
        if ($pathFromEnv -and (Test-Path -LiteralPath $pathFromEnv)) {
            return (Resolve-Path -LiteralPath $pathFromEnv).Path
        }
    }
    $b64 = [Environment]::GetEnvironmentVariable($Base64Var)
    if (-not $b64) { return $null }
    try {
        $bytes = [Convert]::FromBase64String($b64)
    } catch {
        throw "$Base64Var is not valid base64: $($_.Exception.Message)"
    }
    $dir = New-TempDir
    $file = Join-Path $dir $FileName
    [IO.File]::WriteAllBytes($file, $bytes)
    return $file
}

function Invoke-Nsh {
    param([string[]]$Arguments, [string]$WorkingDirectory = $script:EntryFull)
    if ($DryRun) {
        Write-Host "[dry-run] (cwd $WorkingDirectory) nsh $($Arguments -join ' ')"
        return
    }
    $nsh = Get-Command nsh -ErrorAction SilentlyContinue
    if (-not $nsh) {
        throw "nsh CLI not found on PATH. Install it from https://nsh.dev/docs/installation (this repo pins nsh 0.12.0)."
    }
    Push-Location -LiteralPath $WorkingDirectory
    try {
        & $nsh.Source @Arguments
        if ($LASTEXITCODE -ne 0) { throw "nsh $($Arguments -join ' ') failed with exit code $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
}

function Assert-HostForTarget([string]$TargetName) {
    if ($DryRun) { return }
    $hostOs = Get-HostOsName
    switch ($TargetName) {
        "windows" {
            if ($hostOs -ne "windows") { throw "target windows needs a Windows host (current: $hostOs)" }
        }
        "linux" {
            if ($hostOs -ne "linux") {
                throw "nsh package --target linux needs a Linux host with GTK 4.14+ (current: $hostOs). Run it on a Linux runner (see .github/workflows/nsh-package.yml)."
            }
        }
        "macos" {
            if ($hostOs -ne "macos") {
                throw "nsh package --target macos needs a macOS host (current: $hostOs). Run it on a macOS runner (see .github/workflows/nsh-package.yml)."
            }
        }
        "ios" {
            if ($hostOs -ne "macos") {
                throw "nsh package --target ios needs a macOS host with Xcode (current: $hostOs). Run it on a macOS runner (see .github/workflows/nsh-package.yml)."
            }
        }
        "ios-simulator" {
            if ($hostOs -ne "macos") {
                throw "nsh package --target ios-simulator needs a macOS host with Xcode (current: $hostOs). Run it on a macOS runner (see .github/workflows/nsh-package.yml)."
            }
        }
        default { }
    }
}

function Get-TargetOutDir([string]$TargetName) {
    $out = [IO.Path]::GetFullPath((Join-Path $script:OutRootFull $TargetName))
    if (-not $out.StartsWith($script:OutRootFull, [StringComparison]::OrdinalIgnoreCase)) {
        throw "refusing to write outside OutRoot: $out"
    }
    if ((Test-Path -LiteralPath $out) -and -not $DryRun) {
        Remove-Item -LiteralPath $out -Recurse -Force
    }
    if (-not $DryRun) { New-Item -ItemType Directory -Path $out -Force | Out-Null }
    return $out
}

function Find-ArtifactFile {
    param([string]$Out, [string]$Pattern, [string]$Description, [switch]$Optional)
    $hits = @(Get-ChildItem -LiteralPath $Out -Recurse -File -Filter $Pattern -ErrorAction SilentlyContinue)
    if ($hits.Count -eq 0) {
        if ($Optional) { return $null }
        throw "expected $Description ($Pattern) under $Out but none was produced"
    }
    return $hits | Sort-Object FullName | Select-Object -First 1
}

function Test-ZipArtifact {
    param([string]$Path, [string[]]$RequiredPatterns)
    Add-Type -AssemblyName System.IO.Compression.FileSystem
    $zip = [IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $names = @($zip.Entries | ForEach-Object { $_.FullName })
        foreach ($pattern in $RequiredPatterns) {
            $found = $names | Where-Object { $_ -like $pattern } | Select-Object -First 1
            if (-not $found) { throw "archive $Path has no entry matching $pattern" }
        }
    } finally {
        $zip.Dispose()
    }
}

function Get-FileSha256([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash.ToLowerInvariant()
}

function Complete-Target {
    param(
        [string]$TargetName,
        [string]$Out,
        [string]$Signing,
        [string[]]$Checks = @(),
        [string[]]$Notes = @()
    )
    if ($DryRun) {
        $script:Results.Add([pscustomobject]@{
                target      = $TargetName
                out         = $Out
                signing     = "$Signing (dry-run)"
                bytes       = 0
                artifactCount = 0
                skipped     = @($script:Skipped)
                notes       = @($Notes)
            })
        return
    }
    $files = @(Get-ChildItem -LiteralPath $Out -Recurse -File |
            Where-Object { $_.Name -ne "SHA256SUMS.txt" -and $_.Name -ne "package-info.json" } |
            Sort-Object FullName)
    if ($files.Count -eq 0) { throw "$TargetName produced no files in $Out" }

    $artifacts = @()
    $sumLines = @()
    foreach ($file in $files) {
        $rel = $file.FullName.Substring($Out.Length).TrimStart("\", "/").Replace("\", "/")
        $hash = Get-FileSha256 $file.FullName
        $artifacts += [pscustomobject]@{ path = $rel; bytes = $file.Length; sha256 = $hash }
        $sumLines += "$hash  $rel"
    }
    $sumPath = Join-Path $Out "SHA256SUMS.txt"
    Set-Content -LiteralPath $sumPath -Value ($sumLines -join "`n") -Encoding utf8

    $info = [pscustomobject]@{
        name          = $script:AppName
        id            = $script:AppId
        version       = $script:AppVersion
        target        = $TargetName
        builtOn       = Get-HostOsName
        signing       = $Signing
        skipped       = @($script:Skipped)
        notes         = @($Notes)
        checks        = @($Checks)
        artifacts     = $artifacts
        totalBytes    = ($artifacts | Measure-Object -Property bytes -Sum).Sum
    }
    $infoPath = Join-Path $Out "package-info.json"
    Set-Content -LiteralPath $infoPath -Value ($info | ConvertTo-Json -Depth 6) -Encoding utf8

    $totalMb = [Math]::Round($info.totalBytes / 1MB, 2)
    Write-Host "[ok] $TargetName -> $Out ($($artifacts.Count) files, $totalMb MB, signing=$Signing)" -ForegroundColor Green
    foreach ($artifact in $artifacts) {
        if ($artifact.path -notmatch "/") {
            Write-Host ("     {0,-38} {1,10:N2} MB  sha256 {2}..." -f $artifact.path, ($artifact.bytes / 1MB), $artifact.sha256.Substring(0, 12))
        }
    }
    $script:Results.Add([pscustomobject]@{
            target      = $TargetName
            out         = $Out
            signing     = $Signing
            bytes       = $info.totalBytes
            artifactCount = $artifacts.Count
            skipped     = @($script:Skipped)
            notes       = @($Notes)
        })
}

# ---------------- Windows ----------------

function Sign-WindowsFiles {
    param([string]$Out)
    if ($SkipSign) {
        Add-Skip "Windows signing: -SkipSign given; exe and installer are unsigned"
        return "unsigned"
    }
    $pfx = Resolve-SecretFile -Base64Var "WINDOWS_SIGN_CERT_BASE64" -PathVar "WINDOWS_SIGN_CERT_PFX" -FileName "windows-cert.pfx"
    $password = [Environment]::GetEnvironmentVariable("WINDOWS_SIGN_CERT_PASSWORD")
    if (-not $pfx -or -not $password) {
        Add-Skip "Windows signing: WINDOWS_SIGN_CERT_BASE64 / WINDOWS_SIGN_CERT_PFX + WINDOWS_SIGN_CERT_PASSWORD not set; exe and installer are unsigned"
        return "unsigned"
    }
    $signtool = Resolve-Signtool
    if (-not $signtool) {
        throw "Windows signing secrets are set but signtool.exe was not found (install the Windows SDK signing tools)."
    }
    $timestamp = [Environment]::GetEnvironmentVariable("WINDOWS_SIGN_TIMESTAMP_URL")
    if (-not $timestamp) { $timestamp = "http://timestamp.digicert.com" }
    $targets = @()
    $exe = Find-ArtifactFile -Out $Out -Pattern "$($script:AppName).exe" -Description "Windows runner exe"
    $targets += $exe.FullName
    $setup = Find-ArtifactFile -Out $Out -Pattern "*-setup.exe" -Description "installer" -Optional
    if ($setup) { $targets += $setup.FullName }
    foreach ($path in $targets) {
        Write-Host "signing $path"
        & $signtool sign /fd SHA256 /f $pfx /p $password /tr $timestamp /td SHA256 $path
        if ($LASTEXITCODE -ne 0) { throw "signtool failed for $path (exit $LASTEXITCODE)" }
        & $signtool verify /pa $path
        if ($LASTEXITCODE -ne 0) { throw "signtool verify failed for $path (exit $LASTEXITCODE)" }
    }
    return "authenticode"
}

function Invoke-WindowsTarget {
    $out = Get-TargetOutDir "windows"
    Write-Section "windows"
    Assert-HostForTarget "windows"
    $arguments = @("package", "--target", "windows", "--icon", $Icon, "--out", $out)
    $format = [Environment]::GetEnvironmentVariable("WINDOWS_PACKAGE_FORMAT")
    $notes = @()
    if ($format -eq "msix") {
        $arguments += @("--format", "msix")
        $pfx = $null
        if (-not $SkipSign) {
            $pfx = Resolve-SecretFile -Base64Var "WINDOWS_SIGN_CERT_BASE64" -PathVar "WINDOWS_SIGN_CERT_PFX" -FileName "windows-cert.pfx"
        }
        if ($pfx -and [Environment]::GetEnvironmentVariable("WINDOWS_SIGN_CERT_PASSWORD")) {
            $arguments += @("--sign", $pfx)
            $env:NSH_WINDOWS_CERT_PASSWORD = [Environment]::GetEnvironmentVariable("WINDOWS_SIGN_CERT_PASSWORD")
        } else {
            Add-Skip "Windows MSIX signing: no certificate secret; nsh builds an unsigned MSIX (Windows refuses to install it until signed)"
        }
        $notes += "format=msix"
    }
    Invoke-Nsh $arguments
    if ($DryRun) { Complete-Target -TargetName "windows" -Out $out -Signing "unsigned" -Notes $notes; return }

    $iss = Find-ArtifactFile -Out $out -Pattern "*.iss" -Description "Inno Setup script" -Optional
    $setup = Find-ArtifactFile -Out $out -Pattern "*-setup.exe" -Description "installer" -Optional
    if ($SkipInstaller) {
        Add-Skip "Windows installer: -SkipInstaller given; portable folder + zip kept"
    } elseif ($iss -and -not $setup) {
        $iscc = Resolve-Iscc
        if (-not $iscc) {
            Add-Skip "Windows installer: ISCC.exe (Inno Setup 6) not found; portable folder, zip and $($iss.Name) kept"
        } else {
            Push-Location -LiteralPath $out
            try {
                & $iscc "/O$out" $iss.FullName
                if ($LASTEXITCODE -ne 0) { throw "ISCC.exe failed for $($iss.FullName) (exit $LASTEXITCODE)" }
            } finally {
                Pop-Location
            }
            $setup = Find-ArtifactFile -Out $out -Pattern "*-setup.exe" -Description "installer after ISCC"
            $notes += "installer compiled with ISCC ($iscc)"
        }
    } elseif ($setup) {
        $notes += "installer compiled by nsh package"
    }

    $checks = @()
    $zip = Find-ArtifactFile -Out $out -Pattern "$($script:AppName).zip" -Description "portable zip"
    Test-ZipArtifact -Path $zip.FullName -RequiredPatterns @("*/$($script:AppName).exe", "*/*/bundle.nshc")
    $checks += "portable zip entries verified: $($zip.Name)"
    $exe = Find-ArtifactFile -Out $out -Pattern "$($script:AppName).exe" -Description "Windows runner exe"
    $checks += "exe present: $($exe.Name) ($([Math]::Round($exe.Length / 1MB, 2)) MB)"
    if ($setup) { $checks += "installer present: $($setup.Name) ($([Math]::Round($setup.Length / 1MB, 2)) MB)" }

    $signing = Sign-WindowsFiles -Out $out
    Complete-Target -TargetName "windows" -Out $out -Signing $signing -Checks $checks -Notes $notes
}

# ---------------- Android ----------------

function Invoke-AndroidTarget {
    $out = Get-TargetOutDir "android"
    Write-Section "android"
    Assert-HostForTarget "android"
    $abis = [Environment]::GetEnvironmentVariable("ANDROID_ABIS")
    if (-not $abis) { $abis = "arm64-v8a,armeabi-v7a,x86_64" }
    $arguments = @("package", "--target", "android", "--abi", $abis, "--icon", $Icon, "--out", $out)
    $signing = "debug-key"
    $keystore = $null
    if (-not $SkipSign) {
        $keystore = Resolve-SecretFile -Base64Var "ANDROID_KEYSTORE_BASE64" -PathVar "ANDROID_KEYSTORE_PATH" -FileName "release.jks"
    }
    $alias = [Environment]::GetEnvironmentVariable("ANDROID_KEY_ALIAS")
    $password = [Environment]::GetEnvironmentVariable("ANDROID_KEYSTORE_PASSWORD")
    if (-not $SkipSign -and $keystore -and $alias -and $password) {
        $arguments += @("--keystore", $keystore, "--key-alias", $alias)
        # nsh reads the store password from NSH_KEYSTORE_PASSWORD; keeping it out of argv.
        $env:NSH_KEYSTORE_PASSWORD = $password
        $signing = "release-keystore"
        $keyPassword = [Environment]::GetEnvironmentVariable("ANDROID_KEY_PASSWORD")
        if ($keyPassword -and $keyPassword -ne $password) {
            Add-Skip "Android signing: ANDROID_KEY_PASSWORD differs from ANDROID_KEYSTORE_PASSWORD; nsh uses one password, make the key password match the store password"
        }
    } else {
        Add-Skip "Android signing: ANDROID_KEYSTORE_BASE64 / ANDROID_KEYSTORE_PATH + ANDROID_KEY_ALIAS + ANDROID_KEYSTORE_PASSWORD not set; APK is signed with nsh's default debug key (not for release)"
    }
    Invoke-Nsh $arguments
    if ($DryRun) { Complete-Target -TargetName "android" -Out $out -Signing $signing; return }

    $apk = Find-ArtifactFile -Out $out -Pattern "$($script:AppName).apk" -Description "Android APK"
    Test-ZipArtifact -Path $apk.FullName -RequiredPatterns @("AndroidManifest.xml", "*.dex")
    $checks = @("apk zip entries verified (AndroidManifest.xml + dex): $($apk.Name) ($([Math]::Round($apk.Length / 1MB, 2)) MB)")
    Complete-Target -TargetName "android" -Out $out -Signing $signing -Checks $checks
}

# ---------------- Web ----------------

function Invoke-WebTarget {
    $out = Get-TargetOutDir "web"
    Write-Section "web"
    Assert-HostForTarget "web"
    if (-not [Environment]::GetEnvironmentVariable("CC_wasm32_unknown_unknown")) {
        $clang = Resolve-CommandPath -Names @("clang.exe", "clang")
        if ($clang) {
            $env:CC_wasm32_unknown_unknown = $clang
        } else {
            Write-Host "[note] clang not on PATH; wasm C compilation (QuickJS) needs CC_wasm32_unknown_unknown=clang" -ForegroundColor Yellow
        }
    }
    if (-not [Environment]::GetEnvironmentVariable("CXX_wasm32_unknown_unknown")) {
        $clangxx = Resolve-CommandPath -Names @("clang++.exe", "clang++")
        if ($clangxx) { $env:CXX_wasm32_unknown_unknown = $clangxx }
    }
    if (-not [Environment]::GetEnvironmentVariable("AR_wasm32_unknown_unknown")) {
        $ar = Resolve-CommandPath -Names @("llvm-ar.exe", "llvm-ar", "ar")
        if ($ar) { $env:AR_wasm32_unknown_unknown = $ar }
    }
    $arguments = @("package", "--target", "web", "--icon", $Icon, "--out", $out)
    $assetUrl = [Environment]::GetEnvironmentVariable("WEB_ASSET_URL")
    if ($assetUrl) { $arguments += @("--asset-url", $assetUrl) }
    Invoke-Nsh $arguments
    if ($DryRun) { Complete-Target -TargetName "web" -Out $out -Signing "none"; return }

    $index = Find-ArtifactFile -Out $out -Pattern "index.html" -Description "web index.html"
    $html = Get-Content -LiteralPath $index.FullName -Raw
    if ($html -notmatch "<script") { throw "web index.html at $($index.FullName) has no <script> tag" }
    $checks = @("index.html present and references scripts: $($index.FullName.Substring($out.Length).TrimStart('\','/'))")
    $zip = Find-ArtifactFile -Out $out -Pattern "$($script:AppName)-web.zip" -Description "web zip" -Optional
    if ($zip) {
        Test-ZipArtifact -Path $zip.FullName -RequiredPatterns @("*/index.html")
        $checks += "web zip entries verified: $($zip.Name)"
    }
    Complete-Target -TargetName "web" -Out $out -Signing "none" -Checks $checks
}

# ---------------- Linux ----------------

function Invoke-LinuxTarget {
    $out = Get-TargetOutDir "linux"
    Write-Section "linux"
    Assert-HostForTarget "linux"
    $arguments = @("package", "--target", "linux", "--icon", $Icon, "--out", $out)
    if ($LinuxFormat) { $arguments += @("--format", $LinuxFormat) }
    Invoke-Nsh $arguments
    if ($DryRun) { Complete-Target -TargetName "linux" -Out $out -Signing "none"; return }

    $tar = Find-ArtifactFile -Out $out -Pattern "*.tar.gz" -Description "Linux tarball"
    $checks = @("tarball present: $($tar.Name) ($([Math]::Round($tar.Length / 1MB, 2)) MB)")
    $desktop = Find-ArtifactFile -Out $out -Pattern "*.desktop" -Description "Linux .desktop entry" -Optional
    if ($desktop) { $checks += "desktop entry present: $($desktop.Name)" }
    Complete-Target -TargetName "linux" -Out $out -Signing "none" -Checks $checks
}

# ---------------- macOS ----------------

function Invoke-MacosTarget {
    $out = Get-TargetOutDir "macos"
    Write-Section "macos"
    Assert-HostForTarget "macos"
    $arguments = @("package", "--target", "macos", "--icon", $Icon, "--out", $out, "--arch", $MacArch)
    $identity = [Environment]::GetEnvironmentVariable("APPLE_SIGN_IDENTITY")
    $signing = "adhoc"
    $notarize = $false
    if ($SkipSign -or -not $identity) {
        $arguments += @("--sign", "-")
        Add-Skip "macOS signing: APPLE_SIGN_IDENTITY (Developer ID Application: ...) not set; .app is ad-hoc signed (not notarized, not redistributable)"
    } else {
        $arguments += @("--sign", $identity)
        $profile = Resolve-SecretFile -Base64Var "APPLE_MACOS_PROFILE_BASE64" -PathVar "APPLE_MACOS_PROFILE_PATH" -FileName "macos.provisionprofile"
        if ($profile) { $arguments += @("--profile", $profile) }
        $signing = "developer-id"
        $notarize = $true
    }
    Invoke-Nsh $arguments
    if ($DryRun) { Complete-Target -TargetName "macos" -Out $out -Signing $signing; return }

    $app = Get-ChildItem -LiteralPath $out -Recurse -Directory -Filter "*.app" -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $app) { throw "expected a macOS .app bundle under $out but none was produced" }
    $checks = @(".app bundle present: $($app.Name)")

    if ($notarize) {
        $appleId = [Environment]::GetEnvironmentVariable("APPLE_ID")
        $applePassword = [Environment]::GetEnvironmentVariable("APPLE_APP_SPECIFIC_PASSWORD")
        $teamId = [Environment]::GetEnvironmentVariable("APPLE_TEAM_ID")
        if ($appleId -and $applePassword -and $teamId) {
            $zip = Join-Path $out "$($app.BaseName)-notarize.zip"
            & ditto -c -k --keepParent $app.FullName $zip
            if ($LASTEXITCODE -ne 0) { throw "ditto failed to archive $($app.FullName)" }
            & xcrun notarytool submit $zip --apple-id $appleId --team-id $teamId --password $applePassword --wait
            if ($LASTEXITCODE -ne 0) { throw "xcrun notarytool submit failed (exit $LASTEXITCODE)" }
            & xcrun stapler staple $app.FullName
            if ($LASTEXITCODE -ne 0) { throw "xcrun stapler staple failed (exit $LASTEXITCODE)" }
            Remove-Item -LiteralPath $zip -Force -ErrorAction SilentlyContinue
            $checks += "notarized with notarytool and stapled"
            $signing = "developer-id-notarized"
        } else {
            Add-Skip "macOS notarization: APPLE_ID / APPLE_APP_SPECIFIC_PASSWORD / APPLE_TEAM_ID not set; signed .app is not notarized"
        }
    }
    Complete-Target -TargetName "macos" -Out $out -Signing $signing -Checks $checks
}

# ---------------- iOS ----------------

function Invoke-IosSimulatorTarget {
    $out = Get-TargetOutDir "ios-simulator"
    Write-Section "ios-simulator"
    Assert-HostForTarget "ios-simulator"
    $arguments = @("package", "--target", "ios-simulator", "--icon", $Icon, "--out", $out)
    Invoke-Nsh $arguments
    if ($DryRun) { Complete-Target -TargetName "ios-simulator" -Out $out -Signing "simulator-adhoc"; return }
    $app = Get-ChildItem -LiteralPath $out -Recurse -Directory -Filter "*.app" -ErrorAction SilentlyContinue | Select-Object -First 1
    if (-not $app) { throw "expected an iOS simulator .app under $out but none was produced" }
    Complete-Target -TargetName "ios-simulator" -Out $out -Signing "simulator-adhoc" -Checks @("simulator .app present: $($app.Name)")
}

function Invoke-IosTarget {
    $out = Get-TargetOutDir "ios"
    Write-Section "ios"
    Assert-HostForTarget "ios"
    # App Store Connect rejects transparent pixels in the device app icon; use the opaque
    # square variant by default while leaving simulator/desktop platforms on the rounded icon.
    $iosIcon = $Icon
    if ($Icon -eq "assets/icon.svg" -and (Test-Path -LiteralPath (Join-Path $script:EntryFull "assets/icon-ios.svg"))) {
        $iosIcon = "assets/icon-ios.svg"
    }
    $arguments = @("package", "--target", "ios", "--icon", $iosIcon, "--out", $out)
    $identity = [Environment]::GetEnvironmentVariable("APPLE_SIGN_IDENTITY")
    $profile = $null
    if (-not $SkipSign) {
        $profile = Resolve-SecretFile -Base64Var "APPLE_PROVISIONING_PROFILE_BASE64" -PathVar "APPLE_PROVISIONING_PROFILE_PATH" -FileName "ios.mobileprovision"
    }
    $signing = "unsigned"
    if (-not $SkipSign -and $identity -and $profile) {
        $arguments += @("--sign", $identity, "--profile", $profile)
        $signing = "device-signed"
    } else {
        Add-Skip "iOS device signing: APPLE_SIGN_IDENTITY + APPLE_PROVISIONING_PROFILE_BASE64/PATH not set; producing an unsigned .app (not installable on devices; needs an Apple Development/Distribution certificate in the keychain and a provisioning profile for $($script:AppId))"
    }
    Invoke-Nsh $arguments
    if ($DryRun) { Complete-Target -TargetName "ios" -Out $out -Signing $signing; return }

    if ($signing -eq "device-signed") {
        $ipa = Find-ArtifactFile -Out $out -Pattern "*.ipa" -Description "signed iOS .ipa"
        Test-ZipArtifact -Path $ipa.FullName -RequiredPatterns @("Payload/*.app/Info.plist")
        Complete-Target -TargetName "ios" -Out $out -Signing $signing -Checks @("signed .ipa present: $($ipa.Name) ($([Math]::Round($ipa.Length / 1MB, 2)) MB)")
    } else {
        $app = Get-ChildItem -LiteralPath $out -Recurse -Directory -Filter "*.app" -ErrorAction SilentlyContinue | Select-Object -First 1
        if (-not $app) { throw "expected an unsigned iOS .app under $out but none was produced" }
        Complete-Target -TargetName "ios" -Out $out -Signing $signing -Checks @("unsigned .app present: $($app.Name) (device signing skipped)")
    }
}

# ---------------- main ----------------

Write-Host "MyTranscript $($script:AppVersion) ($($script:AppId)) - nsh packaging on $(Get-HostOsName)"
Write-Host "repo: $($script:RepoRoot)"
Write-Host "out:  $($script:OutRootFull)"
Write-Host "targets: $($Target -join ', ')"

try {
    foreach ($t in $Target) {
        switch ($t) {
            "windows" { Invoke-WindowsTarget }
            "android" { Invoke-AndroidTarget }
            "web" { Invoke-WebTarget }
            "linux" { Invoke-LinuxTarget }
            "macos" { Invoke-MacosTarget }
            "ios" { Invoke-IosTarget }
            "ios-simulator" { Invoke-IosSimulatorTarget }
        }
    }
} finally {
    foreach ($dir in $script:TempDirs) {
        if (Test-Path -LiteralPath $dir) { Remove-Item -LiteralPath $dir -Recurse -Force -ErrorAction SilentlyContinue }
    }
    if ($env:GITHUB_STEP_SUMMARY) {
        $lines = @("### nsh package - $($script:AppName) $($script:AppVersion)", "")
        foreach ($r in $script:Results) {
            $lines += "- ``$($r.target)``: signing=``$($r.signing)``, artifacts=$($r.artifactCount), out=``$($r.out)``"
        }
        if ($script:Skipped.Count -gt 0) {
            $lines += ""
            $lines += "**Skipped steps (missing tools or secrets; no fake signed artifacts):**"
            foreach ($s in $script:Skipped) { $lines += "- $s" }
        }
        $lines += ""
        Add-Content -LiteralPath $env:GITHUB_STEP_SUMMARY -Value ($lines -join "`n") -Encoding utf8
    }
}

Write-Host ""
Write-Host "Summary:"
foreach ($r in $script:Results) {
    Write-Host ("  {0,-14} signing={1,-24} artifacts={2} out={3}" -f $r.target, $r.signing, $r.artifactCount, $r.out)
}
if ($script:Skipped.Count -gt 0) {
    Write-Host "Skipped:"
    foreach ($s in $script:Skipped) { Write-Host "  - $s" -ForegroundColor Yellow }
}
