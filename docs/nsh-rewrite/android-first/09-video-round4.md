# 工作流 2：android4-video（Android 视频/直播页面补齐）

## 工作目录
- worktree：`D:\gpui-worktrees\android4-video`
- 分支：`nsh/android4-video`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN4.md`、`docs/nsh-rewrite/android-first/REPORT.md`
- 可改范围：仅 `nsh/src/android/player/AndroidVideoPage.tsx`、`nsh/src/android/player/AndroidLivePage.tsx`、`nsh/src/android/player/video/**`（可新增文件）。不要改其他页面、共享 store、Android 宿主或媒体运行时。

## 旧 Android 基准（只读）
- `android/app/src/main/java/com/myt/cover/theme/expressive/ExpressiveVideo.kt`、`ExpressiveLive.kt`
- `android/app/src/main/java/com/myt/cover/ui/VideoScreen.kt`、`LiveAsrUi.kt`、`ui/PlayerScreen.kt`（视频相关部分）
- 旧功能：`feature/playback/VideoController.kt`、`LiveAsrController.kt`、`LiveAsrEngine.kt`
- 新参考：`nsh/src/android/player/AndroidVideoPage.tsx`、`AndroidLivePage.tsx`、`nsh/src/media/video.ts`、`nsh/src/media/android.ts`、`nsh/src/media/asr.ts`、`nsh/src/store.ts`。

## 必须做
1. 阅读现有 `AndroidVideoPage.tsx`（当前明确写着“只播放音频，不渲染视频画面”）和旧 `VideoScreen.kt`/`ExpressiveVideo.kt`，实现 Android 视频页真实可用的核心体验：
   - 视频条目/播放状态/进度/播放暂停/seek/全屏或画面区域；
   - 若 nsh 运行时无视频画面 Surface，则利用已有 `src/media/video` 抽帧/封面/元数据能力做真实预览/封面帧与状态反馈，并清楚标注能力边界，不能伪造“正在播放视频画面”；
   - 处理加载、空态、错误重试、返回，接入播放播放链路（复用 store/playback，不写假状态）。
2. 阅读旧 `ExpressiveLive.kt`/`LiveAsrUi.kt` 并完善 `AndroidLivePage.tsx`：
   - 直播/实时字幕状态、开始/停止、权限/引擎不可用提示、错误态、空态；
   - 复用现有 `src/media/asr` 或 store 能力；没有真实能力时给真实原因与可操作入口，不静默失败。
3. 可把共享子组件放在 `src/android/player/video/**`，保持冷淡极简/主题跟随/动效克制，不自己渲染底栏/迷你播放器。
4. 不要修改 Android 宿主 Kotlin/AAR 或 `src/media`；如确实需要新运行时 API，写入汇报，不越界。

## 约束与提交
- 不 push、不 merge、不调用子 agent、不构建安装包/不跑完整测试。
- 可做一次轻量 `nsh check`（`RUSTC_WRAPPER=''`）；独立 commit 前缀 `[android4/video]`。
- 最终汇报：commit、修改文件、视频/直播各自能力与降级边界、仍需运行时支持的缺口、检查结果。
