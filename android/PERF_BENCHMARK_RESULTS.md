# Android 性能实测复核（Macrobenchmark）

对应 `out/perf-report.txt`（45 条静态审计发现）落地后的仪器化复核；静态估算只作线索，以下为 2026-12-21 在模拟器上真实跑出的结果。

## 环境与口径

- 设备：`emulator-5554`（MuMu，Android 15 / API 35，x86_64，4 核 / 4 GB，1080×1920，软件渲染；`context.build.model=SM-A5360` 为模拟器伪装机型，**不代表真机**）。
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

把 `#coldStartup` 换成 `#warmStartup`、`#wallScrollFrames`、`#searchOpenCloseFrames`、`#readerScrollFrames` 可单跑其余用例；去掉 `-P...` 则整套运行。

结果位于 `macrobenchmark/build/outputs/connected_android_test_additional_output/benchmark/connected/<device>/*-benchmarkData.json` 与同目录 Perfetto trace。

## 实测结果（release，5 次迭代）

### 启动（`StartupTimingMetric`）

| 用例 | 指标 | 中位数 | 最小–最大 | 变异系数 |
|---|---|---:|---:|---:|
| `coldStartup`（`StartupMode.COLD`） | Time to initial display | 413.8 ms | 373.7–443.3 ms | 6.1% |
| `coldStartup` | Time to full display（含 Splash 与 `reportFullyDrawn`） | 517.4 ms | 458.1–570.0 ms | 8.0% |
| `warmStartup`（`StartupMode.WARM`） | Time to initial display | 222.7 ms | 177.2–265.0 ms | 15.0% |
| `warmStartup` | Time to full display | 275.7 ms | 221.4–319.3 ms | 14.1% |

### 交互帧（`FrameTimingMetric`）

`frameDurationCpuMs` 是主线程 + RenderThread 的 CPU 帧耗时；`frameOverrunMs` 为正值表示超出该帧预算（掉帧），负值表示还有余量。

| 场景 | frameCount 中位（范围） | CPU 帧耗时 P50 / P90 / P95 / P99 (ms) | 帧超支 P50 / P90 / P95 / P99 (ms) |
|---|---:|---|---|
| `wallScrollFrames` 海报墙来回滑动 2 轮 | 82（81–82） | 3.58 / 11.31 / 13.97 / 19.62 | -10.82 / -2.67 / 1.35 / 4.27 |
| `searchOpenCloseFrames` 打开搜索 → 输入 `The` → 关闭 | 24（23–25） | 6.33 / 19.56 / 20.68 / 25.94 | -8.05 / 3.53 / 5.68 / 11.07 |
| `readerScrollFrames` The Daily → 文字稿 → 来回滑动 2 轮 | 84（84–91） | 2.54 / 3.74 / 4.55 / 6.85 | -12.49 / -10.14 / -8.92 / -7.04 |

> 说明：Benchmark 1.5 的 `FrameTimingMetric` 把分位数与逐帧数组放在 `sampledMetrics` 中，`metrics` 只保留 `frameCount`。搜索场景的浮层打开/输入/关闭是瞬时重组，没有长动画，帧数较少属正常；海报墙与阅读器滚动帧数稳定在 80+。

## 结论与边界

- 冷启动 TTFD 中位 517 ms、温启动 276 ms，均达到审计报告 `<500ms` / `<300ms` 的目标量级（模拟器口径，含软件渲染与基线 Profile 生效）。
- 滚动场景 P90 帧超支：海报墙 -2.67 ms、文字稿 -10.14 ms，绝大多数帧在预算内；搜索开/关 P90 为 +3.53 ms，约一成帧贴边或轻微超时，后续可继续观察输入框重组与结果列表首帧。
- **这些是模拟器软件渲染数据，只用于纵向对比优化前后；真机 60fps / 帧率验收仍需真机复跑同一套 Macrobenchmark。**
- Hot start 未纳入本模块（`StartupMode.HOT` 未单独建用例），报告中的 Hot start 保持 UNKNOWN。
- 本轮实测期间发现并修复：release 开启 R8 后 `WorkDatabase_Impl.<init>()` 被当作未使用代码裁掉，导致 WorkManager 初始化时 `NoSuchMethodException`、进程每次启动即崩溃（连 `DROP_SHADER_CACHE` 广播都返回 0）。已在 `app/proguard-rules.pro` 保留 Room 生成库的无参构造与 `WorkDatabase_Impl`（提交 `114d3ee`）；修复后 release 冷启动正常、profileinstaller 广播返回 14，以上基准才得以跑通。

## 性能审计收口摘要

`out/perf-report.txt` 45 条（3 Critical / 9 High / 22 Medium / 11 Low）已逐条落地并单提交，主要包括：

- 启动：`SplashScreen` + 首帧 `reportFullyDrawn()` + 分段计时；`AppViewModel` 磁盘/JSON/Keystore 初始化下沉 IO；500ms tick 绑定生命周期并按需启停悬浮字幕服务。
- recomposition / 列表：播放进度态下沉到子组件；设置/阅读器/播放器/海报墙常驻渐变 Brush、正则与 TextStyle 记忆化；生词、队列、榜单、设置行改 `LazyColumn` + 稳定 key；Compose 编译器指标与可跳过性报告已开启。
- Baseline Profile：`:baselineprofile` 生成器覆盖冷启动、海报墙滚动、搜索、节目详情、文字稿阅读器与播放器；已提交 23,299 行 `baseline-prof.txt`（`9485206`）。
- 前后台与网络：WorkManager 网络约束续传下载与 ASR 模型（`2c6b916`，共享锁修复 `79aa9c1`）；Gemini 429/5xx 指数退避并尊重 `Retry-After`；下载清单/逐集锁进程内互斥。
- 构建：release 开启 minify + shrinkResources；新增 `:macrobenchmark` 模块（`67761a1`）作为后续性能回归门禁。