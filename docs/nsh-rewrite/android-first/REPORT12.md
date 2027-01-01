# 第十二轮集成报告：补齐 Web/iOS QuickJS、跨平台打包与发布链路（2027-01-01）

本轮在第十一轮 `main`（`f47449fe` / `28f817ef`）基础上，按“Android 对齐优先、Windows 功能可用、全端可出包”的目标，补齐剩余可落地项，并用 GitHub Actions 实际执行全端打包与正式发布验证。

## 完成内容

| 范围 | 主要改动 |
|---|---|
| Web / iOS 真实 QuickJS | `nsh/ext/myt-core/Cargo.toml` 与 `src/quickjs.rs` 将真实 `quickjs-jit` 引擎扩展到 `wasm32-unknown-unknown` 与 `target_os = "ios"`（iOS 启用 bindgen，wasm 使用 rquickjs-sys 的 wasm 绑定 + wasm-shim）；本机用 NDK clang/llvm-ar 实测 Web 打包通过，macOS runner 实测 iOS 模拟器与设备包均编译通过。 |
| 桌面悬浮字幕窗 | `nsh/src/floatingCaptions.tsx` 的悬浮字幕窗口改为 `pointerEvents: "auto"`、`movable: true`、`restoreBounds: true`，根 View 增加 `desktop={{ windowDrag: true }}`，支持拖动与上次位置恢复；新增 `floatingCaptions.test.ts`。 |
| iOS 权限与图标 | `nsh/nsh.json` 增加 `NSMicrophoneUsageDescription`（保留 `UIBackgroundModes: ["audio"]`）；新增不透明 `nsh/assets/icon-ios.svg`，`scripts/nsh-package.ps1` 在 iOS 设备目标默认使用该图标，修复 App Store Connect 透明像素拒绝（ITMS-90717）。 |
| CI 跨平台 | `.github/workflows/nsh-package.yml` 的 macOS/iOS job 改用可用的 `macos-latest`，并显式安装 `aarch64-apple-darwin`、`x86_64-apple-darwin`、`aarch64-apple-ios`、`aarch64-apple-ios-sim`、`x86_64-apple-ios` Rust 目标；修复 `macos-14` runner 不再受支持导致的直接取消。 |
| 发布流水线修复 | `release.yml` 在 `nsh update-manifest` 未自动写出 `notes*.md` 时把 `CHANGES.md` 复制为 `notes.md`；未签名发布不再要求存在 `latest.json.sig`（此前无论 `latest.json.sig` 是否生成都会因 `-f` 检查失败）。 |
| Android 验收自动化 | 新增 `scripts/verify-android-emulator.ps1` 与 `docs/nsh-rewrite/android-first/r12-android-verify.md`（并行分支 `nsh/r12-android-verify` 原 commit `bbd068a9`，已合入主分支 `1d683d52`）：安装 APK、解析启动组件、等待进程、抓 logcat/dumpsys/截图；无设备/APK 时明确退出码 2。 |
| 文档 | 更新 `docs/NSH_MIGRATION.md` 与 `docs/nsh-rewrite/packaging.md`：QuickJS 平台范围、Web 构建实测、iOS 权限/图标、平台缺口状态。 |

## 验收结果

- 代码提交：`b540029e`（Web/iOS QuickJS + 悬浮字幕拖动）、`1eb29d02`（macOS/iOS CI）、`614ef2e9` / 远端 `22e6db2`（iOS 图标与文档）、`73bd6667`（release 流水线 `notes.md`/可选 `latest.json.sig` 修复）；并行分支 `nsh/r12-android-verify` 另有 `bbd068a9`（Android 验收脚本，已 cherry-pick 为 `1d683d52`）。
- 本机 `nsh check`：通过（`RUSTC_WRAPPER=''`，`CARGO_TARGET_DIR='D:\gpui-target-r12'`）。
- 本机 `nsh test`：**495 tests: 494 passed, 0 failed, 1 skipped**（1m 3s；跳过既有 `media_asr::tests::live_transcribe_file`）。
- 本机 Web 打包验证（`scripts/nsh-package.ps1 -Target web`，NDK clang）：成功；wasm 运行时 5m47s，`web/MyTranscript` 135 文件 / 16.52 MB（含 QuickJS，较第十一轮 15.32 MB 增长约 1.2 MB），CSP 提示 `script-src 'self' 'wasm-unsafe-eval'; img-src 'self' blob: data:`。
- GitHub `nsh-check`（Linux runner，`b540029e`）：成功（`nsh check` + 完整 `nsh test`）。
- GitHub `nsh-package`（run `53155718225`，代码 `22e6db2`）：**六端全部成功**（Linux / Web / Android / Windows / macOS / iOS；iOS job 含模拟器 `.app` 与 unsigned 设备 `.app`）。7 个 artifact：`MyTranscript-linux` 51,374,679 B、`MyTranscript-web` 11,852,572 B、`MyTranscript-android` 180,517,237 B、`MyTranscript-windows` 70,164,166 B、`MyTranscript-macos` 90,541,153 B、`MyTranscript-ios` 13,747,039 B、`MyTranscript-ios-simulator` 13,796,170 B；iOS 透明图标问题已修复并由 CI 实跑通过（`Package iOS device` success）。
- 正式发布 `release` v0.1.3（run `53158860348`，`73bd6667`）：**成功**（2027-01-01 23:54 +08:00）。GitHub Release：<https://github.com/lzoreal/MyTranscript-GPUI/releases/tag/v0.1.3>，资产 7 个：`MyTranscript-0.1.3-arm64-v8a.apk`（16,731,878 B，旧 Kotlin 签名发布包）、`MyTranscript-0.1.3-x86_64.apk`（16,975,037 B）、`MyTranscript-0.1.3-windows-x86_64-setup.exe`（14,663,677 B，nsh Windows 安装器）、`MyTranscript-0.1.3-windows-x86_64.zip`（18,311,551 B，nsh 便携/更新归档）、`latest.json`（4,460 B，未签名）、`notes.md`（4,001 B）、`SHA256SUMS.txt`（562 B）。
- Web 产物真实浏览器烟测（本机 Chromium 内置浏览器 `bib`，用 Python 静态服务器承载最终 `MyTranscript-web` artifact）：首页、侧栏「首页/电台/资料库/我的」、内置试听卡、「我的」页与插件管理页均正常渲染；插件页显示 `已启用 2 · 声明式 2 · QuickJS 1`，证明 Web 端 wasm QuickJS 探针与插件页可用。控制台仅 2 条外部资源加载错误（远程图标/资源 403 与 `ERR_BLOCKED_BY_RESPONSE.NotSameOrigin`），无 JS 崩溃或白屏；验证后已关闭标签页并停止本地服务器。

## 本轮未做 / 明确边界

- **真机 / 模拟器验收**：本机无在线 Android 设备、无 system image/AVD，MuMu 仅 `MuMuRemoteService` 在运行且 `adb connect 127.0.0.1:7555` 被拒绝（10061）；因此 Android APK 尚未做真机启动/截图验收。已把流程固化为 `scripts/verify-android-emulator.ps1`（见 `r12-android-verify.md`），设备或 APK 就绪后可直接执行。Web 桌面浏览器烟测已通过（见上），但移动端 UA、真实音频播放、第三方插件脚本与外网资源回归仍未做；iOS 设备包为 unsigned `.app`（无 Apple 签名/描述文件 secrets），无法在真机安装，iOS 后台音频、麦克风、`myt://` 深链仍需签名包真机验收。
- **nsh 0.12 API 缺口**：Windows WorkerW 壁纸、SMTC 完整时间轴/封面/上下首、Linux GTK 原生应用菜单栏、移动端/Web 原生保存对话框均无对应 nsh API，维持契约适配器/回退实现；Windows 悬浮字幕拖动为代码与单测验证，未做真实桌面手工拖动验收。
- **第三方洛雪脚本网络桥**：`mytranscript.fetch` / 账号登录 / `lx.request` 的完整第三方脚本宿主桥仍未实现（当前 QuickJS 可运行声明式/清单插件与 `media.home`、`sources.getStream` 等宿主调用）。
- **既有 `verify` 工作流**：`cargo audit` 报 `zbus`（RUSTSEC-2026-0752）与 `zgvariant`（RUSTSEC-2026-0751）两个漏洞，属旧 GPUI/桌面前端依赖树，与 nsh 迁移无关，本轮未升级旧前端依赖。
