# nsh 插件平台

`nsh/src/plugins/` 是 MyTranscript nsh 端的完整插件平台：清单协议与版本规范化、权限模型与授权确认、本地导入（`.zip` / manifest JSON / 洛雪 `.js`）、安装 / 更新 / 启停 / 卸载、声明式音源与 QuickJS 清单、provider 与 `media.home` 契约、`sources.getStream` 流解析，以及 `PluginRuntime` 抽象、原生 QuickJS 执行与不支持平台的降级实现。

**永不建设在线插件市场 / 商店 / 仓库索引 UI**：只保留本地文件导入、本地信任策略与扩展接入点。

## 模块结构

| 文件 | 职责 |
| --- | --- |
| `types.ts` | 协议常量、插件清单 / 已安装记录 / 签名 / 操作结果类型、`PluginError`（带机器可读 `code`）。 |
| `version.ts` | 版本规范化（去空白、前导 `v`、构建元数据、数字前导零，缺段补全为 `x.y.z`，上限 20 字符）、semver 比较与预发布优先级、`apiVersion` 兼容窗口（当前与上一大版本）、宿主常量 `HOST_VERSION = "0.1.1"` / `HOST_API_MAJOR = 1`。 |
| `manifest.ts` | 清单校验：新格式（`manifestVersion: 1`）与旧 JSON 音源清单自动迁移（`capabilities → permissions`）；校验 id / name / version / apiVersion / runtime / entry / permissions / compatibility / provides / triggers / ui / `declarative` 插槽 / `audioSource`。 |
| `permissions.ts` | 20 项权限目录（分组、中文标签、高危标记）、权限列表校验、已授权子集收敛、缺失权限计算与授权确认排序。 |
| `declarative.ts` | 声明式音源纯逻辑：路径解析、模板渲染与 URL 编码、过滤、`parseWorks` / `parseTracks`、时长解析、搜索 / 详情 URL、首页插槽选台 `pickStationsForSlot`。 |
| `builtin.ts` | 内置清单：`myt.deep-night-radio`、`myt.world-news`（声明式首页插槽，默认启用并授权）、`music-home`（QuickJS + `media.home` 清单占位，不含脚本包，默认禁用）。 |
| `base64.ts` / `inflate.ts` / `zip.ts` | 无第三方依赖的本地包解析：纯 TS RFC 1951 raw DEFLATE 与 ZIP 读取（对齐 Rust `zip.rs` 限额，拒绝 zip64 / 加密 / 符号链接 / 绝对路径 / `..` / 重复条目，支持单层包装目录）。 |
| `signature.ts` | Ed25519 包签名校验：对除根 `signature.json` 外全部文件按路径排序生成 `path + NUL + u64BE(len) + bytes + NUL` 的 SHA-256 摘要；公钥规范化、`signature.json` 解析、WebCrypto 验签与受信公钥策略。 |
| `lx.ts` | 洛雪（LX Music）`.js` 头 40 行元数据提取，包装为 `runtime: quickjs`、`compatibility.lx = true` 的清单；`id = lx.<SHA-256 前 16 hex>` 稳定去重。 |
| `registry.ts` | 注册表信号 `plugins`、信任策略 `pluginTrustPolicy`、独立持久化键 `myt.nsh.plugins.v1`（`schemaVersion: 1`）、旧 `myt.nsh.state.v1` 插件数组迁移、内置记录同步与 40ms 延迟落盘。 |
| `runtime.ts` | `PluginRuntime` 接口（含可选 `updateGrants`）、`DeclarativeRuntime`（宿主直接执行）、`QuickJsFallbackRuntime`（`available: false`，抛 `RUNTIME_UNAVAILABLE`“需 QuickJS 运行时”）、`registerQuickJsRuntime(runtime)` 注入点。 |
| `quickjs.ts` | 原生 QuickJS 运行时适配层：解码 `files[entry]` 与同包脚本模块、调用 `myt-core` 的 `QuickJs` nshm（activate / deactivate / invoke / updateGrants）、经 `createPluginHostApi(pluginId)` 挂载 provider / source 转发实现；`registerNativeQuickJsRuntime()` 在不支持平台回退降级实现。 |
| `manager.ts` | 生命周期：`installPluginRecord`、`importPluginBytes`、`installManifestJson`、`enablePlugin` / `disablePlugin` / `setPluginEnabled`、`setPermissionGranted` / `togglePermission`、`removePlugin`、`activateEnabledPlugins`、信任策略 API、`pluginDisplayStatus`、`activeSlotPlugins`、`pluginRuntimeErrors`。 |
| `host.ts` | 注入给 QuickJS 脚本的宿主 API：`createPluginHostApi(pluginId)`（`providers.register` / `sources.register` / `authorize`）与 `authorizePlugin`。 |
| `providers.ts` | provider 实现注册表与 `invokeProvider` 校验（启用 + 声明 `provides` + `audio.music` / `network.http` 授权）；`media.home` 契约类型、解析与门面。 |
| `sources.ts` | 声明式宿主抓取（仅 HTTPS、12s 超时、2 MB 上限、重定向检查）、搜索 / 详情 / 音轨 / 流解析；QuickJS source 实现注册；播放地址强制 HTTPS。 |
| `index.ts` | 统一导出。 |

## 清单协议（nsh 扩展）

- 宿主常量：`HOST_VERSION = "0.1.1"`、`HOST_API_MAJOR = 1`；`apiVersion` 允许当前大版本与上一大版本。
- 声明式插槽：`runtime: "declarative"` 需 `declarative: { slot: "home.picks" | "home.headlines", title, limit?, categories?, subcategories? }`，可同时声明 `audioSource`；`provides` 仅允许与 `declarative.slot` 一致的首页插槽角色。
- QuickJS：`runtime: "quickjs"` 需 `entry`（包内相对路径，`.js` / `.mjs`，最多 4 段，禁止 `..`）；可声明任意合法 `provides` 角色（如 `media.home`）；不允许同时声明 `declarative` 或 `audioSource`。
- 兼容标记：`compatibility.lx` 与 `compatibility.musicfree` 互斥；两者都要求 `runtime: "quickjs"`、`network.http` 及 `audio.music` 或 `audio.audiobook`。
- 触发器：`triggers` 最多 16 条，需 `background` 权限；`intervalSeconds` 下限 30 秒。UI 槽位 / 浮层分别要求 `ui.slots` / `ui.overlay` 权限。
- 清单文本上限 64 KB；版本非法直接拒绝，旧版无 `runtime` / `apiVersion` 的 JSON 音源清单自动迁移。

## 权限模型与授权确认

- 20 项权限按 `basic` / `data` / `extension` / `files` 分组；高危项包括 `credentials`、`background`、`library.write`、`transcript.write`、`player.control`、`settings.write`、`ui.overlay`、`files.userSelected`。
- 启用前必须确认清单声明的全部权限：`enablePlugin(id)` 缺少授权时返回 `needsConfirmation + missing`，页面弹出逐项确认面板，确认后调用 `enablePlugin(id, checkedPerms)`。
- 已启用插件可逐项撤销权限；撤销不会自动停用插件，但后续受权调用（provider / source / 宿主 API）立即被拒绝，依赖该权限的首页插槽也不再渲染。
- 新装入默认禁用且无授权；同 id 更新保留已有授权交集，新增权限会导致更新后插件停用并提示“新增权限需重新确认”；仍已启用的 QuickJS 插件更新时会先释放旧实例再激活新脚本，激活失败自动停用并记录错误；内置插件不可覆盖、不可移除。

## 本地导入

`importPluginBytes(fileName, bytes)` 按扩展名与内容识别三种格式：

1. **`.zip` 插件包**：根目录（或单层包装目录）须有 `manifest.json`；包内文件以 base64 存入记录的 `files`，供原生 QuickJS 运行时加载。限额：归档 32 MB、解压总量 16 MB、单文件 4 MB、最多 200 个文件、目录深度 ≤ 6。
2. **manifest JSON**：UTF-8 文本；禁用签名要求时接受未签名 JSON 清单，也兼容旧版 JSON 音源清单元数据迁移。
3. **洛雪 `.js` / `.mjs`**：上限 4 MB、严格 UTF-8；头 40 行解析 `@name` / `@version` / `@author`，包装为 QuickJS 清单，保存 `main.js` 与 `manifest.json`。

页面导入入口 `plugin-import` 接受 `.zip` / `.json` / `.js` / `.mjs`（上限 16 MB），导入失败的错误同时内联在 `plugin-import-error` 并以 toast 提示。

## 包签名与本地信任策略

- `signature.json` 位于包根：`{ "algorithm": "ed25519", "publicKey": "<64 位 hex>", "signature": "<128 位 hex>", "keyId"?: "..." }`；公钥可带 `0x` 前缀与大小写混写，规范化后存储。
- 校验通过且公钥在 `trustedPublicKeys` 中时记录 `signature.state = "trusted"`；未签名记录为 `"unsigned"`。篡改内容、公钥不受信或强制签名时缺少签名都会拒绝安装。
- 信任策略 API：`setRequireSignature(bool)`、`addTrustedPublicKey(hex)`、`removeTrustedPublicKey(hex)`；策略随注册表持久化。开启强制签名后，`.zip` 必须带有受信签名，JSON 与 `.js` 本地导入直接以 `SIGNATURE_REQUIRED` 拒绝。
- 页面在本地插件行显示签名状态（`已验证签名` / `未签名`），内置插件显示 `内置` 标签。

## 持久化与迁移

- 注册表独立存储键：`myt.nsh.plugins.v1`，结构 `{ schemaVersion: 1, plugins: InstalledPlugin[], trustPolicy: { requireSignature, trustedPublicKeys } }`；变更后 40ms 防抖落盘，测试可调用 `flushPluginPersistence()`。QuickJS 插件的 `enabled`、`grantedPermissions` 与包内 `files` 一并持久化。
- 启动时 `store.bootstrap()` 先 `registerNativeQuickJsRuntime()`，再 `hydratePluginRegistry(legacyPlugins)`，随后 `activateEnabledPlugins()` 重新激活持久化且已启用的 QuickJS 插件；优先读取新键，首次升级读取旧 `myt.nsh.state.v1` 的 `plugins` 数组，经 `migrateLegacyPlugins` 规范化权限与内置清单后写入新注册表（旧状态不含脚本文件，迁移后的 QuickJS 插件保持禁用）。
- 新键无效时回落内置默认清单；旧版内置记录按最新内置清单与默认启停状态合并；普通记录保留原有启用状态。

## PluginRuntime 与原生 QuickJS 接入

```ts
interface PluginRuntime {
  readonly kind: "declarative" | "quickjs";
  readonly available: boolean;
  activate(plugin: InstalledPlugin): Promise<void> | void;
  deactivate(pluginId: string): Promise<void> | void;
  invoke(pluginId: string, method: string, params: unknown): Promise<unknown>;
  updateGrants?(pluginId: string, granted: readonly string[]): void;
}
```

- 声明式运行时由宿主直接执行插槽选台或声明式音源抓取，无需脚本激活。
- **桌面端原生 QuickJS（Windows / macOS / Linux）**：`myt-core` 的 `QuickJs` nshm 模块编译进真实 QuickJS（复用 nsh 自身的 `quickjs-jit` 0.15.5，避免重复 C 符号），每个插件使用独立 `Runtime` / `Context`；默认堆上限 64 MiB、栈 1 MiB、单次执行超时 10 秒（`timeoutMs` 可调 50–60000 ms，`memoryLimitBytes` 4–512 MiB，`stackSizeBytes` 128 KiB–8 MiB）。`nsh/src/plugins/quickjs.ts` 的 `NativeQuickJsRuntime` 基于 `myt-core` 的 `QuickJs` 模块执行脚本，启动时由 `registerNativeQuickJsRuntime()` 注册。
- **脚本执行模型**：读取 `plugin.files[entry]` 作为入口 ES Module，同包 `.js/.mjs/.cjs` 可按相对路径导入；虚拟模块 `mytranscript` 注入 `providers.register(role, impl)`、`sources.register(impl)`、`authorize(permission)`（`console` 日志被收集不回显）；入口可直接调用 API 或通过默认导出 `activate(api)` / `deactivate()` 生命周期钩子。激活返回注册报告，运行时经 `createPluginHostApi(pluginId)` 在宿主侧注册转发实现：provider 方法转发 `<role>.<method>`，source 方法按 `search` / `getDetail` / `getTracks` / `getStream` / `getLyrics` / `getCover` / `getPlaylists` 的参数形态转发 `sources.*`，调用在同一个 QuickJS 实例中执行并解析返回 JSON。
- **权限、失败与生命周期**：`setPermissionGranted` 变更授权时通过 `updateGrants` 同步到运行中的 QuickJS 实例，脚本内 `authorize` 与宿主前置检查都会立即拒绝已撤销权限；方法抛出异常或返回非法 JSON 时回传可读错误，插件保持启用且不破坏后续调用；入口语法错误、顶层抛错、未声明角色的注册、缺失入口脚本或入口死循环（超时中断）都会使激活失败并自动停用插件、记录到 `pluginRuntimeErrors`，不影响宿主与其他插件。停用 / 移除会释放 QuickJS 实例并注销宿主桥实现，重新启用得到全新实例。
- **平台差异**：桌面端（Windows/macOS/Linux）与 Android 端由 `myt-core` 编入真实 QuickJS 引擎（复用 nsh 自身链接的 quickjs-jit，Android 交叉编译启用 `bindgen` 生成绑定），`QuickJs.available() === true`；Web / iOS 等未编入引擎的目标由 `myt-core` 的 stub 返回 `QuickJs.available() === false`；`registerNativeQuickJsRuntime()` 注册 `null` 回到 `QuickJsFallbackRuntime`，页面显示“需 QuickJS 运行时 · quickjs”并禁用开关，启用返回 `RUNTIME_UNAVAILABLE`。单测中 `resetRuntimeForTest()` 也回到该降级实现。
- 同一个 `createPluginHostApi` 也用于进程内桥 / 单测直接注册实现。若 quickjs 插件的 provider 或 source 实现已通过宿主桥注册，则允许在无原生运行时的情况下启用并服务当前宿主调用；脚本实际执行仍要求 `runtime.available`。
- 激活或调用失败时记录到 `pluginRuntimeErrors` 并在页面行内展示，激活失败会回退为停用。
- 原生测试见 `src/plugins/quickjs-native.test.ts`：真实 zip 插件经本地导入、启用、执行 `media.home.search` / `sources.getStream`、脚本内 `authorize`、撤销权限拒绝、停用/重启用完整链路；以及语法错误、顶层抛错、非法角色注册、缺失入口、死循环超时等坏插件不崩进程；`PluginsPage.test.tsx` 覆盖 UI 导入 zip、权限确认启用与重启恢复运行。

## providers 与 `media.home` 契约

- provider 实现按 `(pluginId, role)` 注册；调用前校验插件已启用、清单 `provides` 声明该角色、`audio.music` 与 `network.http` 已授权、存在实现或运行时可用。
- `media.home` 方法（payload 为单个对象，返回原始结构由宿主适配）：`accounts`、`loginQr`、`loginPoll`、`logout`、`playlists`、`recommended`、`playlistTracks`、`lyrics`、`search`、`artistTracks`、`albumTracks`；播放地址统一走同一个插件的 `sources.getStream`。
- 已适配门面：`getMediaAccounts`、`getMediaLoginQr`、`pollMediaLogin`、`logoutMedia`、`getMediaPlaylists`、`getMediaRecommended`、`getMediaPlaylistTracks`、`searchMedia`、`getMediaArtistTracks`、`getMediaAlbumTracks`、`getMediaLyrics`、`resolveMediaStream` 与 `mediaHome` 对象；返回前对账号、二维码、轮询、歌单、曲目、歌手、专辑与搜索结果做规范化解析。
- 错误清洗：去掉运行时包装的 `[plugin_error] ... failed:` 前缀，保留可读中文原因。

## sources.getStream 与声明式音源

- QuickJS source 实现方法：`search(query, options)`、`getDetail(id)`、`getTracks(workId)`、`getStream(track, quality, payload)`、`getLyrics`、`getCover`、`getPlaylists`；播放地址必须为 HTTPS，空地址与 `http:` 均拒绝。
- 声明式音源由宿主抓取：`fetchJsonFromUrl` 强制 HTTPS、12 秒超时、2 MB 响应上限、检查状态码与重定向目标；单次搜索最多 60 部作品、详情最多 300 条音轨。
- 入口：`searchSource` / `getSourceTracks` / `resolveSourceStream` / `resolveStreamForPlugin` 与声明式专用 `searchDeclarativeSource` / `tracksDeclarativeSource`。
- 内置声明式插件 `myt.deep-night-radio`、`myt.world-news` 默认启用并已授权 `player.control`，首页通过 `activeSlotPlugins(slot)` 渲染对应插槽。

## Plugins 页交互

- 列表展示名称、规范化版本、运行时与状态（`运行中` / `未启用` / `需 QuickJS 运行时` 拼接 ` · ${runtime}`）、描述、权限标签（点击切换授予 / 撤销，高危项标 `高危`）、`provides` 角色标签、本地插件 id 与签名状态、运行时错误。
- 导入：`plugin-import` 选择本地文件；失败内联显示 `plugin-import-error`。
- 开关：显式 46×28 尺寸；停用直接 `disablePlugin`；启用缺权限时弹出逐项确认面板（`plugin-auth-dialog-${id}`），未全选确认会提示“请确认全部权限后再启用”。
- 移除：仅本地插件显示移除按钮；先弹确认面板（`plugin-remove-dialog-${id}`），取消保留，确认后卸载并注销其 provider / source 实现。
- 空态：`plugin-empty`。
