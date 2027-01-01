#!/usr/bin/env pwsh
#Requires -Version 7.0
<#
.SYNOPSIS
Collects a single canonical, versioned release asset from an nsh package output directory.

.DESCRIPTION
The nsh package output dirs contain loose bundles (app folders, .app, .ipa, unsigned binaries).
GitHub Releases need one stable file per platform with the release version in its name. This
script picks the packed artifact nsh already produced or creates a portable archive in the
right host environment (ditto on macOS, plain copy elsewhere), then writes it to
<DestRoot>/MyTranscript-<version>-<platform>.<ext>.

.PARAMETER Target
nsh target name: android, web, linux, macos, ios, ios-simulator.

.PARAMETER OutRoot
Package output root passed to scripts/nsh-package.ps1 (default: nsh/dist).

.PARAMETER DestRoot
Destination directory for the normalized asset (default: release-assets).
#>
[CmdletBinding()]
param(
    [Parameter(Mandatory = $true)]
    [ValidateSet("android", "web", "linux", "macos", "ios", "ios-simulator")]
    [string]$Target,

    [string]$OutRoot = "nsh/dist",

    [string]$DestRoot = "release-assets"
)

Set-StrictMode -Version Latest
$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$outPath = if ([IO.Path]::IsPathRooted($OutRoot)) { Join-Path $OutRoot $Target } else { Join-Path (Join-Path $repoRoot $OutRoot) $Target }
$destPath = if ([IO.Path]::IsPathRooted($DestRoot)) { $DestRoot } else { Join-Path $repoRoot $DestRoot }
$outDir = [IO.Path]::GetFullPath($outPath)
$destDir = [IO.Path]::GetFullPath($destPath)
$infoPath = Join-Path $outDir "package-info.json"

if (-not (Test-Path -LiteralPath $infoPath)) {
    throw "package-info.json not found at $infoPath; run scripts/nsh-package.ps1 -Target $Target first"
}
$info = Get-Content -LiteralPath $infoPath -Raw | ConvertFrom-Json
$version = [string]$info.version
if (-not $version) {
    throw "package-info.json at $infoPath has no version"
}
New-Item -ItemType Directory -Path $destDir -Force | Out-Null

function Find-OutFile {
    param([string]$Pattern, [switch]$Optional)
    $hits = @(Get-ChildItem -LiteralPath $outDir -Recurse -File -Filter $Pattern -ErrorAction SilentlyContinue | Sort-Object FullName)
    if ($hits.Count -eq 0) {
        if ($Optional) { return $null }
        throw "expected $Pattern under $outDir but none was found"
    }
    return $hits[0]
}

function Copy-ReleaseAsset {
    param([string]$Source, [string]$Name)
    $dest = Join-Path $destDir $Name
    if (Test-Path -LiteralPath $dest) { Remove-Item -LiteralPath $dest -Recurse -Force }
    Copy-Item -LiteralPath $Source -Destination $dest
    Write-Host "[asset] $Name ($([Math]::Round((Get-Item -LiteralPath $dest).Length / 1MB, 2)) MB)"
    return $dest
}

function New-MacArchive {
    param([string]$BundlePath, [string]$Name)
    $dest = Join-Path $destDir $Name
    if (Test-Path -LiteralPath $dest) { Remove-Item -LiteralPath $dest -Recurse -Force }
    if ($IsMacOS) {
        & ditto -c -k --keepParent $BundlePath $dest
        if ($LASTEXITCODE -ne 0) { throw "ditto failed to archive $BundlePath (exit $LASTEXITCODE)" }
    } else {
        Compress-Archive -LiteralPath $BundlePath -DestinationPath $dest -Force
    }
    if (-not (Test-Path -LiteralPath $dest)) { throw "archive was not created: $dest" }
    Write-Host "[asset] $Name ($([Math]::Round((Get-Item -LiteralPath $dest).Length / 1MB, 2)) MB)"
    return $dest
}

function Find-AppBundle {
    $app = Get-ChildItem -LiteralPath $outDir -Recurse -Directory -Filter "*.app" -ErrorAction SilentlyContinue |
        Sort-Object FullName | Select-Object -First 1
    if (-not $app) { throw "expected a .app bundle under $outDir but none was found" }
    return $app.FullName
}

switch ($Target) {
    "android" {
        $apk = Find-OutFile -Pattern "MyTranscript.apk" -Optional
        if (-not $apk) { $apk = Find-OutFile -Pattern "*.apk" }
        $dest = Copy-ReleaseAsset -Source $apk.FullName -Name "MyTranscript-$version-android.apk"
    }
    "web" {
        $zip = Find-OutFile -Pattern "MyTranscript-web.zip" -Optional
        if ($zip) {
            $dest = Copy-ReleaseAsset -Source $zip.FullName -Name "MyTranscript-$version-web.zip"
        } else {
            # nsh package emits an unpacked static site (MyTranscript/index.html); archive that
            # folder as the top-level directory so the release asset is one self-contained zip.
            $name = "MyTranscript-$version-web.zip"
            $dest = Join-Path $destDir $name
            if (Test-Path -LiteralPath $dest) { Remove-Item -LiteralPath $dest -Force }
            $bundle = Join-Path $outDir "MyTranscript"
            if (Test-Path -LiteralPath $bundle) {
                Compress-Archive -Path $bundle -DestinationPath $dest -Force
            } else {
                Compress-Archive -Path (Join-Path $outDir "*") -DestinationPath $dest -Force
            }
            if (-not (Test-Path -LiteralPath $dest)) { throw "web archive was not created: $dest" }
            Write-Host "[asset] $name ($([Math]::Round((Get-Item -LiteralPath $dest).Length / 1MB, 2)) MB)"
        }
    }
    "linux" {
        $tar = Find-OutFile -Pattern "*.tar.gz"
        $dest = Copy-ReleaseAsset -Source $tar.FullName -Name "MyTranscript-$version-linux-x86_64.tar.gz"
    }
    "macos" {
        $app = Find-AppBundle
        $dest = New-MacArchive -BundlePath $app -Name "MyTranscript-$version-macos-universal.zip"
    }
    "ios" {
        $ipa = Find-OutFile -Pattern "*.ipa" -Optional
        if ($ipa) {
            $dest = Copy-ReleaseAsset -Source $ipa.FullName -Name "MyTranscript-$version-ios.ipa"
        } else {
            $app = Find-AppBundle
            $dest = New-MacArchive -BundlePath $app -Name "MyTranscript-$version-ios-unsigned.zip"
        }
    }
    "ios-simulator" {
        $app = Find-AppBundle
        $dest = New-MacArchive -BundlePath $app -Name "MyTranscript-$version-ios-simulator.zip"
    }
}

Write-Host "[ok] $Target -> $dest"
