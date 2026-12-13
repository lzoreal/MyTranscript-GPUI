param(
  [switch]$SkipClippy,
  [switch]$SkipGate,
  [switch]$SkipFmt
)

# 一条命令跑完提交前的本地门禁。
# 用法：pwsh -File tools/verify.ps1 [-SkipClippy] [-SkipGate]

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
  $env:CARGO_TARGET_DIR = 'D:\gpui-target'

  if (-not $SkipFmt) {
    Write-Output '[1/4] cargo fmt --check'
    cargo fmt --all -- --check
  }

  if (-not $SkipClippy) {
    Write-Output '[2/4] cargo clippy'
    cargo clippy --workspace --all-targets --quiet
  }

  Write-Output '[3/4] cargo test --workspace'
  cargo test --workspace --quiet

  if (-not $SkipGate) {
    Write-Output '[4/4] gate --reuse'
    node tools/gate.mjs --reuse
  }
}
finally {
  Pop-Location
}
