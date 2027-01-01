<#
.SYNOPSIS
  交叉编译移动端共享内核 mt-mobile-jni → libmt_mobile_jni.so，并投放到 Android 工程的 jniLibs。

.DESCRIPTION
  依赖本机已装好的 Android 工具链（见 D:\MyTranscript\LOCAL-TOOLCHAIN.md）：
  - Android SDK / NDK 28.2 在 D:\JDK
  - Rust 安卓 target 在 C:\rustup（stable：aarch64-linux-android / x86_64-linux-android）
  - 目标目录默认 D:\gpui-mobile-target（纯 ASCII；中文用户名会让 lld 拿乱码路径）
  投放位置默认是同仓库 Android 壳（android/app/src/main/jniLibs），可用 -OutDir 覆盖。

.EXAMPLE
  pwsh -File tools/build-mobile-core.ps1                       # x86_64 + arm64-v8a，release
  pwsh -File tools/build-mobile-core.ps1 -Abis x86_64 -Profile debug
#>
param(
    [string[]]$Abis = @("x86_64", "aarch64"),
    [ValidateSet("debug", "release")][string]$Profile = "release",
    [string]$OutDir = ""
)

$ErrorActionPreference = "Stop"
# pwsh -File 会把 `-Abis x86_64,aarch64` 原样传成一个字符串，这里拆回数组
$Abis = @($Abis | ForEach-Object { $_ -split "," } | ForEach-Object { $_.Trim() } | Where-Object { $_ })

$Repo = Split-Path -Parent $PSScriptRoot
if (-not $OutDir) { $OutDir = Join-Path $Repo "android\app\src\main\jniLibs" }
$NdkBin = "D:\JDK\ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin"
if (-not (Test-Path -LiteralPath $NdkBin)) { throw "NDK toolchain not found: $NdkBin" }

if (-not $env:RUSTUP_HOME) { $env:RUSTUP_HOME = "C:\rustup" }
if (-not $env:CARGO_HOME -and (Test-Path -LiteralPath "C:\cargo")) { $env:CARGO_HOME = "C:\cargo" }
if (-not $env:CARGO_TARGET_DIR) { $env:CARGO_TARGET_DIR = "D:\gpui-mobile-target" }
$RustBin = "C:\rustup\toolchains\stable-x86_64-pc-windows-msvc\bin"
$env:PATH = if (Test-Path -LiteralPath $RustBin) { "$RustBin;$NdkBin;$env:PATH" } else { "$NdkBin;$env:PATH" }

$Map = @{
    x86_64  = @{ Triple = "x86_64-linux-android"; Abi = "x86_64"; Env = "X86_64_LINUX_ANDROID"; Clang = "x86_64-linux-android24-clang.cmd" }
    aarch64 = @{ Triple = "aarch64-linux-android"; Abi = "arm64-v8a"; Env = "AARCH64_LINUX_ANDROID"; Clang = "aarch64-linux-android24-clang.cmd" }
}

Push-Location $Repo
try {
    foreach ($a in $Abis) {
        if (-not $Map.ContainsKey($a)) { throw "unsupported abi: $a (可选 x86_64 / aarch64)" }
        $t = $Map[$a]
        $clang = Join-Path $NdkBin $t.Clang
        $lower = $t.Env.ToLowerInvariant()
        Set-Item -Path "Env:CARGO_TARGET_$($t.Env)_LINKER" -Value $clang
        Set-Item -Path "Env:CC_$lower" -Value $clang
        Set-Item -Path "Env:AR_$lower" -Value (Join-Path $NdkBin "llvm-ar.exe")

        Write-Output "== cargo build -p mt-mobile-jni --target $($t.Triple) ($Profile)"
        & cargo build -p mt-mobile-jni --target $t.Triple --profile $Profile 2>&1 | Select-Object -Last 8
        if ($LASTEXITCODE -ne 0) { throw "cargo build failed for $($t.Triple)" }

        Write-Output "== cargo build -p mt-plugin-android --target $($t.Triple) ($Profile)"
        & cargo build -p mt-plugin-android --target $t.Triple --profile $Profile 2>&1 | Select-Object -Last 8
        if ($LASTEXITCODE -ne 0) { throw "cargo build failed for mt-plugin-android ($($t.Triple))" }

        $dstDir = Join-Path $OutDir $t.Abi
        New-Item -ItemType Directory -Force -Path $dstDir | Out-Null
        foreach ($lib in @("mt_mobile_jni", "mt_plugin_android")) {
            $so = Join-Path $env:CARGO_TARGET_DIR "$($t.Triple)\$Profile\lib$lib.so"
            if (-not (Test-Path -LiteralPath $so)) { throw "missing artifact: $so" }
            $dst = Join-Path $dstDir "lib$lib.so"
            Copy-Item -Force -LiteralPath $so -Destination $dst
            $fi = Get-Item -LiteralPath $dst
            Write-Output "   -> $($fi.FullName) ($([math]::Round($fi.Length / 1KB, 1)) KB)"
        }
    }
} finally {
    Pop-Location
}