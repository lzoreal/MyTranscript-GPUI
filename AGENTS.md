# AGENTS.md — MyTranscript

用 GPUI 0.3 复刻 MyTranscript 桌面端；真壳（只读参照）在 `D:\MyTranscript`，Android 薄壳在 `android/`。

## 命令

```powershell
$env:CARGO_TARGET_DIR='D:\gpui-target'
pwsh -File tools/verify.ps1
cargo test -p mt-core
D:\gpui-target\debug\app.exe
```

## 三条判断

- 领域逻辑放 `crates/mt-core`（纯 Rust，不碰 UI/IO/网络）；页面只读状态、发意图，写盘只走 `app::writer`。
- 颜色/几何只从 `theme.rs` / `layout.rs` 取；hover 用 `motion::hover_wash` / `hover_fade`，不用原生 `.hover(|…)`。
- 改完一项独立 commit，不 push；一次性产物只进 `out/`。

## 文案

- UI 文案（含 `out/` 下的原型与样张）只保留状态、功能标签、错误/确认提示与 tooltip/可访问性文案；删除不必要的副标题、口号、操作教程与技术脚注，让布局自己表达。
