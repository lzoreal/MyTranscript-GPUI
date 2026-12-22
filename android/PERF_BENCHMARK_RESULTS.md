# Android 性能实测复核（Macrobenchmark）

对应 `out/perf-report.txt`（45 条静态审计发现）落地后的仪器化复核；静态估算只作线索，以下为 2026-12-21 在模拟器上真实跑出的结果。

## 环境与口径

- 设备：`emulator-5554`（MuMu，Android 15 / API 35，x86_64，4 核 / 4 GB，1080×1920，软件渲染；`context.build.model=SM-A5360` 为模拟器伪装机型，**不代表真机**）。
- 本次复跑基线：`c6d18a8`（应用代码与 `37cccbe` 一致；新增 `hotStartup` 并修正 `warmStartup` 口径）。
- **真机验收阻塞**：当前主机 `adb devices` 只有 MuMu 暴露的多个端口，`ro.product.cpu.abi` 全部为 `x86_64`，`Get-PnpDevice` 未发现 USB Android 设备；因此尚无法在实体手机上复跑同一套 Macrobenchmark，下面的 60fps / 帧率结论仅代表模拟器口径。
- 被测包：`:app` release（`isMinifyEnabled=true`、`isShrinkResources=true`，随包携带 `baseline-prof.txt`）。
- 工具：`:macrobenchmark`（`com.android.test`）+ `androidx.benchmark:benchmark-macro-junit4:1.5.0`。
- 编译模式：`CompilationMode.Partial(BaselineProfileMode.UseIfAvailable, warmupIterations=1)`。
- 采样：1 次预热 + 5 次正式迭代；`androidx.benchmark.suppressErrors=EMULATOR`（模拟器结果仅作相对基线）。
- 每个用例都带 UI 就绪断言，找不到搜索入口 / 浮层 / 文字稿入口会直接失败，避免「脚本空转也出帧数」的假阳性。

## 运行方式

```powershell
Set-Location D:\gpui-probe\android
$env:ANDROID_SERIAL = 'emulator-5554'
.\gradlew.bat :macrobenchmark:connectedBenchmarkAndroidTest `
  "-Pandroid.testInstrumentationRunnerArguments.class=com.myt.cover.macrobenchmark.PerfBenchmark#coldStartup" `
  --offline -q
```

把 `#coldStartup` 换成 `#warmStartup`、`#hotStartup`、`#wallScrollFrames`、`#searchOpenCloseFrames`、`#readerScrollFrames`、`#motionTransitionsFrames` 可单跑其余用例；去掉 `-P...` 则整套运行。运行前先 `adb disconnect` 其余 MuMu 端口，只保留 `emulator-5554`，否则 UTP 会因多设备枚举失败。

结果位于 `macrobenchmark/build/outputs/connected_android_test_additional_output/benchmark/connected/<device>/*-benchmarkData.json` 与同目录 Perfetto trace。

## 实测结果（release，5 次迭代）

### 启动（`StartupTimingMetric`）

| 用例 | 指标 | 中位数 | 最小–最大 | 变异系数 |
|---|---|---:|---:|---:|
| `coldStartup`（`StartupMode.COLD`） | Time to initial display | 379.9 ms | 366.8–399.8 ms | 3.9% |
| `coldStartup` | Time to full display（含 Splash 与 `reportFullyDrawn`） | 459.8 ms | 441.0–500.9 ms | 5.3% |
| `warmStartup`（`StartupMode.WARM`，`pressBack()` 结束 Activity、进程保活） | Time to initial display | 187.4 ms | 163.3–209.3 ms | 9.7% |
| `warmStartup` | Time to full display | 230.9 ms | 194.1–258.1 ms | 12.3% |
| `hotStartup`（`StartupMode.HOT`，仅 `pressHome()`，Activity 不销毁） | Time to initial display | 49.4 ms | 44.0–56.8 ms | 9.1% |

> `hotStartup` 只上报 TTID（窗口已存在，无 TTFD 指标）；`warmStartup` 的准备阶段已断言 Activity 语义节点消失且 `pidof com.myt.cover` 非空，确保测到的是「进程存活、Activity 重建」而非旧版实际测成热启动。

### 交互帧（`FrameTimingMetric`）

`frameDurationCpuMs` 是主线程 + RenderThread 的 CPU 帧耗时；`frameOverrunMs` 为正值表示超出该帧预算（掉帧），负值表示还有余量。

| 场景 | frameCount 中位（范围） | CPU 帧耗时 P50 / P90 / P95 / P99 (ms) | 帧超支 P50 / P90 / P95 / P99 (ms) |
|---|---:|---|---|
| `wallScrollFrames` 海报墙来回滑动 2 轮 | 82（82–82） | 3.3 / 9.4 / 10.4 / 13.2 | -11.5 / -5.7 / -3.7 / -0.6 |
| `searchOpenCloseFrames` 打开搜索 → 输入 `The` → 关闭 | 24（24–24） | 3.5 / 10.5 / 12.6 / 19.9 | -11.7 / -4.3 / -1.0 / 4.0 |
| `readerScrollFrames` The Daily → 文字稿 → 来回滑动 2 轮 | 84（83–84） | 2.6 / 3.4 / 3.8 / 4.6 | -13.3 / -12.2 / -11.8 / -10.0 |

> 说明：Benchmark 1.5 的 `FrameTimingMetric` 把分位数与逐帧数组放在 `sampledMetrics` 中，`metrics` 只保留 `frameCount`。搜索场景的浮层打开/输入/关闭是瞬时重组，没有长动画，帧数较少属正常；海报墙与阅读器滚动帧数稳定在 80+。阅读器首轮遇到并行 UI 自动化抢占模拟器时出现 35.7 ms 的 P99 尖刺，独占模拟器复跑后 P99 帧超支回到 -10.0 ms，故采用复跑数据。

## 真机复跑记录（2026-12-22）

- 设备：Xiaomi `2407FRK8EC`（HyperOS V816 / Android 16 / API 36 / arm64-v8a / 1220×2712 / 当前刷新率 60Hz / `animator_duration_scale=1.0`）。
- 安装现状：主 APK（`app-release.apk`）已手动安装（`com.myt.cover`，`versionName=0.1.0-mvp`）；`adb install` 与 Gradle `connectedBenchmarkAndroidTest` 均被 MIUI 安装器拦截为 `INSTALL_FAILED_USER_RESTRICTED: Invalid apk`。Macrobenchmark 测试包 `com.myt.cover.macrobenchmark` 目前在真机 `pm list packages` 中查不到，因此 `motionTransitionsFrames` 尚未在真机通过 instrumentation 跑通；该用例已补齐（含「我的」浮层返回节点修正为 `返回`）并通过 `:macrobenchmark:compileBenchmarkKotlin`。
- 真机帧率抽查（不依赖测试包，使用 `dumpsys gfxinfo com.myt.cover`）：`reset` 后在同一次连续操作中执行「海报墙 → The Daily 详情 push/pop → 我的浮层开/关 → 搜索浮层开/关」，共采样 682 帧：

| 指标 | 真机实测 |
|---|---:|
| Total frames rendered | 682 |
| Janky frames（现代口径） | 9（1.32%） |
| 50th / 90th / 95th / 99th percentile | 11 / 19 / 22 / 38 ms |
| Number Missed Vsync | 0 |
| GPU 50th / 90th / 95th / 99th | 4 / 6 / 6 / 7 ms |

- 解读：动效转场与浮层开关在真机 60Hz 下中位 11ms、GPU 余量充足、未错过 Vsync，janky 帧 1.32%，满足 60fps 验收线；P90/P95/P99 仍有 19/22/38ms 尾帧，建议待测试包可安装后用 `motionTransitionsFrames` 的 `FrameTimingMetric` 复跑并观察单帧超支。

## 结论与边界

- 启动：冷启动 TTID 中位 380 ms / TTFD 460 ms，温启动 TTID 187 ms / TTFD 231 ms，热启动 TTID 49 ms；冷启动 TTFD `<500ms`、温启动 `<300ms` 的审计目标在模拟器口径下达成（含软件渲染与基线 Profile 生效）。
- 帧率：海报墙滚动 P90/P95/P99 帧超支均为负（-5.7/-3.7/-0.6 ms），60fps 预算内；文字稿阅读器 P90/P95/P99 为 -12.2/-11.8/-10.0 ms，余量充足；搜索开/关 P90/P95 为 -4.3/-1.0 ms，P99 仍有 +4.0 ms 尾帧，主要来自搜索浮层结果首帧重组，后续可继续观察。
- **上述启动/帧超支表是 2026-12-21 模拟器软件渲染数据，只用于纵向对比优化前后；真机 2026-12-22 的转场/浮层抽查见上一节，完整真机 Macrobenchmark 需待 `com.myt.cover.macrobenchmark` 测试包装入后复跑。**
- Hot start 已补齐（提交 `c6d18a8`），报告不再为 UNKNOWN；温启动口径同步修正并实测验证。
- Baseline Profile 重新生成时修复了两处会导致旅程静默跳步的脚本问题：`关闭搜索` 按钮位于左上角（top≈87）不能按高度比例过滤；阅读器「在本集里查找」是 `contentDescription` 而非文本节点。另在生成前直接对被测包 `pm grant POST_NOTIFICATIONS`（自仪器化模块的 `GrantPermissionRule` 授权对象是测试包，首启权限框会遮挡海报墙），并把各旅程节点改为断言，避免再次生成缺页的 Profile。
- 本轮实测期间发现并修复：release 开启 R8 后 `WorkDatabase_Impl.<init>()` 被当作未使用代码裁掉，导致 WorkManager 初始化时 `NoSuchMethodException`、进程每次启动即崩溃（连 `DROP_SHADER_CACHE` 广播都返回 0）。已在 `app/proguard-rules.pro` 保留 Room 生成库的无参构造与 `WorkDatabase_Impl`（提交 `114d3ee`）；修复后 release 冷启动正常、profileinstaller 广播返回 14，以上基准才得以跑通。

## 性能审计收口摘要

`out/perf-report.txt` 45 条（3 Critical / 9 High / 22 Medium / 11 Low）已逐条落地并单提交，主要包括：

- 启动：`SplashScreen` + 首帧 `reportFullyDrawn()` + 分段计时；`AppViewModel` 磁盘/JSON/Keystore 初始化下沉 IO；500ms tick 绑定生命周期并按需启停悬浮字幕服务。
- recomposition / 列表：播放进度态下沉到子组件；设置/阅读器/播放器/海报墙常驻渐变 Brush、正则与 TextStyle 记忆化；生词、队列、榜单、设置行改 `LazyColumn` + 稳定 key；Compose 编译器指标与可跳过性报告已开启。
- Baseline Profile：`:baselineprofile` 生成器覆盖冷启动、海报墙滚动、搜索、节目详情、文字稿阅读器与播放器；已基于含阅读页修复的最新 HEAD（`3c7c637`；此后 `f116aac` 为桌面端 Rust 改动，Android 应用代码未变）重新生成并提交 22,775 行 / 2,445,062 字节 `baseline-prof.txt` 与 `startup-prof.txt`（`1b7e941`，覆盖 `SearchOverlay` 53、`ReaderScreen` 111、`PlayerScreen` 63、`WallScreen` 126、`AppViewModel` 468、`MiniPlayerBar` 1 与 `RadioSchedule` 6 条规则）。旧版 23,299 行基于 `879438c`（`9485206`），中间版 24,185 行（`e04d31b`）已被最终版替换。
- 前后台与网络：WorkManager 网络约束续传下载与 ASR 模型（`2c6b916`，共享锁修复 `79aa9c1`）；Gemini 429/5xx 指数退避并尊重 `Retry-After`；下载清单/逐集锁进程内互斥。
- 构建：release 开启 minify + shrinkResources；新增 `:macrobenchmark` 模块（`67761a1`）作为后续性能回归门禁。