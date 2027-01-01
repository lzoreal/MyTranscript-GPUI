# 工作流 5：android6-search-music（全局搜索接入音乐插件搜索）

## 路径
- worktree：`D:\gpui-worktrees\android6-search-music`
- 分支：`nsh/android6-search-music`
- 可改：`nsh/src/android/home/AndroidSearchPage.tsx`、新增 `nsh/src/android/home/searchMusic.ts`（可拆辅助）、新增测试文件
- 不要改：`nsh/src/android/home/adapters.ts`、`components.tsx`、`AndroidHomePage.tsx`、`modules.ts`、`nsh/src/store.ts`、`nsh/src/contracts/media.ts`、其他页面/路由/宿主
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN6.md`、`docs/nsh-rewrite/android-first/REPORT5.md`
- 旧基准（只读）：`android/app/src/main/java/com/myt/cover/theme/expressive/ExpressiveSearch.kt` 与旧搜索 ViewModel/Controller 中音乐 scope/`searchMedia` 实现
- 新参考（只读）：`nsh/src/android/home/AndroidSearchPage.tsx`、`AndroidMusicHomePage.tsx`（已有 `provider.searchAll(q)`/`playMediaTracks` 的用法）、`adapters.ts`（`musicAvailability` 只读）、`components.tsx`（`TrackRow` 等只读）、`contracts/media.ts` 中 `MediaProvider.searchAll` 返回结构（MediaTrack/Artist/Album/Playlist）

## 要求
1. 对照旧搜索页，在音乐插件可用时把音乐搜索接入 Android 全局搜索：
   - 新增 `searchMusic.ts`（或同目录辅助）封装媒体 provider 可用性判断、选择当前 provider（与 `AndroidMusicHomePage` 保持一致的真实逻辑：`activeMediaProvider`/已登录账号/providerKey，避免重复实现冲突；如逻辑可复用可只读导入）、防抖/请求序号取消、调用 `provider.searchAll(q)` 并归一化结果/错误。
   - 音乐插件不可用/未安装时：不显示音乐 scope 与音乐结果区，不发起音乐请求，保持现有全部/节目/单集/电台/在线行为完全不变；可用性必须来自真实 `musicAvailability()`/provider `available()`，不要写死。
2. `AndroidSearchPage.tsx`：
   - 现有搜索作用域 `all/show/episode/radio/online` 基础上，在音乐可用时增加音乐相关 scope（例如「音乐」；若旧版区分单曲/歌手/专辑 scope 则按旧版补齐并筛选）与结果区；`all` 视图可展示音乐结果摘要/前几条，专属 scope 展示完整分组（曲目、歌手、专辑/歌单，按 provider 真实返回字段）。
   - 使用既有 `TrackRow` 等组件和主题 token，不新增装饰线/卡片噪音；加载、错误、空结果、未输入状态如实展示，错误来自 provider 真实错误；点击曲目调用 `playMediaTracks` 真实播放并进入播放器（与现有音乐页行为一致），点击歌手/专辑如 provider 有对应 track 列表 API 可打开真实列表/或至少可播放其曲目；不做假按钮。
   - 输入/清空/切换 scope/搜索提交/最近搜索等现有行为与 testID 保持；音乐请求要防抖（复用/新增独立计时器）并在 query 变化时取消过期结果，避免旧请求覆盖新查询；不得阻塞现有本地/电台/在线请求。
3. 测试放新增文件（可 mock provider 与 musicAvailability/store 播放函数）覆盖：音乐不可用时不显示 scope/不请求；可用时 all 与音乐 scope 展示真实结果；点击曲目调用播放；错误与空态；快速改 query 时旧请求不覆盖新结果（请求序号/取消）；现有搜索 scope 与最近搜索不回归。页面交互测试可按仓库现有 testing 方式写；纯 helper 测试优先。
4. 跑一次 `nsh check` 和少量定向测试，不跑完整套件。

## 约束
- 不 push、不 merge、不调用子 agent、不构建安装包、不跑完整 nsh test、不改旧 `android/`。
- 不修改插件/音源架构，不新增内置音源或插件市场入口。
- commit 前缀 `[android6/search-music]`；最终汇报 commit、修改文件、scope/结果布局、provider 选择与请求取消策略、测试与检查结果。
