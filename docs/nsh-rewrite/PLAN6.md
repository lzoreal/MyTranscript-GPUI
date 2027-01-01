# 第六轮：Android-first 缺失能力并行计划（2026-01-01）

第五轮已合并 `main`（`a19a8797`）并通过 `nsh check` 与 `nsh test`（326 项，325 通过、0 失败、1 跳过）。本轮继续对照旧 Android Expressive 版补真实能力缺口，拆 5 条互不重叠的并行工作流；**验收只在合并后进行，各流不构建安装包、不跑完整 nsh test**。

## 工作流（5 条）

| # | 分支 | worktree | 负责范围 | 目标 |
|---|---|---|---|---|
| 1 | `nsh/android6-host-media` | `D:\gpui-worktrees\android6-host-media` | `nsh/App.tsx`、新增 `nsh/src/platform/androidHostPlayback.ts` 与新增测试 | 把播放 store 的正在播放/歌词/传输控制/音频焦点接到 Android 原生宿主桥（`syncSession`、`syncLyrics`、`onTransport`、`onAudioFocus`、`clearSession`），让通知栏/锁屏/耳机键/小组件真实工作，且不重复发布 nsh 内置 MediaSession |
| 2 | `nsh/android6-home-data` | `D:\gpui-worktrees\android6-home-data` | `nsh/src/android/home/AndroidHomePage.tsx`、`HomeModulesSheet.tsx`、`modules.ts`、新增 `home/dataModules.tsx` 等与新增测试 | 对照旧 `HomeModule.kt`/`ExpressiveHomeModules.kt`，把尚未迁移的回顾/数据模块（Heatmap、Milestone、Categories、Achievements、YearMonths、RandomPick）用真实收听/学习数据实现并接入现有模块显隐/排序/变体配置 |
| 3 | `nsh/android6-backup` | `D:\gpui-worktrees\android6-backup` | `nsh/src/android/settings/AndroidSettingsPage.tsx`、新增 `settings/backup*.ts(x)` 与新增测试 | 在设置页补真实本地备份/恢复：导出用户数据 JSON 文件、从文件校验导入并落盘，覆盖订阅、收藏/历史、收听/学习记录等核心数据；非法/部分数据不破坏现有状态 |
| 4 | `nsh/android6-downloads-net` | `D:\gpui-worktrees\android6-downloads-net` | `nsh/android-host/**`（含 Kotlin 单测与重建 AAR）、`nsh/src/platform/android.ts`、`nsh/src/android/library/state.ts`、`AndroidDownloadsPage.tsx`、新增测试 | 给 Android 宿主增加真实网络类型查询并接到下载 Wi-Fi 限制，修复当前依赖 `navigator.connection` 在 WebView 中恒为 unknown 导致 Wi-Fi-only 下载被误取消的问题；展示当前网络与限制提示 |
| 5 | `nsh/android6-search-music` | `D:\gpui-worktrees\android6-search-music` | `nsh/src/android/home/AndroidSearchPage.tsx`、新增 `home/searchMusic.ts` 与新增测试 | 对照旧搜索页在音乐插件可用时接入插件音乐搜索（曲目/歌手/专辑），支持作用域切换、加载/错误/空态与直接播放，不引入插件时保持现有行为 |

## 共同规则
- 继承 `docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN5.md` 与 `docs/nsh-rewrite/android-first/REPORT5.md` 的 Android-first 约束：旧 Android 为唯一基准，Windows 不追视觉。
- 只改各自范围；不改 `D:\gpui-probe` 主工作区、不 push、不 merge、不改旧 `android/`、禁止调用子 agent/create_agent。
- 仍遵守：插件市场永不建设；音源管理并入插件管理；不接 COOL 回听接口；UI 冷淡极简、无装饰细线、动效克制、亮暗跟随、主题 token 来自 palette，不写死网上配色；错误/空态不伪造成功。
- 各流只做一次轻量 `nsh check`（设 `RUSTC_WRAPPER=''`，`CARGO_TARGET_DIR='D:\gpui-target-android6'`）与少量定向测试；不运行 `nsh package`、不构建 APK/Windows/Web 安装包、不跑完整 `nsh test` 或真机验收。第 4 流需要运行 `nsh/android-host/build.ps1 -Tests` 重建 AAR 并做 Kotlin 单测。
- 独立 commit，前缀 `[android6/<stream>]`；测试放各自新增文件。
- 合并到 `nsh/integration6` 后由主流程统一运行 `nsh check` + 一次 `nsh test`；若需要再决定是否只进行一次 Android 打包验收。
