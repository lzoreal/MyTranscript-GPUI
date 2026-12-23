# Android 对齐现状与待办（`cover-tint-2026`）

对照对象：`D:\MyTranscript\prototypes\cover-tint-2026`（`CONTRACT.md`、`app.js` 的 `FRAMES`/`S`/`delegate()`、`data.js`）。
本文只写**当前有效**结论；2026-12-20 ～ 12-21 的逐轮排查日志已归档到 [`docs/archive/android-PROTOTYPE_STATE_AUDIT.md`](../docs/archive/android-PROTOTYPE_STATE_AUDIT.md)，非规范。

## 当前有效结论（2026-12-22）

- **在线 LLM / Gemini**：`data/AiGemini.kt` + `data/AiSecretStore.kt`（Key Keystore 加密、密码掩码、测试连接、AI 广告扫描 / 章节 / 本集问答 / 查词释义）；`scripts/ai-success.ps1` 回环 mock 端到端断言已过。
- **外部插件包**：`data/PluginManifest.kt` 声明式清单（`.json`/`.zip` 校验、能力白名单、启停/移除）；**不执行第三方脚本**。
- **云同步 / 数据管理**：`data/WebDav.kt` + `data/WebDavSecretStore.kt`、自动备份（保留 7 份）、CSV/Markdown 导出；`scripts/webdav-sync.ps1` 回环 mock 已过。
- **明文网络策略**：主清单 `usesCleartextTraffic="true"` 且 `network_security_config.xml` 全局 `cleartextTrafficPermitted="true"`（公共 HTTP 电台可用，debug/release 一致）；凭据类请求（Gemini / WebDAV）在 `NetRoute` 按 `NetKind.CREDENTIAL` 强制 HTTPS。
- **交互态**：按压缩放/提亮（`cleanClick` / `cleanCombinedClick`）、底栏长按菜单（全屏 scrim 吞点击 + 260ms 入场 + 行级步进）、队列增删重排、收件箱、摘录本、精听四步、播放页 8 芯片均已落地并有脚本断言（`state-matrix.ps1`、`press-regression.ps1`、`empty-error-states.ps1` 等）。
- **测试口径**：以 `.\gradlew.bat :app:testDebugUnitTest` 实测为准（报告在 `app/build/test-results/testDebugUnitTest/`），文档不写死条数。

## 仍待收口（按优先级）

1. **`ui/` 依赖**：仍有不少 `ui/*.kt` 直接依赖 `data/read/back/rust`，随各域 Controller 抽取逐步收口（模板见 `android/CONVENTIONS.md`）。
2. **数据契约**：`PrefsStore` 尚无 `schema_version` / `migrate`；`SyncSnapshot` 待与桌面 `Saved` 统一到 `mt-core::PortableSnapshot` 并补双端 golden fixture。
3. **共享内核去重**：`mt-mobile` 的 `ask`/`excerpt`/`podcast` 与 Kotlin 回退重复实现待收口；`RustSelfCheck` 真机对比项随新能力补齐。
4. **真机性能验收**：Macrobenchmark 真机复跑 60fps / 帧率校验（冷/温启动、海报墙滚动、搜索开关、文字稿滚动），补齐 Hot start 用例并修正 UNKNOWN 状态；Baseline Profile 按最新 HEAD 重生成。已有数据见 `android/PERF_BENCHMARK_RESULTS.md`。
5. **原型挂点残差**：以「六维双图对照」逐屏复审（协议见 `docs/playbooks/ui-review.md`），修完即补对应脚本断言。

## 可复用的全量排查法

1. **状态维度清单**（从 `app.js` 的 `S` 默认值 + `FRAMES` 提取）
   - 路由：`route` 全部取值（含 `search`、`queue`、`inbox`、`bookmarks`、`notes`、`favorites`、`history`、`local`、`station`、`live` 等）。
   - 每个路由上可变的 UI 状态：`dock`、`dockMenu`、`seg/wseg/rseg/libChip/libView`、`setPane`、`sheet2`、`chart`、`rdTab`、`pcs`、`lineMenu`、`scope`、`q`、`epFilter`、`stDay`。
   - 每个状态的全部取值（`SEARCH_TABS` 5 个、`SET_PANES` 11 组、`FRAMES` 各帧），不只测默认值——只截默认态必然漏掉底栏展开、长按菜单、面板、句卡等交互后状态。
2. **挂点清单**（从 `app.js` / `CONTRACT.md` 提取全部 `data-*`）
   - 每个挂点记录：触发手势（点击 / 长按 460ms / 450ms / 拖拽 / 双指）、状态变化、DOM/视觉反射（`.on`、`data-state`、行数、文案、toast）。
   - Android 侧逐条标注：`已实现 / 部分 / 缺失 / 刻意不做`，附代码位置与真机验收用例。
3. **交互态专项**：按下反馈、长按菜单外点击吞没、菜单入场动效与行级步进、返回键与来源页、空态/错误态/加载态、长文本截断、触摸目标 ≥32dp、跨页入口（封面即入口、胶囊/播放器/阅读页互跳、底栏当前屏高亮与再点收起）。
4. **假入口与死代码扫描**：搜 `cleanClick {}`、`onClick = {}`、`TODO`、没有 `onClick` 的视觉按钮、定义了却没人调用的 ViewModel 方法。
5. **自动化验收**：UIAutomator dump + 截图脚本按「状态矩阵」逐条跑（断言关键节点出现/消失、点击后状态增量、假按钮为 0）；Compose/JVM 单测覆盖纯状态逻辑（toggleDock / 搜索 scope 过滤 / 队列增删排序 / 最近搜索去重）；每条修复用真机按键序列回归，提交说明里列出对应原型挂点。