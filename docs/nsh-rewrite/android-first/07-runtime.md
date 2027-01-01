# 工作流 7：android-runtime（Android 运行时与原生能力）

## 工作目录
- worktree：`D:\gpui-worktrees\android3-runtime`
- 分支：`nsh/android3-runtime`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN3.md`、`docs/nsh-rewrite/android-parity.md`、`docs/NSH_MIGRATION.md` 第 8 节、`docs/nsh-rewrite/packaging.md`、`nsh/android-host/README.md`
- 可改范围：`nsh/android-host/**`、`nsh/src/platform/**`、`nsh/src/plugins/**`、`nsh/src/media/**`、`nsh/src/android/runtime/**`、`nsh/ext/myt-core/**`。不要改 TSX 页面/`App.tsx`/`store.ts` 之外的其他页面目录。

## 目标
补齐 Android 端真正影响功能对齐的运行时能力，优先让 Android 上不再因为 stub/缺后端而降级：
1. **Android QuickJS 真实执行**（P0）：当前 `ext/myt-core` 的 QuickJS 仅桌面真实、Android 编译为 stub。检查 `nsh/ext/myt-core/Cargo.toml`、`src/quickjs*.rs`、`nsh/src/plugins/quickjs.ts` 与 `nsh/android-host/`；优先在 Android 交叉编译中启用真实 QuickJS（rquickjs/quickjs-jit 或等价静态库），并验证 `available()`、脚本加载、`media.home`/`sources.getStream` 调用、权限/超时/重启恢复。若确实无法在当前环境交叉编译，则实现 Android 宿主侧真实 JS 引擎桥（不能用假实现），并说明方案与限制；不要只改 `available()` 返回 true 而实际不执行。
2. **Android 媒体/ASR 后端**（P1）：
   - 视频无 ffmpeg：用 Android 原生 `MediaMetadataRetriever`/`MediaCodec` 或宿主桥实现抽帧/探测，接入 `src/media/video.ts`/`AudioBackend`/`VideoBackend` 注入，减少 `ffmpeg_unavailable`。
   - 本地 ASR：参考旧 Android `feature/playback/AndroidAsrGateway.kt`、`LiveAsrEngine.kt`、`VoskModelPool.kt`、`TapLiveAsrEngine.kt` 与现有模型/资产；实现宿主 ASR 桥并注入 `setAsrBackend`，无模型时如实报 `engine_unavailable`；若有本地模型/语音识别器可用则返回真实分段结果。
   - 不改现有 Windows 媒体实现，不破坏无 Android 环境时的降级。
3. **Android 原生宿主补齐**（P0/P1）：对照旧 Android `AndroidManifest.xml`、`MainActivity`、Widget/通知/深链/文件选择/分享/返回手势/后台播放，核对当前 14 个 Kotlin 文件与 `src/platform/android.ts`，补齐影响功能的高优先级缺口（如文件保存/导入、通知权限/小组件、返回事件桥、前后台生命周期等）；凡是改 Kotlin 后需用 `pwsh -File nsh/android-host/build.ps1 -Tests` 重新导出 `prebuilt/nsh-android-host.aar` 与 `kotlin-stdlib.jar`，并跑 JVM 单测。
4. 新增/修改的 Rust 扩展需保证 `cargo test --manifest-path nsh/ext/myt-core/Cargo.toml --offline` 或等价定向测试通过；不要运行 `nsh package` / 构建 APK/安装器 / 完整 `nsh test`（合并后统一验收）。

## 参考文件
- 旧 Android：`android/app/src/main/java/com/myt/cover/plugin/**`、`feature/playback/AndroidAsrGateway.kt`、`LiveAsrEngine.kt`、`VoskModelPool.kt`、`TapLiveAsrEngine.kt`、`feature/playback/VideoController.kt`、`feature/settings/AndroidPluginGateway.kt`、`MainActivity.kt`、`AndroidManifest.xml`、`android/app/src/main/assets/**`（如有模型/JS）
- 新 nsh：`nsh/src/plugins/README.md`、`nsh/src/media/README.md`、`nsh/src/plugins/quickjs.ts`、`nsh/src/platform/android.ts`、`nsh/android-host/README.md`、`nsh/android-host/host/*.kt`、`nsh/ext/myt-core/**`
- 工具链：Android SDK `D:\Android\Sdk`、NDK `D:\JDK\ndk\28.2.13676358`、JDK 21、Rust Android targets 已装；构建前设 `$env:RUSTC_WRAPPER=''`，必要时 `LIBCLANG_PATH`。环境细节见 `docs/NSH_MIGRATION.md` 第 8/打包节。

## 完成标准与提交
- 每个可交付能力独立 commit，前缀 `[android/runtime]`；不 push、不 merge。
- 不运行 `nsh package`、不构建 APK/Windows/Web 安装器、不修改页面占位。
- 最终汇报：commit、修改文件、各能力实现/降级边界、执行的定向测试与宿主 JVM 单测结果、未完成项与原因。
