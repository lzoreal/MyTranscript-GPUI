# 工作流 5：android-library（资料库/内容管理）

## 工作目录
- worktree：`D:\gpui-worktrees\android3-library`
- 分支：`nsh/android3-library`
- 先读：`docs/nsh-rewrite/android-first/README.md`、`docs/nsh-rewrite/PLAN3.md`、`docs/nsh-rewrite/android-parity.md`
- 可改范围：仅 `nsh/src/android/library/**`（替换 9 个占位文件 + 本目录子组件/适配器）。不要改 `App.tsx`、`src/store.ts`、`src/ui.tsx`、其他目录。

## 目标
按旧 Android Expressive 版完成 Android 资料库与内容管理 9 页：Library、Favorites、History、Downloads、Inbox、LocalFiles、Notes、Show、Episode（含 EpisodePanels）；真实数据、真实空态、可操作。

## 旧 Android 基准（只读参考）
- `theme/expressive/ExpressiveLibrary.kt`、`ExpressiveFavorites.kt`、`ExpressiveHistory.kt`、`ExpressiveDownloads.kt`、`ExpressiveInbox.kt`、`ExpressiveLocalFiles.kt`、`ExpressiveNotes.kt`、`ExpressiveShow.kt`、`ExpressiveEpisode.kt`、`ExpressiveEpisodePanels.kt`
- 经典参考：`ui/LibraryScreen.kt`、`LibraryScreens.kt`、`HistoryScreen.kt`、`DownloadsScreen.kt`、`InboxScreen.kt`、`LocalFilesScreen.kt`、`ShowScreen.kt`、`EpisodeScreen.kt`、`EpisodePanels.kt`、`ExcerptsScreen.kt`
- 旧功能参考：`feature/downloads/DownloadsController.kt`、`feature/library/NotesController.kt`、`feature/files/LocalFilesController.kt`、`feature/library/UserLibraryActions.kt`、`feature/search/SearchMatcher.kt`
- 新 nsh 参考：`src/pages/Library.tsx`、`src/pages/Me.tsx`、`src/pages/Transcript.tsx`、`src/store.ts`、`src/content/**`、`src/transcript/**`、`src/study/**`、`src/platform/android.ts`（文件选择/下载相关）、`src/ui.tsx`。

## 必须实现（逐页）
1. `AndroidLibraryPage.tsx`：资料库一级页：顶部「我的」/搜索、快捷入口（收藏/历史/下载/收件箱/本地文件/笔记/全部节目等）、订阅节目/最近单集、筛选/排序、空态。
2. `AndroidFavoritesPage.tsx`：收藏的节目/单集/电台/摘录等（按现有数据能力），取消收藏/点击跳转/播放。
3. `AndroidHistoryPage.tsx`：收听历史时间线、单集进度/继续播放、清空/删除（按现有能力）。
4. `AndroidDownloadsPage.tsx`：已用空间/集数、下载任务、下载当前集/暂停/删除/重试；Android 能力不足时展示真实原因与已有任务状态，不伪造下载成功。
5. `AndroidInboxPage.tsx`：收件箱/更新单集列表、已读/未读/批量操作（按现有能力）。
6. `AndroidLocalFilesPage.tsx`：本地文件导入/选择（Android 宿主 picker/分享）、已导入文件列表、点击播放/转写/删除、空态；使用现有平台文件 API。
7. `AndroidNotesPage.tsx`：笔记/摘录列表、搜索/筛选、点击跳到转写句或节目、删除/编辑（按现有 study/transcript 能力）。
8. `AndroidShowPage.tsx`：节目详情：封面/标题/订阅/简介/操作按钮、单集列表/排序、播放最新/继续；进入单集详情。
9. `AndroidEpisodePage.tsx`：单集详情：标题/节目/时长/简介/播放/下载/收藏/加入队列/分享/转写入口；底部或内嵌 `EpisodePanels` 面板（shownotes/章节/相关/评论等旧版有且数据支持的面板），不写假内容。
10. 复用现有 store/content 导出；缺失字段在本目录做适配并在汇报中列出，不改共享 store。

## 完成标准与提交
- 9 个占位全部替换为真实实现，导出函数名不变。
- 不运行打包/安装器/完整验收；可做一次轻量 `nsh check`（`$env:RUSTC_WRAPPER=''`）。
- 独立 commit，前缀 `[android/library]`；不 push、不 merge。
- 最终汇报：commit、修改文件、已覆盖功能、未覆盖项/数据缺口、是否运行检查。
