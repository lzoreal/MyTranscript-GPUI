# 第五轮：Android-first 缺失能力并行计划（2026-01-01）

第四轮已合并 `main`（`9c6b13b5`）并通过 `nsh check` 与 `nsh test`（280 项，279 通过、0 失败、1 跳过）。本轮继续按 Android-first 对照旧 Android Expressive 版补功能缺口，拆 5 条互不重叠的并行工作流；**验收只在合并后进行，各流不构建安装包、不跑完整 nsh test**。

## 工作流（5 条）

| # | 分支 | worktree | 负责范围 | 目标 |
|---|---|---|---|---|
| 1 | `nsh/android5-home-modules` | `D:\gpui-worktrees\android5-home-modules` | `nsh/src/android/home/**`（`AndroidHomePage.tsx` 与新增 `modules.ts`/`HomeModulesSheet.tsx` 等） | 对照旧 `HomeModule.kt`/`HomeLayoutRules`/`ExpressiveHomeModules.kt` 实现首页模块显隐、排序、样式变体与持久化，并让首页实际按配置渲染 |
| 2 | `nsh/android5-lyric-tuning` | `D:\gpui-worktrees\android5-lyric-tuning` | `nsh/src/android/player/AndroidPlayerPage.tsx` 与新增 `player/lyric/**` | 对照旧 `ExpressiveLyricTuningSheet.kt` 实现用户级歌词排版微调（布局/对齐/行距/字号/高亮等）持久化，并让歌词实际生效 |
| 3 | `nsh/android5-ai-pages` | `D:\gpui-worktrees\android5-ai-pages` | 新增 `nsh/src/android/ai/**`（或 `settings/AndroidAi*`、`AndroidRulesPage.tsx`、`AndroidAboutPage.tsx`）+ 仅改 `nsh/src/android/shell/routes.tsx` 中 `ai`/`ai-settings`/`rules`/`about` 四个 case | 用 Android 原生移动端页面替换这四个共享桌面页面；保留真实 AI/规则/关于与更新能力，移除桌面专属入口 |
| 4 | `nsh/android5-settings-system` | `D:\gpui-worktrees\android5-settings-system` | `nsh/src/android/settings/AndroidSettingsPage.tsx` 与新增 `settings/system*.tsx` | 在 Android 设置页补齐「系统与通知」真实状态与操作：通知权限状态/申请、宿主/媒体服务/HyperOS 焦点协议与歌词能力展示、手动刷新；降级不伪造成功 |
| 5 | `nsh/android5-dock` | `D:\gpui-worktrees\android5-dock` | `nsh/src/android/shell/**`、`nsh/src/android/settings/AndroidMePage.tsx`（仅加入口）及对应既有 shell/navigation 测试 | 对照旧 `DockLayoutRules.kt`/`ExpressiveDockConfig.kt` 为当前 4 个页签实现可持久化的排序、显隐与搜索圆钮开关，提供真实的底栏配置浮层；首页固定不可隐藏 |

## 共同规则
- 继承 `docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN4.md` 与 `docs/nsh-rewrite/android-first/REPORT4.md` 的 Android-first 约束：旧 Android 为唯一基准，Windows 不追视觉。
- 只改各自范围；不改 `D:\gpui-probe` 主工作区、不 push、不 merge、不改旧 `android/`、禁止调用子 agent/create_agent。
- 仍遵守：插件市场永不建设；音源管理并入插件管理；不接 COOL 回听接口；UI 冷淡极简、无装饰细线、动效克制、亮暗跟随、主题 token 来自 palette，不写死网上配色。
- 各流可做一次轻量 `nsh check`（设 `RUSTC_WRAPPER=''`，`CARGO_TARGET_DIR='D:\gpui-target-android5'`）与少量定向测试；不运行 `nsh package`、不构建 APK/Windows/Web 安装包、不跑完整 `nsh test` 或真机验收。
- 独立 commit，前缀 `[android5/<stream>]`；测试放各自新增文件（dock 流可更新自己范围涉及的旧 shell/navigation 测试）。
- 合并到 `nsh/integration5` 后由主流程统一运行 `nsh check` + 一次 `nsh test`；若需要再决定是否只进行一次 Android 打包验收。
