# 工作流 1：android4-parity（Android 页面 parity 修补）

## 工作目录
- worktree：`D:\gpui-worktrees\android4-parity`
- 分支：`nsh/android4-parity`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN4.md`、`docs/nsh-rewrite/android-first/REPORT.md`、`docs/nsh-rewrite/android-parity.md`
- 可改范围：`nsh/src/android/**`，但**不得改**：
  - `nsh/App.tsx`、`nsh/src/store.ts`、`nsh/src/ui.tsx`、共享 `src/pages/**`
  - `nsh/src/android/player/AndroidVideoPage.tsx`、`AndroidLivePage.tsx`、`player/video/**`
  - 其他非 Android 运行时文件

## 目标
第三轮已经落地 30 个页面，但缺少逐页功能对齐审计。请对照旧 Android 基准，优先修真实可见的缺陷，而不是重写风格。

## 旧 Android 基准（只读）
`android/app/src/main/java/com/myt/cover/theme/expressive/Expressive*.kt`、`android/app/src/main/java/com/myt/cover/ui/*.kt`、`feature/**`。
重点审计：
- Home/Discover/Search/MusicHome/AllShows/Calendar（`src/android/home/**`）
- Radio/Player/Queue（`src/android/player/**` 除视频/直播）
- Transcript/Study（`src/android/transcript/**`）
- Library/Favorites/History/Downloads/Inbox/LocalFiles/Notes/Show/Episode（`src/android/library/**`）
- Me/Settings/Plugins/AudioSources/ThemeEditor/Share/Stats/YearEnd（`src/android/settings/**`）
- Shell 的底栏/迷你播放器/返回与视觉基底（`src/android/AndroidShell.tsx`、`src/android/shell/**`）

## 必须做
1. 建立一份内部对照清单（可写 `/tmp` 或只在汇报中）：每个页面旧版核心入口/状态/操作 → 新版对应实现；只改确定缺失或坏掉的部分。
2. 修复高优先级问题：
   - 假按钮/空 `onPress`/未接线的入口/桌面桌面布局残留；
   - 点击结果不能导航或播放、筛选/搜索不生效、空态/错误态缺失；
   - 与旧版明显不一致的核心操作（例如收藏/订阅/下载/历史/笔记/分享/主题应用/插件启用）；
   - Android 安全区/底栏遮挡/滚动边距/迷你播放器定位问题（只改 Android 文件）。
3. 不要为了“对齐”恢复已否决的能力（插件市场、COOL 回听、独立外部音源导入、内置音源）。
4. 如发现视频/直播页或运行时问题，不要越界修改，写入汇报。

## 约束与提交
- 不改 `android/` 参考工程；不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test/真机验收。
- 可做一次轻量 `nsh check`（`RUSTC_WRAPPER=''`）；独立 commit 前缀 `[android4/parity]`。
- 最终汇报：commit、修复文件、按页面列出已修问题、仍缺项、是否运行检查。
