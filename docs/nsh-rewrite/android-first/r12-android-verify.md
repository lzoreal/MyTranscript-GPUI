# r12 Android 验收自动化记录

基线：`ec7403f6`（第十二轮）。本轮新增 `scripts/verify-android-emulator.ps1`，把“安装 nsh APK → 启动 → 抓 logcat/dumpsys/截图 → 判定崩溃”固化为可重复执行的脚本，不修改应用代码，不清理用户数据，也不杀模拟器/真机进程。

## 本机实测环境

| 项 | 结果 |
|---|---|
| `adb` | `D:\Android\Sdk\platform-tools\adb.exe`，Android Debug Bridge 1.0.41 可用 |
| 在线设备 | 无（`adb devices` 为空） |
| Android SDK system image | `D:\Android\Sdk\system-images` 不存在 |
| `emulator -list-avds` | 空（本机没有可用 AVD，无法用标准 emulator 自动拉起） |
| MuMu | 仅 `MuMuRemoteService` 进程在运行，未发现可用的 MuMu 模拟器实例；`adb connect 127.0.0.1:7555` 被拒绝（10061） |
| APK | 需要先有 `nsh/dist/android/*.apk` 或 GitHub Actions 的 android artifact；脚本按 `-ApkPath` 优先，其次搜索 worktree / `nsh/dist/android` / 旧 Gradle release 输出 |

## 使用方式

```powershell
# 先准备好在线设备（真机开 USB 调试，或启动 MuMu 后加 -ConnectMuMu）
pwsh -NoProfile -File scripts/verify-android-emulator.ps1 `
  -ApkPath D:\gpui-probe\nsh\dist\android\MyTranscript-<abi>.apk `
  -ConnectMuMu
```

脚本行为：

1. 定位 `adb`；可选 `adb connect 127.0.0.1:7555`（只读连接，不启动/杀模拟器）。
2. 无在线设备或无 APK 时退出码 `2`，明确输出阻塞原因，不伪造验收结果。
3. 有设备时执行 `adb install -r`（不卸载旧包），通过 `cmd package resolve-activity --brief com.myt.cover.nsh` 获取启动组件并 `am start -W` 拉起。
4. 等待数秒后确认 `pidof com.myt.cover.nsh` 非空，导出 `logcat -d -t 1500`、`dumpsys activity activities` 与 `screencap` 截图到 `artifacts/android-verify/`，写 `result.json`。
5. `logcat` 命中 `FATAL EXCEPTION` 时退出码 `1`，需查看 `logcat.txt`；否则退出码 `0`。
6. `-DryRun` 只做环境与路径校验并打印计划命令，不安装、不启动。

包名取自 `nsh/nsh.json`：`com.myt.cover.nsh`。

## 干跑结果

```text
[android-verify] Trying MuMu adb endpoint 127.0.0.1:7555 ...
[android-verify] cannot connect to 127.0.0.1:7555 ... (10061)
[blocked] No online adb device. Start MuMu and re-run with -ConnectMuMu, or connect a real device with USB debugging.
[android-verify] adb: Android Debug Bridge version 1.0.41
exit=2
```

PowerShell AST 解析 0 错误；当前阻塞在**没有可 adb 连通的 Android 设备/AVD**，脚本本身已就绪。真机或 MuMu 可用后可直接执行上述命令完成启动与崩溃检查，再按需扩展多页面截图。

## 仍需人工/后续

- 启动 MuMu 或在真机开启 USB 调试并授权，使 `adb devices` 出现设备；
- 从 CI `MyTranscript-android` artifact 或本地 `nsh package --target android` 拿到 APK 后执行脚本；
- 主页/播放器/设置页的视觉截图验收需要额外页面导航步骤（当前脚本只抓启动后首页）。
