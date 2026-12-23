# AGENTS.md

`gpui-probe`：用 GPUI 0.3 1:1 复刻 MyTranscript 桌面端（真壳只读 `D:\MyTranscript`），Android 薄壳同仓。
规则不是风格偏好，是踩过坑后的最低成本路径；冲突时以 `docs/ARCHITECTURE.md` 为准。

## 命令（PowerShell）

```powershell
$env:CARGO_TARGET_DIR='D:\gpui-target'   # 必须纯 ASCII
pwsh -File tools/verify.ps1               # 提交前唯一门槛（15 步，清单见 tools/README.md）
cargo test -p mt-core                     # 领域层单测（<1s，改逻辑先跑）
D:\gpui-target\debug\app.exe              # 运行；MYT_PAGE / MYT_THEME 等落位见 README
```

## 读什么

- 分层、`AppState` 四域、持久化、测试金字塔 → `docs/ARCHITECTURE.md`
- UI 巡检 / 打磨协议（双图六维对照、质感增强层、文案去 AI slop）→ `docs/playbooks/ui-review.md`
- 动效 / hover 规则 → `docs/contracts/ui-motion.md`；Android 约定 → `android/CONVENTIONS.md`
- 历史决策与旧文档 → `docs/adr/`、`docs/archive/`（**非规范**）

## 不要做的事

- 不在 `mt-core` 里用 `gpui` / `std::fs` / 网络；不在页面里写死 `1120/1440/1068` 或色值（`layout.rs` / `theme.rs` 是唯一出口）。
- 不新增 `static Mutex` / 全局缓存：进程级状态做成实例挂 `Runtime`（`rt.art` / `rt.motion` / `rt.feed` / `rt.writer` …）；确属进程单例必须写 `// state-ok: 理由`。
- 不新开 `mpsc`：加 `AppEvent` 变体 + `app/dispatch.rs` 分支；页面只发意图，不直接 `store::save()`、不开线程、不发网络。
- 不用 GPUI 原生 `.hover(|…)`：走 `motion.hover_wash / hover_fade / hover_color / hover_lerp`。
- 不为「看起来对」调门禁阈值；一次性脚本、截图、日志只进 `out/`，`shots/` 只放真壳参考图（`shots/self/` 是自基线）。
- 改完一项独立 commit，不自动 push。