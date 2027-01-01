# 第四轮：Android-first 收缺口并行计划

第三轮已把 30 个 Android 页面与运行时主干合并到 `main`（`e085d420`），并通过 `nsh check` 与 `nsh test`（210 项，209 通过、0 失败、1 跳过）。本轮继续用独立对话并行补齐剩余高优先级缺口；**仍然只在合并后验收，不在各流中构建安装包**。

## 工作流（4 条）

| # | 分支 | worktree | 负责范围 | 目标 |
|---|---|---|---|---|
| 1 | `nsh/android4-parity` | `D:\gpui-worktrees\android4-parity` | `nsh/src/android/**`（不含 `player/AndroidVideoPage.tsx`、`player/AndroidLivePage.tsx`、`player/video/**`） | 对照旧 Android Expressive 逐页审计并修复功能/交互/空态/导航缺口，移除无依据占位与假动作 |
| 2 | `nsh/android4-video` | `D:\gpui-worktrees\android4-video` | `nsh/src/android/player/AndroidVideoPage.tsx`、`AndroidLivePage.tsx`、`player/video/**` | 补齐 Android 视频页与直播/实时字幕页的旧版核心能力，避免“只播音频”的单一降级 |
| 3 | `nsh/android4-runtime` | `D:\gpui-worktrees\android4-runtime` | `nsh/android-host/**`、`nsh/ext/myt-core/**`、`nsh/src/platform/**`、`nsh/src/plugins/**`、`nsh/src/media/**` | 验证并修复 Android 目标交叉编译/宿主单测/QuickJS/媒体/ASR 桥缺口；不打包 APK |
| 4 | `nsh/android4-tests` | `D:\gpui-worktrees\android4-tests` | 仅新增 `nsh/src/android/tests/**` 测试文件（不改页面/运行时实现） | 为 Android 路由、页面纯逻辑、关键状态与降级分支补自动化测试，输出缺口报告 |

## 规则
- 继承 `docs/nsh-rewrite/android-first/README.md` 的全部协作/设计/验收规则；不改 `D:\gpui-probe` 主工作区、不 push、不 merge、不调用子 agent、不改旧 `android/`。
- 各流只改自己范围；测试流只新增测试，不改实现。发现他人范围的缺口写入汇报。
- 不做 `nsh package`、不构建 APK/Windows/Web 安装包、不跑完整 `nsh test`/真机验收；可运行轻量 `nsh check`、定向 cargo/Kotlin 单测（仅 runtime 流）。
- 独立 commit，前缀 `[android4/<stream>]`；合并后由主流程统一 `nsh check` + 一次 `nsh test`，再按需构建一次 Android APK。
