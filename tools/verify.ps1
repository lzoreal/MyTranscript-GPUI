param(
  [switch]$SkipClippy,
  [switch]$SkipGate,
  [switch]$SkipFmt,
  [switch]$SkipStale,
  [switch]$SkipAndroid
)

# 一条命令跑完提交前的本地门禁。
# 用法：pwsh -File tools/verify.ps1 [-SkipClippy] [-SkipGate] [-SkipFmt] [-SkipStale] [-SkipAndroid]
#
# 每一步都是「能拦住问题」的硬闸口，不是打印日志：
# 1 fmt      —— 提交前必须干净
# 2 clippy   —— `-D warnings`：有告警即失败（先把存量清干净了才敢这么开）
# 3 test     —— 工作区全量单测
# 4 audit    —— 导入体检（拆分后最容易退化的一层）
# 5 schema   —— 存档字段必须带默认值，新增字段不能破老档
# 6 color    —— 生产代码裸色值体检（固定色只允许收口在 src/theme/）
# 7 arch     —— 界面层分层体检（pages/settings/player 禁止直接 fs/线程/网络）
# 8 stale    —— 截图是否比源码旧（`gate --reuse` 的绿灯前提）
# 9 gate     —— 叠图门禁
# 10 android —— Android JVM 单测 + lintDebug（Gradle 离线缓存可用时加 --offline）

$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
Push-Location $root
try {
  # 目标目录必须纯 ASCII：中文用户名会让 lld 拿乱码路径。
  # CI 由 workflow 预设 CARGO_TARGET_DIR（runner 上没有 D:\gpui-target）。
  if (-not $env:CARGO_TARGET_DIR) {
    $env:CARGO_TARGET_DIR = if (Test-Path 'D:\') { 'D:\gpui-target' } else { Join-Path $root 'target' }
  }

  if (-not $SkipFmt) {
    Write-Output '[1/10] cargo fmt --check'
    cargo fmt --all -- --check
  }

  if (-not $SkipClippy) {
    Write-Output '[2/10] cargo clippy -D warnings'
    cargo clippy --workspace --all-targets --quiet -- -D warnings
  }

  Write-Output '[3/10] cargo test --workspace'
  cargo test --workspace --quiet

  # 导入体检：只剩「必须保留」与「提供者保护」，一条 `use super::*` 能覆盖的重复导入都不许留。
  # 拆分后最容易退化的就是这一层（删错一行会连锁断链），所以放进提交前门禁。
  Write-Output '[4/10] import-audit --strict'
  node tools/import-audit.mjs --strict

  Write-Output '[5/10] schema-audit'
  node tools/schema-audit.mjs

  # 颜色体检：页面/组件/播放器生产代码禁止裸十六进制，固定色只能收口在 src/theme/。
  Write-Output '[6/10] color-audit'
  node tools/color-audit.mjs

  # 分层体检：界面层禁止直接 fs/线程/网络，统一走 app / services / store。
  Write-Output '[7/10] arch-audit'
  node tools/arch-audit.mjs

  if (-not $SkipGate -and -not $SkipStale) {
    Write-Output '[8/10] stale --reuse 前提'
    node tools/stale.mjs
  }

  if (-not $SkipGate) {
    Write-Output '[9/10] gate --reuse'
    node tools/gate.mjs --reuse
  }

  if (-not $SkipAndroid) {
    Write-Output '[10/10] android testDebugUnitTest + lintDebug'
    $gradlew = if ($IsWindows -or $env:OS -eq 'Windows_NT') { '.\gradlew.bat' } else { './gradlew' }
    Push-Location (Join-Path $root 'android')
    try {
      & $gradlew :app:testDebugUnitTest :app:lintDebug --console=plain
      if ($LASTEXITCODE -ne 0) { throw "android 门禁失败（exit $LASTEXITCODE）" }
    }
    finally {
      Pop-Location
    }
  }
  else {
    Write-Output '[10/10] android (skipped)'
  }
}
finally {
  Pop-Location
}