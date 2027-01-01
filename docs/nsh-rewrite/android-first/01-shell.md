# 工作流 1：android-shell（Android 壳与导航）

## 工作目录
- worktree：`D:\gpui-worktrees\android3-shell`
- 分支：`nsh/android3-shell`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN3.md`、`docs/nsh-rewrite/android-parity.md`
- 你的专属可改范围：`nsh/App.tsx`、`nsh/src/android/AndroidShell.tsx`、`nsh/src/android/shell/**`。不要改页面占位文件、`src/store.ts`（ScreenId 已扩展）、`src/ui.tsx`、`src/theme/**`。

## 目标
把 Android 端真正的应用壳做出来，并在 `App.tsx` 里仅对 `currentOs() === "android"` 启用；Windows/Web 现有路径保持不变。Android 壳必须按 `ScreenId`/`tab()` 渲染全部 Android 页面占位（其他工作流会替换它们的实现），并负责底栏/Dock、迷你播放器、安全区、返回、Toast、主题背景。

## 旧 Android 基准（只读参考）
- `android/app/src/main/java/com/myt/cover/theme/expressive/ExpressiveApp.kt`
- `ExpressiveDockConfig.kt`、`ExpressiveDockGlass.kt`、`ExpressiveDockMenu.kt`、`ExpressiveBackdrop.kt`、`ExpressiveReorder.kt`、`ExpressiveSheetDrag.kt`、`ExpressiveSignature.kt`、`ExpressiveMotionFeedback.kt`、`ExpressivePalette.kt`、`ExpressiveThemeRuntime.kt`
- 经典参考：`ui/DockOverlays.kt`、`ui/Motion.kt`、`ui/CommonUi.kt`
- 新 nsh 参考：`nsh/App.tsx`（BottomTabs、MiniPlayer、ThemeBackdrop、MainScreen、useAndroidHostBridge）、`nsh/src/ui.tsx`、`nsh/src/store.ts` 的 `tab/screen/navigateTab/openScreen/goBack/track/resolvedTheme/toast`、`nsh/src/platform/android.ts`。

## 必须实现
1. 新建 `nsh/src/android/AndroidShell.tsx`，提供 Android 专用根壳：背景主题跟随 `resolvedTheme()`，安全区适配，内容区 + 底栏 + 迷你播放器 + Toast；页面切换有克制动效，避免桌面侧栏/宽屏布局。
2. 在 `App.tsx` 增加 Android 分支：`currentOs() === "android"` 时保留 `bootstrap/useAppLinkBridge/useAndroidHostBridge` 等初始化，隐藏 Sidebar/DesktopHost，渲染 `<ThemeBackdrop/> + <AndroidShell/> + <ToastOverlay wide={false}/>`。非 Android 分支行为不变。
3. 在 `AndroidShell` 内完成 `ScreenId` → 页面组件映射（导入已存在占位文件）：
   - `main` 按 `tab()`：home→`AndroidHomePage`，radio→`AndroidRadioPage`，library→`AndroidLibraryPage`，me→`AndroidMePage`
   - `player`→`AndroidPlayerPage`；`android-queue`→`AndroidQueuePage`；`android-video`→`AndroidVideoPage`；`android-live`→`AndroidLivePage`
   - `transcript`/`android-reader`→`AndroidTranscriptPage`；`study`→`AndroidStudyPage`
   - `music`→`AndroidMusicHomePage`；`android-discover`→`AndroidDiscoverPage`；`android-search`→`AndroidSearchPage`；`android-all-shows`→`AndroidAllShowsPage`；`android-calendar`→`AndroidCalendarPage`
   - `android-favorites`→`AndroidFavoritesPage`；`android-history`→`AndroidHistoryPage`；`android-downloads`→`AndroidDownloadsPage`；`android-inbox`→`AndroidInboxPage`；`android-localfiles`→`AndroidLocalFilesPage`；`android-notes`→`AndroidNotesPage`；`android-show`→`AndroidShowPage`；`android-episode`→`AndroidEpisodePage`
   - `android-settings`→`AndroidSettingsPage`；`plugins`/`android-plugin-management`→`AndroidPluginManagementPage`；`android-audio-sources`→`AndroidAudioSourcesPage`；`themes`/`appearance`/`android-theme-editor`→`AndroidThemeEditorPage`；`share`→`AndroidSharePage`；`android-stats`→`AndroidStatsPage`；`year-end`→`AndroidYearEndPage`
   - `ai`/`ai-settings`/`rules`/`about` 可继续用现有共享页面，保证可用。
4. 底栏按 `tab()` 切换 home/radio/library/me，支持插件/功能关闭时的降级（例如无音乐时不要显示无效入口）；`screen() !== "main"` 时不显示重复底栏；`screen() === "player"` 时不显示迷你播放器；其他页面显示迷你播放器胶囊，点击进入 `player`。
5. 返回处理：在 Android 上 `goBack()` 能回到上一级/首 tab；若 nsh 有系统返回 API 就接入，没有则在汇报中说明并保留界面返回按钮；不要伪造系统手势。
6. 建立可复用 Android 视觉基底 `src/android/shell/*`（容器、胶囊、按压反馈、背景层、安全区 padding 等），供页面流参考/使用；冷淡极简，不要装饰细线/复杂玻璃/密集波形。
7. 不实现任何页面业务内容；保持占位页可渲染即可。可以在 `src/android/shell/` 放小型纯函数测试。

## 完成标准与提交
- 占位页全部按路由可达；Android 分支不影响 Windows/Web 路径。
- 不运行打包/安装器/完整验收；可做一次轻量 `nsh check`（`$env:RUSTC_WRAPPER=''`）。
- 独立 commit，前缀 `[android/shell]`；不 push、不 merge。
- 最终汇报：commit、修改文件、已接路由清单、未做/风险、是否运行检查。
