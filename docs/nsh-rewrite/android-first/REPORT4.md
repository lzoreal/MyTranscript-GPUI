# 第四轮 Android-first 集成报告（2026-01-01）

第四轮在 `3166bd3e` 基础上开了 4 条独立对话/分支并行执行，全部只改各自 worktree；合并到 `nsh/integration4` 后统一验收。**本轮未运行 `nsh package`，未构建 APK / Windows / Web 安装包。**

## 提交表

| 工作流 | 分支 | worktree | 提交 | 内容 |
|---|---|---|---|---|
| parity | `nsh/android4-parity` | `D:\gpui-worktrees\android4-parity` | `323c88ba` | 修复 Home/Search/Calendar/Show/Episode/Player/Transcript/Me 等 14 个文件的导航、续播、详情状态与空态缺口；Home 打开 Show/Episode 改走 library 唯一选择状态并接入已保存进度播放 |
| video | `nsh/android4-video` | `D:\gpui-worktrees\android4-video` | `3f564041` | 补齐 Android 视频单集播放/字幕/进度阶段与实时识别会话界面（9 个文件，+1549/-335）；本地/直播能力边界明确，不伪造画面 |
| runtime | `nsh/android4-runtime` | `D:\gpui-worktrees\android4-runtime` | `bb60d88d` | `myt-core` cfg 拆分消除非 Windows 编译警告；Manifest 增加 `RecognitionService` `<queries>`；媒体探测始终解析视频轨并按 90/270 旋转校正；重建 AAR |
| tests | `nsh/android4-tests` | `D:\gpui-worktrees\android4-tests` | `ec9eff27` | 新增 11 个测试文件、2308 行：路由穷尽、deeplink、Android 页面渲染/导航/播放器/内容、home adapters、library/transcript 状态、settings stats、visual 纯逻辑 |
| integration | `nsh/integration4` | `D:\gpui-worktrees\integration4` | `a0dccdb3` + 本报告提交 | 合并 4 流；修正 tests 流与 parity adapter 变更之间的类型不匹配（library selection 迁移、day helper 参数、空值断言） |

## 验收结果（合并后一次性执行）
- `nsh check`：通过（myt-core 检查/构建通过，无类型错误）。日志：`D:\gpui-target-android4-check.log`
- `nsh test`：**280 tests: 279 passed, 0 failed, 1 skipped (2m 10s)**。日志：`D:\gpui-target-android4-test.log`；跳过项为既有的 `media_asr::tests::live_transcribe_file`。
- runtime 流验证记录：`cargo check` 通过 `aarch64-linux-android` / `armv7-linux-androideabi` / `x86_64-linux-android` 三目标；`nsh/android-host/build.ps1 -Tests` 21 个 Kotlin JVM 单测通过；新 AAR 已提交（203883 bytes）。

## 已知待验收/边界
- 真机/模拟器逐页 UI 与功能对照仍未做（本轮按用户要求只做合并后 check/test，不打包 APK）。
- Android APK 实际交叉打包仍未经 `nsh package` 验证。
- 视频画面解码/渲染仍依赖 nsh 运行时或后续宿主桥能力；视频页目前提供真实的封面/抽帧预览、音频播放、字幕与空/错/降级反馈，不宣称已渲染视频画面。
- Android AI/AI 设置/Rules/About 仍复用共享桌面页面；`AndroidLivePage` 的系统识别能力受设备 Android 13+ / 可用识别服务限制。
- 仍存在的主题/插件/媒体真机兼容性边界见 `REPORT.md` 与 `docs/NSH_MIGRATION.md` 第 8 节。
