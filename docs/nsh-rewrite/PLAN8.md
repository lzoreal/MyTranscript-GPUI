# 第八轮：移动/桌面双界面壳与剩余缺口并行收口（2027-01-01）

第六/七轮已合并 `main`（`f931cc24`），当前 `nsh check` 通过、`nsh test` 为 407 项（406 通过、0 失败、1 跳过）。本轮围绕用户新要求「手机端一套界面，Windows/macOS/Linux 一套界面，Web 按 UA 选择手机/电脑界面」以及仍记录在 `REPORT6.md`/`backup.ts` 中的缺口，开 4 条互不重叠的并行工作流；**验收只在合并后进行，各流不打包 APK/Windows/Web 安装包、不跑完整 `nsh test`、不 push、不 merge、禁止子 agent**。

## 工作流（4 条）

| # | 分支 | worktree | 负责范围 | 目标 |
|---|---|---|---|---|
| 1 | `nsh/r8-shell-split` | `D:\gpui-worktrees\r8-shell-split` | `nsh/App.tsx`、`nsh/src/platform/adaptation.ts`、`nsh/src/platform/adaptation.test.ts`、新增壳层测试；必要时仅对 `nsh/src/android/AndroidShell.tsx` 做 web 安全保护 | 完成 `currentUiShell()`：Android/iOS 恒移动壳，Windows/macOS/Linux 恒桌面壳；Web 优先 `platform.idiom`（phone/pad/tv）与手机 UA，其次 `platform.desktop === false`，再其次默认桌面；支持 `?shell=mobile|desktop` 覆盖；确保移动壳使用现有 `AndroidShell` 且 Android 原生行为不回归；移除临时探针 `_probe.test.tsx`；补充纯函数与壳路由测试 |
| 2 | `nsh/r8-backup-webdav` | `D:\gpui-worktrees\r8-backup-webdav` | `nsh/src/android/settings/backup*.ts(x)`、`AndroidSettingsPage.tsx`（仅备份区段）、`nsh/src/android/library/state.ts`（仅新增公开导出/恢复 API 时）、备份/设置相关测试 | 对照旧 Android `WebDav.kt`、`SyncCodec.kt`、`BackupSyncController.kt` 迁移 WebDAV 远端同步：仅 https 且禁止内嵌账号/查询/片段、固定 `mytranscript-sync.json`、Basic 认证只在内存拼接、同源自动重定向最多 3 跳、响应 2 MB 上限、GET/PUT 与认证/网络错误可读报错；设置页可配置 URL/用户名/密码并执行上传/下载合并恢复；凭据不写入导出备份；同时评估并补齐 `library.records` 播放进度可恢复能力（能安全实现才做）；更新 `BACKUP_COVERAGE_GAPS` 与测试 |
| 3 | `nsh/r8-android-overlay` | `D:\gpui-worktrees\r8-android-overlay` | `nsh/android-host/**`、`nsh/src/platform/android.ts`、`nsh/src/android/settings/systemSection.tsx`/`systemState.ts`/`system.ts`、`nsh/src/android/player/AndroidPlayerPage.tsx`、新增测试 | 对照旧 Android `FloatingSubtitleService.kt`、`FloatingSubtitleController.kt`、`FloatingSubtitleBus` 补齐 Android 系统级悬浮字幕窗：`TYPE_APPLICATION_OVERLAY` + 前台服务通知、当前句主字幕/下一句副字幕、全屏拖动、显示在其他应用上层权限申请与缺失提示、生命周期与播放器当前句更新；设置页系统区提供真实开关/权限状态；非 Android 安全降级；如改 Kotlin 重建 AAR 并跑最小 Kotlin 单测，不打包 APK |
| 4 | `nsh/r8-android-pages` | `D:\gpui-worktrees\r8-android-pages` | `nsh/src/android/home/**`、`nsh/src/android/library/**`（不改 `state.ts` 的备份恢复接口）、`nsh/src/android/transcript/**`、`nsh/src/android/ai/**`、及对应新增/相关测试；不改 `AndroidShell.tsx`、`AndroidSettingsPage.tsx`、`platform/android.ts`、`App.tsx` | 对照旧 Android Expressive 页面做一次真实功能/交互缺口巡检，只修复可证实的差异：导航与返回、空态/加载/错误态、输入失焦、共享状态、队列/续播、搜索/筛选、笔记/摘录/生词持久化等；不伪造数据、不引入新假入口；发现跨范围问题只记录在提交说明中，不去改其他流文件 |

## 现有起点与共同约束
- 工作流 1 的 worktree 已带有上一轮探测留下的未提交起点：`nsh/App.tsx` 与 `nsh/src/platform/adaptation.ts`（已加入 `UiShell`/`uiShellFor`/`currentUiShell` 初版）以及 `nsh/_probe.test.tsx`。请在此基础上继续、验证并整理，不要丢弃已有代码；`_probe.test.tsx` 仅作参考，提交前移除或在正式测试中吸收。
- 唯一 UI/功能基准仍是旧 Android Expressive 实现；Windows 只要求核心功能可用，不追视觉；插件市场永不建设；音源管理并入插件管理；不接 COOL 回听接口；亮暗跟随与冷淡极简 token 规则继续适用。
- 各流只改自己范围；测试放各自新增或明确的既有相关文件。**不运行 `nsh package`、不构建 APK/Windows/Web 安装包、不跑完整 `nsh test`**；如编译器资源允许，可只做一次轻量 `nsh check`（`RUSTC_WRAPPER=''`，独立 `CARGO_TARGET_DIR`），也可以只做静态自检并如实报告，合并后统一验收。
- 独立 commit，前缀 `[r8/<stream>]`；不 push、不 merge、不改 `D:\gpui-probe` 主工作区、不改旧 `android/`。

## 合并后统一验收（主流程）
1. 4 条分支合入 `nsh/integration8`，处理冲突。
2. 一次 `nsh check` + 一次 `nsh test`；只在需要真机验证时再构建一次 APK，Web/桌面安装包本轮不浪费编译。
3. 更新 `docs/nsh-rewrite/android-first/REPORT8.md` 与必要的 README/矩阵；工作区保持干净。
