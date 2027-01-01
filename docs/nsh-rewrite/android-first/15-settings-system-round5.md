# 工作流 4：android5-settings-system（Android 系统与通知设置）

## 路径
- worktree：`D:\gpui-worktrees\android5-settings-system`
- 分支：`nsh/android5-settings-system`
- 只改：`nsh/src/android/settings/AndroidSettingsPage.tsx` 与新增 `nsh/src/android/settings/system*.ts(x)`；不要改其他设置/页面、`store.ts`、`routes.tsx`、运行时桥接文件
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN5.md`、`docs/nsh-rewrite/android-first/REPORT4.md`
- 参考：`nsh/src/platform/android.ts`（`getSystemInfo`/`probeHost`/`notificationPermission`/`requestNotificationPermission`/`lyricsState`/`appLifecycleState` 等真实桥接）、`nsh/android-host/host/src/main/java/com/myt/nshhost/HostRuntime.kt`、`HostLyricRules.kt`、旧 Android `ExpressiveSettings.kt` 通知/刷新相关分区

## 要求
1. 在 `AndroidSettingsPage` 新增「系统与通知」分区（放在播放/下载附近合适位置），只展示/操作真实能力：
   - 通知权限状态（granted/denied/prompt/unavailable）与「申请通知权限」按钮：Android 上调用真实桥接 `notificationPermission`/`requestNotificationPermission`，等待返回后更新页面状态；不可用/失败显示真实原因，不显示假成功；
   - 宿主状态摘要：宿主版本/设备型号/Android 版本（可用时）、HyperOS 焦点通知协议（none/legacy/focus_v3）、歌词通知是否可用、媒体服务运行/MediaSession 状态、当前前后台生命周期；拿不到的字段不展示或显示「未连接宿主」而不是伪造值；
   - 「刷新系统状态」按钮：重新调用 `getSystemInfo`/`probeHost` 并更新展示，处理加载/失败/重试；
   - 可选：若 `lyricsState` 有真实可展示的发布状态，显示当前歌词通知状态；不新增无法实际生效的开关。
2. 实现纯映射/格式化逻辑放 `system*.ts` 并加单测；页面在非 Android/测试环境（桥接返回 null/不可用）必须优雅降级、不抛错、不崩布局。
3. 不破坏现有设置项、确认弹窗、`data-testid`、滚动底部安全区、亮暗主题。可增加 `android-settings-system-*` 测试 ID。
4. 新增 `nsh/src/android/tests/settings-system.test.ts`（或 tsx）覆盖格式/权限状态映射/降级分支；可定位运行定向测试 + 一次 `nsh check`。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test。
- commit 前缀 `[android5/settings-system]`；最终汇报 commit、修改/新增文件、真实接线点、未做能力与原因、测试与检查结果。
