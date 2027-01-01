# 工作流 3：android-player（电台/播放器/队列/视频/直播）

## 工作目录
- worktree：`D:\gpui-worktrees\android3-player`
- 分支：`nsh/android3-player`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN3.md`、`docs/nsh-rewrite/android-parity.md`
- 可改范围：仅 `nsh/src/android/player/**`（替换 5 个占位文件 + 本目录子组件/适配器）。不要改 `App.tsx`、`src/store.ts`、`src/ui.tsx`、其他目录。

## 目标
按旧 Android Expressive 版完成 Android 电台首页、播放器、队列、视频、直播 5 个核心页面；与现有 playback/store/playback bridge 真实联动，不写假播放状态。

## 旧 Android 基准（只读参考）
- 电台：`theme/expressive/ExpressiveRadio.kt`、`ExpressiveRadioLyrics.kt`、`ExpressiveRadioLyricPreview.kt`、`ExpressiveRadioPlayer.kt`；经典 `ui/RadioScreen.kt`、`RadioArtwork.kt`
- 播放器：`ExpressivePlayer.kt`、`ExpressiveApplePlayer.kt`、`ExpressiveAppleStyle.kt`、`ExpressivePlayerPull.kt`、`ExpressivePlayerSheets.kt`、`ExpressiveLyricTuningSheet.kt`；经典 `ui/PlayerScreen.kt`
- 队列/浮层：`ExpressiveSheets.kt`；经典 `ui/QueueScreen.kt`、`LineActionSheet.kt`
- 视频/直播：`ExpressiveVideo.kt`、`ExpressiveLive.kt`；经典 `ui/VideoScreen.kt`、`LyricsView` 相关；`ui/LiveAsrUi.kt`
- 新 nsh 参考：`src/pages/Player.tsx`、`src/pages/Radio.tsx`、`src/pages/MusicHome.tsx`、`src/components/LyricsView*`（若有）、`src/store.ts`（queue/track/playback/seek/playStation/nextTrack/prevTrack/queueIndex/openScreen）、`src/content/**`、`src/media/**`、`src/platform/android.ts`。

## 必须实现
1. `AndroidRadioPage.tsx`：电台一级页：顶部「我的」/搜索入口、国家/语言/标签/分组/排序筛选、搜索、电台列表/收藏/历史、播放电台、空态与刷新；底部给壳留迷你播放器空间。
2. `AndroidPlayerPage.tsx`：全屏播放器：封面/标题/进度/播放控制/上下一首/收藏/倍速/定时/歌词/转写入口/更多 sheet/滑动关闭等旧 Android 交互；歌词/转写行点击 seek；电台与点播共用或分态展示；不自己渲染底栏/迷你播放器。
3. `AndroidQueuePage.tsx`：正在播放卡片 + 接下来队列、点击跳转、上下移动/删除/清空等旧版可用操作，空态。
4. `AndroidVideoPage.tsx`：视频内容页/预览/播放状态/空态；复用现有媒体能力，无法播放时显示真实原因而非假画面。
5. `AndroidLivePage.tsx`：直播/实时字幕相关页面（按旧 Android ExpressiveLive + LiveAsrUi）；若运行时能力缺失，保留入口并展示真实能力受限提示（不要静默失败）。
6. 页面用 `openScreen`/`goBack`/`navigateTab`、`resolvedTheme()`、现有 `src/ui` 基础组件；移动端布局；冷淡极简；动效克制。
7. 不修改共享 store/播放器核心；需要派生状态放本目录 helper；发现 store/媒体接口缺口记录汇报。

## 完成标准与提交
- 5 个占位全部替换为真实实现，导出函数名不变。
- 不运行打包/安装器/完整验收；可做一次轻量 `nsh check`（`$env:RUSTC_WRAPPER=''`）。
- 独立 commit，前缀 `[android/player]`；不 push、不 merge。
- 最终汇报：commit、修改文件、每页覆盖功能、未覆盖项/依赖缺口、是否运行检查。
