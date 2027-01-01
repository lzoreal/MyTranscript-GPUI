# 工作流 4：android6-downloads-net（Android 网络类型宿主桥与下载 Wi-Fi 限制修复）

## 路径
- worktree：`D:\gpui-worktrees\android6-downloads-net`
- 分支：`nsh/android6-downloads-net`
- 可改：`nsh/android-host/**`（Kotlin 源码、单测、`build.ps1` 如需、重建 `prebuilt/nsh-android-host.aar`）、`nsh/src/platform/android.ts`、`nsh/src/android/library/state.ts`、`nsh/src/android/library/AndroidDownloadsPage.tsx`、对应既有 `src/platform/android.test.ts` 与新增测试文件
- 不要改：`nsh/App.tsx`、`nsh/src/store.ts`、其他页面/设置/路由；不要改旧 `android/`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN6.md`、`docs/nsh-rewrite/android-first/REPORT5.md`
- 参考（只读）：
  - `nsh/android-host/host/src/main/java/com/myt/nshhost/HostRuntime.kt` 的桥方法注册与 `HostPermissionActivity`/其他 host 类写法、`android-host` 现有 Kotlin 单测与 `build.ps1`
  - `nsh/src/platform/android.ts` 的 `callAndroidHost`/`probeHost`/状态接口与测试模式
  - `nsh/src/android/library/state.ts` 574-937 行下载逻辑（`wifiState` 当前只读 `navigator.connection.type`，WebView 可能 unknown 导致 `wifiOnly` 误取消）
  - `nsh/src/android/library/AndroidDownloadsPage.tsx` 下载设置/状态 UI
  - 旧 Android 下载/网络限制实现（`feature/downloads/**`、网络路由相关只读）

## 要求
1. Android 宿主新增真实网络类型查询（桥方法如 `myt.android.network.status` 或与现有命名一致的方法，先对齐 `HostRuntime` 命名规范）：
   - 使用 `ConnectivityManager` + `NetworkCapabilities` 判断当前默认网络：`wifi`（含 ethernet 可归为 wifi/unmetered 并说明）、`cellular`、`other`、`unknown`/不可用；Android 版本兼容处理（API 级别/权限缺失返回 unknown，不崩溃）；不得申请不必要的新权限（`ACCESS_NETWORK_STATE` 如 Manifest 已有则复用，没有则按需添加并说明）。
   - 同时返回 `metered`/`validated` 等布尔如易得，但接口最少包含 `kind`；写清 Kotlin 单测（纯规则解析可测，不依赖真机）。
   - 运行 `pwsh -File nsh/android-host/build.ps1 -Tests` 重建并更新 `prebuilt/nsh-android-host.aar`（及 `kotlin-stdlib.jar` 若脚本产出），记录重建前后 AAR 字节数与 Kotlin 单测结果。
2. `src/platform/android.ts` 新增 `networkStatus()`（真实签名自行设计并导出）：宿主可用时调用桥并归一化 `wifi/cellular/other/unknown`，宿主不可用/调用失败返回 `unknown`，不抛异常；更新 `android.test.ts` 既有 mock 覆盖（保持旧测试通过）。
3. 修复 `library/state.ts`：
   - `wifiState()`（或重命名内部函数）在 Android 宿主可用时优先使用 `networkStatus()`；非宿主/Web 回退 `navigator.connection.type`；返回值映射为现有三态/扩展枚举，保持下载逻辑清晰。
   - 当 `wifiOnly` 开启：真实 `cellular`/`metered` 明确拒绝并提示；`wifi` 放行；真正 `unknown` 时保持保守取消（现有安全语义）但提示「无法确认当前网络」；`other` 视为非 Wi-Fi 拒绝或按 metered 处理（写明决策）。
   - 重试 `retryDownload` 同样使用统一网络判定，避免重复逻辑。
   - 不破坏现有下载、暂停、续传、删除、完成记录与测试（现有 `library-state.test.ts` 如依赖 navigator mock 需保持通过）。
4. `AndroidDownloadsPage.tsx` 在下载设置区域显示当前网络类型/仅 Wi-Fi 提示（真实状态，如「当前网络：Wi-Fi / 移动网络 / 未知」），刷新时机合理（进入页面/下载操作前后），沿用现有视觉 token 与 testID 规范。
5. 新增测试覆盖：宿主网络状态映射（wifi/cellular/other/unknown/桥失败）、下载 Wi-Fi 限制放行/拒绝/unknown 保守、Android 宿主可用时不再依赖 navigator；页面显示当前网络。测试放新增文件，可更新范围相关旧测试。跑一次 `nsh check` 和少量定向测试，不跑完整套件。

## 约束
- 不 push、不 merge、不调用子 agent、不构建 APK/桌面安装包、不跑完整 nsh test、不改旧 `android/`。允许且必须重建 Android 宿主 AAR 并运行其 Kotlin 单测；不要运行 `nsh package`。
- commit 前缀 `[android6/downloads-net]`；最终汇报 commit、修改文件、桥方法与权限、AAR 字节数前后、网络判定/拒绝决策、测试与检查结果。
