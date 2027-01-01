# 全端打包与签名指南（nsh）

本文记录 MyTranscript nsh 版在 Windows、Android、Web、Linux、macOS、iOS 上的打包前置依赖、环境变量、签名/公证、产物清单与校验方式，以及各平台适配层的 nsh 0.12 API 缺口。对应脚本 `scripts/nsh-package.ps1`，CI 见 `.github/workflows/nsh-check.yml`、`.github/workflows/nsh-package.yml` 与发布流水线 `.github/workflows/release.yml`（Windows 发布包与 `latest.json`，见第 9 节）。

## 0. 结论速览

| Target | `nsh package` 参数 | Windows 本机 / CI 实测 | CI runner | 无签名 secrets 时的行为 |
| --- | --- | --- | --- | --- |
| Windows | `--target windows` | 本机已产出目录+zip+`.iss`+Inno 安装器；CI `nsh-package` 已成功（artifact `MyTranscript-windows` 70,164,166 B），`release` v0.1.3 已发布安装器与更新 zip | `windows-latest` | 未签名；安装器照常编译，脚本记录 skip |
| Android | `--target android --abi arm64-v8a,armeabi-v7a,x86_64` | 第十一轮本机三 ABI 产出（26m）；CI `nsh-package` 已成功（artifact `MyTranscript-android` 180,517,237 B，zip 内含多 ABI APK） | `ubuntu-latest` | nsh 默认 debug key 签名（**不是发布包**），脚本记录 skip |
| Web | `--target web --icon assets/icon.svg` | 本机用 NDK clang 产出并完成真实浏览器烟测；CI `nsh-package` 已成功（artifact `MyTranscript-web` 11,852,572 B；`package-info.json.totalBytes=17,279,816`） | `ubuntu-latest` | 无需签名 |
| Linux | `--target linux`（可加 `--format deb/rpm/appimage/flatpak`） | 本机未构建（需 Linux 宿主 GTK 4.14+）；CI `nsh-package` 已成功（artifact `MyTranscript-linux` 51,374,679 B） | `ubuntu-latest`（24.04，GTK 4.14） | 无需签名 |
| macOS | `--target macos --arch universal` | 本机未构建（需 macOS + Xcode）；CI `nsh-package` 已成功（artifact `MyTranscript-macos` 90,541,153 B） | `macos-latest` | `--sign -` ad-hoc 签名（未公证、不可分发）；脚本记录 skip |
| iOS 真机 | `--target ios [--sign ... --profile ...]` | 本机未构建；CI 已成功（unsigned `.app`，artifact `MyTranscript-ios` 13,747,039 B；透明图标校验通过） | `macos-latest` | 产出 **unsigned `.app`**（不可安装到真机）；脚本记录 skip |
| iOS 模拟器 | `--target ios-simulator` | 本机未构建；CI 已成功（模拟器 `.app`，artifact `MyTranscript-ios-simulator` 13,796,170 B，ad-hoc 签名） | `macos-latest` | 模拟器 ad-hoc 签名，无需 secrets |

> 本机为 Windows，本地实际构建了 Windows 与 Web 包；Linux / macOS / iOS 产物由 `nsh-package.yml` 对应 runner 产出，本机不再重复构建。发布流水线 `release.yml` 的 `windows-release` job 也在 `windows-latest` 上构建 Windows 包并生成桌面更新清单 `latest.json`（见第 9 节）；v0.1.3 已成功发布（run `53158860348`）：Windows 安装器/更新 zip + `latest.json` + `notes.md` + `SHA256SUMS.txt` 与 Android 旧 Kotlin 签名 APK。`nsh-package` 全端 artifact 对应代码 `22e6db2`（run `53155718225`）。

工具版本：nsh CLI **0.12.0**（`nsh --version` 实测 `nsh 0.12.0 (7b4d3a7)`）；Rust 工具链 **1.100.1**（`rust-toolchain.toml`）；仓库内 `nsh.json` 版本 0.1.1 (build 2)；`.github/workflows/release.yml` 在 CI 检出目录内按 tag/手动输入注入发布版本与 `build`（不提交回仓库）。

安装 nsh CLI（CI 使用同样方式并固定 `NSH_VERSION=v0.12.0`）：

```bash
# macOS / Linux
NSH_VERSION=v0.12.0 curl -fsSL https://nsh.dev/install.sh | sh   # 装到 ~/.nsh，链接 ~/.local/bin/nsh
```

```powershell
# Windows
$env:NSH_VERSION = 'v0.12.0'; irm https://nsh.dev/install.ps1 | iex   # 装到 %LOCALAPPDATA%\nsh\bin
```

## 1. 统一入口脚本

```powershell
# 在仓库根目录执行（pwsh 7+，Windows/Linux/macOS 通用；CI 各 runner 预装 pwsh）
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target windows              # 本机 Windows 实测
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target android -OutRoot nsh/dist
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target web
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target linux
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target macos
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target ios,ios-simulator
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target windows,android,web,linux,macos,ios -DryRun  # 只打印命令
```

脚本行为：

- 读取 `nsh/nsh.json` 的 name/id/version；每个 target 写到 `<OutRoot>/<target>/`（默认 `nsh/dist/<target>/`，`dist/` 已被 `nsh/.gitignore` 忽略）。
- 目标与宿主绑定：`windows` 仅 Windows；`linux` 仅 Linux；`macos`/`ios`/`ios-simulator` 仅 macOS；其余宿主直接报错并提示使用 CI runner，不会伪造产物。
- 包内签名只在对应 secrets 存在且未传 `-SkipSign` 时执行；缺少时写 `[skip]` 日志、`package-info.json.skipped` 与 GitHub Step Summary。
- 每个 target 产出：
  - `SHA256SUMS.txt`：`<sha256>  <相对路径>`，覆盖该 target 目录下除自身与 `package-info.json` 外的全部文件。
  - `package-info.json`：`name/id/version/target/builtOn/signing/skipped/notes/checks/artifacts[]/totalBytes`。CI 消费方与发布核对以它为准（例如 `signing` 为 `debug-key`、`adhoc`、`unsigned` 时不得当作正式签名发布）。
- 参数：`-SkipSign`（即使有 secrets 也不签）、`-SkipInstaller`（Windows 只保留便携目录+zip）、`-MacArch arm64|x86_64|universal`（默认 universal）、`-LinuxFormat deb|rpm|appimage|flatpak`、`-DryRun`。

## 2. Windows（Inno Setup 安装器）

**前置**：Windows 10 1809+ 宿主；Rust 工具链 1.100.1（MSVC）；`LIBCLANG_PATH` 指向含 `libclang.dll` 的目录（`myt-core`/QuickJS 绑定需要）；nsh 0.12.0。安装器由 nsh 0.12.0 自动生成 `.iss` 并编译（本机实测 10.9s 产出 `MyTranscript-setup.exe`）；若某环境下 nsh 没有自动编译，脚本会查找 `ISCC.exe`（Inno Setup 6，默认 `C:\Program Files (x86)\Inno Setup 6\ISCC.exe`）执行 `/O<out> <iss>`，找不到则明确 skip 安装器并保留便携版 + `.iss`。CI 的 `windows` job 在缺失时用 `choco install innosetup llvm` 补齐。

**环境变量（签名，可选）**：

| 名称 | 说明 |
| --- | --- |
| `WINDOWS_SIGN_CERT_BASE64` 或 `WINDOWS_SIGN_CERT_PFX` | Authenticode 代码签名证书（base64 或本机路径） |
| `WINDOWS_SIGN_CERT_PASSWORD` | 证书密码 |
| `WINDOWS_SIGN_TIMESTAMP_URL` | 时间戳服务，默认 `http://timestamp.digicert.com` |
| `WINDOWS_PACKAGE_FORMAT=msix` | 改打 MSIX（`--format msix`，签名走 `--sign <pfx>` + `NSH_WINDOWS_CERT_PASSWORD`） |

**命令**：

```powershell
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
$env:LIBCLANG_PATH = '<含 libclang.dll 的目录>'
$env:CARGO_TARGET_DIR = 'D:\gpui-target-platforms'
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target windows
```

**产物（2027-01-01 第十一轮集成本机重实测，`f47449fe` + 全量 493 通过）**：

| 路径（`nsh/dist/windows/`） | 大小 | 说明 |
| --- | --- | --- |
| `MyTranscript-setup.exe` | 13.74 MB | Inno Setup 6 安装器（未签名，`signing=unsigned`） |
| `MyTranscript.zip` / `MyTranscript-0.1.1-windows-x86_64.zip` | 17.44 MB | 免安装便携包与同内容更新归档（zip 内含 `MyTranscript/MyTranscript.exe`、`MyTranscript/nsh/bundle.nshc` 等） |
| `MyTranscript/MyTranscript.exe` | 39.56 MB | Windows release runner |
| `MyTranscript-windows.map` | 5.19 MB | 符号映射 |
| `MyTranscript.iss` | <0.01 MB | 生成的 Inno 脚本 |
| `SHA256SUMS.txt`、`package-info.json` | — | 校验与元数据 |

> 本轮（第十一轮）实际执行了 `scripts/nsh-package.ps1 -Target windows`（release runner 11m05s，产物含 `updater.github` 的更新归档 `MyTranscript-0.1.1-windows-x86_64.zip` 17.44 MB 与 `.nsh-updater.json`）以及 `-Target android`（arm64-v8a 8m24s / armeabi-v7a 7m49s / x86_64，共约 26m；三 ABI APK 均 42.99 MB，debug-key）和 `-Target web`（wasm 运行时 5m45s；15.32 MB、133 文件；本机无独立 clang，使用 NDK 的 `D:\JDK\ndk\28.2.13676358\toolchains\llvm\prebuilt\windows-x86_64\bin\clang.exe` 等设为 wasm 工具链）。`latest.json` 的生成与真实 GitHub Release/真机安装仍由 `release.yml` 首次发版验收。

**校验**：脚本自动验证 zip 内含 exe 与 `bundle.nshc`、`SHA256SUMS.txt` 可 `Get-FileHash` 复核；有签名时用 `signtool verify /pa` 验证 exe 与安装器（也可 `Get-AuthenticodeSignature`）。日志/Step Summary 会明确记录 `signing=unsigned` 或 `signing=authenticode`。

## 3. Android

**前置**：JDK 21；Android SDK（platform `android-36`、build-tools 36.0.0）；NDK **28.2.13676358**；Rust 目标 `aarch64-linux-android`、`armv7-linux-androideabi`、`x86_64-linux-android`；`clang` + `libclang-dev`（`LIBCLANG_PATH`）；`unzip`。CI 使用 `ubuntu-latest` 交叉编译，避免 Windows 中文用户名导致 NDK `ld.lld` 无法打开非 ASCII sysroot 路径（本地 Windows 打包见 `docs/NSH_MIGRATION.md` 第 7 节踩坑记录）。

**环境变量**：

| 名称 | 说明 |
| --- | --- |
| `ANDROID_HOME` / `ANDROID_SDK_ROOT` | SDK 根 |
| `ANDROID_NDK_HOME` / `ANDROID_NDK_ROOT` | NDK 目录（nsh 默认找 `ANDROID_HOME/ndk`，自定义位置需显式设置） |
| `LIBCLANG_PATH` | libclang 所在目录 |
| `ANDROID_ABIS` | 默认 `arm64-v8a,armeabi-v7a,x86_64` |
| `ANDROID_KEYSTORE_BASE64` 或 `ANDROID_KEYSTORE_PATH` | 发布 keystore（JKS） |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码（脚本经 `NSH_KEYSTORE_PASSWORD` 传入，不进 argv） |
| `ANDROID_KEY_ALIAS` | key alias |
| `ANDROID_KEY_PASSWORD` | 仅当与 store 密码一致时可用（nsh 只有一个密码参数，不同则脚本记录 skip） |

**命令**：

```bash
nsh package --target android --abi arm64-v8a,armeabi-v7a,x86_64 \
  --keystore release.jks --key-alias myt --keystore-password "$ANDROID_KEYSTORE_PASSWORD" \
  --icon assets/icon.svg --out dist/android
```

**签名与产物**：有 keystore secrets → `signing=release-keystore`，nsh 输出签名 APK；无 secrets 或 `-SkipSign` → nsh 默认 debug key，`signing=debug-key` 并在日志/Step Summary 明确跳过发布签名，不得当发布包上传商店。产物：`MyTranscript.apk`、`MyTranscript-android.map`、`SHA256SUMS.txt`、`package-info.json`。脚本校验 APK 为有效 zip 且含 `AndroidManifest.xml` 与 `*.dex`。可按需 `--format aab` 出 App Bundle（脚本当前默认 APK，未在 CI 启用 AAB）。

## 4. Web（wasm32 静态站点）

**前置**：Rust 目标 `wasm32-unknown-unknown`；`clang`（编译 QuickJS 等 C 代码）、`ar`/`llvm-ar`、`wasm-ld`（`lld` 包），`LIBCLANG_PATH`。

**环境变量**：`CC_wasm32_unknown_unknown=clang`、`CXX_wasm32_unknown_unknown=clang++`、`AR_wasm32_unknown_unknown=ar`（脚本在 PATH 有 clang 时自动填充默认值）；可选 `WEB_ASSET_URL=https://cdn.example.com/app/`（`--asset-url`）。

**命令**：

```powershell
nsh package --target web --icon assets/icon.svg --out dist\web
```

**产物**：`nsh/dist/web/MyTranscript/index.html` 与带内容哈希的 `*.js/*.wasm/*.css`（含 `.br`/`.gz`）、`MyTranscript-web.zip`、`SHA256SUMS.txt`、`package-info.json`。校验：`index.html` 存在且含 `<script>`，zip 内含 `*/index.html`。部署时 CSP 需允许 `script-src 'self' 'wasm-unsafe-eval'`、`img-src 'self' blob: data:`。本机使用 NDK clang 工具链可构建并已用 Chromium 完成首页/插件页烟测；CI `web` job 已成功产出最终 artifact（11,852,572 B）。

## 5. Linux（GTK 4）

**前置**：Linux 宿主（GTK 4.14+，Ubuntu 24.04 runner 满足）；`build-essential pkg-config clang libclang-dev lld libgtk-4-dev libadwaita-1-dev libpango1.0-dev libcairo2-dev libgdk-pixbuf-2.0-dev libglib2.0-dev libsoup-3.0-dev libwebkitgtk-6.0-dev libasound2-dev libssl-dev`；Rust 1.100.1；nsh 0.12.0。

**命令**：

```bash
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target linux
# 或直接：nsh package --target linux --icon assets/icon.svg --out dist/linux
# 额外格式（可选）：-LinuxFormat deb / nsh package ... --format deb|rpm|appimage|flatpak
```

**产物**：`dist/linux/MyTranscript/`（runner、bundle、`*.desktop`、AppStream metainfo）与 `MyTranscript-linux-x86_64.tar.gz`（名字由 nsh 决定，脚本按 `*.tar.gz` 探测）、`SHA256SUMS.txt`、`package-info.json`。校验：脚本确认 tarball 与 `.desktop` 存在，CI 额外打印 `pkg-config --modversion gtk4`。**本机 Windows 无 GTK 宿主，本机未产出 Linux 包；CI `nsh-package` 已在 Ubuntu runner 成功产出（artifact `MyTranscript-linux` 51,374,679 B）。**

## 6. macOS

**前置**：macOS 14+（CI 使用 `macos-latest`，需显式安装 Apple Rust 目标）；Xcode Command Line Tools；Rust 1.100.1；nsh 0.12.0。

**命令与归档**：

```bash
# 无 Developer ID：ad-hoc 签名（--sign -），不可公证/不可分发
nsh package --target macos --arch universal --sign - --icon assets/icon.svg --out dist/macos
# 有 Developer ID：
nsh package --target macos --arch universal --sign "Developer ID Application: <Team> (TEAMID)" \
  [--profile MyTranscript.provisionprofile] --icon assets/icon.svg --out dist/macos
```

**签名 Secrets（全部可选）**：

| 名称 | 说明 |
| --- | --- |
| `APPLE_CERT_P12_BASE64` / `APPLE_CERT_PASSWORD` | Developer ID Application 证书 `.p12` 与密码；CI 导入临时 keychain 并 `set-key-partition-list` |
| `APPLE_SIGN_IDENTITY` | 例如 `Developer ID Application: Your Name (TEAMID)`；未设置 → `signing=adhoc`（`--sign -`）并跳过公证 |
| `APPLE_MACOS_PROFILE_BASE64`（或本机 `APPLE_MACOS_PROFILE_PATH`） | 可选 `.provisionprofile`（Mac App Store / 受限 entitlement 时） |
| `APPLE_ID`、`APPLE_APP_SPECIFIC_PASSWORD`、`APPLE_TEAM_ID` | 公证凭据；三者齐全且已 Developer ID 签名时，脚本用 `ditto` 打包 → `xcrun notarytool submit --wait` → `xcrun stapler staple`；缺任一则记录 skip，`signing=developer-id` 但不声称已公证 |

**产物**：`MyTranscript.app`（`dist/macos/` 下搜索 `*.app`）与签名时的更新归档（nsh 生成）、`SHA256SUMS.txt`、`package-info.json`。**校验**：`codesign -dv --verbose=4 MyTranscript.app`、`codesign --verify --deep --strict`、`spctl --assess --type execute`（仅 Developer ID 签名）、`xcrun stapler validate`（公证后）。**本机 Windows 未产出；CI `nsh-package` 已成功产出（artifact `MyTranscript-macos` 90,541,153 B，ad-hoc 未公证）。**

## 7. iOS（真机 / 模拟器）

**前置**：macOS + Xcode（CI 使用 `macos-latest`，需显式安装 `aarch64-apple-ios`、`aarch64-apple-ios-sim`、`x86_64-apple-ios` Rust 目标）；`nsh package --target ios` 需要签名证书与 Provisioning Profile（`.mobileprovision`，bundle id `com.myt.cover.nsh` 匹配，Team ID 与证书一致）；模拟器目标无需任何证书。iOS 设备包图标必须不透明，`scripts/nsh-package.ps1` 默认使用 `nsh/assets/icon-ios.svg`。

**签名 Secrets（可选）**：

| 名称 | 说明 |
| --- | --- |
| `APPLE_CERT_P12_BASE64` / `APPLE_CERT_PASSWORD` | Apple Development 或 Distribution 证书；CI 导入临时 keychain |
| `APPLE_SIGN_IDENTITY` | 例如 `Apple Development: you@example.com (TEAMID)` |
| `APPLE_PROVISIONING_PROFILE_BASE64`（或本机 `APPLE_PROVISIONING_PROFILE_PATH`） | 与该 bundle id / 证书匹配的 `.mobileprovision`；脚本写入临时文件并传 `--profile` |
| `APPLE_TEAM_ID` | 供文档/公证校验引用（iOS 真机签名本身由证书/profile 决定） |

**行为**：
- 模拟器：`nsh package --target ios-simulator` → 模拟器 `.app`（ad-hoc 签名），`signing=simulator-adhoc`；可用 `--run --device "<simulator>"` 启动。
- 真机且 secrets 齐全：`nsh package --target ios --sign "$APPLE_SIGN_IDENTITY" --profile <profile>` → 签名 `.ipa`（脚本校验 zip 内 `Payload/*.app/Info.plist`），`signing=device-signed`。
- 真机但 secrets 缺失 / `-SkipSign`：仍执行 `nsh package --target ios`，产出 **unsigned `.app`**，`signing=unsigned`，写入明确 skip（不可安装到设备），**不会生成或伪造成 `.ipa`**。

**后台播放 / 权限配置**：`nsh/nsh.json` 已声明 `"ios": { "infoPlist": { "UIBackgroundModes": ["audio"] } }` 与 `"schemes": ["myt"]`（`nsh check` 通过）。真机上的 AVAudioSession 播放类别/后台保活、URL scheme 投递与通知权限需要 macOS 签名包在真机验收，本机未验证（见第 9 节）。

## 8. 平台适配层与 API 缺口清单

适配层：`nsh/src/platform/adaptation.ts`（单测 `adaptation.test.ts`）。所有 OS 判定、能力矩阵（`capabilitiesFor(os)`）、字体栈（`fontStacksFor(os)`）、通知权限计划（`notificationPlanFor` / `requestNotificationPermissionFor`）集中在此，页面不再散落 `platform.os` 判断。

| 能力 | Windows | macOS | Linux | iOS | Android | Web | nsh 0.12 / 原生缺口 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 应用菜单 | 原生窗口菜单栏 | 系统菜单栏 + Dock 菜单 | **不显示**（快捷键仍生效） | iPadOS 主菜单/快捷键 | 无（自绘底栏） | 无（页面内） | Linux GTK 应用菜单栏 nsh 0.12 未渲染；应用已有自绘侧栏/底栏导航 |
| 托盘 | 原生 | 菜单栏图标 | StatusNotifierItem（GNOME 需 AppIndicator 扩展） | — | — | — | GNOME 无扩展时无托盘；无应用级补偿 API |
| 全局快捷键 | 原生 | 原生 | xdg-desktop-portal（需桌面确认/Hyprland 绑定） | — | — | — | 非桌面平台 `register()` 返回 false，`desktop.ts` 已按状态展示 |
| 字体 | `Segoe UI` / `Microsoft YaHei` | `PingFang SC` / `Helvetica Neue` | `Noto Sans SC` / `Noto Sans CJK SC` / `DejaVu Sans` | `PingFang SC` | `Roboto` / `Noto Sans CJK SC` | `system-ui` 栈 | 主题运行时已按 OS 选栈（`runtime.ts:resolveTypography`）；用户机缺 CJK 字体时回退 `sans-serif`，安装包不内嵌 Noto CJK |
| 文件对话框（保存/打开） | `nsh/desktop FileDialog` | 同左 | 同左（GTK） | **不可用** | **不可用** | **不可用** | `FileDialog` 仅桌面；iOS/Android 读文件走 `Picker.pickFiles`（原生宿主 `HostPickerActivity`），导出/保存走剪贴板或分享回退；缺移动端保存对话框 API（nsh 需补） |
| 系统媒体控件 | MediaSession → SMTC | Now Playing | MPRIS | 锁屏/控制中心 | Kotlin 宿主 MediaSession（通知栏/小组件/耳机键） | `navigator.mediaSession` | 各平台 nsh MediaSession 已接（`store.ts` 在 Android 宿主激活时让出所有权） |
| 后台播放桥接 | 进程保活；托盘隐藏 | 进程保活；菜单栏托盘 | 进程保活；托盘依赖桌面环境 | **需配置**：`UIBackgroundModes=audio` 已声明；AVAudioSession/后台运行未真机验证 | Kotlin `PlaybackService` 前台服务（`mediaPlayback`） | 浏览器后台标签策略（关闭即停） | iOS 需在 macOS runner 构建签名包后真机验证；无更多 nsh API 缺口记录 |
| 移动权限 | — | — | — | 通知权限经 `Notifications.requestPermission`（首次播放）；`NSMicrophoneUsageDescription` 已声明 | `POST_NOTIFICATIONS` 经原生宿主（`android.ts`）；无宿主回退 nsh Notifications | 通知权限需用户手势（首次播放触发） | iOS 录音/ASR 真机权限弹窗未验；通知权限仍依赖首次播放触发 |
| 深链接 | `nsh.json schemes:["myt"]` → `UrlScheme.on("open")` → `App.tsx useAppLinkBridge` | 同左 | 同左 | 同左 | 原生 `DeepLinkActivity`（`myt://` intent-filter）+ `UrlScheme` | 仅页面 URL/查询参数 | 桌面/ iOS 的 `myt://` 注册与投递需在对应平台实机验证；Web 无自定义 scheme |
| 安全区 | 0 | 0 | 0 | `env(safe-area-inset-*)` | `env(safe-area-inset-*)` + 宿主 insets | CSS env | 已应用根容器 |

已落地的改动：

- `nsh/src/platform/adaptation.ts` + 单测：能力矩阵、OS 字体栈、通知权限计划。
- `nsh/src/theme/runtime.ts`：主题排版回退字体栈按当前 OS 选择。
- `nsh/App.tsx`：`useAppLinkBridge()` 在所有平台（不再只在 Android 宿主激活时）订阅 `myt://` 深链；首次播放时按平台请求通知权限（Android 宿主 / nsh Notifications iOS/Web，桌面跳过）。
- `nsh/nsh.json`：`schemes: ["myt"]`、`ios.infoPlist.UIBackgroundModes: ["audio"]`（`nsh check` 通过，Windows 打包已验证读取；iOS 产物需 macOS runner 生成后真机验收）。

仍属 API 缺口或未验证项：

1. **Linux 应用内菜单栏**：nsh 0.12 GTK 后端不显示 `Menu.setApplicationMenu` 的菜单栏（仅快捷键），无 API 可画原生菜单栏；应用以自绘侧栏/底栏导航，未新增自绘菜单。
2. **移动端/Web 保存对话框**：`FileDialog` 仅桌面，nsh 无移动端保存对话框；导出走剪贴板/分享回退（`ai/files.ts`、`store.ts` 已 catch 并回退）。
3. **iOS 后台播放与 AVAudioSession**：已声明 `UIBackgroundModes=audio`，但真机后台保活、锁屏播放控制需 macOS runner 签名包验收；本机无法验证。
4. **iOS/Android 深链**：iOS `CFBundleURLTypes` 由 nsh `schemes` 生成，需 macOS runner 产物用 `plutil`/真机确认；Android 由宿主 manifest 保证（上一轮已交付）。
5. **Linux/macOS 通知**：macOS 未签名 bundle 的 nsh Notifications 返回 unavailable；Linux 依赖桌面通知服务。
6. **iOS 权限**：通知权限 + `NSMicrophoneUsageDescription`（`nsh.json`）已声明；录音/ASR 权限弹窗与后台保活需真机依赖 Apple 签名包验证（当前 CI 产出 unsigned 设备 `.app` 与模拟器 `.app`）。

## 9. CI 工作流

- `.github/workflows/nsh-check.yml`（push 分支 / PR / 手动）：`ubuntu-latest`，Rust 1.100.1 + GTK4/clang 依赖 + nsh 0.12.0 → `nsh check` → `nsh test`。
- `.github/workflows/nsh-package.yml`（tag `nsh-v*` / 手动）：`windows`、`android`、`web`、`linux`、`macos`、`ios` 六个 job，全部调用 `scripts/nsh-package.ps1`，每个 job 用 `actions/upload-artifact@v4` 上传 `nsh/dist/<target>/**`（`if-no-files-found: error`）。签名 secrets 在各 job 的 `env` 中可选注入；缺失时脚本在日志与 `$GITHUB_STEP_SUMMARY` 明确列出跳过的签名步骤与降级产物（debug-key / ad-hoc / unsigned），不会失败或伪造签名。
- `.github/workflows/release.yml`（tag `v*` / 手动输入版本号）：`prepare` 解析 `x.y.z` 并计算 `build/versionCode = major*10000 + minor*100 + patch`；`android-release` 保留现有 Android 单测与签名 APK 逻辑；`windows-release`（`windows-latest`，Rust 1.100.1 + LLVM/libclang + Inno Setup 6 + nsh 0.12.0）在检出目录内把同一版本写入 `nsh/nsh.json`，执行 `scripts/nsh-package.ps1 -Target windows`，要求产出 `MyTranscript-<version>-windows-x86_64.zip` 与 `*-setup.exe`，再用 `nsh update-manifest` 生成 `latest.json` 与 `notes*.md`（配置 `NSH_UPDATE_SIGN_KEY_BASE64` 且 `nsh.json` 有 `updater.publicKey` 时用 `--key` 加签生成 `latest.json.sig`；缺 key 或公私钥配置不一致时明确记录 skip 或直接失败，不伪造）。`publish-release` 汇总 Android APK、Windows 归档、安装器 `MyTranscript-<version>-windows-x86_64-setup.exe`、`latest.json`、可选 `.sig` 与 `notes*.md`，重新生成覆盖全部资产的 `SHA256SUMS.txt` 并上传到同一个 GitHub Release。该 workflow 本轮只做 YAML/脚本级静态校验，**未实际运行 Windows 打包或发布**。

## 10. 本机验证记录（2027-01-01，Windows）

```powershell
$env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
$env:CARGO_TARGET_DIR = 'D:\gpui-target-platforms'
cd D:\gpui-worktrees\platforms\nsh
nsh check          # ✓ Checked myt-core, ✓ No type errors in .
nsh test           # 见交付汇报（全量）
```

```powershell
cd D:\gpui-worktrees\platforms
pwsh -NoProfile -File scripts/nsh-package.ps1 -Target windows
# ✓ Built App.tsx (490.4 KB js, 600.8 KB bytecode)
# ✓ Built the release runner for Windows (4m 51s)
# ✓ Packaged dist\windows\MyTranscript and MyTranscript.zip
# ✓ Built the installer dist\windows\MyTranscript-setup.exe
# [skip] Windows signing: ... not set
# [ok] windows -> ...\nsh\dist\windows (11 files, 59.82 MB, signing=unsigned)
```

本轮实际执行情况：本机 Windows 构建并烟测 Web、本机先前已构建 Windows/Android；Linux/macOS/iOS 由 CI `nsh-package` 对应 job 实际构建（run `53155718225`）；本机无 Android 设备/模拟器，Android 运行时验收仍需设备就绪后执行 `scripts/verify-android-emulator.ps1`。签名/公证在缺少 Apple/Windows secrets 时仍按第 0 节明确 skip，不得把 unsigned/adhoc/debug-key 产物当作正式商店签名包。
