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
    Write-Output '[1/5] cargo fmt --check'
    cargo fmt --all -- --check
  }

  if (-not $SkipClippy) {
    Write-Output '[2/5] cargo clippy'
    cargo clippy --workspace --all-targets --quiet
  }

  Write-Output '[3/5] cargo test --workspace'
  cargo test --workspace --quiet

  # 导入体检：只剩「必须保留」与「提供者保护」，一条 `use super::*` 能覆盖的重复导入都不许留。
  # 拆分后最容易退化的就是这一层（删错一行会连锁断链），所以放进提交前门禁。
  Write-Output '[4/5] import-audit --strict'
  node tools/import-audit.mjs --strict

  if (-not $SkipGate) {
    Write-Output '[5/5] gate --reuse'
    node tools/gate.mjs --reuse
  }
}
finally {
  Pop-Location
}
