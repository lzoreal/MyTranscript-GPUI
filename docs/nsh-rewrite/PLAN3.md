# 第三轮：Android-first 迁移计划

目标：MyTranscript 迁移到 nsh 后，**Android UI 与功能对齐最优先**；以旧 Android Compose/Expressive 版为唯一基准。Windows 只保留核心功能，不要求视觉/交互对齐；Web/iOS/桌面高级特性冻结。

## 现状事实
- 旧 Android 参考工程：`android/app/src/main/java/com/myt/cover/`（318 个 Kotlin 文件；实际表现力页面在 `theme/expressive/Expressive*.kt`，经典页面在 `ui/*.kt`）。
- 新 nsh Android 宿主：`nsh/android-host/` 仅 14 个 Kotlin 薄桥接文件；共享 TSX 页面 19 个，主要是桌面/网页布局硬套手机。
- 上一轮“完成”的验收口径错误：headless 测试与 APK 构建成功不等于 Android UI/功能对齐。
- 已知运行时缺口（`docs/NSH_MIGRATION.md` 第 8 节）：Android QuickJS 为 stub；Android 抽帧/ASR 降级为 `ffmpeg_unavailable`/`engine_unavailable`；真机回归未做。

## 并行工作流（7 条）

| # | 分支 | worktree | 负责范围 | 目标产物 |
|---|---|---|---|---|
| 1 | `nsh/android3-shell` | `D:\gpui-worktrees\android3-shell` | Android 壳、底栏/Dock、迷你播放器、返回/安全区、路由接入、视觉基底 | `nsh/src/android/AndroidShell.tsx`、`nsh/App.tsx` Android 分支、`src/android/shell/**` |
| 2 | `nsh/android3-home` | `D:\gpui-worktrees\android3-home` | 首页/发现/搜索/音乐首页/全部节目/日历 | `src/android/home/**` 6 页替换占位 |
| 3 | `nsh/android3-player` | `D:\gpui-worktrees\android3-player` | 电台首页、播放器、队列、视频、直播 | `src/android/player/**` 5 页替换占位 |
| 4 | `nsh/android3-transcript` | `D:\gpui-worktrees\android3-transcript` | 转写/精听、查词、更多面板、学习页 | `src/android/transcript/**` 2 页替换占位 |
| 5 | `nsh/android3-library` | `D:\gpui-worktrees\android3-library` | 资料库/收藏/历史/下载/收件箱/本地文件/笔记/节目与单集详情 | `src/android/library/**` 9 页替换占位 |
| 6 | `nsh/android3-settings` | `D:\gpui-worktrees\android3-settings` | 我的/设置/插件管理/音源/主题编辑/分享/统计/年度回顾 | `src/android/settings/**` 8 页替换占位 |
| 7 | `nsh/android3-runtime` | `D:\gpui-worktrees\android3-runtime` | Android QuickJS、媒体解码/ASR 桥、原生宿主能力补齐 | `nsh/android-host/**`、`src/platform/**`、`src/plugins/**`、`src/media/**`、`ext/myt-core/**` |

## 执行纪律
- 每流只在自己的 worktree 内工作；独立 commit；不 push、不 merge、不动主工作区与旧 `android/`。
- 详细任务见 `docs/nsh-rewrite/android-first/01-shell.md` … `07-runtime.md`；通用规则见 `docs/nsh-rewrite/android-first/README.md`。
- 逐页映射与状态见 `docs/nsh-rewrite/android-parity.md`。
- 各流不做最终验收、不打包安装包；合并后由主流程统一 `nsh check` + `nsh test`，再按需构建一次 Android APK。
