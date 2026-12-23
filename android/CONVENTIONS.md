# Android 约定（写 / 改 `android/` 时按需读）

> 从 `docs/ARCHITECTURE.md §2.1` 拆出（2026-12-24）。分层硬规则见 `docs/ARCHITECTURE.md §2.1`；运行与验证命令见 `android/README.md`（唯一口径，含 `JAVA_HOME`）。

## Controller 模板（首个样板：`LocalFilesController`，提交 `131e4cb`）

- `data class XxxState(...)` 全部字段带默认值，状态整体替换；Controller 只在注入的 `CoroutineScope`（生产为 `viewModelScope`，主线程）上改 `state`。
- 业务域按 `feature/<domain>/` 分包：`radio`、`playback`、`ai`、`downloads`、`library`、`files`、`settings`、`charts`、`ui`（`GlassQuality`、`LiquidGlass`、`ChromeVisibility`、`ShareCardSaver`、`ProgressController`）。跨域只允许引用对方公开类型/端口接口（如 `SyncPayload` 只引用各域快照类型，不直接改其他 Controller 内部状态）；新文件必须先选择域包，禁止继续在 `feature/` 根目录平铺。
- 状态快照口径：每个域一份不可变 `XxxState`/`SettingsState`，由 Controller `onChange` 写回 `AppViewModel` 内该域唯一的 `mutableStateOf` 接收端，ViewModel 对外只暴露只读 getter/委托，不保留可写镜像字段；不把 14 个域合并成一个全量 `UiState`，避免任一域更新放大为全页面重组。
- 平台能力抽成阻塞式 `XxxGateway` / 平台端口（如 `LocalFilesGateway`、`LocalRecorderSession`），Controller 统一经 `withContext(io)` / `runInterruptible(io)` 调用；`CancellationException` 原样上抛，不转成失败 toast。
- 平台实现放 `AndroidXxxGateway`（本项为 `AndroidLocalFilesGateway`），负责 SAF Uri、`NetRoute.open(link, NetKind.AUDIO)`、`MediaMetadataRetriever`、Vosk 转写、私有目录落盘；Controller 不导入 Android UI/`Uri` 类型（SAF Uri 以字符串进入端口）。
- 持久化与提示通过构造参数注入：`persist: (List<LocalAudio>) -> Unit`、`toast: (String) -> Unit`、`onChange: (State) -> Unit`；生产把 `onChange` 贴到 Compose `mutableStateOf`，`AppViewModel` 保留同名只读代理属性/委托方法供现有 Screen 使用，boot 时调用 `controller.restore(...)`。
- 单测不新增联网依赖：`CoroutineScope(SupervisorJob() + 内联 CoroutineDispatcher)` + `FakeGateway` + `CompletableDeferred`/`CountDownLatch`；模板见 `LocalFilesControllerTest`，覆盖导入/直链/删除/批量转写进度与部分失败/录音开始-停止-取消/忙与模型未就绪分支。

## 平台出口约定

- 文件：SAF 导入由 `AndroidLocalFilesGateway` 复制到 `filesDir/local_audio/`，文字稿写 `filesDir/local_transcripts/<id>.json`；删除条目同时清理音频与文字稿。
- 网络：统一 `NetRoute.open(url, NetKind.*)`，`NetKind.mirrorable` 白名单决定链式/直连策略；直链下载校验 HTTP 状态、Content-Type 非 HTML/音频上限 512 MB。
- 录音/离线转写：`OfflineAsrRepository` 提供 `openLiveSession()`/`isModelReady()`/`transcribe()`；模型未就绪时给出设置入口提示，批量转写与 `asrJob` 互斥。
- 密钥：`AiSecretStore` / `WebDavSecretStore` 走 AndroidKeyStore 加密；不写明文 Prefs。

## 能力接入模式（每条新能力都适用）

- Android 侧每个能力都先走 `RustCore`，失败 / JVM 单测无 `.so` 时回退 `*Kotlin()`；新增能力保持同一模式并补 `RustSelfCheck` 真机对比项。
- 共享解析口径以 `mt-core` 为准，别在 Kotlin 回退里另立规则。
- `jniLibs/*.so` 与本机 gradle 缓存、`app/build` 都不入库，一律由脚本重新生成。