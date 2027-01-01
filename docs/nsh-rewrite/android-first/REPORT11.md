# 第十一轮集成报告：收口跨范围功能缺口并重建三端安装包（2027-01-01）

本轮在 `main`（基于 `1f70a128`）直接完成第十轮报告列出的全部跨范围遗留，并在合并后执行一次 `nsh check` + 一次完整 `nsh test`，随后在本机重建 Windows / Android / Web 三端产物。

## 完成内容

| 范围 | 主要改动 |
|---|---|
| 词形提示与查词取消 | `src/transcript/word.ts` 移植旧 `VocabStore.fallbackMeaning`（ing/ed/s/ly 规则），`Entry.hint` 接入 `parseDictionary` / `parseAiWord`；`lookupDictionary` / `aiLookup` / `smartLookup` 支持 `AbortSignal`；Android `WordSheet` 与桌面 `Dictionary` 始终显示提示，关闭/重查会 abort；网页词典按钮先走系统词典桥，失败回落 `openUrl` |
| Android 系统词典桥 | 新增宿主 `HostDictionary.kt` / `HostDictionaryRules.kt`（`ACTION_DEFINE` → `ACTION_PROCESS_TEXT` 词典处理器 → Bing `ACTION_VIEW` 兜底，`webUrl` 用 UTF-8 编码）与 `HostRuntime` 命令 `myt.android.dictionary.lookup`，新增 `HostDictionaryRulesTest.kt`；TS 侧 `src/platform/android.ts` 新增 `lookupSystemDictionary` |
| Android 笔记外部初始 tab | `AndroidNotesPage` 导出 `openNotesTab(tab)`，挂载消费模块级 `pendingNotesTab`；Me 页保留 `android-me-notes` 默认书签入口（兼容既有行为），新增行内 `摘录/书签/笔记` 三个紧凑入口（`android-me-excerpts` / `android-me-bookmarks` / `android-me-notes-tab`），并把 Me 容器 `gap` 22→12 以保持 `android-me-localfiles` 不被悬浮底栏遮挡 |
| 桌面 / Android AI 补齐 | 桌面 `src/pages/Ai.tsx` 移植空检索守卫、350ms debounce、真实 AbortSignal、请求代次与进入/离开/切换清理；Android `AndroidAiPage` 命中行可点击 `askJump(h.start)`；`transcriptPlayback.ts` 新增 `askJump`（提前 0.4s seek + 提示）；`TranscriptPanels` 的 Ask 面板接入 `planEpisodeAsk` / `requestEpisodeAnswer` / 命中预览 / 防抖 / 卸载取消，空检索提示不发模型请求且命中行不再自动关闭面板 |
| Android 转写页 | `transcriptTransfer.ts` 新增 `trLoading` / `trLoadError`，`reloadSavedTranscript({silent})` 并发守卫与失败透传；转写空态支持自动加载、`tr-loading` / `tr-load-error` / `tr-empty-retry`；新增受控时间条 `tr-timebar`（拖动预览、`onChangeEnd` seek、直播禁用）；接入实时会话状态行 `tr-live-row` / `tr-live-status` / `tr-live-notice`、直播空态与重试，直播时隐藏搜索/查词/精听（转写页与 More 面板） |
| 学习卡片 / 全部功能 / 设置 | 新增 `study/cards.ts`（1:1 移植 `StudyCards.pickKotlin`：en+zh 非空、均匀取 4 句、跳过重复 index；默认开启、持久化 key `mt.android.cards.enabled`）、`AndroidStudyCardsPage.tsx`（停用/无单集/加载/错误/空/就绪 + 去听跳转）与 `AndroidFeaturesPage.tsx`（9 快捷格 + 16 宽条全部走真实路由/操作，睡眠 30 分钟开关、队列入队、喜欢）；`store.ts` ScreenId 新增 `android-cards` / `android-features`，路由与 `routes.test.ts`（35→37 页面）同步；Me 页加入口，Settings 新增学习卡片开关段并启动读偏好 |
| 文档订正 | `docs/NSH_MIGRATION.md` 更新 QuickJS（Android 已编入真实 QuickJS，仅 Web/iOS 为 stub）与媒体/ASR（Android `HostMedia.kt` / `HostAsr.kt` 原生桥已实现）的过时描述 |

## 验收结果

- 代码提交：`f47449fe feat(nsh): close round11 Android/desktop parity gaps`。
- 修复回归：`android-me-notes` 恢复默认打开书签（兼容 `android-content.test.tsx`），新增 `android-me-notes-tab` 打开笔记 tab；Me 容器 `gap` 收紧使 `android-me-localfiles` 重新可点（修复 `android-navigation` / `round9-bootstrap-content` 被底栏遮挡）；`round11-remaining.test.tsx` 同步覆盖四个入口。
- `nsh check`：通过（`RUSTC_WRAPPER=''`，`CARGO_TARGET_DIR='D:\gpui-target-integration11'`，myt-core 构建 + 无类型错误）。
- `nsh test`：**494 tests: 493 passed, 0 failed, 1 skipped**（19.5s；跳过既有 `media_asr::tests::live_transcribe_file`）。
- Android Host AAR：`nsh/android-host/build.ps1 -Tests` BUILD SUCCESSFUL（含 `HostDictionary` 命令，`HostDictionaryRulesTest` 3 项通过），更新 `nsh/android-host/prebuilt/nsh-android-host.aar`。
- 打包实测（本机 Windows，2027-01-01）：
  - Windows：`scripts/nsh-package.ps1 -Target windows` 成功（release runner 11m05s）；`MyTranscript-setup.exe` 13.74 MB、`MyTranscript.zip` / `MyTranscript-0.1.1-windows-x86_64.zip` 17.44 MB、`MyTranscript/MyTranscript.exe` 39.56 MB；无证书 → `signing=unsigned`。
  - Android：`scripts/nsh-package.ps1 -Target android` 成功（arm64-v8a 8m24s + armeabi-v7a 7m49s + x86_64，全流程约 26m）；三 ABI `MyTranscript.apk` 等均 42.99 MB；无 keystore → `signing=debug-key`（非发布签名）。
  - Web：`scripts/nsh-package.ps1 -Target web` 成功（wasm 运行时 5m45s）；`nsh/dist/web/MyTranscript/` 共 133 文件 / 15.32 MB。本机无独立 clang，使用 NDK 的 `clang.exe` / `clang++.exe` / `llvm-ar.exe` 注入 `CC/CXX/AR_wasm32_unknown_unknown` 后编译通过；CSP 需 `script-src 'self' 'wasm-unsafe-eval'`、`img-src 'self' blob: data:`。

## 本轮未做 / 后续边界

- 未做真机安装与真实浏览器验收：APK 为 debug key 签名，Windows 包未签名，Web 尚未部署与做真浏览器回归；`latest.json` / GitHub Release / 更新下载安装链路仅在 `release.yml` 静态与脚本层，未实际发版。
- Linux / macOS / iOS 安装包仍需对应宿主或 CI runner 产出（本机 Windows 无法构建）。
- 既有平台适配缺口保持记录：桌面 WorkerW 壁纸、完整 SMTC 时间轴/封面/上下首、桌面悬浮字幕窗拖动、Linux GTK 应用菜单栏、移动端/Web 原生保存对话框、iOS 后台音频与深链/录音权限等。
- 本轮生成的临时日志 `package-*-r11.log`、`nsh/round11-test.log` 与 `D:\gpui-target-integration11` 构建缓存已/应清理（不属于仓库交付物）。
