# 应用自动更新与 GitHub Release 发布

Android 端「设置 → 关于 → 更新」会读取 GitHub Release 的 latest 版本，按设备 ABI 下载对应 APK，
校验包名 / 签名证书 / 更高 versionCode 后拉起系统安装器；首次安装未知应用需在系统设置里允许一次。

## 发版方式

两种方式都会运行 `.github/workflows/release.yml`，在同一次 GitHub Release 里发布 Android APK 与 Windows 桌面（nsh）安装包/更新清单：

1. **手动触发（推荐，不需要改代码）**：GitHub 仓库 Actions → `release` → Run workflow，输入版本号（如 `0.1.2`）。
2. **推送 tag**：`git tag v0.1.2 && git push origin v0.1.2`。

workflow 会：

1. 由 `prepare` job 从 tag / 输入解析 `x.y.z`，按 `major*10000 + minor*100 + patch` 计算 `versionCode`（同时作为桌面 nsh 的 `build`）；Android 通过 `MYT_VERSION_NAME` / `MYT_VERSION_CODE` 注入 Gradle 构建，Windows 在 runner 的检出目录内把同一版本号写入 `nsh/nsh.json`（不提交回仓库）。
2. `android-release`（`ubuntu-latest`）：跑 `:app:testDebugUnitTest`，再用稳定发布 keystore 构建 `arm64-v8a`、`x86_64` 两个 release APK。
3. `windows-release`（`windows-latest`）：安装固定版本 nsh 0.12.0、Rust 1.100.1、LLVM/libclang 与 Inno Setup 6，执行 `scripts/nsh-package.ps1 -Target windows` 生成便携/更新归档 `MyTranscript-<version>-windows-x86_64.zip` 与安装器 `MyTranscript-setup.exe`；然后生成 `CHANGES.md` 并调用 `nsh update-manifest` 产出 `latest.json`（配置清单签名 key 时加签产出 `latest.json.sig`，同时产出 `notes*.md`）。
4. `publish-release`（`ubuntu-latest`）：汇总 Android APK、Windows 归档、安装器（发布时重命名为 `MyTranscript-<version>-windows-x86_64-setup.exe`）、`latest.json`、可选 `latest.json.sig` 与 `notes*.md`，重新生成覆盖全部资产的 `SHA256SUMS.txt`，一次创建/更新 GitHub Release（latest）。

App 端选择资产名固定为 `MyTranscript-<version>-arm64-v8a.apk` / `MyTranscript-<version>-x86_64.apk`，
不要改名。桌面 nsh updater 固定读取 `releases/latest/download/latest.json`，其中引用的 Windows 归档名保持
`MyTranscript-<version>-windows-x86_64.zip`，也不要改名。

## 固定签名（必须）

自动更新要求新旧 APK 签名一致：CI 每次运行都是全新 runner，默认 debug keystore 每次不同，会导致
「安装包签名不一致」而无法覆盖安装。仓库需要配置 4 个 GitHub Actions Secrets：

| Secret | 说明 |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | 发布 keystore 文件的 Base64（单行） |
| `ANDROID_KEYSTORE_PASSWORD` | keystore 密码 |
| `ANDROID_KEY_ALIAS` | key alias |
| `ANDROID_KEY_PASSWORD` | key 密码 |

本地要产出与 CI 同签名、可直接覆盖安装的 release 包时，在 `android/keystore.properties` 写入同一份密钥：

```properties
storeFile=keystore/release.jks
storePassword=...
keyAlias=...
keyPassword=...
```

`keystore.properties` 与 `keystore/` 已加入 `.gitignore`；未配置时本地回退 debug 签名。

## App 端行为

- 启动后约 1.2s 静默检查（24h 节流）；回到前台若距上次检查超过 24h 再补查一次；也可在关于页手动检查。
- 发现新版本后一键下载（`filesDir/updates/MyTranscript-<版本>-<abi>.apk`，未完成时保留 `.part` 断点续传），进度显示在关于页，可取消。
- 下载完成校验：包名 `com.myt.cover`、versionCode 大于当前安装版本、签名证书与当前安装包一致。
- 校验通过后可「安装更新」；未授权「安装未知应用」时跳转系统授权页，返回 App 后自动继续拉起安装器。
- 重启 App 会恢复已下载待安装的更新；安装成功覆盖后版本号变化，旧待安装记录自动清理。
- 关闭「自动检查更新」后不自动请求，仍可手动检查。

## 代码位置

- `android/app/src/main/java/com/myt/cover/feature/update/AppUpdateRules.kt`：版本解析、Release JSON 解析、ABI 资产选择、下载地址校验（纯 JVM 单测覆盖）。
- `android/app/src/main/java/com/myt/cover/feature/update/AppUpdateController.kt`：检查 / 下载 / 取消 / 安装 / 恢复待安装状态机。
- `android/app/src/main/java/com/myt/cover/data/AndroidAppUpdateGateway.kt`：GitHub API、断点续传下载、APK 签名/版本校验、FileProvider 安装器拉起。
- `android/app/src/main/java/com/myt/cover/theme/expressive/ExpressiveSettings.kt`：表现力主题「关于」页更新卡片；`ui/SettingsScreen.kt` 经典关于面板同步接入。

## 桌面端（nsh）自动更新

桌面端（Windows 安装版或用户可写目录中的便携版）在 `nsh/nsh.json` 配置了 nsh updater 源：

```json
"updater": { "github": "lzoreal/MyTranscript-GPUI" }
```

- 入口：「设置 → 关于 → 软件更新」提供检查更新、下载更新（进度条）、重启并安装、退出时安装，并显示失败原因与重试；「帮助 → 检查更新…」（`mod+shift+u`）与托盘「检查更新…」调用 `nsh/updater` 的 `promptForUpdate` 原生流程。
- 状态全部来自 `nsh/updater`（`checkForUpdate` / `downloadUpdate` / `installAndRestart` / `installOnQuit` / `promptForUpdate` / `shellInfo`），没有本地伪造的「成功」。代码位置：`nsh/src/desktopUpdate.ts`（编排与状态信号）、`nsh/src/desktopUpdateState.ts`（纯状态文案、字节/百分比格式化、错误分类，单测覆盖）。
- 降级：未打包（`nsh run`、headless、Web、Android）或 `shellInfo().version == null` 时，「关于」页与菜单都明确提示「当前构建未启用应用内更新（未配置更新源或开发环境）」，不发起更新请求；`canInstall=false` 时只提供「打开发布页」。
- 桌面 `installAndRestart` 成功时直接重启进程，Promise 只在失败时 settle；若它意外 resolve，界面按「安装未完成：应用没有重启」处理，不显示成功。失败时保留已下载状态，可重试「重启并安装」或改用「退出时安装」。
- 暂未提供下载取消：`nsh/updater` 的 `downloadUpdate` 支持 `AbortSignal`，但当前界面只做进度展示；取消需要补上取消按钮与失败后回到可重试状态。

### 发布桌面更新

nsh 的自更新只对已打包的应用生效（安装器装到 `%LOCALAPPDATA%\Programs\MyTranscript`，或用户可写目录的便携包）。

手动/底层命令（CI 已按同样步骤接入，见下一节）：

1. `nsh package App.tsx --target windows --icon assets/icon.svg`：`nsh.json` 含 `updater` 时，除目录/zip/安装器外还会产出 `MyTranscript-<version>-windows-x86_64.zip`。
2. 生成清单：`nsh update-manifest MyTranscript-<version>-windows-x86_64.zip --entry nsh --notes CHANGES.md --base-url "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v<version>"`；多语言说明用 `--notes zh-CN=CHANGES.zh-CN.md`；设置 `--key` 时同时生成 `latest.json.sig`。
3. 把 zip、`latest.json`（及 `.sig`、`notes*.md`）上传到**同一个 GitHub Release**；草稿或 prerelease 不会被提供。应用固定读取 `releases/latest/download/latest.json`。
4. 签名要求：仅配置 `github` 源时信任仓库 Release 的清单；要强制校验清单签名，执行 `nsh keygen keys/update`，把 `keys/update.pub` 的内容写入 `nsh.json` 的 `updater.publicKey`，`keys/update.secret` 只放本地/CI Secret，绝不提交到仓库。`nsh.json` 的 `version` 必须是递增的 semver（`build` 同步递增）。

#### CI 接入（`.github/workflows/release.yml`）

`release.yml` 的 `windows-release` job 已与 Android release 并行构建并汇入同一个 GitHub Release：

1. **版本注入**：`prepare` job 从 tag `v<version>` 或手动输入的 `x.y.z` 解析版本；`windows-release` 在 runner 检出目录内把 `version` 与 `build = major*10000 + minor*100 + patch` 写入 `nsh/nsh.json`（不提交回仓库），`nsh package`、`scripts/nsh-package.ps1` 的 `package-info.json` 与 `nsh update-manifest` 读取同一份版本。
2. **Windows 打包**：`pwsh -NoProfile -File scripts/nsh-package.ps1 -Target windows -OutRoot nsh/dist`，要求产出 `nsh/dist/windows/MyTranscript-<version>-windows-x86_64.zip` 与 `*-setup.exe`（缺失直接失败，不伪造）；Windows Authenticode 签名沿用可选 secrets `WINDOWS_SIGN_CERT_BASE64` / `WINDOWS_SIGN_CERT_PASSWORD`，缺失时保持未签名并由脚本在日志与 Step Summary 标明。
3. **更新说明与清单**：用 `git log` 生成 `CHANGES.md`（自上一个 `v*` tag 以来的非合并提交，最多 50 条；无上一个 tag 时取最近 50 条），随后执行
   `nsh update-manifest windows-release-out/MyTranscript-<version>-windows-x86_64.zip --entry nsh --notes CHANGES.md --base-url "https://github.com/<owner>/<repo>/releases/download/v<version>" -o windows-release-out [--key <update.secret>]`，
   并校验产出 `latest.json`、`notes*.md`；有签名 key 时再校验 `latest.json.sig` 存在，且 `latest.json` 引用了该归档名。
4. **Release 资产**：`publish-release` 汇总 Android APK、`MyTranscript-<version>-windows-x86_64.zip`（便携包/自更新归档）、`MyTranscript-<version>-windows-x86_64-setup.exe`（安装器）、`latest.json`、`notes*.md`、可选 `latest.json.sig`，重新生成覆盖全部资产的 `SHA256SUMS.txt` 后上传到同一个 Release。

桌面更新清单签名 Secret（可选）：

| Secret | 说明 |
| --- | --- |
| `NSH_UPDATE_SIGN_KEY_BASE64` | `nsh keygen keys/update` 生成的 `keys/update.secret` 文件内容的 Base64（单行），只放 GitHub Secrets，绝不提交仓库 |

- 未配置 `NSH_UPDATE_SIGN_KEY_BASE64` 且 `nsh/nsh.json` 没有 `updater.publicKey`：不伪造 `.sig`，日志与 Step Summary 明确记录跳过，发布未签名 `latest.json`（当前仓库只配置 `updater.github` 源，信任该仓库 Release 的清单）。
- 配置了 `NSH_UPDATE_SIGN_KEY_BASE64` 但 `nsh/nsh.json` 缺少 `updater.publicKey`，或配置了 `updater.publicKey` 但缺少 secret：workflow 直接报错，避免发布与应用公钥不匹配的清单。

注意：本轮只对 release workflow 做了 YAML/脚本级静态校验，**未实际执行 Windows 打包、`nsh update-manifest` 或 GitHub Release 发布**；首次真实发版后仍需在 CI 日志与已安装的 Windows 桌面端上验收「检查更新 → 下载 → 重启安装」。若某次 Release 缺少 `latest.json`，已安装桌面端检查更新会如实显示「检查失败」，不会提示已是最新版本，也不会伪造更新成功。
