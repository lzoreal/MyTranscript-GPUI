# MyTranscript nsh 全量迁移：第二轮并行工作流计划

基线：`main` = `bfdb27a7`（第一轮 core/plugins/content/ai/themes/android 已合并，126 项测试通过，Windows/Android/Web 产物已构建）。
目标：完成第一轮剩余的原生能力、桌面高级特性、媒体解码、AI 学习收尾、稳定性与多平台安装包，使「全量迁移到 nsh」真正闭环。

## 通用并行规则

1. 每个工作流在独立 git worktree 工作；只改自己的 worktree，不切换/不修改 `D:\gpui-probe` 主工作区，不 push，不 merge 到 main。
2. 每个独立功能点完成即 commit，提交信息带 `[nsh/<stream>]` 前缀；保持工作区可构建、测试通过。
3. 遵守 nsh 响应式规则（见 `docs/NSH_MIGRATION.md` 第 5 节）：组件返回渲染函数；输入框/滑杆不要放在随输入重建的组件体；列表用 JSX `.map`；不给 JSX 传 `key`；Switch/Slider 显式宽高；高频状态只让叶子组件订阅。
4. UI 冷淡极简：去装饰细线/边框/分隔线/密集波形；文案只留状态、功能标签、错误/确认提示与 tooltip；动效克制 180ms；减少动效为 0。
5. 永不建设插件市场（含官方/社区索引/商店），只做本地导入与扩展；保留第三方歌词/EPG/在播元数据/电台目录接口，不接 COOL 回听接口。
6. 不提交令牌、Cookie、机器路径、用户隐私；不 push。
7. 完成后在对话中给出：改动清单、每个 commit、改动文件、验证命令与结果、当前进度、待做、自主设计决策与备选。
8. 通用验证（各自 worktree 的 `nsh/` 下）：
   ```powershell
   $env:Path = "$env:LOCALAPPDATA\nsh\bin;$env:Path"
   nsh check
   nsh test
   ```
   多流并行时设置独立 `CARGO_TARGET_DIR`（如 `D:\gpui-target-<stream>`），避免 target 锁竞争；只有明确分配给该流的构建才重跑全量打包。

## 工作流 1：QuickJS 插件原生执行（worktree `D:\gpui-worktrees\quickjs`，分支 `nsh/stream-quickjs`，前缀 `[nsh/quickjs]`）

- 让 `runtime: "quickjs"` 插件真正执行：优先在 `nsh/ext/myt-core` 增加基于 `mt-core` / rquickjs 的 nshm 原生运行时接口（评估是否可直接在 `PluginRuntime` 注入）；或复用 nsh 自身 JS 运行时实现可用适配器，但必须能加载插件 `files[entry]`、注入 `createPluginHostApi(pluginId)` 的 `providers.register` / `sources.register` / `authorize`，支持 activate / deactivate / invoke、错误回传与超时。
- 在应用启动时调用 `registerQuickJsRuntime(...)`（仅当运行时可用；Web/不支持平台保持清晰降级或纯 JS 回退）。
- 增加测试：本地导入一个真实 QuickJS 清单插件 → 启用 → 调用 `media.home.search` / `sources.getStream` → 返回结果；权限撤销后拒绝；错误插件不崩进程。
- 更新 `nsh/src/plugins/README.md`、`docs/NSH_MIGRATION.md` 的 QuickJS 章节；至少 `nsh check`、`nsh test` 全过；如可承受再构建 Windows 包验证。
- 不要改插件市场相关（禁止建设），不要动 Android 专属构建（由 platforms 流处理）。

## 工作流 2：桌面高级特性与自动更新（worktree `D:\gpui-worktrees\desktop2`，分支 `nsh/stream-desktop2`，前缀 `[nsh/desktop2]`）

- 自动更新：接入 `nsh/updater`（`checkForUpdate` / `downloadUpdate` / `installAndRestart` / `installOnQuit` / `promptForUpdate`），在「关于」或设置页提供检查更新、进度/错误状态与安装提示；配置/文档说明 nsh.json updater 源与签名要求；保留无更新源时的明确降级（不伪造成功）。
- 原桌面全局快捷键补齐：`Ctrl+Alt+M` 标记此刻、`Ctrl+Alt+E` 摘录、`Ctrl+Alt+H` 悬浮字幕窗；接到 store 的当前播放时间/AI 摘录或转写摘录逻辑，窗口显示/隐藏有状态反馈。
- 悬浮字幕窗、桌面壁纸 WorkerW、SMTC：先读 nsh `desktop.d.ts` 与现有 Rust `src/` 参考，评估 nsh 0.12 API 能否直接实现；能实现则实现并测试，不能实现则定义清晰 `src/desktopNative.ts` 契约/适配器（native 可用时调用、否则 no-op 降级）、列出所需 nsh/原生 API 缺口与后续接入点，不能伪称已实现。
- 更新 `docs/NSH_MIGRATION.md` 对应章节；`nsh check`、`nsh test` 全过；不破坏既有菜单/托盘/快捷键测试。

## 工作流 3：ASR 与音视频解码（worktree `D:\gpui-worktrees\media`，分支 `nsh/stream-media`，前缀 `[nsh/media]`）

- 盘点原 `src/asr.rs`、`src/audiograph.rs`、`src/video.rs`、`crates/mt-core`、`crates/mt-mobile` 中音频/视频/ASR/字幕相关实现与现有 Android 原生能力。
- 选定并实现迁移路径：优先通过 `nsh/ext/myt-core` nshm 暴露可复用的 Rust 能力（音频图/波形/采样、视频解码或帧提取、ASR 接口），或在 TS 侧实现纯逻辑/流式适配层并对原生依赖定义清晰可注入接口；必须提供真实可调用 API 与错误状态，不允许用假数据冒充识别结果。
- 在 `nsh/src/` 新增对应模块（如 `media/audio.ts`、`media/video.ts`、`media/asr.ts` 或 `transcript/asr.ts`）与单测；把播放器/转写页需要的能力接入（无模型/无解码器时明确提示缺少的能力，不静默失败）。
- 更新 `docs/NSH_MIGRATION.md` 与必要 README；`nsh check`、`nsh test` 全过。如涉及 Rust 扩展，至少验证 Windows 侧 `nsh check` + `nsh test src/core-native.test.ts`；Android 交叉编译留给集成阶段。

## 工作流 4：AI / 学习 / 转写收尾（worktree `D:\gpui-worktrees\ai2`，分支 `nsh/stream-ai2`，前缀 `[nsh/ai2]`）

- 按 `docs/nsh-rewrite/workstream-ai-capabilities.md` 的未接项补齐界面与数据：
  1) 年度回顾接入真实收听历史（使用 store 的 history/播放记录聚合，无真实数据时才显示明确标注的示例）；
  2) 转写文档持久化（Storage `mt.nsh.transcript`）与文件选择导入字幕（`.vtt` / JSON）；
  3) 跨集问答资料库 UI（使用现有 `searchLibrary` / `askLibrary`，明确空态/来源）；
  4) 智能规则界面（列表/开关/优先级/应用排序或过滤）；
  5) 说话人重命名 UI、词条点击词典 UI、知识库导出入口；
  6) 分享卡片 PNG 输出：优先用 nsh 可用的画布/图像导出能力，否则保留 SVG 并明确边界；
  7) 广告扫描结果接入播放器跳过/标记（可配置开关，默认不误跳过）。
- 保持现有页面测试与 126 项测试全过，新增流程测试；更新 `docs/nsh-rewrite/workstream-ai-capabilities.md` 状态表；`nsh check`、`nsh test` 全过。

## 工作流 5：稳定性、性能与 QA（worktree `D:\gpui-worktrees\qa`，分支 `nsh/stream-qa`，前缀 `[nsh/qa]`）

- 修复 `syncRuntimeTheme` 与 `MusicHome.loadHome` 在 effect 内写信号导致的 debug 警告（改为事件写入/`computed` 等正确方式），确保 `nsh test` 不再刷该警告。
- 优化 `LyricsView` 高频 tick 下当前行重算：派生只含当前行索引的 computed/信号，减少不必要的整段歌词重建。
- 检查全量测试稳定性、补充回归测试；执行 `nsh check`、`nsh test`；在 Windows 上做一次 `nsh package --target windows` 冒烟启动（短启动检查进程存活/标题，不提交 dist），记录结果。
- 如本机已有 Android 设备/模拟器（`adb devices`），用现有 `D:\gpui-probe\nsh\dist\android\MyTranscript.apk` 做安装启动冒烟；没有设备则明确记录未执行，不伪造。
- 输出 `docs/nsh-rewrite/qa-report.md`（问题、修复、命令、结果、剩余风险），更新 `docs/NSH_MIGRATION.md` 性能/告警章节。

## 工作流 6：多平台打包与 CI（worktree `D:\gpui-worktrees\platforms`，分支 `nsh/stream-platforms`，前缀 `[nsh/platforms]`）

- 补齐 `.github/workflows` 全端打包/测试工作流：Windows（Inno Setup 安装器）、Android（JDK/SDK/NDK/Rust Android targets/libclang/ASCII 工具链或 ubuntu 交叉编译）、Web（wasm32 + clang + QuickJS 构建）、Linux（GTK 依赖 + `nsh package --target linux`）、macOS（`nsh package --target macos`）、iOS（`--target ios` / simulator，说明签名/Provisioning Profile 需求）。工作流需可配置 secrets（Android keystore、Apple 证书、Windows 签名），无 secrets 时明示跳过签名产物。
- 编写/完善跨平台打包脚本与文档 `docs/nsh-rewrite/packaging.md`：各 target 前置依赖、环境变量、签名与 notarization、产物清单与校验。
- 评估并按 nsh 支持情况补齐 Linux/macOS/iOS 平台适配缺口（菜单/字体/文件对话框/音频会话/移动权限/深链接/后台播放桥接），实现可测试的适配层或明确 API 缺口清单，不能伪称已完成安装包。
- 若本机可实际构建 Linux 包则产出；本机为 Windows，无法产出的 macOS/iOS 安装包明确记录需在对应 runner 执行。保持 `nsh check` 与已有测试通过，更新 `docs/NSH_MIGRATION.md` 平台打包章节。
