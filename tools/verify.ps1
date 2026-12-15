param(
  [switch]$SkipClippy,
  [switch]$SkipGate,
  [switch]$SkipFmt,
  [switch]$SkipStale
)

# 一条命令跑完提交前的本地门禁。
# 用法：pwsh -File tools/verify.ps1 [-SkipClippy] [-SkipGate] [-SkipFmt] [-SkipStale]
#
# 每一步都是「能拦住问题」的硬闸口，不是打印日志：
# 1 fmt      —— 提交前必须干净
# 2 clippy   —— `-D warnings`：有告警即失败（先把存量清干净了才敢这么开）
# 3 test     —— 工作区全量单测
# 4 audit    —— 导入体检（拆分后最容易退化的一层）
# 5 stale    —— 截图是否比源码旧（`gate --reuse` 的绿灯前提）
# 6 gate     —— 叠图门禁

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
  $env:CARGO_TARGET_DIR = 'D:\gpui-target'

  if (-not $SkipFmt) {
    Write-Output '[1/6] cargo fmt --check'
    cargo fmt --all -- --check
  }

  if (-not $SkipClippy) {
    Write-Output '[2/6] cargo clippy -D warnings'
    cargo clippy --workspace --all-targets --quiet -- -D warnings
  }

  Write-Output '[3/6] cargo test --workspace'
  cargo test --workspace --quiet

  # 导入体检：只剩「必须保留」与「提供者保护」，一条 `use super::*` 能覆盖的重复导入都不许留。
  # 拆分后最容易退化的就是这一层（删错一行会连锁断链），所以放进提交前门禁。
  Write-Output '[4/6] import-audit --strict'
  node tools/import-audit.mjs --strict

  if (-not $SkipGate -and -not $SkipStale) {
    Write-Output '[5/6] stale --reuse 前提'
    node tools/stale.mjs
  }

  if (-not $SkipGate) {
    Write-Output '[6/6] gate --reuse'
    node tools/gate.mjs --reuse
  }
}
finally {
  Pop-Location
}