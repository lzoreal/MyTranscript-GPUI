# 应用自动更新与 GitHub Release 发布

Android 端「设置 → 关于 → 更新」会读取 GitHub Release 的 latest 版本，按设备 ABI 下载对应 APK，
校验包名 / 签名证书 / 更高 versionCode 后拉起系统安装器；首次安装未知应用需在系统设置里允许一次。

## 发版方式

两种方式都会运行 `.github/workflows/release.yml` 并创建/更新 GitHub Release：

1. **手动触发（推荐，不需要改代码）**：GitHub 仓库 Actions → `release` → Run workflow，输入版本号（如 `0.1.2`）。
2. **推送 tag**：`git tag v0.1.2 && git push origin v0.1.2`。

workflow 会：

1. 从 tag / 输入解析 `x.y.z`，按 `major*10000 + minor*100 + patch` 计算 `versionCode`，通过
   `MYT_VERSION_NAME` / `MYT_VERSION_CODE` 注入 Gradle 构建（无需手动改 `build.gradle.kts`）。
2. 跑 `:app:testDebugUnitTest`，再用稳定发布 keystore 构建 `arm64-v8a`、`x86_64` 两个 release APK。
3. 生成 `SHA256SUMS.txt`，把 `MyTranscript-<version>-<abi>.apk` 挂到 GitHub Release（latest）。

App 端选择资产名固定为 `MyTranscript-<version>-arm64-v8a.apk` / `MyTranscript-<version>-x86_64.apk`，
不要改名。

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
