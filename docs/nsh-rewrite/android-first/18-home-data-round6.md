# 工作流 2：android6-home-data（首页回顾/数据模块补齐）

## 路径
- worktree：`D:\gpui-worktrees\android6-home-data`
- 分支：`nsh/android6-home-data`
- 可改：`nsh/src/android/home/AndroidHomePage.tsx`、`HomeModulesSheet.tsx`、`modules.ts`、新增 `nsh/src/android/home/dataModules.tsx`（及同目录纯数据辅助文件）、新增测试文件
- 不要改：`nsh/src/android/home/AndroidSearchPage.tsx`、`adapters.ts`、`components.tsx`、`nsh/src/store.ts`、其他页面/设置/底栏/宿主；不要改共享 `TabId`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN6.md`、`docs/nsh-rewrite/android-first/REPORT5.md`
- 旧基准（只读）：`android/app/src/main/java/com/myt/cover/data/HomeModule.kt`、`data/HomeLayoutRules.kt`、`theme/expressive/ExpressiveHomeModules.kt`、旧首页相关数据/回顾实现（按模块名搜索 Heatmap/Milestone/Categories/Achievements/YearMonths/RandomPick）
- 现有实现（只读参考）：`nsh/src/android/home/modules.ts`、`AndroidHomePage.tsx`、`HomeModulesSheet.tsx`、`nsh/src/android/home/*` 与真实收听/学习/统计模块（`store.ts`、study/vocab/listening/year review 等）

## 要求
1. 对照旧 `HomeModule` 枚举，把当前未迁移的 6 个回顾/数据模块补齐到现有 `home/modules.ts` 的模块体系：
   - `Heatmap`（收听/学习热力图）、`Milestone`（里程碑）、`Categories`（分类分布/偏好）、`Achievements`（成就）、`YearMonths`（年度月份回顾）、`RandomPick`（随机回顾/随机推荐）。
   - 保留现有 14 个模块与默认顺序/显隐/变体/固定 Hero 语义，旧用户已有持久化配置需兼容迁移（新增模块按旧版默认可见性/顺序规则合并，不覆盖用户已设置的既有模块配置；具体默认策略对照旧 `HomeModule.defaultOn` 与 `HomeLayoutRules` 并说明）。
2. 全部使用真实可验证数据：读现有 store/study/listening/统计/年度回顾等模块导出的数据；无数据时显示真实空态（不伪造数字/列表），错误/加载状态如实展示，不写死假统计。若某个旧模块依赖的数据在新架构确实不存在，先查清可用来源，用真实可推导数据实现；实在无法实现的部分明确记录缺口，不要用假数据占位。
3. 在 Android 首页按当前模块配置真实渲染这些模块，视觉沿用冷淡极简主题 token（palette/字号字重/留白，不加装饰细线/边框/噪音），支持亮暗主题，testID 规范命名 `android-home-...`。
4. `HomeModulesSheet` 中这些模块可被真实开关/排序/选择已有变体（沿用现有 `modules.ts` 规则 API，不另起一套配置存储）；配置改动即时反映到首页并持久化。
5. 新增测试覆盖：模块定义/默认合并与旧配置迁移、持久化读写/脏数据归一化、真实数据计算（含空数据）、首页按配置渲染新增模块与浮层可开关。可复用现有 testing 工具；测试放新增文件（不要大改既有测试，除非新增模块改变默认数量导致必要断言更新，如有请在汇报说明）。
6. 跑一次 `nsh check` 和少量定向测试，不跑完整套件。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test、不改旧 `android/`。
- commit 前缀 `[android6/home-data]`；最终汇报 commit、修改文件、6 个模块各自数据来源与空态、默认/迁移策略、测试与检查结果。
