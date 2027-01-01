# Android Parity 矩阵（Android-first）

状态：`占位` = 仅有占位文件；`实现中` = 对应工作流分支开发；`已迁移` = 合并后待验收。旧 Android 基准路径前缀：`android/app/src/main/java/com/myt/cover/`。

## 1. 壳与导航（owner: android-shell）

| 旧 Android 基准 | nsh 目标 | 优先级 | 状态 |
|---|---|---|---|
| `theme/expressive/ExpressiveApp.kt`、`ExpressiveDockConfig.kt`、`ExpressiveDockGlass.kt`、`ExpressiveDockMenu.kt`、`ExpressiveBackdrop.kt`、`ExpressiveReorder.kt`、`ExpressiveMotionFeedback.kt` | `src/android/AndroidShell.tsx`、`src/android/shell/**`、`App.tsx` Android 分支 | P0 | 待接入 |
| 底栏一级页（Home/Radio/Library/Me）与非底栏路由（Discover/Search/AllShows/Calendar/Downloads/History/Inbox/LocalFiles/Notes/Show/Episode/Settings/AudioSources/Stats/YearEnd/Player/Transcript/Study/Queue/Video/Live/Share/Plugins/ThemeEditor） | `ScreenId` 路由映射 + Dock/迷你播放器/返回栈 | P0 | 待接入 |

## 2. 首页/发现/搜索/音乐/节目列表（owner: android-home）

| 旧 Android 基准 | nsh 目标 | 优先级 | 状态 |
|---|---|---|---|
| `theme/expressive/ExpressiveHome.kt`、`ExpressiveHomeInsights.kt`、`ExpressiveHomeModules.kt`、`ExpressiveHomeWidgets.kt` | `src/android/home/AndroidHomePage.tsx` | P0 | 占位 |
| `theme/expressive/ExpressiveDiscover.kt` | `src/android/home/AndroidDiscoverPage.tsx` | P0 | 占位 |
| `theme/expressive/ExpressiveSearch.kt`（含经典 `ui/SearchOverlay.kt` 范围/历史/推荐词） | `src/android/home/AndroidSearchPage.tsx` | P0 | 占位 |
| `theme/expressive/ExpressiveMusicHome.kt` | `src/android/home/AndroidMusicHomePage.tsx` | P1 | 占位 |
| `theme/expressive/ExpressiveAllShows.kt` | `src/android/home/AndroidAllShowsPage.tsx` | P1 | 占位 |
| `theme/expressive/ExpressiveCalendar.kt` | `src/android/home/AndroidCalendarPage.tsx` | P1 | 占位 |

## 3. 电台/播放器/队列/视频/直播（owner: android-player）

| 旧 Android 基准 | nsh 目标 | 优先级 | 状态 |
|---|---|---|---|
| `theme/expressive/ExpressiveRadio.kt`、`ExpressiveRadioLyrics.kt`、`ExpressiveRadioLyricPreview.kt`（经典 `ui/RadioScreen.kt`） | `src/android/player/AndroidRadioPage.tsx` | P0 | 占位 |
| `theme/expressive/ExpressivePlayer.kt`、`ExpressiveApplePlayer.kt`、`ExpressiveAppleStyle.kt`、`ExpressivePlayerPull.kt`、`ExpressivePlayerSheets.kt`、`ExpressiveLyricTuningSheet.kt`（经典 `ui/PlayerScreen.kt`） | `src/android/player/AndroidPlayerPage.tsx` | P0 | 占位 |
| `theme/expressive/ExpressiveSheets.kt`（队列/正在播放卡片）、经典 `ui/QueueScreen.kt` | `src/android/player/AndroidQueuePage.tsx` | P0 | 占位 |
| `theme/expressive/ExpressiveVideo.kt`（经典 `ui/VideoScreen.kt`） | `src/android/player/AndroidVideoPage.tsx` | P1 | 占位 |
| `theme/expressive/ExpressiveLive.kt`、`ui/LiveAsrUi.kt` | `src/android/player/AndroidLivePage.tsx` | P1 | 占位 |

## 4. 转写/精听/学习（owner: android-transcript）

| 旧 Android 基准 | nsh 目标 | 优先级 | 状态 |
|---|---|---|---|
| `theme/expressive/ExpressiveTranscript.kt`、`ExpressiveTranscriptMore.kt`、`ExpressiveTranscriptPanels.kt`、`ExpressiveWord.kt`（经典 `ui/ReaderScreen.kt`、`ReaderSettings.kt`、`WordLookupSheet.kt`、`WordSelection.kt`） | `src/android/transcript/AndroidTranscriptPage.tsx` + 子组件 | P0 | 占位 |
| 学习/精听四步/盲听/导出/导入/ASR 面板（`ExpressiveTranscript.kt`、`ui/AsrUi.kt`、`feature/playback/AsrController.kt`） | `src/android/transcript/AndroidStudyPage.tsx` | P0 | 占位 |

## 5. 资料库/内容管理（owner: android-library）

| 旧 Android 基准 | nsh 目标 | 优先级 | 状态 |
|---|---|---|---|
| `theme/expressive/ExpressiveLibrary.kt`（经典 `ui/LibraryScreen.kt`、`LibraryScreens.kt`） | `src/android/library/AndroidLibraryPage.tsx` | P0 | 占位 |
| `ExpressiveFavorites.kt` | `src/android/library/AndroidFavoritesPage.tsx` | P1 | 占位 |
| `ExpressiveHistory.kt`（经典 `ui/HistoryScreen.kt`） | `src/android/library/AndroidHistoryPage.tsx` | P0 | 占位 |
| `ExpressiveDownloads.kt`（经典 `ui/DownloadsScreen.kt`） | `src/android/library/AndroidDownloadsPage.tsx` | P0 | 占位 |
| `ExpressiveInbox.kt`（经典 `ui/InboxScreen.kt`） | `src/android/library/AndroidInboxPage.tsx` | P1 | 占位 |
| `ExpressiveLocalFiles.kt`（经典 `ui/LocalFilesScreen.kt`） | `src/android/library/AndroidLocalFilesPage.tsx` | P0 | 占位 |
| `ExpressiveNotes.kt`、`feature/library/NotesController.kt` | `src/android/library/AndroidNotesPage.tsx` | P1 | 占位 |
| `ExpressiveShow.kt`（经典 `ui/ShowScreen.kt`） | `src/android/library/AndroidShowPage.tsx` | P0 | 占位 |
| `ExpressiveEpisode.kt`、`ExpressiveEpisodePanels.kt`（经典 `ui/EpisodeScreen.kt`、`EpisodePanels.kt`） | `src/android/library/AndroidEpisodePage.tsx` | P0 | 占位 |

## 6. 我的/设置/插件/主题/其他（owner: android-settings）

| 旧 Android 基准 | nsh 目标 | 优先级 | 状态 |
|---|---|---|---|
| `ExpressiveMe.kt`（经典 `ui/MeScreen.kt`） | `src/android/settings/AndroidMePage.tsx` | P0 | 占位 |
| `ExpressiveSettings.kt`、`ExpressivePrefs.kt`（经典 `ui/SettingsScreen.kt`） | `src/android/settings/AndroidSettingsPage.tsx` | P0 | 占位 |
| `ExpressivePluginManagement.kt`（经典 `ui/PlatformPluginsSection.kt`、`PluginCardsScreen.kt`） | `src/android/settings/AndroidPluginManagementPage.tsx` | P0 | 占位 |
| `ExpressiveAudioSources.kt`（按最新决策：并入插件管理，不新增独立音源/内置音源） | `src/android/settings/AndroidAudioSourcesPage.tsx` | P1 | 占位 |
| `ExpressiveThemeEditor.kt`、`ExpressiveThemePalette.kt`、`ExpressiveRepoSection.kt`、`ExpressiveThemeStyle.kt`、`ExpressiveThemeRuntime.kt` | `src/android/settings/AndroidThemeEditorPage.tsx` | P1 | 占位 |
| `ExpressiveShare.kt`（经典 `ui/ShareSheet.kt`） | `src/android/settings/AndroidSharePage.tsx` | P1 | 占位 |
| `ExpressiveStats.kt`（经典 `ui/StatsScreen.kt`） | `src/android/settings/AndroidStatsPage.tsx` | P1 | 占位 |
| `ExpressiveYearEnd.kt` | `src/android/settings/AndroidYearEndPage.tsx` | P2 | 占位 |

## 7. Android 运行时能力（owner: android-runtime）

| 能力 | 旧 Android 参考 | nsh 现状 | 优先级 | 状态 |
|---|---|---|---|---|
| QuickJS 插件执行 | `plugin/**`、`feature/settings/AndroidPluginGateway.kt` | Android 编译为 stub，`available=false` | P0 | 待实现 |
| 视频抽帧/元数据 | `feature/playback/VideoController.kt`、`feature/settings/AndroidPluginGateway` 等 | 无 ffmpeg/Python，`ffmpeg_unavailable` | P1 | 待实现 |
| 本地 ASR/转写 | `feature/playback/AndroidAsrGateway.kt`、`LiveAsrEngine.kt`、`VoskModelPool.kt`、`TapLiveAsrEngine.kt` | `engine_unavailable` | P1 | 待实现 |
| 原生宿主能力 | 旧 `AndroidManifest.xml`、`MainActivity`、Widget/通知/深链/文件选择/返回手势 | 14 个 Kotlin 薄桥接，真机回归未做 | P0 | 待核对补齐 |

## 暂不纳入本轮
- Windows 视觉/交互对齐（仅核心功能不回归）。
- Linux/macOS/iOS 打包与真机；Web 浏览器 wasm 验证；WorkerW/SMTC 原生桥；插件市场（永不建设）；COOL 回听接口（不做）。
