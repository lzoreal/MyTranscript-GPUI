# Round 8 · workflow 4 android-pages 巡检与修复

范围：`nsh/src/android/home/**`、`library/**`、`transcript/**`、`ai/**`（不改 App.tsx / AndroidShell.tsx / settings/** / platform/android.ts / player / radio / video / state.ts 备份恢复接口），旧 Android Expressive 页面与当前 nsh Android 页面逐页对照。

## 已修复差异

1. **笔记中心未合并转写书签与本地笔记**（`library/AndroidNotesPage.tsx`、`AndroidLibraryPage.tsx`）
   - 旧 Android `ExpressiveNotes` 的笔记/书签是统一集合；nsh 中单集页书签/笔记在 `library/state`，转写句子书签、句子笔记、精听复述在 `transcript/transcriptState`，导致笔记中心丢失转写侧内容，资料库"笔记"计数也漏算。
   - 修复：笔记页书签/笔记列表合并转写书签（`bookmarks`）、本地笔记（`localNotes`，可编辑正文、删除、跳转）；进入笔记页时加载 `bootstrapAndroidTranscript`；三类计数包含全部来源；资料库快捷入口"笔记"计数改为全部笔记总数。
   - 另修复笔记页/资料库页模块级筛选、搜索、确认状态在离开再进入时的残留：进入时重置搜索、Tab、清空确认和草稿。

2. **单集页句子书签写入错误的存储**（`library/EpisodePanels.tsx`）
   - 单集页"书签"此前写 `library/state.toggleBookmark`，转写页"书签"写 `transcriptState.toggleBookmark`，两处互不可见；旧 Android 均为同一书签集合。
   - 修复：单集页句子书签统一写入 `transcriptState`（与转写页书签/笔记中心互通），并补充剧名匹配，避免同名单集误判为当前转写。

3. **电台历史一键清空无确认、确认态跨页残留**（`library/AndroidHistoryPage.tsx`）
   - 单集历史有确认弹层，电台历史却直接清空；`confirmClear` 还是模块级信号，切换 Tab/离开页面后仍处于待确认。
   - 修复：电台历史增加"取消/确认清空"两步确认；进入页面与切换 Tab 时重置两类清空确认并复位 Tab。

4. **单集页非当前单集的续播进度没有"从头播放"入口**（`library/AndroidEpisodePage.tsx`）
   - 此前仅当前播放单集显示"从头播放"；从历史/继续收听到的单集只有"继续 x"，无法原地重播。
   - 修复：只要存在未听完的保存进度且未在播放，就显示"从头播放"；进入单集页时预加载转写书签。

5. **单集页空态无刷新入口、取消订阅确认态跨次进入残留**（`library/AndroidShowPage.tsx`）
   - 无单集空态只有文案；`confirmUnsubscribe` 在再次进入同一节目时不重置。
   - 修复：空态提供"刷新"动作（进行中禁用）；进入页面即收起取消订阅确认。

6. **首页"收藏"筛选漏掉收藏的单集**（`home/AndroidHomePage.tsx`）
   - 首页快捷入口"收藏"与筛选 chip 只统计/展示电台收藏，旧 Android 收藏页为单集+电台；仅收藏单集时显示"还没有收藏电台"。
   - 修复：收藏筛选合并展示已收藏单集与电台，计数相加；空态改为"还没有收藏"并跳转收藏页；`hasAnything` 纳入单集收藏。

7. **全部节目：播客超出一页后无法加载更多，切到播客范围仍被电台分类干扰**（`home/AndroidAllShowsPage.tsx`）
   - "加载更多"按钮原先只在电台区块内渲染，纯播客范围超过 60 个订阅时后续条目永久不可达；切到播客范围后顶部仍显示基于电台分类的"匹配 N 项"。
   - 修复：播客列表同样按页大小切片；合并判断两区块是否还有更多并在页面底部统一渲染"加载更多 已显示/总数"；非电台范围忽略残留分类与摘要。

8. **智能规则上下文伪造空集合，收藏/已下载/已听规则永远无法命中**（`ai/AndroidRulesPage.tsx`）
   - 此前 `favorites`、`downloaded` 恒为空 `Set`，`progress` 只有当前播放项，导致规则页"收藏""已下载""已听/在听/未听"条件与旧 Android 规则结果不一致。
   - 修复：接入资料库真实收藏单集、已完成下载（及已保存转写视为有文字稿）、本地历史记录进度，并叠加当前播放进度；进入规则页时加载资料库并重置删除确认态。

9. **学习页其他单集的笔记/摘录提供死按钮，练习状态跨集/跨次进入残留**（`transcript/AndroidStudyPage.tsx`、`transcriptState.ts`）
   - 学习页笔记/摘录列表是全量跨集列表，但"回到转写/回到这句"对非当前单集只会弹"属于其他单集"toast，形成死入口。
   - 修复：非当前单集条目改为"其他单集"静态标注，不再提供无效跳转按钮；练习进度（句序、填空/听写输入与判题状态）在离开再进入或切换单集时复位；`transcriptState` 新增按 id 移除转写书签接口供笔记中心使用。

## 新增测试

`nsh/src/android/tests/round8-pages.test.tsx`（6 个用例，覆盖上述 1–4、6–9 的主要路径；第 5 项为同文件小修补由 `nsh check` 与单集/节目页现有流程覆盖）。

## 验证

- 静态检查：`nsh check nsh --format json`（`RUSTC_WRAPPER=''`，`CARGO_TARGET_DIR='D:\gpui-target-r8-android-pages'`）：`ok: true, errors: 0, warnings: 0`。
- 按要求未运行完整 `nsh test`、未打包 APK/Windows/Web。

## 发现但未改的跨范围/后续缺口

- `nsh/App.tsx` 未在启动时统一初始化资料库/转写本地态，目前依赖各页面自行 `ensureLibraryBoot` / `bootstrapAndroidTranscript`；后续可在应用启动层统一拉起（App.tsx 不在本轮范围）。
- 单集笔记（`library/state.note`）与转写句子/精听笔记仍是两套存储，仅在笔记中心合并展示；彻底合并会牵涉 `state.ts` 备份恢复接口与既有数据迁移，本轮未动。
- AI 助手页的问答/概览/资料库结果保存在模块级信号中，切换单集后可能残留上一集结果（`ai/AndroidAiPage.tsx`，本轮未改，留给后续 AI 页面专项）。
- 转写空态只有提示文案，尚无"导入字幕/离线转写"直达按钮（可复用更多面板入口）。
- 下载页单条删除、本地文件移除仍为即时删除，无二次确认；是否补确认需与旧 Android 交互口径确认。
- 播放器页的 AI 助手入口与「我的」页设置入口属于其他工作流范围，未调整。
