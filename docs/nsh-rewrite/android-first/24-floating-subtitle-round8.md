# 24 · 系统悬浮字幕（r8 · android-overlay）

对照旧 Android `subtitle/FloatingSubtitleService.kt`、`subtitle/FloatingSubtitleBus.kt`、
`feature/playback/FloatingSubtitleController.kt`、`playback/AndroidFloatingGateway.kt`、
`AppViewModel` 的 `floatingController` 委托与 `AndroidManifest.xml`，补齐 nsh Android 端缺失的
系统级悬浮字幕窗（`TYPE_APPLICATION_OVERLAY` + 前台服务）。

## 改动

### Android 宿主（`nsh/android-host/host`）

- `FloatingSubtitleRules.kt`（新）：纯 JVM 规则——字段压缩/截断（title 160 / header 120 / primary 240 /
  secondary 200 / footer 48）、空主字幕回退 `悬浮字幕已开启`、`m:ss` 时钟、歌词行索引、当前/下一句帧
  （末句 4s 兜底时长）、按 `title == session.title` 采用推送帧并回退宿主歌词、`shouldRun` 判定、纵向拖动夹取与拖动阈值。
- `FloatingSubtitleBus.kt`（新）：进程内帧总线（去重发布、重置、监听），替代旧 Android 的 StateFlow 总线。
- `FloatingSubtitleService.kt`（新）：前台服务（`specialUse`，通知 id 4217 / channel `myt_floating_subtitle`
  / `ic_stat_subtitle`），`WindowManager` `TYPE_APPLICATION_OVERLAY` 面板；样式与旧实现对齐
  （深色圆角 16dp `#EB101018` + 1dp 描边、10sp 青色标题、16sp 白色粗体主字幕、13sp 副字幕、10sp 页脚，
  初始 x=18dp / y=屏高 66%，宽 `min(92% 屏宽, 480dp)`）；全屏拖动（4dp 阈值、纵向 `[-12dp, 屏高-48dp]`）；
  通知点击打开应用；`onStartCommand` 返回 `START_NOT_STICKY`；`SecurityException` 等异常自停。
- `HostFloatingOverlay.kt`（新）：开关真值（`HostStore.overlay_enabled_v1`）、权限检查
  （`Settings.canDrawOverlays`）、权限设置跳转（`ACTION_MANAGE_OVERLAY_PERMISSION` → 无 URI 同 action →
  `ACTION_APPLICATION_DETAILS_SETTINGS`）、`setEnabled`、按会话同步服务（`syncWithSession`）、
  `update` 帧归一化与发布；读取 `status` 时按旧 `sanitizeOnBoot` 语义把「开关开但权限被收回」落盘为关并返回 `sanitized:true`。
- `HostStore.kt`：新增 `loadOverlayEnabled()/saveOverlayEnabled()`（key `overlay_enabled_v1`）。
- `HostRuntime.kt`：注册 `myt.android.overlay.status / settings / setEnabled / update`；
  `myt.android.session.update` 内追加 `HostFloatingOverlay.syncWithSession(ctx, session)`；
  `myt.android.lyrics.update` 后追加 `FloatingSubtitleService.requestRefresh()`。
- `AndroidManifest.xml`：新增 `FOREGROUND_SERVICE_SPECIAL_USE`、`SYSTEM_ALERT_WINDOW` 权限；
  声明 `FloatingSubtitleService`（`foregroundServiceType="specialUse"` + `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`）。
- `res/drawable/ic_stat_subtitle.xml`（新）：字幕通知小图标（缺失时回退 `ic_stat_myt`）。
- `FloatingSubtitleRulesTest.kt`（新）：12 项 JVM 单测；`prebuilt/nsh-android-host.aar` 已用 `build.ps1 -Tests` 重出。

### TS 适配层与页面

- `nsh/src/platform/android.ts`：新增 `overlayStatus()`、`openOverlaySettings()`、`setFloatingSubtitleEnabled()`、
  `syncFloatingSubtitle()`（last-key 去重 + 单飞行合并，失败清 key 以便重试）、纯函数 `normalizeOverlayStatus` /
  `normalizeFloatingSubtitlePayload`；`resetAdapterStateForTest` 同步清理 overlay 去重状态。所有入口无宿主/非 Android
  时安全返回 `null` / `false` / 空操作。
- `nsh/src/platform/androidFloatingSubtitle.ts`（新）：`buildFloatingSubtitlePayload`（复用 `desktop/captions.lineIndexAt`
  的 50ms 前导：文字稿优先于歌词，主字幕=当前句、副字幕=下一句、页脚=`m:ss–m:ss`）、`readFloatingSubtitleSnapshot`、
  `pushFloatingSubtitleFromPlayback`、`ensureFloatingSubtitleWatcher`（仅真宿主安装 500ms 轻轮询，页面卸载后持续跟随）、
  `floatingClock`、测试停止钩子。
- `nsh/src/android/player/AndroidPlayerPage.tsx`：新增一个 `effect`，读取 `track()/playback()` 推送当前/下一句帧并确保轮询已安装。
- `nsh/src/android/settings/system.ts`：纯函数 `overlayPermissionLabel/Tone/Detail`、`floatingSubtitleServiceLabel`、
  `floatingSubtitleToggleNotice`、权限提示/拒绝/回收/已授权/设置跳转提示、`floatingSubtitleUnavailableNotice`（文案同旧 toast）。
- `nsh/src/android/settings/systemState.ts`：新增 `systemFloatingSubtitle` 信号（loaded/enabled/serviceRunning/permission/busy）；
  `refreshSystemStatus` 并行读取 `overlayStatus()`（非宿主不调用、不伪造），`sanitized` 时给说明；`toggleSystemFloatingSubtitle`
  完整复刻旧 `FloatingSubtitleController.toggleFloat/applyFloat/syncService` 判定（无权限不改开关、跳系统授权页并提示；
  返回前台用 `onLifecycle` 回读权限，已授权则自动开启并同步服务；有权限则直接落盘开关，播放中立即起窗，暂停只落盘）；
  `requestSystemOverlayPermission` 供「去授权/权限设置」按钮使用，返回前台刷新权限并在首次授权时提示。
- `nsh/src/android/settings/systemSection.tsx`：系统区新增「悬浮字幕」开关、「悬浮窗权限」状态行与说明、
  宿主可用时的「悬浮字幕服务」运行状态行、「去授权 / 权限设置」按钮（未改 `AndroidSettingsPage.tsx`）。
- `nsh/src/android/tests/android8-floating-subtitle.test.tsx`（新，9 项）：帧构建（当前/下一句/时间范围/文字稿优先/歌词回退/空态）、
  归一化与截断、状态归一化与畸形回复拒绝、无宿主桥降级与不启动定时器、权限/开关/回收提示文案、无宿主设置页真实降级，
  以及 mock 宿主的开关/权限/服务全流程（未授权→跳设置不改开关→刷新授权→开启→关闭）。

## 与旧 Android 的差异（有意保留）

| 旧 Android | nsh 实现 | 原因 |
| --- | --- | --- |
| 主字幕=原句、副字幕=中文翻译（可关双语） | 主字幕=当前句、副字幕=下一句 | nsh 文字稿/歌词无译文数据，不伪造翻译 |
| `moduleFloat && moduleTranscript && playing && canDrawOverlays` | `enabled && canDrawOverlays && hasTrack && playing` | nsh 无模块开关，文字稿/歌词是核心能力 |
| 通知文案「可在应用设置 → 模块开关中关闭」 | 「可在应用设置中关闭」 | nsh 设置里没有「模块开关」页 |
| 全局播放 tick 驱动选句 | 宿主侧：推送帧（播放器页 + 真宿主 500ms 轮询）+ 宿主全局 `lyrics_v1`/`session.update` 推导歌词帧 | 不修改 `App.tsx`/`AndroidShell.tsx` 的前提下保持后台跟随 |
| 无 `overlay_enabled_v1` 名称 | 宿主 key `overlay_enabled_v1` | 与宿主其余 key（`session_v1` 等）一致 |

## 验证

- Kotlin：`ANDROID_HOME=D:\Android\Sdk GRADLE_USER_HOME=D:\gradle-home pwsh nsh/android-host/build.ps1 -Tests`
  → `BUILD SUCCESSFUL`；`FloatingSubtitleRulesTest` 12/12 通过，既有 `HostAsrRulesTest(4)`、`HostLyricRulesTest(9)`、
  `HostMediaRulesTest(8)`、`HostNetworkRulesTest(6)` 全通过；`prebuilt/nsh-android-host.aar` 已重新导出。
- TS 类型检查：清除 `RUSTC_WRAPPER`（本机 `~/.cargo/config.toml` 的 sccache 包装在 cc-rs 编译 quickjs 时失败）后
  `nsh check` → `✓ No type errors`。
- TS 单测：`nsh test src/android/tests/android8-floating-subtitle.test.tsx` → 9/9 通过；
  回归 `nsh test src/android/tests/settings-system.test.tsx src/android/tests/android-player.test.tsx` → 7/7 通过。
- 未运行 `nsh package`、未构建 APK、未运行完整 `nsh test`。

## 真机待验

- `SYSTEM_ALERT_WINDOW` 授权页（各厂商 ROM：小米/OPPO 等是否有独立「显示悬浮窗」页）与返回后权限回读、自动开启。
- `TYPE_APPLICATION_OVERLAY` 浮窗实际显示/层级、圆角背景与字号、长句两行截断、全屏拖动与纵向夹取。
- Android 14/15 前台服务 `specialUse` 通知呈现（channel `myt_floating_subtitle`、通知 id 4217）与 `startForeground` 是否被系统 FGS 限制拒绝（后台恢复播放时）。
- 播放/暂停/切歌（含暂停后从通知栏或锁屏恢复）时窗口的隐藏与重现；权限在系统设置里撤销后回到设置页/重新起播的 `sanitized` 行为。
- 应用退后台（播放器页仍挂载）与跳转到其他页（播放器页卸载）两种情况下，播客当前句/下一句与音乐歌词行的持续更新与切换。
- 应用进程被杀后不自动重建悬浮窗、开关保持已开启（下次起播由宿主重新拉起）；重启后 `overlay_enabled_v1` 持久化。
- 听筒/无障碍/输入法等其他悬浮窗共存时的显示层级，以及深色/浅色下悬浮窗固定深色样式是否可接受。
