# 工作流 3：android4-runtime（Android 目标编译与运行时加固）

## 工作目录
- worktree：`D:\gpui-worktrees\android4-runtime`
- 分支：`nsh/android4-runtime`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN4.md`、`docs/nsh-rewrite/android-first/REPORT.md`、`docs/NSH_MIGRATION.md` 第 8 节
- 可改范围：`nsh/android-host/**`、`nsh/ext/myt-core/**`、`nsh/src/platform/**`、`nsh/src/plugins/**`、`nsh/src/media/**`。不要改 TSX 页面/`App.tsx`/`store.ts`。

## 目标
第三轮 runtime 流新增了 Android QuickJS bindgen、原生媒体后端、ASR 桥、文件保存/选择、权限/生命周期桥，但只跑了 host 测试，未验证 Android 目标编译。本流做 **不打包 APK** 的 Android 目标验证和修复：
1. 交叉编译检查（允许且应运行）：
   - 用现有 Android 工具链对 `nsh/ext/myt-core` 做 `cargo check --target aarch64-linux-android`（以及如果快，`armv7-linux-androideabi`/`x86_64-linux-android` 至少一个主 ABI）；环境：Android SDK `D:\Android\Sdk`、NDK `D:\JDK\ndk\28.2.13676358`、JDK 21、Rust Android targets、`$env:RUSTC_WRAPPER=''`、按需 `LIBCLANG_PATH`/`CC_*`/`AR_*`。不要运行 `nsh package` 或构建 APK。
   - 修复 Android 目标编译问题（QuickJS bindgen/link、media、ASR、cfg 条件、Cargo 依赖）；保持 Windows/macOS/Linux 路径不回归。
2. 宿主 Kotlin 单测 + AAR：
   - 运行 `pwsh -File nsh/android-host/build.ps1 -Tests`；若改了 Kotlin 必须重建并提交 `prebuilt/nsh-android-host.aar` 与 `kotlin-stdlib.jar`。
   - 检查 Manifest/权限/Activity 注册完整，特别是第三轮新增 `HostSaveActivity`、`HostMedia*`、`HostAsr*`、麦克风权限、生命周期桥。
3. 定向运行时验证：
   - `cargo test --manifest-path nsh/ext/myt-core/Cargo.toml --offline`（或等价定向测试）；
   - 如可运行，检查 `src/plugins/quickjs.ts`、`src/media/android.ts`、`src/platform/android.ts` 的 Android 能力探测与降级文案是否和真实实现一致；
   - 不伪造测试结果；无法在当前机器验证的部分明确写入汇报。
4. 只做 runtime 范围修改；如果发现 UI 侧需要适配，写入汇报，不改页面。

## 约束与提交
- 不 push、不 merge、不调用子 agent、不运行 `nsh package`、不构建 APK/安装器、不跑完整 `nsh test` 或真机验收。
- 独立 commit 前缀 `[android4/runtime]`；最终汇报：commit、修改文件、Android 目标 check 结果、Kotlin 单测结果、仍未验证项。
