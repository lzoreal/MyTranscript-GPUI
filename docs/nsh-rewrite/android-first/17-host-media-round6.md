# 工作流 1：android6-host-media（Android 宿主媒体会话/歌词/传输接线）

## 路径
- worktree：`D:\gpui-worktrees\android6-host-media`
- 分支：`nsh/android6-host-media`
- 可改：`nsh/App.tsx`、新增 `nsh/src/platform/androidHostPlayback.ts`（可再拆辅助文件）、新增测试文件（如 `nsh/src/android/tests/android6-host-media.test.ts`）
- 不要改：`nsh/src/platform/android.ts`、`nsh/src/store.ts`、`nsh/android-host/**`、其他页面/路由/设置/底栏；不要构建 AAR 或安装包
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN6.md`、`docs/nsh-rewrite/android-first/REPORT5.md`
- 参考（只读）：
  - `nsh/src/platform/android.ts` 中现有 `syncSession`、`clearSession`、`syncLyrics`、`onTransport`、`onAudioFocus`、`onLifecycle`、`nativeMediaHostActive`、`probeHost`、`isAndroid` 的真实签名/载荷
  - `nsh/src/store.ts` 中 `track`、`playback`、`playbackStatus`、`queue`、`queueIndex`、`repeat`、`shuffle`、`pausePlayback`、`resumePlayback`、`togglePlayback`、`stopPlayback`、`nextTrack`、`prevTrack`、`seekTo`、`playFromQueue`、歌词/当前行相关导出与 `bindMediaSession` 逻辑
  - `nsh/android-host/host/src/main/java/com/myt/nshhost/{HostRuntime.kt,PlaybackService.kt,LyricsPublisher.kt,TransportReceiver.kt,PlaybackWidgetProvider.kt}`
  - 旧 Android 对应实现（只读）：搜索 `PlaybackService`/`MediaSession`/`LyricsPublisher`/`onAudioFocusChange`/`ACTION_*` 调用点

## 要求
1. 新增一个 Android 宿主播放桥接模块并只在 Android 宿主可用时启用（非 Android/宿主不可用必须 no-op，不能影响桌面与测试环境）：
   - 监听 store 播放状态、当前曲目、进度、队列/模式变化，调用 `syncSession` 上报正确载荷（标题、作者/节目、封面、状态 idle/playing/paused/buffering/error、duration、position、isLive、queue 信息等，严格按 `AndroidSessionPayload` 字段）；停止/清空时调用 `clearSession`。
   - 按合理节流更新播放进度（例如 1s 级或按宿主上报需要），状态/曲目变化立即同步；避免每帧调用。
   - 当前有歌词时调用 `syncLyrics`（传入真实歌词行与当前时间/启用状态；无歌词或非歌词内容时传 disabled/空行，不伪造歌词）；歌词来源只读现有 store/lyrics 模块。
   - 注册 `onTransport`：play/pause/toggle/next/previous/stop/seek/等宿主传输动作（按 `normalizeTransportAction` 真实取值）调用 store 对应真实控制函数；动作无法识别时安全忽略。注册 `onAudioFocus`：按宿主 focus 事件暂停/恢复/ duck 语义（若现有桥仅定义 gain/loss，按真实签名映射，不猜字段）；注册 `onLifecycle` 时按真实生命周期短暂/恢复行为处理，至少记录状态或停止重复初始化。
   - 重复初始化要幂等：返回/保留清理函数，热重载或多次调用不能重复注册监听器；组件/应用销毁时清理。
2. 初始化入口放在 `App.tsx`（或 Android 应用根生命周期内），确保应用启动后即生效；不改 `store.ts`。不得在 `nativeMediaHostActive()` 为假时启用桥接。
3. 不重复发布 `nsh` 内置 MediaSession：确认 store 的 `nativeMediaHostActive()` 分支逻辑与本桥兼容；如果现有 `syncSession`/`syncLyrics` 调用依赖宿主状态，先读 Kotlin 实现再落码，不凭字段名猜测。
4. 新增可在测试运行器运行的单测（用 mock/依赖注入模拟 `android.ts` 函数与 store 状态，覆盖：非 Android no-op、状态/曲目变化同步、停止清理、歌词启用/禁用、传输动作映射到真实 store 控制、重复初始化幂等与清理）。不依赖真实 Android 设备。
5. 跑一次 `nsh check` 和定向测试（按仓库既有方式过滤到新增测试/相关测试，不跑完整套件）。

## 约束
- 不 push、不 merge、不调用子 agent、不构建 AAR/APK/桌面安装包、不跑完整 nsh test、不改旧 `android/`。
- commit 前缀 `[android6/host-media]`；最终汇报 commit、修改文件、桥接时序/节流与歌词来源、音频焦点/生命周期映射决策、测试与检查结果。
