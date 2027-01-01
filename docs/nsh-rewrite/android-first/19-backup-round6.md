# 工作流 3：android6-backup（设置页本地备份与恢复）

## 路径
- worktree：`D:\gpui-worktrees\android6-backup`
- 分支：`nsh/android6-backup`
- 可改：`nsh/src/android/settings/AndroidSettingsPage.tsx`、新增 `nsh/src/android/settings/backup*.ts(x)`、新增测试文件
- 不要改：`nsh/src/platform/android.ts`、`nsh/src/store.ts`、`nsh/src/android/library/state.ts`、其他页面/宿主/路由；不要改共享 AI 状态实现（只读导入）
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN6.md`、`docs/nsh-rewrite/android-first/REPORT5.md`
- 旧基准（只读）：`android/app/src/main/java/com/myt/cover/feature/settings/BackupSyncController.kt`、`data/SyncSnapshot.kt`、`data/SyncCodec.kt`、`data/BackupRules.kt`、旧设置页数据/备份 UI（`ExpressiveSettings*.kt`）
- 新参考（只读）：`nsh/src/android/settings/AndroidSettingsPage.tsx`、`nsh/src/platform/android.ts` 的 `saveFile`/`pickFiles`/`shareText` 与返回类型、`nsh/src/android/settings/system*.ts(x)`、store 中持久化数据（订阅 `podcastSubscriptions`、`followed`/`favorites`/`history`、收听/学习记录、设置/偏好等，先核对实际导出与 Storage 键）

## 要求
1. 实现纯规则/编解码模块 `settings/backup.ts`（可拆多文件）：
   - 定义版本化快照格式（`schemaVersion`、导出时间、应用标识、数据分区）；只包含用户数据：播客订阅（含 RSS 信息与已读/播放进度等可恢复字段）、收藏/关注/历史、收听记录、学习/生词/阅读等已有状态、受支持的用户偏好；不导出凭据/密码/令牌等敏感信息（明确跳过并说明）。
   - `exportSnapshot()` 从真实 store/状态构建 JSON 文本；`parseSnapshot(text)` 严格校验 JSON/版本/字段类型/数组上限，返回明确错误信息；`applySnapshot(snapshot)` 只合并/恢复合法数据并触发对应持久化，绝不因导入把当前数据清空或写入脏值；版本不支持/部分字段非法时给出可理解错误或逐项校验失败清单（设计并说明策略，优先「整体校验通过才应用」）。
   - 按旧 `BackupRules`/`SyncCodec` 尽量对齐数据覆盖范围，但只实现当前新架构真实存在的数据；不迁移 WebDAV 远端服务（记录为后续缺口即可），本轮聚焦本地文件导出/导入。
2. 在 `AndroidSettingsPage.tsx` 增加「数据与备份」真实分区（如已存在类似入口则整合，不重复堆叠）：
   - 显示当前可备份数据概况（如订阅数、收藏数、历史条数等真实计数）。
   - 「导出备份」：构建快照后通过 Android 宿主 `saveFile({name, mime:"application/json", text})` 保存为 `MyTranscript-backup-YYYYMMDD-HHmm.json`；宿主不可用时使用现有可用降级（如 `shareText` 或 nsh 文件保存，如都不可用如实提示不可用，不伪造成功）；显示保存成功/取消/失败真实结果。
   - 「导入备份」：通过 `pickFiles({ multiple:false, mimeTypes:["application/json","text/*"], maxBytes: ... })` 读取文本（注意 Android 宿主返回 `text` 可能需要 base64/大小限制，按真实接口处理），校验通过后应用并给出恢复数量/错误；校验失败不改变现有数据；操作中禁用重复点击。
   - 交互沿用冷淡极简主题 token，不新增装饰边框/分隔线；所有状态用 testID 可测。
3. 新增单测覆盖：快照导出包含真实数据且不含敏感字段、解析拒绝非法 JSON/未知版本/错误类型、应用快照恢复真实状态并持久化、部分非法数据不破坏现状、计数概况；页面交互测试覆盖导出成功/取消/失败与导入成功/非法文件提示（mock 宿主桥）。测试放新增文件。
4. 跑一次 `nsh check` 和少量定向测试，不跑完整套件。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test、不改旧 `android/`。
- commit 前缀 `[android6/backup]`；最终汇报 commit、修改文件、快照覆盖字段/跳过敏感字段、校验与失败策略、交互结果、测试与检查结果。
