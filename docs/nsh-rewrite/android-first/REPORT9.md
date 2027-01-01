# 第九轮集成报告：Android 页面专项、笔记存储统一与启动/内容交互收口（2027-01-01）

本轮基于 `04e3e747`（含 `PLAN9.md`）开 4 条独立 worktree/分支并行推进，各流先独立 commit，随后统一合入 `nsh/integration9` 并在合并后执行一次 `nsh check` + 一次完整 `nsh test`。未构建任何安装包，未做真机/真浏览器验收。

## 合并内容

| 工作流 | 分支 | 提交 | 主要内容 |
|---|---|---|---|
| 1. AI 助手页专项 | `nsh/r9-ai-page` | `2f603bc8` | 隔离 `AndroidAiPage` 模块级问答/概览/资料库状态：页面进入、切换单集/节目、当前转写文档替换、离开重进时复位；在途请求增加代次与起始快照校验，晚到成功/错误/finally 不污染新单集；空转写不发起模型请求，补齐加载、错误重试与未配置资料库的本地检索提示；新增 `r9-ai-page.test.tsx` 7 项与夹具 |
| 2. 笔记存储统一 | `nsh/r9-notes-store` | `c5880556` | `transcriptState.ts` 新增规范 vault `mt.android.notes.v2`（书签 + 笔记，保留 library/transcript 来源，按 id/自然键去重）；首次 `ensureNotesBoot` 幂等迁移旧键并镜像旧键，编辑/删除跨来源同步；`AndroidNotesPage` 使用统一视图；`backup.ts` 增加可选 `notes` 段并兼容旧快照，按规范模型计数避免重复；新增 `round9-notes-store.test.tsx` 5 项 |
| 3. 播放器/队列/视频直播电台 | `nsh/r9-android-player` | `5aa3c60b` | 播放器操作对齐（上一集/后退 15s/播放/前进 30s/下一集、0.5× 倍速、真实收藏、MoreSheet 单集详情与 AI 入口、文字稿 AI 入口、播放结束重播、切歌重置句子状态）；队列仅列当前项之后未播单集、修正移动边界与空态、跨页确认复位；直播/视频离开停止 session、异步探测失效复位、字幕跳转等待流就绪；电台 OnAir 真实播放/错误/重试与筛选浮层复位；新增 `round9-android-player.test.tsx` 5 项 |
| 4. 启动与内容交互 | `nsh/r9-bootstrap-content` | `83055645` | `App.tsx` 启动层统一初始化 `ensureLibraryBoot` 与 `bootstrapAndroidTranscript`，覆盖移动/桌面/Web 壳且不重复加载；转写空态补“导入字幕文件 / 从剪贴板导入 / 离线转写”直达按钮并复用现有流程；下载页单条删除/全部删除与本地文件移除改为二次确认，支持取消、确认及重进复位；新增 `round9-bootstrap-content.test.tsx` 5 项 |

## 合并后验收

- 合并提交：`69187629`（AI）→ `579d52d8`（笔记）→ `37e537d5`（播放器）→ `e30d675c`（启动与内容），无冲突。
- `nsh check`：通过（`RUSTC_WRAPPER=''`，`CARGO_TARGET_DIR='D:\gpui-target-integration9'`；myt-core 构建通过，无类型错误）。
- `nsh test`：**467 tests: 466 passed, 0 failed, 1 skipped**（耗时约 2m28s；跳过既有 `media_asr::tests::live_transcribe_file`）。相比第八轮 446 项新增 21 项，全部通过。
- 本轮未运行 `nsh package`，未构建 APK / Windows / Web / Linux / macOS / iOS 安装包；未做真机或真实浏览器验收。

## 本轮未做 / 后续边界

- 发布阶段仍需构建 Android APK（优先）与 Windows/Web 包，并做真机冒烟：播放、后台、通知、返回手势、悬浮字幕权限与浮层、下载/本地文件、笔记迁移在真实存储上的表现。
- AI 页遗留（各流报告）：旧 Android 在检索原话为空时会直接提示而不调用模型，`src/ai/ask.ts` 仍会带空片段请求；底层请求无 AbortController，仅靠代次丢弃晚到结果；AI 路由入口目前主要由播放器 MoreSheet/文字稿面板可达，未在独立一级入口重复挂载。
- 播放器遗留：本地视频选择竞态守卫与 `seekWhenReady` 目前仅代码级复核，暂无自动化用例；fake audio 无 ended 事件，结束态重播未做 UI 级模拟；`nsh/src/platform/android.ts` 未改动。
- 笔记遗留：`backupRuntime.ts` 未改动，仍经兼容视图/归一化 legacy 分区进入 canonical；旧键继续作为兼容镜像保留。
- 既有平台能力缺口未在本轮处理：Android/Web 的 QuickJS 脚本插件运行时仍为 stub；Android/Web 的 ffmpeg 抽帧、离线 ASR、PCM/波形等媒体能力有限；桌面 WorkerW 壁纸、完整 SMTC、自动更新 Release 产物与真实浏览器/其他平台验收仍待后续专项。
