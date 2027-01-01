# 工作流 2：android-home（首页/发现/搜索/音乐首页/全部节目/日历）

## 工作目录
- worktree：`D:\gpui-worktrees\android3-home`
- 分支：`nsh/android3-home`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN3.md`、`docs/nsh-rewrite/android-parity.md`
- 可改范围：仅 `nsh/src/android/home/**`（替换 6 个占位文件 + 新增本目录子组件/适配器）。不要改 `App.tsx`、`src/store.ts`、`src/ui.tsx`、其他目录。

## 目标
按旧 Android Expressive 版重做 Android 首页、发现、搜索、音乐首页、全部节目、日历 6 个页面；全部入口可用，数据来自现有 nsh store/domain，不写假数据，不做桌面宽屏布局。

## 旧 Android 基准（只读参考）
- `theme/expressive/ExpressiveHome.kt`、`ExpressiveHomeInsights.kt`、`ExpressiveHomeModules.kt`、`ExpressiveHomeWidgets.kt`
- `ExpressiveDiscover.kt`、`ExpressiveSearch.kt`、`ExpressiveMusicHome.kt`、`ExpressiveAllShows.kt`、`ExpressiveCalendar.kt`
- `ExpressiveCards.kt`、`ExpressiveComponents.kt`、`ExpressiveIcons.kt`、`ExpressiveLoading.kt`、`ExpressiveMapping.kt`、`ExpressiveState.kt`
- 经典参考：`ui/DiscoverScreen.kt`、`ui/SearchOverlay.kt`、`ui/LibraryScreen.kt`
- 新 nsh 参考：`src/pages/Home.tsx`、`src/pages/Radio.tsx`、`src/pages/MusicHome.tsx`、`src/pages/Library.tsx`、`src/ui.tsx`、`src/store.ts`、`src/content/**`、`src/plugins/**`、`src/theme/**`。

## 必须实现
1. `AndroidHomePage.tsx`：顶部「我的」/搜索入口，继续收听卡、今日/统计/洞察模块、最近内容、推荐/插件首页插槽（`media.home` 等现有能力）、空态；每个卡片可点击进入对应节目/单集/电台/播放/详情；与 `tab()` 的「我的」按钮行为一致。
2. `AndroidDiscoverPage.tsx`：分类芯片、排行榜横滑、精选合集、本站/目录探索；支持刷新/打开节目/搜索。
3. `AndroidSearchPage.tsx`：搜索框防抖、范围芯片（全部/节目/单集/电台/在线）、最近搜索、推荐词、本地命中、在线目录结果、清空/提交；点击结果进对应页面或播放。
4. `AndroidMusicHomePage.tsx`：按现有音乐插件/Provider 能力展示歌单/推荐/搜索入口；无音乐插件时显示正确空态，不得出现假歌单或缺失入口。
5. `AndroidAllShowsPage.tsx`：全部节目列表/筛选/搜索/打开详情。
6. `AndroidCalendarPage.tsx`：按日期/月查看更新节目/单集，进入详情或播放；数据不足时如实空态。
7. 页面使用 `resolvedTheme()`、现有 `src/ui` 基础组件、`openScreen`/`navigateTab`/`goBack`；移动端单列、安全区 padding、底部给壳的迷你播放器留空间（不要自己渲染壳/底栏/迷你播放器）。
8. 可加本目录 `adapters.ts`/`components.tsx` 复用；如发现共享 store 缺少必要字段，在本目录做只读适配并在汇报中列出缺口，不要改共享文件。

## 完成标准与提交
- 6 个占位全部替换为真实实现，导出函数名不变。
- 不运行打包/安装器/完整验收；可做一次轻量 `nsh check`（`$env:RUSTC_WRAPPER=''`）。
- 独立 commit，前缀 `[android/home]`；不 push、不 merge。
- 最终汇报：commit、修改文件、每页覆盖功能、未覆盖项/数据缺口、是否运行检查。
