# 工作流 1：android7-dock-tabs（底栏四页签全量对齐：播客/电台/发现/音乐）

## 路径
- worktree：`D:\gpui-worktrees\android7-dock-tabs`
- 分支：`nsh/android7-dock-tabs`
- 可改：`nsh/src/store.ts`（仅 `TabId`/`ScreenId`/导航函数等导航相关必要修改，不动播放/数据逻辑）、`nsh/src/android/shell/**`、`nsh/src/android/shell/routes.tsx`、`nsh/src/android/shell/navigation.test.ts`、`nsh/src/android/shell/dockConfig.test.ts`、`nsh/src/android/tests/android5-dock.test.tsx`、受底栏结构影响的既有测试（`android-content.test.tsx`、`android-navigation.test.tsx`、`android-shell.test.tsx`、`android-player.test.tsx`、`settings-system.test.tsx`、`android5-ai-about.test.tsx` 等按需最小更新），以及新增测试文件
- 不要改：`nsh/App.tsx`、`nsh/src/platform/**`、`nsh/src/android/home/AndroidHomePage.tsx`、`nsh/src/android/home/AndroidSearchPage.tsx`、`nsh/src/android/settings/AndroidSettingsPage.tsx`、`nsh/src/android/player/AndroidRadioPage.tsx`、`nsh/android-host/**`、其他页面内容实现（如确需极小入口适配，先在汇报中说明并保持最小 diff）
- 先读：`docs/nsh-rewrite/PLAN7.md`、`docs/nsh-rewrite/PLAN6.md`、`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/android-first/REPORT5.md`
- 旧基准（只读）：`android/app/src/main/java/com/myt/cover/data/DockLayoutRules.kt`、`theme/expressive/ExpressiveDockConfig.kt`、`ExpressiveDockMenu.kt`、旧 `ExpressiveShell`/导航/发现模块开关/插件音源可用性处理
- 现实现（参考）：`nsh/src/store.ts` 中 `TabId`/`ScreenId`/`tab`/`screen`/`navigateTab`/`goBack`；`nsh/src/android/shell/{navigation.ts,AndroidShell.tsx,AndroidDock.tsx,dockConfig.ts,dockStore.ts,DockConfigSheet.tsx,routes.tsx}`；`nsh/src/android/settings/AndroidMePage.tsx`；现有 shell/dock 测试

## 要求
1. 对齐旧底栏模型（`DockItem = Home("播客"), Radio("电台"), Discover("发现"), Music("音乐")`）：
   - 扩展 `TabId` 支持 `discover`、`music`（且保留 `library`、`me` 作为可由顶栏「我的」/其他入口进入的页面状态，但**不再出现在底栏与底栏配置中**）；`DockItem` 类型只包含 `home/radio/discover/music`，默认顺序 `home,radio,discover,music`，`home` 固定不可隐藏，默认全可见、搜索钮默认开。
   - `ScreenId` 需要新增可直接渲染为 tab 的 `main:discover`/`main:music` 映射：`renderAndroidRoute` 中 `main:discover -> AndroidDiscoverPage`、`main:music -> AndroidMusicHomePage`；`main:home -> AndroidHomePage`、`main:radio -> AndroidRadioPage`；保留 `main:library`、`main:me` 路由可渲染。现有 `"android-discover"`/`"music"` standalone 路由保留兼容，不破坏已有 `openScreen("android-discover")`/`openScreen("music")` 调用；`navigateTab("radio")`/`navigateTab("me")` 等旧调用继续有效。
   - 可用性与旧规则同构：`discover` 跟随发现模块可用开关（先查清新架构真实可用的设置/开关来源；若发现模块当前没有真实开关，定义基于现有真实配置的可用判断，不能写死永远可用或伪造开关）；`music` 跟随音乐插件音源可用性（无可用 media provider 时底栏不出现音乐页签，不提供可配置死入口；并遵循「关闭音乐插件后所有地方不得残留音乐页签/入口，回退到音源入口」的既有约束）。搜索圆钮仍独立于四页签。
   - `visibleOrder(order, hidden, available)`：按用户顺序过滤不可用与隐藏项，home 始终保留；若当前激活 tab 不可见或不在可见列表（例如音乐插件被关闭/用户隐藏/不可用），回退到 home 并确保内容与选中态一致；不要出现无选中/错位。
   - 旧配置迁移：现有键 `mt.nsh.android.dock.v1` 旧格式含 `library`/`me` 时需兼容（未知键丢弃、缺失四页签按默认顺序补齐，保留用户对 home/radio 的相对顺序与隐藏偏好/搜索钮偏好）；是否需要新存储键自行设计并说明迁移策略。
2. `AndroidDock`/`AndroidShell` 按新四页签真实渲染顺序/显隐/选中透镜/无障碍 label，所有页签 testID 规范更新为新页签（如 `android-dock-discover`、`android-dock-music`，home/radio 保持既有 testID 不变或保持一致；移除底栏的 library/me testID）；`DockConfigSheet` 配置项与可用性、固定项说明、搜索钮开关同步；顶部「我的」入口（`navigateTab("me")`）仍可进入「我的」页。
3. 发现页和音乐页作为底栏 tab 时应有正确的顶部/返回/底栏状态；尤其是音乐插件不可用时，进入音乐 tab 的回退处理与旧规则一致（通过可用性过滤避免出现该 tab）。
4. 更新受影响的既有测试并新增测试覆盖：DockItem 规则解析/编码/脏数据归一化/旧配置迁移、available 条件（发现开关/音乐可用性）、顺序/显隐/固定 home、隐藏或不可用激活 tab 回退、四个底栏页签渲染与点击切换、我的入口仍可进入 me、关键页面 testID 不回归。允许修改上述受影响的既有测试（只做必要断言更新），其他测试不要动。
5. 跑一次 `nsh check` 与少量定向测试，不跑完整套件。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test、不改旧 `android/`。
- 不改第六轮任何工作流范围（host-media/home-data/backup/downloads-net/search-music）文件；不要改页面实现本身，必要时只做路由/导航最小适配并在汇报中逐条列出。
- commit 前缀 `[android7/dock-tabs]`；最终汇报 commit、修改文件、迁移策略、发现/音乐可用性真实来源、回退决策、测试与检查结果。
