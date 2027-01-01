# MyTranscript 插件平台设计方案

## 1. 目标与非目标

目标：

- 建立 MyTranscript 自有的通用插件平台，支持音乐与有声书音源，也支持命令、后台任务、设置页面和插件 UI。
- Windows（GPUI / Rust）与 Android（Compose / Kotlin）共享同一套运行时和协议，行为对齐。
- 插件默认运行在独立于 UI 的插件宿主进程中，第三方脚本崩溃或越权不直接影响主程序。
- 现有 JSON 声明式音源平滑进入新体系；洛雪、MusicFree 只以后续兼容适配器接入。

非目标（第一版不做）：

- 不允许插件自带 HTML、WebView 页面或平台原生视图模块。
- 不开放任意文件路径、系统凭据、主程序密钥。
- 不强制插件签名，永不建设插件市场（含官方市场与社区插件索引/商店）。
- 不在第一版实现洛雪兼容适配器。

## 2. 已锁定决策

| 主题 | 决策 |
| --- | --- |
| 平台范围 | 第一版直接按通用插件平台建设，而非只做音源插件 |
| 主协议 | 原生插件协议优先；洛雪 / MusicFree 只做兼容适配器 |
| JS 引擎与跨端 | 共享 Rust + QuickJS（`rquickjs`），桌面直接调用，Android 通过 JNI / UniFFI 薄封装 |
| 进程隔离 | 独立插件宿主进程；单宿主进程承载多插件，每插件独立 QuickJS Runtime / Context |
| 插件 UI | 插件 JS 声明宿主原生组件树，宿主用 GPUI / Compose 渲染 |
| UI 挂载 | 允许任意宿主插槽与全局浮层，但由宿主 overlay 层和强制保护机制约束 |
| 安装与信任 | 本地导入（文件夹 / zip）+ 权限确认；安装与启用分离；签名后置 |
| 宿主能力 | 业务能力域全开放，按域读写分离、高危权限单列、逐项授权可撤销 |
| 系统边界 | 不开放任意文件路径、系统凭据、主程序密钥；文件只能经宿主选择器或用户授权目录 |
| 凭据 | 每插件独立受管凭据库；不能读取主程序账号或其他插件数据 |
| 存储 | 宿主管理的插件命名空间存储 + `schemaVersion` + 迁移钩子 |
| 协议版本 | manifest 声明 `apiVersion`；宿主支持当前与上一大版本兼容窗口 |
| 后台运行 | 启用后允许后台任务；应用运行期常驻，Android 依赖系统允许的前台服务 / WorkManager |
| UI 样式 | 插件只能使用宿主语义组件与设计 token，不允许原始色值、CSS 或像素绘制 |
| 插件模块 | 单文件 ES Module + 宿主虚拟模块 `mytranscript`，不解析 npm 依赖 |
| 命令与事件 | 统一命令与订阅 API；由宿主决定命令呈现、快捷键绑定与事件授权 |
| 现有 JSON 音源 | 统一插件清单，以 `runtime: declarative / quickjs` 区分 |
| 洛雪适配器 | Phase 2 接入，第一版先跑通原生协议和运行时 |

术语与决策记录见 `GLOSSARY.md` 与 `docs/adr/0001`–`0003`。

## 3. 总体架构

```text
┌──────────────────────────────┐
│ UI 进程                       │
│  Windows: GPUI (Rust)        │
│  Android: Compose (Kotlin)   │
│  - 页面 / 组件渲染            │
│  - 用户意图 / 权限确认        │
└──────────────┬───────────────┘
               │ 本机 IPC（宿主协议）
┌──────────────▼───────────────┐
│ 宿主能力代理（主程序侧）       │
│  - PluginManager             │
│  - 清单 / 版本 / 安装 / 启用   │
│  - 权限授权与撤销             │
│  - 插件存储 / 凭据库          │
│  - 业务能力域：书库、转写、播放器、│
│    设置、网络、命令、事件        │
│  - UI 组件树校验与渲染分发      │
└──────────────┬───────────────┘
               │ 版本化 RPC 协议
┌──────────────▼───────────────┐
│ 插件宿主进程                   │
│  - 进程生命周期 / 看门狗        │
│  - 每插件独立 QuickJS Runtime  │
│  - 调用调度 / 超时 / 内存限制   │
│  - 日志与健康状态               │
└──────────────────────────────┘
```

### 3.1 平台落地

- **Windows**：GPUI 主进程启动插件宿主子进程；两者通过本机命名管道或 stdio 传输长度前缀 JSON-RPC 消息。宿主进程重启不重启主窗口。
- **Android**：独立 `Service` 运行在 `:plugin_host` 进程，加载共享 Rust 动态库（QuickJS + 运行时），通过 Binder / 本地 socket 与 UI 主进程通信。主进程仍负责权限弹窗、存储和业务域能力代理。
- **共享 crate**：
  - `mt-plugin-protocol`：清单、权限、RPC 消息、组件树 DTO、错误码；只依赖 `serde`，可被桌面、Android JNI 和 `mt-core` 共用。
  - `mt-plugin-runtime`：QuickJS 封装、context 生命周期、调用调度、限制与看门狗。
  - `mt-plugin-host`：插件宿主进程入口；桌面为二进制，Android 为 `cdylib` + JNI 导出。
  - 主程序侧 `PluginManager` 可在 `crates/mt-plugin-manager` 共享实现，平台只提供 UI、数据库、网络和加密适配器。

### 3.2 进程内模型

- 一个插件宿主进程承载当前应用实例的全部启用插件。
- 每个插件一个独立 QuickJS `Runtime` + `Context`，运行在宿主进程的工作线程上，不共享 JS 堆或全局对象。
- 插件宿主进程不直接打开数据库、密钥和用户文件；所有宿主能力调用都通过 RPC 回到主程序能力代理。
- 主程序能力代理解析并校验调用，再调用平台服务执行。
- 插件运行异常只销毁对应 QuickJS Runtime 并标记该插件不健康；插件宿主进程崩溃时主程序重启宿主进程并重新加载启用插件，连续失败则自动停用并提示。

## 4. 插件包与清单

插件包是文件夹或 zip：

```text
my-plugin/
  manifest.json      # 插件清单
  main.mjs           # runtime=quickjs 时的入口；declarative 可省略
  assets/            # 可选：图标、语言包等静态资源
```

`manifest.json` 概念字段：

```json
{
  "manifestVersion": 1,
  "id": "com.example.radio",
  "name": "示例电台",
  "version": "1.0.0",
  "apiVersion": "1",
  "runtime": "quickjs",
  "entry": "main.mjs",
  "permissions": ["network.http", "storage", "credentials", "commands"],
  "compatibility": { "minHostVersion": "0.9.0" }
}
```

- `runtime: "declarative"` 时沿用现有 `audioSource` 声明，不需要 JS 入口。
- `runtime: "quickjs"` 时入口为单文件 ES Module；宿主不安装 npm 依赖，作者需预先打包。
- 清单大小、ID 格式、版本号、入口文件、资源路径和权限列表均由宿主校验。
- 旧版 JSON 音源在升级时自动迁移到统一清单格式；旧数据保留迁移记录，不丢失已安装插件和用户设置。

## 5. 插件协议与 API

### 5.1 作者侧模块

插件入口使用单文件 ES Module；宿主注入虚拟模块 `mytranscript`。概念形态：

```js
export default {
  activate(ctx) {
    ctx.sources.register({
      search: async (query) => {},
      getDetail: async (id) => {},
      getTracks: async (workId, page) => {},
      getStream: async (track, quality) => ({ url: "" }),
    });

    ctx.commands.register({
      id: "sync",
      title: "同步",
      run: async () => {},
    });
  },
};
```

宿主 API 按能力域拆成模块，而不是一个全局对象：

- `sources`：音乐 / 有声书音源的 `search`、`getDetail`、`getTracks`、`getStream`，可选 `getLyrics`、`getCover`、`getPlaylists`。
- `music`：原生音乐首页提供者（清单声明 `music: { "home": true }`，需 `audio.music`、`network.http`、`credentials` 与 QuickJS）；`ctx.music.register({ accounts, loginQr, loginPoll, logout, playlists, playlistTracks, search, lyrics })`，宿主通过 `music.*` 调用命名空间访问。音乐插件只负责账号、歌单、搜索与歌词；播放直链由宿主调用已启用的落雪兼容插件 `sources.getStream` 解析。
- `http`：受控网络请求；支持 GET / POST、headers、query、body、form / formData、超时、取消、响应体上限、`followRedirects`（可 false 手动处理 3xx）与 `responseEncoding: "base64"`（返回 `bodyBase64`，用于二维码图片）；重定向和私网地址逐跳校验，多值 `set-cookie` 以换行拼接。
- `storage`：插件命名空间 KV / 结构化存储，带 `schemaVersion` 与迁移钩子。
- `credentials`：插件专属 Cookie 罐和密钥存储；只能访问自己的命名空间。
- `library` / `transcript` / `player` / `settings`：业务能力域 API，按权限分为 `.read` / `.write`。
- `commands` / `events`：注册命令与订阅宿主事件；事件白名单由宿主公布。
- `ui`：注册页面、设置分区、宿主插槽内容和全局浮层组件树。
- `background`：声明启动、定时或事件触发的后台入口。
- `util`：默认提供纯工具能力（Base64、MD5、AES / RSA、zlib、buffer、时间）；不单独申请数据权限，但仍受运行时限制。

### 5.2 权限模型

权限项按域拆分并区分读写：

- 基础：`network.http`、`storage`、`credentials`、`background`
- 业务数据：`library.read` / `library.write`、`transcript.read` / `transcript.write`、`player.read` / `player.control`、`settings.read` / `settings.write`
- 扩展点：`ui.slots`、`ui.overlay`、`commands`、`events.subscribe`
- 文件：`files.userSelected`（只通过宿主选择器或用户明确授权的目录）

规则：

1. 清单必须声明所需权限；调用未声明或未授权的 API 直接拒绝。
2. 安装 ≠ 启用。首次启用时展示权限清单并逐项确认；高危项（写操作、后台常驻、凭据、设置写入、文件选择）单独展示。
3. 用户可随时撤销权限；撤销后下一次调用被拒绝，依赖该权限的后台任务停止。
4. 主程序账号、系统凭据、主程序密钥、任意文件路径不进入插件权限体系，任何插件都不能通过宿主 API 获取。
5. 所有权限检查在宿主能力代理执行，不依赖插件宿主进程自觉遵守。

### 5.3 协议版本

- 清单声明 `apiVersion`（主版本号）和可选 `minHostVersion`。
- 宿主同时支持当前与上一大版本，旧版本可调用但产生弃用警告；低于兼容窗口的插件拒绝加载并说明原因。
- 宿主升级时先迁移插件注册表、权限记录和插件存储，再启动插件宿主进程。

## 6. 插件 UI

### 6.1 模型

- 插件 UI 是声明式组件树，由插件宿主进程生成，经 RPC 交给主程序；主程序校验后分别用 GPUI 和 Compose 渲染。
- 组件只来自宿主组件目录（页面、分组、列表、文本、输入框、按钮、开关、选择器、图片、进度、徽标等）；不支持 HTML、CSS、自定义字体、原始 RGB 色值、Canvas 或任意像素绘制。
- 样式仅使用宿主语义组件、变体和设计 token；文案使用插件提供的字符串或宿主语言键，所有交互组件必须有可访问性标签。

### 6.2 挂载位置

- 插件可注册独立页面、设置分区，并在宿主公布的任意插槽挂载组件。
- 允许在宿主 overlay 层挂载全局浮层；浮层必须有明确插件归属、关闭入口和可被用户禁用的能力。
- 权限确认、系统标题栏、安全区域与系统弹窗始终由宿主置顶保护，插件不能遮挡。
- 宿主对组件树做结构、深度、节点数、字符串长度和事件权限校验；非法组件树拒绝渲染并记录插件日志。

### 6.3 命令与事件

- 插件通过统一 API 注册命令；宿主决定在命令面板、菜单或插件页面中呈现，并支持用户绑定快捷键。
- 插件不能直接改宿主菜单栏或注册全局快捷键。
- 事件订阅按权限授权；宿主公布事件目录和载荷 schema，插件只接收已订阅且被允许的事件。

## 7. 存储、凭据与网络

- **插件存储**：宿主按插件 ID 命名空间隔离，支持结构化数据、配额和 `schemaVersion`；插件卸载时用户可选择保留或删除数据，宿主负责备份与恢复。
- **插件凭据库**：宿主为每个插件维护独立 Cookie 罐和密钥；加密使用平台安全能力（Windows DPAPI / Credential Manager，Android Keystore 等）。插件不能访问主程序账号 Cookie、系统凭据或其他插件凭据。
- **HTTP**：
  - 网络由宿主能力代理统一执行，插件只拿到请求结果。
  - 生产环境只允许 HTTPS；拒绝回环、私网、链路本地和云元数据地址；重定向逐跳重验。
  - 默认超时、响应体上限、并发数和单主机速率限制集中在共享配置，桌面和 Android 使用同一份默认值。
  - 自动携带的 Cookie 仅限该插件自己的 Cookie 罐。

## 8. 后台运行与生命周期

- 插件启用后随应用启动加载；插件宿主进程在应用运行期常驻。
- Windows：窗口最小化到托盘或失去焦点时继续运行；应用退出时宿主进程退出。
- Android：应用在前台时随应用运行；应用退到后台时，后台任务只能通过前台服务（带通知）或 WorkManager 等系统允许机制运行，不承诺进程被系统回收后永久存活。
- 插件可在清单或 API 中声明启动时、定时、事件触发和手动入口；启用后台权限后才允许后台运行。
- 设置页展示每个插件的运行状态、最近错误、资源占用估算、停用按钮和“停止后台”按钮。
- 应用退出、插件停用或权限撤销时，及时终止对应运行时与后台任务。

## 9. 运行时限制与安全基线

- QuickJS 每插件独立 Runtime / Context；初始默认限制建议：每插件 JS 堆 64 MB、单次宿主调用超时 10 秒、单次 HTTP 默认超时 15 秒、响应体上限 8 MB；具体数值由共享配置定义并在双端测试。
- 宿主进程看门狗监控插件调用和事件循环卡顿；插件连续超时或崩溃后停用并提示。
- 插件日志按插件环形缓冲保存，脱敏凭据和 Cookie；错误在设置页可查看。
- 插件宿主进程使用最小权限运行：
  - 桌面端子进程不继承主程序数据库连接和凭据；
  - Android 端使用独立进程和 Service 边界；虽然同属应用沙箱，插件 JS 仍只能经宿主代理访问能力域。
- 本地未签名插件启用前展示明确警告；签名校验可选，插件市场永不建设。

## 10. 兼容适配器

- Phase 2 先做洛雪适配器：在 QuickJS 插件宿主进程中注入 `globalThis.lx`，把 `lx.request` 映射到宿主 `http`，把 `lx.utils.crypto`、`buffer`、`zlib` 映射到宿主工具；来源、动作、音质按白名单过滤，返回 URL 校验为 `http(s)` 且限制长度。
- 洛雪脚本只覆盖取播放地址；宿主必须为其补充歌曲搜索 / 目录来源，或允许用户从已有歌曲条目触发解析，不把洛雪脚本当作完整音源。
- MusicFree 适配器后续视需求评估；不进入第一版范围。
- 现有声明式 JSON 音源通过 `runtime: declarative` 继续保留快速路径，不强制改成 JS。

## 11. 分阶段落地

### P0：协议与桌面原型

- 建立 `mt-plugin-protocol`、`mt-plugin-runtime`、`mt-plugin-host` 和宿主能力代理最小闭环。
- 支持清单校验、安装 / 启用分离、权限列表、QuickJS ES Module 入口、`sources` + `http` + `storage` + `commands` + `credentials`、最小 UI 组件集。
- Windows 上接入 GPUI 插件页、插件宿主子进程、看门狗和崩溃重启。
- 提供 1 个 JS 示例音源插件，覆盖搜索 → 详情 → 音轨 → 播放地址 → 播放。
- 单测覆盖清单、权限、版本迁移、组件树校验、网络限制；P0 验收通过后再进入 Android。

### P1：Android 对齐与完整能力

- Android 通过 JNI / UniFFI 接入共享 Rust quickjs 运行时，建立 `:plugin_host` 独立进程 Service。
- 补齐全部业务能力域（书库、转写、播放器、设置）、逐项授权与撤销、插件存储迁移、后台触发和状态 UI。
- 统一组件目录在 GPUI 与 Compose 两端逐项对齐；实现任意宿主插槽与受保护全局浮层。
- 完成旧 JSON 音源自动迁移和 Android / Windows 一致性测试。

### P2：兼容与生态

- 洛雪兼容适配器及搜索 / 目录补充方案。
- 插件签名、进程级加固；按需评估 MusicFree 适配器（永不建设插件市场）。

## 12. 验收与测试

- 协议测试：清单元数据、`apiVersion` 兼容窗口、权限校验、RPC 错误码与超时。
- 运行时测试：无限循环、内存超限、异常退出、宿主进程崩溃重启、插件卸载后资源清理。
- 安全测试：越权访问未声明能力、读取其他插件存储、SSRF 私网地址、重定向绕过、浮层遮挡权限弹窗、组件树畸形输入。
- 双端一致性：同一 JS 插件在 Windows / Android 返回相同搜索结果、权限状态与错误分类；UI 组件目录快照一致。
- 性能测试：插件宿主启动时间、空闲内存、单插件堆占用、后台电耗影响（Android）。

## 13. 后续待细化（实现细节，不阻塞方案冻结）

- `manifest.json` 与 `mytranscript` 模块的精确 JSON Schema / TypeScript 类型定义。
- 宿主组件目录、插槽命名规范、事件目录与载荷 schema。
- RPC 帧格式、错误码表、运行时限制默认值。
- 各业务能力域 API 的具体读写方法与分页协议。
- 具体数据库表、插件存储配额、凭据加密实现与迁移脚本。

## 14. 当前实现进度（2026-12-30）

### 已完成

- **共享平台增强**：ZIP 插件包导入（手写解析、防穿越/zip64/加密、体积与深度限额）、旧版 `audio-plugins/*.json` 声明式音源自动迁移与迁移日志、凭据平台加密（Windows DPAPI / Android Keystore / 非 Windows 本地 AES-GCM）、插件日志环形缓冲（每插件 200 条、单条 8 KB）、存储 `schemaVersion` 与 JS `storage.migrate` 自动迁移、宿主传输抽象与嵌入式宿主 `mt-plugin-embedded`（Android 同进程宿主基础）。
- **Android 对齐**：`mt-plugin-android` JNI 桥（交叉编译 `libmt_plugin_android.so`，内置示例插件源码）；`:plugin_host` 独立进程 `PluginHostService` + Messenger 客户端 `PluginHostClient`；`PluginCredentialStore`（AndroidKeyStore AES-GCM）；Compose 设置页「插件平台」区（安装示例 / 导入 ZIP / 启用停用 / 权限勾选 / 卸载 / 日志 / 重启宿主）；`PluginPlatformAudio` 把已启用 JS 音源映射到音源页，支持搜索、详情、解析 HTTPS 直链并播放。
- **桌面接入**：设置页新增「导入 ZIP」；旧 JSON 音源迁移已开启；应用退出显式关闭插件宿主；`plugin_audio` 把插件平台 JS 音源接入音源页搜索 → 详情 → 取直链 → 播放队列，与声明式音源并存。
- **洛雪（LX Music）兼容适配器**：清单 `compatibility.lx=true`（需 `runtime=quickjs`、`network.http` 与 `audio.music/audio.audiobook` 权限）；运行时注入 `globalThis.lx`（`EVENT_NAMES`/`on`/`send`/`request`/`utils.crypto.md5`/`randomBytes`/`buffer`）及 `setTimeout/clearTimeout/setInterval/queueMicrotask/TextEncoder/TextDecoder/btoa/atob/URLSearchParams` 浏览器全局对象；管理器加载时为 LX 脚本补齐 ESM 默认导出，可从插件仓库（默认 `https://github.com/lzoreal/MyTranscript-Plugins`，可在设置页修改）安装已打包的 `compatibility.lx=true` 插件（Android 走 `installZip`，默认停用待授权，稳定哈希 ID 防重复）。应用不再提供本地「导入洛雪脚本」或外部导入音源入口；用户可自行把 LX 脚本封装成插件包并发布到自己的插件仓库。管理器按真实 LX 协议把 `musicUrl/lyric/pic` 的 `info` 发送为 `{ musicInfo, type }`；`search` 由宿主内置公共目录提供（酷我/网易/QQ/酷狗），搜索结果把平台与 `musicInfo` 编成 `lx1.` 不透明 id，`getTracks/getDetail/getStream/getLyrics/getCover` 仅凭 `track.id` 即可还原并调用脚本取链；音质做 `standard→128k/high→320k/lossless→flac/hires→flac24bit` 映射；脚本内的 HTTP 请求与返回的播放/封面地址统一升级为 HTTPS。限制：`utils.crypto.aesEncrypt/rsaEncrypt` 与 `utils.zlib.inflate` 返回明确不支持错误（脚本需自带 crypto-js 等库）。实测通过真实宿主进程加载社区脚本（pdone/lx-music-source 仓库整合、hebijunge 六源合一）：搜索「晴天」→ 取音轨 → 取链得到酷我 HTTPS 直链，Range 请求返回 `206 audio/mpeg`。
- **业务能力域脚手架**：协议新增 `library.*`、`transcript.*`、`player.*`、`settings.*`、`notes.*` 宿主方法；JS `mytranscript` 模块导出对应 API；管理器按域校验 `LibraryRead/Write`、`TranscriptRead/Write`、`PlayerRead/PlayerControl`、`SettingsRead/Write`、`NotesRead` 并转发给可注入的 `HostCapabilityProvider`（已有嵌入式宿主端到端测试覆盖运行期撤销权限被拒）。
- **业务能力域真实提供者**：共享 `SnapshotCapabilityProvider` 保存书库 / 转写 / 设置 / 播放器 / 笔记快照与写命令队列；桌面在 UI tick 中每秒同步 `AppState`，当前单集切换或缓存到达时把转写缓存转为 `{episodeId,audioSeconds,cues}` 快照，并落实播放器控制（play/pause/toggle/next/prev/stop/seek/volume）、设置写入；Android `AppViewModel` 每 2.5 秒经 Messenger 写入主进程快照并拉取写命令，同步阅读页就绪转写行与真实笔记列表，落实全部播放器控制动作与常用设置。
- **后台触发调度（启动/定时/事件）**：清单 `triggers` 校验与 `background` 权限绑定，运行时导出 `triggers.register` 与默认导出 `triggers`，管理器 `pump_triggers` / `emit_event` 负责 startup 仅一次、interval 按秒调度与事件匹配；桌面看门狗每轮推动，Android `:plugin_host` Service 每 15 秒推动并通过 JNI 支持 `nativePumpTriggers` / `nativeEmitEvent`；Service 以 `specialUse` 前台通知常驻，并接入 WorkManager 15 分钟周期唤醒补跑触发器；新增 `AlarmManager` 精确闹钟唤醒（`PluginTriggerAlarm` / `PluginTriggerAlarmReceiver`，按 Rust 侧 `next_trigger_due_ms` 返回的最近周期时间安排，声明 `SCHEDULE_EXACT_ALARM`，无精确闹权限时退化为 `setAndAllowWhileIdle`；Android 设置页未授权时显示「精确闹钟未授权」并提供跳转系统授权页入口）。
- **插件签名校验（可选策略）**：包根 `signature.json` 支持 Ed25519 公钥（64 位 hex）与签名（128 位 hex），签名覆盖除 `signature.json` 外全部文件的排序 SHA-256 摘要；`ManagerConfig.trusted_public_keys` / `require_signature`（默认可用环境变量 `MYT_PLUGIN_TRUSTED_KEYS`、`MYT_REQUIRE_PLUGIN_SIGNATURE` 配置）；运行期信任策略持久化到 `data_dir/trust.json`，设置页「签名信任」可切换强制签名、从公钥文件或 `signature.json` 导入受信公钥、逐项移除；插件卡片展示签名状态（已验证·keyId / 未签名 / 公钥不受信），Android 设置页同样提供「签名信任」区（切换强制签名、导入公钥文件或 signature.json、逐项移除受信公钥，经 JNI `nativeTrustPolicy/nativeSetRequireSignature/nativeAddTrustedKey/nativeRemoveTrustedKey` 共用同一 `trust.json`），Android 插件卡片同样展示签名状态；签名被篡改、公钥不受信或策略要求签名时安装直接拒绝。
- **插件 UI 组件目录与事件回传**：GPUI 与 Android Compose 共享 17 种语义组件的宿主渲染器；插件声明的 `ui.slots` 组件树直接挂载进原生页面槽位，不再提供独立「插件视图/预览 UI」面板。运行时新增 `ui.event`（插件提供 `ui.onEvent(payload)`），管理器校验 `ui.slots` 权限并暴露 `dispatch_ui_event`，槽位内按钮点击 / 开关切换会回传事件并由宿主刷新。
- **桌面槽位事件回传**：GPUI 原生槽位中的按钮 / 图标按钮 / 开关已可点击并回传 `{component, nodeId, event, action/value}`，管理器派发后在下次绘制时重新渲染槽位。
- **MusicFree 兼容适配器**：清单 `compatibility.musicfree=true`（与 LX 互斥，需 `runtime=quickjs`、`network.http` 与 `audio.music/audio.audiobook`）；运行时把 CommonJS 入口包装为 ESM，并将 MusicFree 的 `search/getMediaSource/getLyric/artwork` 映射为宿主 `sources.*`，直链强制 HTTPS；内置 `require` 替身支持 `axios`、`crypto-js`（MD5）、`he`、`js-base64`、`qs`、`buffer`，其它依赖需插件自行打包。
- **宿主插槽与受保护全局浮层**：协议新增 `ui.slots`（`settings.plugins/player.footer/library.header/discover.banner`）与 `ui.overlays`（1–4 条合法标识，需 `ui.overlay` 权限）；管理器提供 `render_slot` / `render_overlays`（仅已启用、QuickJS、已授权且声明的插件，逐个校验渲染结果，失败跳过）。桌面端设置页渲染 `settings.plugins`，发现页顶部挂载 `discover.banner`，播客库页顶部挂载 `library.header`，迷你播放器上方挂载 `player.footer`；窗口内以受保护全局浮层显示插件卡片（固定归属「插件 · 名称」与关闭入口、本次运行隐藏，层级低于权限确认层与标题栏）；Android 设置页插件区渲染 `settings.plugins` 与浮层，并在发现页/播客页/迷你播放条对齐挂载 `discover.banner`/`library.header`/`player.footer`（共用 `HostSlot` 组件，组件事件携带 slot/overlay 后自动刷新）。
- **插件宿主进程加固**：桌面/管理器启动的插件宿主子进程清空继承环境，仅保留系统运行所需变量（`SYSTEMROOT`/`WINDIR`/`PATH`/`TEMP`/`TMP`/`HOME`/语言变量），工作目录固定为宿主程序目录，不继承主程序 stderr；Windows 下以 `CREATE_NO_WINDOW` 启动，退出或 drop 时显式 kill + wait。

- **音乐首页插件（网易云 / QQ 音乐 + 免费音频）**：内置示例 `music-home` 在清单声明 `provides: ["media.home"]`，脚本通过 `providers.register("media.home", ...)` 注册并同时注册 `sources`；宿主插件平台只认识通用 `provides` 角色（方法命名空间 `<role>.*`），不再内置 `music.home` 清单字段、`music.*` 分发或 `installMusicHome` 原生命令，`installBuiltin` 仅按 key 幂等安装随包内置插件并保留启停/授权/数据。插件实现网易云与 QQ 音乐二维码登录/轮询/退出、账号信息、歌单列表与歌单曲目、双平台搜索、官方歌词接口、Internet Archive 免费音频检索/详情/直链，并在入口内嵌落雪（LX）取链内核，由同一插件的 `sources.getStream` 同时处理免费音频与商业曲目（不再依赖独立音源插件；旧版随包安装的 `lx.*` 插件会在媒体插件升级时自动卸载）；`media.home.search` 在 `provider` 基础上新增 `all`，供宿主全局搜索并行聚合网易云、QQ 音乐与免费音频结果，并同时返回歌手（`artists`）与专辑（`albums`）结果（单来源失败不阻塞其他来源，全部失败才报错，宿主将底层网络错误转为一句可行动的提示）；`media.home.artistTracks` / `media.home.albumTracks` 按 `provider + id` 返回歌手热门歌曲或专辑曲目，宿主用同一个播放队列起播详情曲目；QQ 音乐二维码采用二进制响应并以 `data:image/png;base64` 返回，登录走 `ptqrlogin → oauth2 authorize → QQLogin` 获取会话。桌面与 Android 的宿主界面只依赖各自的通用媒体提供者契约（桌面 `services::media::MediaProvider`、Android `feature.media.MediaProvider`），插件实现收在各自适配器（`services::plugin_media`、`PluginMusicProvider`）中；检测到已启用且已授权的 `media.home` 插件时切换为原生音乐首页（平台切换、扫码登录/二维码展示、歌单、原生搜索），旧音源页过滤声明了 `provides` 的插件避免重复出现。点击商业曲目由宿主调用同一音乐首页插件 `sources.getStream` 取链后进入原生播放队列；桌面原生播放器覆盖层与 Android 原生音乐播放页展示封面首字、标题/歌手、进度、播放控制与同步歌词（宿主解析 LRC 并按播放进度高亮当前行）。插件摘要 JSON 暴露 `provides` / `lxCompat` 字段；内置插件随宿主自动幂等安装升级，插件设置页不再提供音乐专用安装入口。应用不再内置任何音源清单，也不再提供音源开关/音源管理；插件仓库只发布整合后的 `music-home` 一个插件包。

### 待做

- 示例 Internet Archive 在线接口在当前网络环境不可直连，真实在线链路由需在可访问网络补验；离线嵌入式/单元测试已覆盖。
- 网易云 / QQ 音乐真实账号扫码登录后的歌单链路仅用公开接口形态与二维码生成验证，需真实账号扫码复核；QQ 曲目在部分落雪源上可能取链超时，需继续观察并在界面给出可切换/重试反馈。
## 15. nsh 端插件平台实现（2026-01-01）

nsh 端在 `nsh/src/plugins/` 独立重写完整插件平台 TS 层（模块说明见 `nsh/src/plugins/README.md`），与 Rust 协议 / 包格式保持同构：

- **协议与权限**：版本规范化（缺段补全、去掉构建元数据与前导 `v`、上限 20 字符）、`apiVersion` 当前 / 上一大版本兼容窗口、20 项权限目录与高危标记；启用前必须确认全部声明权限，支持逐项授予 / 撤销，撤销后受权调用立即被拒绝，依赖权限的首页插槽停止渲染；同 id 更新保留授权交集并在新增权限时要求重新确认。
- **本地导入与签名**：无第三方依赖的纯 TS ZIP / raw DEFLATE 解析（对齐 Rust 限额与拒绝规则）、Ed25519 包签名与受信公钥策略、洛雪 `.js` 头元数据包装为 `runtime=quickjs` 的 `compatibility.lx` 清单；支持 `.zip` / manifest JSON / `.js` 三类本地导入；开启强制签名后仅接受带受信签名的 `.zip`。
- **注册表与迁移**：独立持久化键 `myt.nsh.plugins.v1`（`schemaVersion: 1`，含信任策略）；启动时自动迁移旧 `myt.nsh.state.v1` 的插件数组并同步内置清单；内置 `myt.deep-night-radio`、`myt.world-news`（声明式首页插槽）与 `music-home`（QuickJS + `media.home` 清单）。
- **运行时与契约**：`PluginRuntime` 接口 + 声明式运行时 + QuickJS 降级实现（不可用时拒绝启用，显示“需 QuickJS 运行时”）；`registerQuickJsRuntime` 提供原生 QuickJS 注入点，`createPluginHostApi(pluginId)` 暴露 `providers.register` / `sources.register` / `authorize`；`providers` 注册表与 `media.home` 契约（账号、二维码登录、歌单、搜索、歌手 / 专辑曲目、歌词、流解析）带权限校验与错误清洗；声明式音源宿主抓取强制 HTTPS / 超时 / 响应上限，`sources.getStream` 统一校验 HTTPS 播放地址。
- **页面与边界**：Plugins 页重做为列表 + 权限标签（点击切换、高危标注）+ 显式 46×28 开关 + 本地导入及内联错误 + 首次启用权限逐项确认面板 + 本地插件移除确认 + 空态 / 运行时错误；**不建设在线插件市场 / 商店 / 仓库索引 UI**，仅保留本地导入与扩展能力。
- **测试**：`core.test.ts`（协议 / 清单 / 权限 / 声明式）、`packaging.test.ts`（base64 / inflate / ZIP / Ed25519 / LX）、`platform.test.ts`（生命周期 / 权限流 / 注册表 / 运行时注入 / 声明式抓取 / `media.home` / 签名导入）、`PluginsPage.test.tsx`（导入 JSON / ZIP / LX、权限确认与撤权、移除确认、持久化恢复、旧状态迁移）。
