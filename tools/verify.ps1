param(
  [switch]$SkipClippy,
  [switch]$SkipGate,
  [switch]$SkipFmt,
  [switch]$SkipStale,
  [switch]$SkipAndroid
)

# 一条命令跑完提交前的本地门禁。
# 用法：pwsh -File tools/verify.ps1 [-SkipClippy] [-SkipGate] [-SkipFmt] [-SkipStale] [-SkipAndroid]
# 依赖审计需本机有 cargo-audit：cargo install cargo-audit --locked（CI 由 taiki-e/install-action 安装）
#
# 每一步都是「能拦住问题」的硬闸口，不是打印日志：
# 1 fmt      —— 提交前必须干净
# 2 clippy   —— `-D warnings`：有告警即失败（先把存量清干净了才敢这么开）
# 3 test     —— 工作区全量单测
# 4 cargo-audit —— RustSec 依赖漏洞审计（Cargo.lock；缺失工具直接失败并提示安装命令）
# 5 audit    —— 导入体检（拆分后最容易退化的一层）
# 6 schema   —— 存档字段必须带默认值，新增字段不能破老档
# 7 color    —— 生产代码裸色值体检（固定色只允许收口在 src/theme/）
# 8 arch     —— 界面层分层体检（pages/settings/player 禁止直接 fs/线程/网络/写档）+ hover 体检（禁 GPUI 原生 .hover()）
# 9 state    —— 全局可变状态体检（static Mutex / OnceLock<Mutex> / static mut / 新 mpsc 通道，须 state-ok 或走 AppEvent）
# 10 core    —— 内核纯度体检（mt-core 零 IO/UI 依赖，Cargo 依赖只允许 serde/serde_json）
# 11 literal —— 版心字面量体检（生产代码禁写死 1120/1440/1068，从 layout.rs / Palette 取）
# 12 motion  —— 动效契约体检（GPUI 时长/弹簧走 motion.rs；Android 时长/弹簧/缓动 token 与无限循环开关）
# 13 hygiene —— 仓库根卫生体检（根目录只允许白名单条目）
# 14 stale   —— 截图是否比源码旧（`gate --reuse` 的绿灯前提）
# 15 gate    —— 叠图门禁
# 16 android —— Android JVM 单测 + lintDebug（Gradle 离线缓存可用时加 --offline）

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
    Write-Output '[1/16] cargo fmt --check'
    cargo fmt --all -- --check
    if ($LASTEXITCODE -ne 0) { throw "cargo fmt --check 失败（exit $LASTEXITCODE）" }
  }

  if (-not $SkipClippy) {
    Write-Output '[2/16] cargo clippy -D warnings'
    cargo clippy --workspace --all-targets --quiet -- -D warnings
    if ($LASTEXITCODE -ne 0) { throw "cargo clippy 失败（exit $LASTEXITCODE）" }
  }

  Write-Output '[3/16] cargo test --workspace'
  cargo test --workspace --quiet
  if ($LASTEXITCODE -ne 0) { throw "cargo test 失败（exit $LASTEXITCODE）" }

  # 依赖漏洞审计：硬闸口。缺工具不静默跳过，给出安装命令；CI 由 workflow 安装 cargo-audit。
  # 根 Cargo.lock 仍包含已停止发布的旧 GPUI 桌面前端（gpui 0.3 的 Linux/Web 平台依赖树）：
  # - RUSTSEC-2026-0752 / RUSTSEC-2026-0751：zbus / zgvariant（仅 Linux gpui 平台依赖）
  # - RUSTSEC-2024-0436 / RUSTSEC-2026-0192：paste / ttf-parser（unmaintained，gpui 传递依赖）
  # 这些 crate 不进入 nsh 全端产物；下方额外对 nsh/ext/myt-core 的锁文件做无豁免审计。
  Write-Output '[4/16] cargo audit'
  if (-not (Get-Command cargo-audit -ErrorAction SilentlyContinue)) {
    throw '缺少 cargo-audit：请先执行 cargo install cargo-audit --locked'
  }
  # --no-yanked：拉 yanked 状态要访问 crates.io，网络慢时会刷超时噪音；漏洞审计只看本地 RustSec 库。
  cargo audit --no-yanked `
    --ignore RUSTSEC-2026-0752 `
    --ignore RUSTSEC-2026-0751 `
    --ignore RUSTSEC-2024-0436 `
    --ignore RUSTSEC-2026-0192
  if ($LASTEXITCODE -ne 0) { throw "cargo audit 发现依赖漏洞或执行失败（exit $LASTEXITCODE）" }
  if (Test-Path -LiteralPath (Join-Path $root 'nsh/ext/myt-core/Cargo.lock')) {
    Write-Output '[4b/16] cargo audit (nsh/ext/myt-core)'
    cargo audit --no-yanked --file nsh/ext/myt-core/Cargo.lock
    if ($LASTEXITCODE -ne 0) { throw "nsh 原生扩展 cargo audit 失败（exit $LASTEXITCODE）" }
  }

  # 导入体检：只剩「必须保留」与「提供者保护」，一条 `use super::*` 能覆盖的重复导入都不许留。
  # 拆分后最容易退化的就是这一层（删错一行会连锁断链），所以放进提交前门禁。
  Write-Output '[5/16] import-audit --strict'
  node tools/import-audit.mjs --strict
  if ($LASTEXITCODE -ne 0) { throw "import-audit 失败（exit $LASTEXITCODE）" }

  Write-Output '[6/16] schema-audit'
  node tools/schema-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "schema-audit 失败（exit $LASTEXITCODE）" }

  # 颜色体检：页面/组件/播放器生产代码禁止裸十六进制，固定色只能收口在 src/theme/。
  Write-Output '[7/16] color-audit'
  node tools/color-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "color-audit 失败（exit $LASTEXITCODE）" }

  # 分层体检：界面层禁止直接 fs/线程/网络/写档；hover 必须走 motion（禁 GPUI 原生 .hover()）。
  Write-Output '[8/16] arch-audit (layer + hover)'
  node tools/arch-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "arch-audit 失败（exit $LASTEXITCODE）" }

  Write-Output '[9/16] state-audit'
  node tools/state-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "state-audit 失败（exit $LASTEXITCODE）" }

  Write-Output '[10/16] core-audit'
  node tools/core-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "core-audit 失败（exit $LASTEXITCODE）" }

  Write-Output '[11/16] literal-audit'
  node tools/literal-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "literal-audit 失败（exit $LASTEXITCODE）" }

  # 动效体检：GPUI 时长必须经 motion::anim_dur、弹簧取自 motion::spring；Android 时长/弹簧/缓动
  # 只能取 Motion.* token，无限循环动画必须受动效开关保护（细则见 docs/motion-rubric.md）。
  Write-Output '[12/16] motion-audit'
  node tools/motion-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "motion-audit 失败（exit $LASTEXITCODE）" }

  Write-Output '[13/16] hygiene-audit'
  node tools/hygiene-audit.mjs
  if ($LASTEXITCODE -ne 0) { throw "hygiene-audit 失败（exit $LASTEXITCODE）" }

  if (-not $SkipGate -and -not $SkipStale) {
    Write-Output '[14/16] stale --reuse 前提'
    node tools/stale.mjs
    if ($LASTEXITCODE -ne 0) { throw "stale 检查失败（exit $LASTEXITCODE）" }
  }

  if (-not $SkipGate) {
    Write-Output '[15/16] gate --reuse'
    node tools/gate.mjs --reuse
    if ($LASTEXITCODE -ne 0) { throw "gate --reuse 失败（exit $LASTEXITCODE）" }
  }

  if (-not $SkipAndroid) {
    Write-Output '[16/16] android testDebugUnitTest + lintDebug'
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
    Write-Output '[16/16] android (skipped)'
  }
}
finally {
  Pop-Location
}