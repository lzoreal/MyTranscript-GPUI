//! 状态分层的第三块：**会话 UI**（不落盘、随窗口销毁）。
//!
//! 页面/浮层/焦点/草稿/几何快照都在这里。判断标准：
//! **关窗再开就不该保留**的东西 → `Ui`；要保留 → `prefs` / `library`。

use gpui::{FocusHandle, ScrollHandle};

use crate::app::{Page, Sheet};
use crate::form::Field;

// 纯数据模型抽离到 `ui_models.rs`，保持 `state::ui::*` 引用路径不变。
#[path = "ui_models.rs"]
mod models;

pub(crate) use models::*;

/// 电台详情浮层：当前查看的台与它的节目单加载态（仅会话内有效）。
#[derive(Clone, Default)]
pub struct RadioDetailUi {
    pub url: String,
    pub supported: bool,
    pub loading: bool,
    pub error: String,
    pub schedule: Option<crate::feed::RadioSchedule>,
    pub requested_for: String,
}

/// 音乐首页（原生页面）：账号扫码登录、歌单、原生搜索与歌词状态（仅会话内有效）。
#[derive(Clone, Default)]
pub struct MusicUi {
    pub loaded: bool,
    pub plugin_id: String,
    /// 当前选中的平台：netease / qq。
    pub provider: String,
    pub loading_home: bool,
    pub home_seq: u64,
    pub accounts: Vec<crate::services::music_home::MusicAccount>,
    pub account_error: Option<String>,
    pub qr: Option<crate::services::music_home::LoginQr>,
    pub qr_loading: bool,
    pub qr_seq: u64,
    pub qr_auto_refresh: u8,
    pub qr_status: String,
    pub qr_error: Option<String>,
    pub playlists_loading: bool,
    pub playlists_error: Option<String>,
    pub playlists_seq: u64,
    pub playlists: Vec<crate::services::music_home::MusicPlaylist>,
    pub active_playlist: Option<crate::services::music_home::MusicPlaylist>,
    pub tracks_loading: bool,
    pub tracks_error: Option<String>,
    pub tracks_seq: u64,
    pub tracks: Vec<crate::services::music_home::MusicTrack>,
    pub query: String,
    pub search_loading: bool,
    pub search_searched: bool,
    pub search_error: Option<String>,
    pub search_seq: u64,
    pub search_results: Vec<crate::services::music_home::MusicTrack>,
    pub playing_id: Option<String>,
    pub play_error: Option<String>,
    pub lyrics: Vec<mt_core::lyrics::LyricLine>,
    pub lyrics_episode_id: Option<String>,
    pub lyrics_loading: bool,
    pub lyrics_error: Option<String>,
    pub lyrics_seq: u64,
}

/// 音源页（声明式音源插件）：搜索框、筛选、结果与作品详情加载态（仅会话内有效）。
#[derive(Clone, Default)]
pub struct AudioUi {
    pub loaded: bool,
    pub plugins: Vec<mt_core::audio_plugins::AudioPluginDoc>,
    /// 空串 = 全部音源。
    pub active_plugin: String,
    /// 空串 = 全部；`music` / `audiobook`。
    pub media_filter: String,
    pub query: String,
    pub loading: bool,
    pub error: Option<String>,
    pub searched: bool,
    pub results: Vec<mt_core::audio_plugins::AudioWork>,
    pub detail_work: Option<mt_core::audio_plugins::AudioWork>,
    pub detail_loading: bool,
    pub detail_error: Option<String>,
    pub detail_tracks: Vec<mt_core::audio_plugins::AudioTrack>,
    pub search_seq: u64,
    pub detail_seq: u64,
    pub music: MusicUi,
}

pub struct Ui {
    // —— 路由与浮层 ——
    page: Page,
    sheet: Option<Sheet>,
    /// 动画世代：页面/浮层/toast 每次「换内容」自增，充当 `with_animation` 的 element id。
    /// 元素重新 mount 才重播一次入场动画；同一浮层开着期间不会反复播。
    page_gen: u64,
    page_last: Page,
    sheet_gen: u64,
    sheet_last: Option<Sheet>,
    /// 正在退场的浮层（kind, 对应的 sheet_gen 世代）；渲染成残影一段时间后清掉。
    sheet_closing: Option<(Sheet, u64)>,
    /// 当前这次 sheet_overlay 调用是否在渲染退场残影（残影跳过自身入场动画）。
    sheet_ghost: bool,
    toast_gen: u64,
    toast_last: Option<String>,
    /// toast 到点后先进入淡出，清理由下一次 tick 完成。
    toast_fading: bool,
    player_open: bool,
    /// 播放器上一帧状态、每次开合世代、正在退场的世代。
    player_open_last: bool,
    player_gen: u64,
    player_closing: Option<u64>,
    /// 迷你播放器可见性上一帧与世代：切集不重播淡入，只在重新出现时播。
    mini_visible_last: bool,
    mini_gen: u64,
    /// 查词面板上一帧快照、世代与退场残影。
    word_last: Option<WordPanel>,
    word_gen: u64,
    word_closing: Option<(WordPanel, u64)>,
    /// 全屏壁纸模式（真壳 `body.wallpaper-mode` + `#wallpaper` 层，与主题包无关）
    wallpaper_open: bool,
    /// 壁纸样式面板（真壳 `#wpStylePanel`）
    wp_style_open: bool,
    /// 壁纸样式（字号/行数/对齐/背景/标题），独立存 `wallpaper.json`
    wp_style: crate::player::wallpaper::WpStyle,
    /// 沉浸阅读（真壳 `body.immersive`）：藏底部 dock 与顶部动作，左下角浮封面
    immersive: bool,
    /// 壁纸模式是否由我们切进了系统全屏（退出时只还回自己开的）
    wp_fs: bool,
    /// 顶栏主题选择弹层（真壳 `#themePop`）：开关 / 当前选择的主题在 prefs 里
    theme_pop_open: bool,
    /// 主题弹层每次打开自增，用于让 GPUI 动画 id 不缓存上一次完成态。
    theme_pop_gen: u64,
    /// 主题弹层上一帧开关与正在退场的世代。
    theme_pop_last: bool,
    theme_pop_closing: Option<u64>,
    /// 发现页页签 / 设置分组切换世代：用来给正文做轻换场，页头不重播。
    disc_tab_last: u8,
    disc_tab_gen: u64,
    set_sec_last: usize,
    set_sec_gen: u64,
    /// 主题弹层上一帧实际绘制矩形 (x, y, w, h)：外点判定按真实面板边界，不写死 310×402。
    theme_pop_rect: Option<(f32, f32, f32, f32)>,
    /// 「外观与主题」快切记住的最近浅色/深色主题
    theme_pair: crate::theme::ThemePair,
    /// 结构化主题编辑器会话（仅本次会话）
    theme_edit: ThemeEditUi,
    /// 主题归档导入导出密码（仅本次会话，不落盘）
    theme_archive_password: String,
    /// 主题特效动画相位（tick 递增，用于辉光呼吸 / 波纹 / 波形）。
    fx_phase: u32,
    /// 工具抽屉底部「快捷键」折叠提示是否展开
    tools_hint_open: bool,
    /// 液态玻璃首页「三步开始」引导是否已跳过/收起（仅本次会话）
    guide_hidden: bool,
    float_open: bool,
    tab: usize,
    set_sec: usize,
    toast: Option<String>,
    toast_hide_at: Option<std::time::Instant>,
    undo: Option<UndoAction>,
    /// 收藏页搜索词与排序（0 = 最近收藏/默认，1 = 按节目名，2 = 按时长）
    fav_q: String,
    fav_sort: u8,
    /// 历史页搜索词
    hist_q: String,
    /// 统计范围：0 = 全部时间，1 = 近 7 天，2 = 近 30 天
    stats_range: u8,
    /// 设置「模块开关」页内搜索词
    mod_q: String,
    /// 阅读排版面板「实验数据」导入结果行（文案 + 0 默认 / 1 成功 / 2 失败）
    type_note: String,
    type_note_kind: u8,
    /// 摘录本「清空」的确认态（真壳 `confirm()`，我们画一个浮层）
    excerpt_clear_ask: bool,
    /// 单集页「AI 概览卡」会话状态
    ov: OvCard,
    /// 阅读页「按说话人浏览」选中的说话人 id（None = 全部）
    speaker_filter: Option<u16>,
    /// 阅读页说话人改名：正在编辑的 (单集 id, 说话人 id) 与输入草稿
    spk_edit: Option<(String, u16)>,
    spk_draft: String,
    /// 智能规则改名：正在编辑的规则下标与输入草稿
    rule_edit: Option<usize>,
    rule_draft: String,
    /// 节目分组改名：正在编辑的分组 id 与输入草稿
    group_edit: Option<u32>,
    group_draft: String,
    /// 队列页「个人电台」：标题行 + 当前选出的片段
    radio_label: String,
    radio_segs: Vec<mt_core::radio_edit::RadioSeg>,
    /// 金句轮播图导出张数（3–5，默认 5）
    carousel_n: usize,
    /// 全局统一确认框：清空/删除/移除等破坏性操作先落到这里，由 `confirm_layer` 渲染
    confirm: Option<ConfirmAction>,

    // —— 发现 / 搜索 / 电台的页内 tab ——
    disc_sort: u8,
    disc_sub: u8,
    disc_tab: u8,
    disc_cat: u8,
    /// 年度榜单档案筛选：0 / 空串 = 全部（非监控主题）；监控主题默认最新年份单榜。
    disc_ye_year: i32,
    disc_ye_outlet: String,
    disc_ye_lang: String,
    /// 年度榜单来源类型：`editorial` / `platform_chart` / `audience_choice` 等，空串为全部。
    disc_ye_source: String,
    /// 年度榜单对象：`show`（默认）/ `episode` / `channel`，避免单集榜、频道榜混进节目榜。
    disc_ye_subject: String,
    /// 监控主题年度档案：是否选中「全部年份」目录（与 year=0 分开，0 表示默认最新年份）。
    disc_ye_all: bool,
    /// 监控主题当前聚焦的原榜 id、分区与分页（每页 10 条）。
    disc_ye_list: String,
    disc_ye_section: usize,
    disc_ye_page: usize,
    /// 排行榜地区码（Apple storefront：cn/us/gb/jp…），与真壳 `chartPrefs.storefront` 同步
    disc_region: String,
    disc_q: String,
    /// 下载管理页的过滤词（真壳 `#downloadsFilter`）
    dl_q: String,
    /// 播客库搜索词（真壳 `#libraryFilter`）
    library_q: String,
    /// 本集文字稿查找栏（真壳 `#findBar`）：开关 / 关键词 / 当前命中序号
    find_open: bool,
    find_q: String,
    /// 上次已按 runFind 归位过的关键词（渲染层检测输入变化）
    find_last_q: String,
    find_at: usize,
    /// 广告区间「手动标记」进行中：`(单集 id, 起点秒)`；None = 没在标
    ad_mark: Option<(String, f32)>,
    radio_tab: u8,
    /// 电台页当前分类已展开的卡片数（分批渲染，避免一次铺几百张卡）。
    radio_show: usize,
    /// `Library.radio_rows` 上次同步自 `FeedService` 的内容版本（避免每帧重拷目录）。
    radio_rows_ver: u32,
    /// 电台详情浮层状态。
    radio_detail: RadioDetailUi,
    /// 音源页（插件化音乐 / 有声书搜索与播放）。
    audio: AudioUi,
    /// 播客详情浮层（榜单 / 搜索结果点进来的只读预览，订阅前不进库）。
    podcast_detail: Option<PodcastPreview>,
    /// 电台在播歌曲歌词手动搜索框（仅内存态，不落盘）。
    lyrics_q: String,
    search_tab: SearchTab,
    query: String,

    // —— 输入与焦点 ——
    field_focus: Option<Field>,
    /// 上一次同步到窗口的字段焦点：render 里据此补 `window.focus`（注入路径不走点击）
    field_focus_last: Option<Field>,
    field_sel: (usize, usize),
    field_box: Option<(f32, f32)>,
    field_rect: Option<(f32, f32, f32, f32)>,
    field_family: &'static str,
    field_marked: Option<(usize, usize)>,
    field_scroll: f32,
    field_anchor: usize,
    field_drag: Option<Field>,
    field_handle: FocusHandle,
    caret: usize,
    focus: FocusHandle,
    keys: FocusHandle,

    // —— 设置页下拉 ——
    sel_menu: Option<(u8, f32, f32)>,
    sel_rect: Option<(f32, f32, f32, f32)>,

    // —— 节目/单集页浮层 ——
    /// 节目页「返回 xxx」目标（从哪个页面进来）
    show_back: Page,
    /// 节目页播放速度下拉的弹层矩形（x, y, w, h）
    show_speed_menu: Option<(f32, f32, f32, f32)>,
    /// 单集页 `⋯` 更多菜单弹层矩形（x, y, w, h）
    ep_more_menu: Option<(f32, f32, f32, f32)>,
    /// 从节目页/列表点进来的单集 id（空 = 跟随当前播放集）；不影响播放队列
    episode_preview: Option<String>,

    // —— 查词面板（真壳 `#wordPanel`）——
    word: Option<WordPanel>,
    /// AI 学英语浮层（真壳 `#studySheet`）。会话内状态：开合、当前视图、复习是否已揭晓。
    study: StudySheet,
    /// 逐句练习（填空 / 听写），不进存档
    practice: Practice,
    /// 当前句分析 / 问答 / 整集（模型侧状态，不进存档）
    study_ai: StudyAi,
    /// 单集页「本集问答」面板状态（真壳 ask 插件；不进存档，换集重置）
    ask: crate::app::ask::AskPanel,
    /// 「本集问答」输入框的文本
    ask_input: String,
    /// 金句卡预览浮层（真壳 `#quoteCardWrap`），不进存档
    quote_card: Option<QuoteCard>,
    /// 金句卡生成代号：每次生成/关闭递增，用来丢弃迟到的后台结果
    quote_seq: u64,

    // —— 草稿（笔记 / RSS / 列表 / 电台）——
    note_title: String,
    note_body: String,
    note_field: u8,
    note_show: String,
    note_show_open: bool,
    history_clear: bool,
    feed_url: String,
    pl_name: String,
    st_name: String,
    st_url: String,

    // —— 窗口几何 ——
    scroll: ScrollHandle,
    /// 单集抽屉（EPISODES）自己的滚动句柄 + 下次打开是否要先定位当前集
    drawer_scroll: ScrollHandle,
    /// 剧集抽屉搜索词（真壳 #drawer 的搜索框）
    drawer_q: String,
    /// 抽屉「节目」下拉当前选中的 slug（空 = 跟随正在播的单集所属节目）
    drawer_show: String,
    drawer_show_open: bool,
    /// 单集详情页「简介」已展开全文的单集 id（空 = 都折叠）
    desc_open: String,
    /// 字幕中心「更多」下拉与「选择应用」列表
    subs_more_open: bool,
    subs_pick_open: bool,
    /// 精听第 1 步「盲听」：文字稿临时压暗，直到点看稿/复述/重来
    intensive_blind: bool,
    /// 海报墙主题底栏是否处于悬停展开态（收起时是 300px 药丸）
    poster_dock_open: bool,
    /// 底栏展开层是否仍挂载（收起淡出 180ms 期间保持 true，结束后由定时器卸载）
    poster_dock_shown: bool,
    /// 底栏每次开合递增：作为交叉淡入淡出动画的 id，避免复用已完成状态造成瞬切
    poster_dock_gen: u64,
    /// 底栏悬停意图序号：进入/离开各递增一次，用来取消尚未到点的延迟展开/收起定时器
    poster_dock_hover_seq: u64,
    /// 海报墙顶栏悬停展开态（真壳 `.topbar:hover{height:62px}`，右上角按钮随之淡入）
    poster_top_open: bool,
    /// 顶栏右上角按钮层是否仍挂载（240ms 淡出期间保持 true，结束后由定时器卸载）
    poster_top_shown: bool,
    /// 顶栏每次开合递增：作为淡入淡出动画 id，避免复用已完成状态造成瞬切
    poster_top_gen: u64,
    /// 海报墙阅读器左右侧栏（真壳 `body.reader-series-open` / `reader-notes-open`）
    reader_series_open: bool,
    reader_notes_open: bool,
    /// 侧栏每次开合递增：驱动滑入/滑出动画，0 表示尚未交互（首屏静态收起，不闪一下）
    reader_series_anim: u64,
    reader_notes_anim: u64,
    /// 海报墙横向无限平面：当前拖拽偏移（0..视口宽）、列相位、按下时的指针 x
    poster_wall_x: f32,
    poster_wall_shift: i32,
    poster_wall_drag: Option<f32>,
    poster_wall_moved: bool,
    /// 纵向无限平面：归一化偏移（按整面墙高度取模）、按下指针 y、滚轮待走量、惯性速度
    poster_wall_y: f32,
    poster_wall_drag_y: Option<f32>,
    /// 上一次拖拽采样的时刻：按 Folia 墙面的 px/s 速度口径计算抬手惯性
    poster_wall_drag_t: Option<std::time::Instant>,
    poster_wall_pending_y: f32,
    poster_wall_mom_x: f32,
    poster_wall_mom_y: f32,
    poster_wall_anim: bool,
    poster_wall_last: Option<std::time::Instant>,
    /// 最近一次滚轮事件时间与来源（Folia `createWallWheelClassifier` 的手势记忆）：
    /// 同一次手势里出现过触控板式小增量，整次手势都按触控板直接跟手，不再走平滑。
    poster_wheel_last: Option<std::time::Instant>,
    poster_wheel_trackpad: bool,
    /// 触控板滚动手势的收尾代次：最后一次滚动 140ms 后才恢复 hover 推近并重播动画
    poster_wheel_settle_gen: u64,
    /// 当前 hover 的海报瓦片（variant*10000+n）；用于显示右上角快捷操作
    poster_hover_tile: Option<usize>,
    /// 海报墙首页点选放大的瓦片（同 key 口径）；真壳 `.pod-card.is-peek`
    poster_peek: Option<usize>,
    /// 点选放大前的原始格位 `(gx, gy, gw, gh)`，用于 420ms 放大飞行插值
    poster_peek_from: Option<(f32, f32, f32, f32)>,
    /// 放大飞行起始时刻（与相机同跑 420ms，按真实布局逐帧改几何保证命中区跟着卡走）
    poster_peek_start: Option<std::time::Instant>,
    /// 正在收起的瓦片 key 与起始时刻：布局已恢复小格，420ms 反向插值缩回原位
    poster_peek_close: Option<(usize, std::time::Instant)>,
    /// 当前被相机摆到视口中央的瓦片 key（peek / 键盘光标 / 定位在播）：
    /// 窗口缩放后按新尺寸重新居中，避免原本居中的封面跑偏。
    poster_center_key: Option<usize>,
    /// 上一次海报墙布局时的页面宽高，用来检测窗口缩放
    poster_layout_w: f32,
    poster_layout_h: f32,
    /// 本次点击已被瓦片/按钮处理：同事件后续的墙背景与父级瓦片监听据此跳过
    poster_click_guard: bool,
    /// 海报墙相机滑行：`(起始时刻, from_x, from_y, dx, dy, 起始列相位)`
    poster_cam: Option<(std::time::Instant, f32, f32, f32, f32, i32)>,
    /// 封面全屏舞台（真壳 `#coverStage`）当前展示的节目 slug
    poster_cover_stage: Option<String>,
    /// 海报墙键盘光标（真壳 `.pod-card.is-cursor`，key 口径同 poster_peek）
    poster_cursor: Option<usize>,
    /// 定位正在播放成功后闪一下的瓦片 `(key, 序号)`：序号保证重复点也会重放 900ms 闪光
    poster_locate_flash: Option<(usize, u64)>,
    poster_locate_seq: u64,
    /// 海报墙当前唯一在播瓦片 key（真壳 `syncPlayingTiles` 只标一张；墙上有同节目副本时也只展开/显示歌词一份）
    poster_playing_key: Option<usize>,
    /// 刚移出 hover 的瓦片 `(key, 时刻, 动画序号)`：每张卡保留 300ms 窗口让同一条弹簧收位，
    /// 移动到下一张卡时不会把上一张的退出动画掐断成瞬间复位。
    poster_hover_out: Vec<(usize, std::time::Instant, u64)>,
    /// hover 状态切换代次：GPUI 动画 id 会缓存完成态，每次移入/移出都要换新 id 才会重播
    poster_hover_gen: u64,
    /// 点选放大代次：同一张卡反复展开时，底部操作条的入场动画也要重播
    poster_peek_seq: u64,
    /// 封面全屏舞台打开代次与最近一次关闭（保留 180ms 淡出，而不是瞬间消失）
    poster_cover_stage_gen: u64,
    poster_cover_stage_close: Option<(String, std::time::Instant, u64)>,
    /// 海报墙入场动画的触发签名 `(page_gen, pack)` 与起始时刻：只在建墙时播一次，滚动新挂载的瓦片不再重播
    poster_enter_sig: Option<(u64, crate::theme::Pack)>,
    poster_enter_at: Option<std::time::Instant>,
    drawer_pending_scroll: bool,
    /// 阅读页文字稿的滚动句柄（跟随当前句，按锚点摆位）
    reader_scroll: ScrollHandle,
    /// 上一帧跟着滚过的句子下标：换句才认一次，别每帧抢用户的手动滚动
    reader_cue: Option<usize>,
    /// 待按锚点摆正的句子下标。首帧还没量过行几何，得等下一帧 `bounds_for_item`
    /// 有值了再落位；摆正后清空，避免和用户手动滚动打架。
    reader_anchor: Option<usize>,
    /// 每句的实测行高（0 = 还没量到）。阅读页一屏只摆二十来行，靠它算
    /// 「哪几行在视口里」+ 用等高占位撑住上下，滚动行程与全量渲染完全一致。
    reader_rows: Vec<f32>,
    /// 上面那张表对应的「单集 id + 视口宽」：换集或改窗口尺寸就作废重来
    reader_rows_for: String,
    /// 上一帧实际摆出来的行区间（左闭右开）：下一帧据此把量到的行高回填
    reader_rows_span: (usize, usize),
    /// 阅读页正文列的几何句柄（不滚动，只用来量「列在哪、每行多高」）：
    /// 页级滚动条是 `#scroller`，正文列本身没有自己的滚动，但 `track_scroll`
    /// 照样会记下子节点 bounds —— 播放器覆盖层的虚拟化靠它判断哪几行真的在视口里。
    reader_col: ScrollHandle,
    /// 页级阅读页（原型/苹果等主题）自己的行高表：与播放器覆盖层分开存，
    /// 两套版式的行高/宽度不同，共用一张表会在换主题时错位一帧。
    reader_page_rows: Vec<f32>,
    reader_page_for: String,
    reader_page_span: (usize, usize),
    /// 节目页单集列表的几何句柄（只量不滚）与单行实测高度：外层 `#scroller` 滚动时
    /// 只渲染视口上下各留余量的那几十行，842 集也保持恒定构树成本。
    show_rows: ScrollHandle,
    show_rows_for: String,
    show_row_h: f32,
    /// 海报墙阅读页上次自动跟随到的当前句下标；只在当前句换行时再滚，避免和用户手动滚动打架
    reader_follow: Option<usize>,
    /// 待落地的跟随滚动目标（负值）；启动换页那一帧的滚动复位可能把首次 set_offset 覆盖掉，
    /// 下一帧发现 offset 还没到位就重试一次，到位后清零
    reader_follow_goal: f32,
    /// 实时识别字幕已自动跟随到的行数（新行追加时滚到底）
    live_rows_seen: usize,
    /// 正在拖底部进度条：这期间 `elapsed` 是「手的位置」而不是「听到的位置」，
    /// 每 tick 从音频回写会把手按住的那根线拽回去，所以要冻结回写。
    /// 存的是**最后一次拖动事件的时间**：鼠标甩出控件后收不到 `mouse_up`，
    /// tick 里按「静了 400ms 就算松手」自动收尾，不会把进度条永远冻住。
    scrub: Option<std::time::Instant>,
    /// 底部进度条的几何（只用来量，不滚）：拖动时把鼠标 x 换算成 0..1
    seek_track: ScrollHandle,
    /// 视频播放页进度条的几何（点击/拖动换算 0..1 用）
    video_track: ScrollHandle,
    /// 视频进度条拖动节流：上一次真正 seek 的时间
    video_scrub_at: Option<std::time::Instant>,
    /// 鼠标悬停在底部进度条上的位置（0..1）：画「悬停时间气泡」用，移出即清空
    seek_hover: Option<f32>,
    win_box: (f32, f32, f32, f32),
    narrow: bool,
    content_w: f32,
    page_w: f32,
    /// 当前视口逻辑高度（海报墙相机居中/缩放重算用）
    page_h: f32,
    /// 桌面壁纸 IPC：主进程发布播放态 / 壁纸进程按本地时钟外推进度
    desktop_sync: crate::desktop_wallpaper::LiveSyncState,
    /// Folia 侧栏 / 搜索药丸静置收起状态
    chrome_idle: ChromeIdle,
}

impl Ui {
    pub fn new(cx: &mut gpui::App) -> Self {
        Self {
            page: Page::Home,
            sheet: None,
            page_gen: 0,
            page_last: Page::Home,
            sheet_gen: 0,
            sheet_last: None,
            sheet_closing: None,
            sheet_ghost: false,
            toast_gen: 0,
            toast_last: None,
            toast_fading: false,
            player_open: false,
            player_open_last: false,
            player_gen: 0,
            player_closing: None,
            mini_visible_last: false,
            mini_gen: 0,
            word_last: None,
            word_gen: 0,
            word_closing: None,
            wallpaper_open: false,
            wp_style_open: false,
            wp_style: crate::player::wallpaper::WpStyle::load(),
            immersive: false,
            wp_fs: false,
            theme_pop_open: false,
            theme_pop_gen: 0,
            theme_pop_last: false,
            theme_pop_closing: None,
            disc_tab_last: 0,
            disc_tab_gen: 0,
            set_sec_last: 0,
            set_sec_gen: 0,
            theme_pop_rect: None,
            theme_edit: ThemeEditUi::default(),
            theme_archive_password: String::new(),
            fx_phase: 0,
            theme_pair: crate::theme::ThemePair::load(),
            tools_hint_open: false,
            guide_hidden: false,
            float_open: false,
            tab: 0,
            set_sec: 0,
            toast: None,
            toast_hide_at: None,
            undo: None,
            fav_q: String::new(),
            fav_sort: 0,
            hist_q: String::new(),
            stats_range: 0,
            mod_q: String::new(),
            type_note: String::new(),
            type_note_kind: 0,
            excerpt_clear_ask: false,
            ov: OvCard::default(),
            speaker_filter: None,
            spk_edit: None,
            spk_draft: String::new(),
            rule_edit: None,
            rule_draft: String::new(),
            group_edit: None,
            group_draft: String::new(),
            radio_label: String::new(),
            radio_segs: Vec::new(),
            carousel_n: 5,
            confirm: None,

            disc_sort: 0,
            disc_sub: 0,
            disc_tab: 0,
            disc_cat: 0,
            disc_ye_year: 0,
            disc_ye_outlet: String::new(),
            disc_ye_lang: String::new(),
            disc_ye_source: String::new(),
            disc_ye_subject: "show".into(),
            disc_ye_all: false,
            disc_ye_list: String::new(),
            disc_ye_section: 0,
            disc_ye_page: 0,
            disc_region: "cn".into(),
            disc_q: String::new(),
            dl_q: String::new(),
            library_q: String::new(),
            find_open: false,
            find_q: String::new(),
            find_last_q: String::new(),
            find_at: 0,
            ad_mark: None,
            radio_tab: 0,
            radio_show: 48,
            radio_rows_ver: u32::MAX,
            radio_detail: RadioDetailUi::default(),
            audio: AudioUi::default(),
            podcast_detail: None,
            lyrics_q: String::new(),
            search_tab: SearchTab::All,
            query: String::new(),

            field_focus: None,
            field_focus_last: None,
            field_sel: (0, 0),
            field_box: None,
            field_rect: None,
            field_family: "Inter",
            field_marked: None,
            field_scroll: 0.,
            field_anchor: 0,
            field_drag: None,
            field_handle: cx.focus_handle(),
            caret: 0,
            focus: cx.focus_handle(),
            keys: cx.focus_handle(),

            sel_menu: None,
            sel_rect: None,
            show_back: Page::Home,
            show_speed_menu: None,
            ep_more_menu: None,
            episode_preview: None,
            word: None,
            study: StudySheet::default(),
            practice: Practice::default(),
            study_ai: StudyAi::default(),
            ask: crate::app::ask::AskPanel::default(),
            ask_input: String::new(),
            quote_card: None,
            quote_seq: 0,

            note_title: String::new(),
            note_body: String::new(),
            note_field: 0,
            note_show: String::new(),
            note_show_open: false,
            history_clear: false,
            feed_url: String::new(),
            pl_name: String::new(),
            st_name: String::new(),
            st_url: String::new(),

            scroll: ScrollHandle::new(),
            drawer_scroll: ScrollHandle::new(),
            drawer_q: String::new(),
            drawer_show: String::new(),
            drawer_show_open: false,
            desc_open: String::new(),
            subs_more_open: false,
            subs_pick_open: false,
            intensive_blind: false,
            poster_dock_open: false,
            poster_dock_shown: false,
            poster_dock_gen: 0,
            poster_dock_hover_seq: 0,
            poster_top_open: false,
            poster_top_shown: false,
            poster_top_gen: 0,
            reader_series_open: false,
            reader_notes_open: false,
            reader_series_anim: 0,
            reader_notes_anim: 0,
            poster_wall_x: 0.,
            poster_wall_shift: 0,
            poster_wall_drag: None,
            poster_wall_moved: false,
            poster_wall_y: 0.,
            poster_wall_drag_y: None,
            poster_wall_drag_t: None,
            poster_wall_pending_y: 0.,
            poster_wall_mom_x: 0.,
            poster_wall_mom_y: 0.,
            poster_wall_anim: false,
            poster_wall_last: None,
            poster_wheel_last: None,
            poster_wheel_trackpad: false,
            poster_wheel_settle_gen: 0,
            poster_hover_tile: None,
            poster_peek: None,
            poster_peek_from: None,
            poster_peek_start: None,
            poster_peek_close: None,
            poster_center_key: None,
            poster_layout_w: 0.,
            poster_layout_h: 0.,
            poster_click_guard: false,
            poster_cam: None,
            poster_cover_stage: None,
            poster_cover_stage_gen: 0,
            poster_cover_stage_close: None,
            poster_cursor: None,
            poster_locate_flash: None,
            poster_locate_seq: 0,
            poster_playing_key: None,
            poster_hover_out: Vec::new(),
            poster_hover_gen: 0,
            poster_peek_seq: 0,
            poster_enter_sig: None,
            poster_enter_at: None,
            drawer_pending_scroll: true,
            reader_scroll: ScrollHandle::new(),
            reader_cue: None,
            reader_anchor: None,
            reader_rows: Vec::new(),
            reader_rows_for: String::new(),
            reader_rows_span: (0, 0),
            reader_col: ScrollHandle::new(),
            reader_page_rows: Vec::new(),
            reader_page_for: String::new(),
            reader_page_span: (0, 0),
            show_rows: ScrollHandle::new(),
            show_rows_for: String::new(),
            show_row_h: 0.,
            reader_follow: None,
            reader_follow_goal: 0.,
            live_rows_seen: 0,
            scrub: None,
            seek_track: ScrollHandle::new(),
            video_track: ScrollHandle::new(),
            video_scrub_at: None,
            seek_hover: None,
            win_box: (0., 0., crate::layout::WIN_W, crate::layout::WIN_H),
            narrow: false,
            content_w: crate::layout::CONTENT_W,
            page_w: crate::layout::CONTENT_W,
            page_h: crate::layout::WIN_H,
            desktop_sync: Default::default(),
            chrome_idle: Default::default(),
        }
    }
}

// ---------------------------------------------------------------------------
// 访问器：字段私有，读写一律走方法（getter / `_mut`），外部模块不能绕过方法直接动状态。
// ---------------------------------------------------------------------------
impl Ui {
    pub fn page(&self) -> Page {
        self.page
    }
    pub fn page_mut(&mut self) -> &mut Page {
        &mut self.page
    }
    pub fn sheet(&self) -> Option<Sheet> {
        self.sheet
    }
    pub fn sheet_mut(&mut self) -> &mut Option<Sheet> {
        &mut self.sheet
    }
    pub fn page_gen(&self) -> u64 {
        self.page_gen
    }
    pub fn page_gen_mut(&mut self) -> &mut u64 {
        &mut self.page_gen
    }
    pub fn page_last(&self) -> Page {
        self.page_last
    }
    pub fn page_last_mut(&mut self) -> &mut Page {
        &mut self.page_last
    }
    pub fn sheet_gen(&self) -> u64 {
        self.sheet_gen
    }
    pub fn sheet_gen_mut(&mut self) -> &mut u64 {
        &mut self.sheet_gen
    }
    pub fn sheet_last(&self) -> Option<Sheet> {
        self.sheet_last
    }
    pub fn sheet_last_mut(&mut self) -> &mut Option<Sheet> {
        &mut self.sheet_last
    }
    pub fn sheet_closing(&self) -> Option<(Sheet, u64)> {
        self.sheet_closing
    }
    pub fn sheet_closing_mut(&mut self) -> &mut Option<(Sheet, u64)> {
        &mut self.sheet_closing
    }
    pub fn sheet_ghost(&self) -> bool {
        self.sheet_ghost
    }
    pub fn sheet_ghost_mut(&mut self) -> &mut bool {
        &mut self.sheet_ghost
    }
    pub fn toast_gen(&self) -> u64 {
        self.toast_gen
    }
    pub fn toast_gen_mut(&mut self) -> &mut u64 {
        &mut self.toast_gen
    }
    pub fn toast_last(&self) -> &Option<String> {
        &self.toast_last
    }
    pub fn toast_last_mut(&mut self) -> &mut Option<String> {
        &mut self.toast_last
    }
    pub fn player_open(&self) -> bool {
        self.player_open
    }
    pub fn player_open_mut(&mut self) -> &mut bool {
        &mut self.player_open
    }
    pub fn player_open_last(&self) -> bool {
        self.player_open_last
    }
    pub fn player_open_last_mut(&mut self) -> &mut bool {
        &mut self.player_open_last
    }
    pub fn player_gen(&self) -> u64 {
        self.player_gen
    }
    pub fn player_gen_mut(&mut self) -> &mut u64 {
        &mut self.player_gen
    }
    pub fn player_closing(&self) -> Option<u64> {
        self.player_closing
    }
    pub fn player_closing_mut(&mut self) -> &mut Option<u64> {
        &mut self.player_closing
    }
    pub fn mini_visible_last(&self) -> bool {
        self.mini_visible_last
    }
    pub fn mini_visible_last_mut(&mut self) -> &mut bool {
        &mut self.mini_visible_last
    }
    pub fn mini_gen(&self) -> u64 {
        self.mini_gen
    }
    pub fn mini_gen_mut(&mut self) -> &mut u64 {
        &mut self.mini_gen
    }
    pub fn toast_fading(&self) -> bool {
        self.toast_fading
    }
    pub fn toast_fading_mut(&mut self) -> &mut bool {
        &mut self.toast_fading
    }
    pub fn word_last(&self) -> &Option<WordPanel> {
        &self.word_last
    }
    pub fn word_last_mut(&mut self) -> &mut Option<WordPanel> {
        &mut self.word_last
    }
    pub fn word_gen(&self) -> u64 {
        self.word_gen
    }
    pub fn word_gen_mut(&mut self) -> &mut u64 {
        &mut self.word_gen
    }
    pub fn word_closing(&self) -> Option<(WordPanel, u64)> {
        self.word_closing.clone()
    }
    pub fn word_closing_mut(&mut self) -> &mut Option<(WordPanel, u64)> {
        &mut self.word_closing
    }
    pub fn float_open(&self) -> bool {
        self.float_open
    }
    pub fn wallpaper_open(&self) -> bool {
        self.wallpaper_open
    }
    pub fn wallpaper_open_mut(&mut self) -> &mut bool {
        &mut self.wallpaper_open
    }
    pub fn wp_style_open(&self) -> bool {
        self.wp_style_open
    }
    pub fn wp_style_open_mut(&mut self) -> &mut bool {
        &mut self.wp_style_open
    }
    pub fn wp_style(&self) -> &crate::player::wallpaper::WpStyle {
        &self.wp_style
    }
    pub fn wp_style_mut(&mut self) -> &mut crate::player::wallpaper::WpStyle {
        &mut self.wp_style
    }
    pub fn immersive(&self) -> bool {
        self.immersive
    }
    pub fn immersive_mut(&mut self) -> &mut bool {
        &mut self.immersive
    }
    pub fn wp_fs(&self) -> bool {
        self.wp_fs
    }
    pub fn wp_fs_mut(&mut self) -> &mut bool {
        &mut self.wp_fs
    }
    pub fn theme_pop_open(&self) -> bool {
        self.theme_pop_open
    }
    pub fn theme_pop_open_mut(&mut self) -> &mut bool {
        &mut self.theme_pop_open
    }
    pub fn theme_pop_gen(&self) -> u64 {
        self.theme_pop_gen
    }
    pub fn theme_pop_gen_mut(&mut self) -> &mut u64 {
        &mut self.theme_pop_gen
    }
    pub fn theme_pop_last(&self) -> bool {
        self.theme_pop_last
    }
    pub fn theme_pop_last_mut(&mut self) -> &mut bool {
        &mut self.theme_pop_last
    }
    pub fn theme_pop_closing(&self) -> Option<u64> {
        self.theme_pop_closing
    }
    pub fn theme_pop_closing_mut(&mut self) -> &mut Option<u64> {
        &mut self.theme_pop_closing
    }
    pub fn disc_tab_last(&self) -> u8 {
        self.disc_tab_last
    }
    pub fn disc_tab_last_mut(&mut self) -> &mut u8 {
        &mut self.disc_tab_last
    }
    pub fn disc_tab_gen(&self) -> u64 {
        self.disc_tab_gen
    }
    pub fn disc_tab_gen_mut(&mut self) -> &mut u64 {
        &mut self.disc_tab_gen
    }
    pub fn set_sec_last(&self) -> usize {
        self.set_sec_last
    }
    pub fn set_sec_last_mut(&mut self) -> &mut usize {
        &mut self.set_sec_last
    }
    pub fn set_sec_gen(&self) -> u64 {
        self.set_sec_gen
    }
    pub fn set_sec_gen_mut(&mut self) -> &mut u64 {
        &mut self.set_sec_gen
    }
    pub fn theme_pop_rect(&self) -> Option<(f32, f32, f32, f32)> {
        self.theme_pop_rect
    }
    pub fn theme_pop_rect_mut(&mut self) -> &mut Option<(f32, f32, f32, f32)> {
        &mut self.theme_pop_rect
    }
    pub fn theme_pair(&self) -> &crate::theme::ThemePair {
        &self.theme_pair
    }
    pub fn theme_pair_mut(&mut self) -> &mut crate::theme::ThemePair {
        &mut self.theme_pair
    }
    pub fn tools_hint_open(&self) -> bool {
        self.tools_hint_open
    }
    pub fn tools_hint_open_mut(&mut self) -> &mut bool {
        &mut self.tools_hint_open
    }
    pub fn guide_hidden(&self) -> bool {
        self.guide_hidden
    }
    pub fn guide_hidden_mut(&mut self) -> &mut bool {
        &mut self.guide_hidden
    }
    pub fn float_open_mut(&mut self) -> &mut bool {
        &mut self.float_open
    }
    pub fn tab(&self) -> usize {
        self.tab
    }
    pub fn tab_mut(&mut self) -> &mut usize {
        &mut self.tab
    }
    pub fn set_sec(&self) -> usize {
        self.set_sec
    }
    pub fn set_sec_mut(&mut self) -> &mut usize {
        &mut self.set_sec
    }
    pub fn toast(&self) -> &Option<String> {
        &self.toast
    }
    pub fn toast_mut(&mut self) -> &mut Option<String> {
        &mut self.toast
    }
    pub fn toast_hide_at(&self) -> Option<std::time::Instant> {
        self.toast_hide_at
    }
    pub fn toast_hide_at_mut(&mut self) -> &mut Option<std::time::Instant> {
        &mut self.toast_hide_at
    }
    pub fn undo(&self) -> Option<&UndoAction> {
        self.undo.as_ref()
    }
    pub fn set_undo(&mut self, action: Option<UndoAction>) {
        self.undo = action;
    }
    pub fn take_undo(&mut self) -> Option<UndoAction> {
        self.undo.take()
    }
    pub fn fx_phase(&self) -> u32 {
        self.fx_phase
    }
    pub fn fx_phase_mut(&mut self) -> &mut u32 {
        &mut self.fx_phase
    }
    pub fn theme_edit(&self) -> &ThemeEditUi {
        &self.theme_edit
    }
    pub fn theme_edit_mut(&mut self) -> &mut ThemeEditUi {
        &mut self.theme_edit
    }
    pub fn begin_theme_edit(&mut self, id: &str, json: &str) {
        self.theme_edit = ThemeEditUi::begin(id, json);
    }
    pub fn theme_field(&self, i: usize) -> &String {
        self.theme_edit.field(i)
    }
    pub fn theme_field_mut(&mut self, i: usize) -> &mut String {
        self.theme_edit.field_mut(i)
    }
    pub fn theme_archive_password(&self) -> &String {
        &self.theme_archive_password
    }
    pub fn theme_archive_password_mut(&mut self) -> &mut String {
        &mut self.theme_archive_password
    }
    pub fn fav_q(&self) -> &String {
        &self.fav_q
    }
    pub fn fav_q_mut(&mut self) -> &mut String {
        &mut self.fav_q
    }
    pub fn fav_sort(&self) -> u8 {
        self.fav_sort
    }
    pub fn fav_sort_mut(&mut self) -> &mut u8 {
        &mut self.fav_sort
    }
    pub fn hist_q(&self) -> &String {
        &self.hist_q
    }
    pub fn hist_q_mut(&mut self) -> &mut String {
        &mut self.hist_q
    }
    pub fn stats_range(&self) -> u8 {
        self.stats_range
    }
    pub fn stats_range_mut(&mut self) -> &mut u8 {
        &mut self.stats_range
    }
    pub fn mod_q(&self) -> &String {
        &self.mod_q
    }
    pub fn mod_q_mut(&mut self) -> &mut String {
        &mut self.mod_q
    }
    pub fn type_note(&self) -> &String {
        &self.type_note
    }
    pub fn type_note_mut(&mut self) -> &mut String {
        &mut self.type_note
    }
    pub fn type_note_kind(&self) -> u8 {
        self.type_note_kind
    }
    pub fn type_note_kind_mut(&mut self) -> &mut u8 {
        &mut self.type_note_kind
    }
    pub fn excerpt_clear_ask(&self) -> bool {
        self.excerpt_clear_ask
    }
    pub fn excerpt_clear_ask_mut(&mut self) -> &mut bool {
        &mut self.excerpt_clear_ask
    }
    pub fn confirm(&self) -> Option<ConfirmAction> {
        self.confirm.clone()
    }
    pub fn confirm_mut(&mut self) -> &mut Option<ConfirmAction> {
        &mut self.confirm
    }
    pub fn disc_sort(&self) -> u8 {
        self.disc_sort
    }
    pub fn disc_sort_mut(&mut self) -> &mut u8 {
        &mut self.disc_sort
    }
    pub fn disc_sub(&self) -> u8 {
        self.disc_sub
    }
    pub fn disc_sub_mut(&mut self) -> &mut u8 {
        &mut self.disc_sub
    }
    pub fn disc_tab(&self) -> u8 {
        self.disc_tab
    }
    pub fn disc_tab_mut(&mut self) -> &mut u8 {
        &mut self.disc_tab
    }
    pub fn disc_cat(&self) -> u8 {
        self.disc_cat
    }
    pub fn disc_cat_mut(&mut self) -> &mut u8 {
        &mut self.disc_cat
    }
    pub fn disc_ye_year(&self) -> i32 {
        self.disc_ye_year
    }
    pub fn disc_ye_year_mut(&mut self) -> &mut i32 {
        &mut self.disc_ye_year
    }
    pub fn disc_ye_outlet(&self) -> &str {
        &self.disc_ye_outlet
    }
    pub fn disc_ye_outlet_mut(&mut self) -> &mut String {
        &mut self.disc_ye_outlet
    }
    pub fn disc_ye_lang(&self) -> &str {
        &self.disc_ye_lang
    }
    pub fn disc_ye_lang_mut(&mut self) -> &mut String {
        &mut self.disc_ye_lang
    }
    pub fn disc_ye_source(&self) -> &str {
        &self.disc_ye_source
    }
    pub fn disc_ye_source_mut(&mut self) -> &mut String {
        &mut self.disc_ye_source
    }
    pub fn disc_ye_subject(&self) -> &str {
        &self.disc_ye_subject
    }
    pub fn disc_ye_subject_mut(&mut self) -> &mut String {
        &mut self.disc_ye_subject
    }
    pub fn disc_ye_all(&self) -> bool {
        self.disc_ye_all
    }
    pub fn disc_ye_all_mut(&mut self) -> &mut bool {
        &mut self.disc_ye_all
    }
    pub fn disc_ye_list(&self) -> &str {
        &self.disc_ye_list
    }
    pub fn disc_ye_list_mut(&mut self) -> &mut String {
        &mut self.disc_ye_list
    }
    pub fn disc_ye_section(&self) -> usize {
        self.disc_ye_section
    }
    pub fn disc_ye_section_mut(&mut self) -> &mut usize {
        &mut self.disc_ye_section
    }
    pub fn disc_ye_page(&self) -> usize {
        self.disc_ye_page
    }
    pub fn disc_ye_page_mut(&mut self) -> &mut usize {
        &mut self.disc_ye_page
    }
    pub fn disc_region(&self) -> &str {
        &self.disc_region
    }
    pub fn disc_region_mut(&mut self) -> &mut String {
        &mut self.disc_region
    }
    pub fn disc_q(&self) -> &String {
        &self.disc_q
    }
    pub fn disc_q_mut(&mut self) -> &mut String {
        &mut self.disc_q
    }
    pub fn dl_q(&self) -> &String {
        &self.dl_q
    }
    pub fn dl_q_mut(&mut self) -> &mut String {
        &mut self.dl_q
    }
    pub fn library_q(&self) -> &String {
        &self.library_q
    }
    pub fn library_q_mut(&mut self) -> &mut String {
        &mut self.library_q
    }
    pub fn find_open(&self) -> bool {
        self.find_open
    }
    pub fn ad_mark(&self) -> &Option<(String, f32)> {
        &self.ad_mark
    }
    pub fn ad_mark_mut(&mut self) -> &mut Option<(String, f32)> {
        &mut self.ad_mark
    }
    pub fn find_open_mut(&mut self) -> &mut bool {
        &mut self.find_open
    }
    pub fn find_q(&self) -> &String {
        &self.find_q
    }
    pub fn find_q_mut(&mut self) -> &mut String {
        &mut self.find_q
    }
    pub fn find_last_q(&self) -> &String {
        &self.find_last_q
    }
    pub fn find_last_q_mut(&mut self) -> &mut String {
        &mut self.find_last_q
    }
    pub fn find_at(&self) -> usize {
        self.find_at
    }
    pub fn find_at_mut(&mut self) -> &mut usize {
        &mut self.find_at
    }
    pub fn radio_tab(&self) -> u8 {
        self.radio_tab
    }
    pub fn radio_rows_ver(&self) -> u32 {
        self.radio_rows_ver
    }
    pub fn radio_rows_ver_mut(&mut self) -> &mut u32 {
        &mut self.radio_rows_ver
    }
    pub fn radio_tab_mut(&mut self) -> &mut u8 {
        &mut self.radio_tab
    }
    pub fn radio_show(&self) -> usize {
        self.radio_show
    }
    pub fn radio_show_mut(&mut self) -> &mut usize {
        &mut self.radio_show
    }
    pub fn radio_detail(&self) -> &RadioDetailUi {
        &self.radio_detail
    }
    pub fn radio_detail_mut(&mut self) -> &mut RadioDetailUi {
        &mut self.radio_detail
    }
    pub fn audio(&self) -> &AudioUi {
        &self.audio
    }
    pub fn audio_mut(&mut self) -> &mut AudioUi {
        &mut self.audio
    }
    pub fn podcast_detail(&self) -> Option<&PodcastPreview> {
        self.podcast_detail.as_ref()
    }
    pub fn podcast_detail_mut(&mut self) -> &mut Option<PodcastPreview> {
        &mut self.podcast_detail
    }
    pub fn lyrics_q(&self) -> &String {
        &self.lyrics_q
    }
    pub fn lyrics_q_mut(&mut self) -> &mut String {
        &mut self.lyrics_q
    }
    pub(crate) fn search_tab(&self) -> SearchTab {
        self.search_tab
    }
    pub(crate) fn search_tab_mut(&mut self) -> &mut SearchTab {
        &mut self.search_tab
    }
    pub fn query(&self) -> &String {
        &self.query
    }
    pub fn query_mut(&mut self) -> &mut String {
        &mut self.query
    }
    pub fn field_focus(&self) -> Option<Field> {
        self.field_focus
    }
    pub fn field_focus_mut(&mut self) -> &mut Option<Field> {
        &mut self.field_focus
    }
    pub fn field_focus_last(&self) -> Option<Field> {
        self.field_focus_last
    }
    pub fn field_focus_last_mut(&mut self) -> &mut Option<Field> {
        &mut self.field_focus_last
    }
    pub fn field_sel(&self) -> (usize, usize) {
        self.field_sel
    }
    pub fn field_sel_mut(&mut self) -> &mut (usize, usize) {
        &mut self.field_sel
    }
    pub fn field_box(&self) -> Option<(f32, f32)> {
        self.field_box
    }
    pub fn field_box_mut(&mut self) -> &mut Option<(f32, f32)> {
        &mut self.field_box
    }
    pub fn field_rect(&self) -> Option<(f32, f32, f32, f32)> {
        self.field_rect
    }
    pub fn field_rect_mut(&mut self) -> &mut Option<(f32, f32, f32, f32)> {
        &mut self.field_rect
    }
    pub fn field_family(&self) -> &'static str {
        self.field_family
    }
    pub fn field_family_mut(&mut self) -> &mut &'static str {
        &mut self.field_family
    }
    pub fn field_marked(&self) -> Option<(usize, usize)> {
        self.field_marked
    }
    pub fn field_marked_mut(&mut self) -> &mut Option<(usize, usize)> {
        &mut self.field_marked
    }
    pub fn field_scroll(&self) -> f32 {
        self.field_scroll
    }
    pub fn field_scroll_mut(&mut self) -> &mut f32 {
        &mut self.field_scroll
    }
    pub fn field_anchor(&self) -> usize {
        self.field_anchor
    }
    pub fn field_anchor_mut(&mut self) -> &mut usize {
        &mut self.field_anchor
    }
    pub fn field_drag(&self) -> Option<Field> {
        self.field_drag
    }
    pub fn field_drag_mut(&mut self) -> &mut Option<Field> {
        &mut self.field_drag
    }
    pub fn field_handle(&self) -> &FocusHandle {
        &self.field_handle
    }
    pub fn caret(&self) -> usize {
        self.caret
    }
    pub fn focus(&self) -> &FocusHandle {
        &self.focus
    }
    pub fn keys(&self) -> &FocusHandle {
        &self.keys
    }
    pub fn sel_menu(&self) -> Option<(u8, f32, f32)> {
        self.sel_menu
    }
    pub fn sel_menu_mut(&mut self) -> &mut Option<(u8, f32, f32)> {
        &mut self.sel_menu
    }
    pub fn sel_rect(&self) -> Option<(f32, f32, f32, f32)> {
        self.sel_rect
    }
    pub fn sel_rect_mut(&mut self) -> &mut Option<(f32, f32, f32, f32)> {
        &mut self.sel_rect
    }
    pub fn show_back(&self) -> Page {
        self.show_back
    }
    pub fn show_back_mut(&mut self) -> &mut Page {
        &mut self.show_back
    }
    pub fn show_speed_menu(&self) -> Option<(f32, f32, f32, f32)> {
        self.show_speed_menu
    }
    pub fn show_speed_menu_mut(&mut self) -> &mut Option<(f32, f32, f32, f32)> {
        &mut self.show_speed_menu
    }
    pub fn ep_more_menu(&self) -> Option<(f32, f32, f32, f32)> {
        self.ep_more_menu
    }
    pub fn ep_more_menu_mut(&mut self) -> &mut Option<(f32, f32, f32, f32)> {
        &mut self.ep_more_menu
    }
    pub fn episode_preview(&self) -> Option<&String> {
        self.episode_preview.as_ref()
    }
    pub fn episode_preview_mut(&mut self) -> &mut Option<String> {
        &mut self.episode_preview
    }
    pub fn word(&self) -> &Option<WordPanel> {
        &self.word
    }
    pub fn word_mut(&mut self) -> &mut Option<WordPanel> {
        &mut self.word
    }
    pub fn study(&self) -> &StudySheet {
        &self.study
    }
    pub fn desktop_sync(&self) -> &crate::desktop_wallpaper::LiveSyncState {
        &self.desktop_sync
    }
    pub fn desktop_sync_mut(&mut self) -> &mut crate::desktop_wallpaper::LiveSyncState {
        &mut self.desktop_sync
    }
    pub fn chrome_idle(&self) -> &ChromeIdle {
        &self.chrome_idle
    }
    pub fn chrome_idle_mut(&mut self) -> &mut ChromeIdle {
        &mut self.chrome_idle
    }
    pub fn chrome_animating(&self) -> bool {
        self.chrome_idle.nav_anim.is_some()
            || self.chrome_idle.search_anim.is_some()
            || self.chrome_idle.rail_anim.is_some()
    }
    pub fn study_mut(&mut self) -> &mut StudySheet {
        &mut self.study
    }
    pub fn practice(&self) -> &Practice {
        &self.practice
    }
    pub fn practice_mut(&mut self) -> &mut Practice {
        &mut self.practice
    }
    pub fn study_ai(&self) -> &StudyAi {
        &self.study_ai
    }
    pub fn study_ai_mut(&mut self) -> &mut StudyAi {
        &mut self.study_ai
    }
    pub fn ask(&self) -> &crate::app::ask::AskPanel {
        &self.ask
    }
    pub fn ask_mut(&mut self) -> &mut crate::app::ask::AskPanel {
        &mut self.ask
    }
    pub fn ask_input(&self) -> &String {
        &self.ask_input
    }
    pub fn ask_input_mut(&mut self) -> &mut String {
        &mut self.ask_input
    }
    pub fn quote_card(&self) -> &Option<QuoteCard> {
        &self.quote_card
    }
    pub fn quote_card_mut(&mut self) -> &mut Option<QuoteCard> {
        &mut self.quote_card
    }
    pub fn quote_seq(&self) -> u64 {
        self.quote_seq
    }
    pub fn quote_seq_mut(&mut self) -> &mut u64 {
        &mut self.quote_seq
    }
    pub fn note_title(&self) -> &String {
        &self.note_title
    }
    pub fn note_title_mut(&mut self) -> &mut String {
        &mut self.note_title
    }
    pub fn note_body(&self) -> &String {
        &self.note_body
    }
    pub fn note_body_mut(&mut self) -> &mut String {
        &mut self.note_body
    }
    pub fn note_field(&self) -> u8 {
        self.note_field
    }
    pub fn note_field_mut(&mut self) -> &mut u8 {
        &mut self.note_field
    }
    pub fn note_show(&self) -> &String {
        &self.note_show
    }
    pub fn note_show_mut(&mut self) -> &mut String {
        &mut self.note_show
    }
    pub fn note_show_open(&self) -> bool {
        self.note_show_open
    }
    pub fn note_show_open_mut(&mut self) -> &mut bool {
        &mut self.note_show_open
    }
    pub fn history_clear(&self) -> bool {
        self.history_clear
    }
    pub fn history_clear_mut(&mut self) -> &mut bool {
        &mut self.history_clear
    }
    pub fn feed_url(&self) -> &String {
        &self.feed_url
    }
    pub fn feed_url_mut(&mut self) -> &mut String {
        &mut self.feed_url
    }
    pub fn pl_name(&self) -> &String {
        &self.pl_name
    }
    pub fn pl_name_mut(&mut self) -> &mut String {
        &mut self.pl_name
    }
    pub fn st_name(&self) -> &String {
        &self.st_name
    }
    pub fn st_name_mut(&mut self) -> &mut String {
        &mut self.st_name
    }
    pub fn st_url(&self) -> &String {
        &self.st_url
    }
    pub fn st_url_mut(&mut self) -> &mut String {
        &mut self.st_url
    }
    pub fn scroll(&self) -> &ScrollHandle {
        &self.scroll
    }
    pub fn drawer_scroll(&self) -> &ScrollHandle {
        &self.drawer_scroll
    }
    pub fn drawer_q(&self) -> &String {
        &self.drawer_q
    }
    pub fn drawer_q_mut(&mut self) -> &mut String {
        &mut self.drawer_q
    }
    pub fn drawer_show(&self) -> &String {
        &self.drawer_show
    }

    pub fn drawer_show_mut(&mut self) -> &mut String {
        &mut self.drawer_show
    }

    pub fn drawer_show_open(&self) -> bool {
        self.drawer_show_open
    }

    pub fn set_drawer_show_open(&mut self, v: bool) {
        self.drawer_show_open = v;
    }
    pub fn desc_open(&self) -> &str {
        &self.desc_open
    }
    pub fn desc_open_mut(&mut self) -> &mut String {
        &mut self.desc_open
    }
    pub fn subs_more_open(&self) -> bool {
        self.subs_more_open
    }
    pub fn subs_more_open_mut(&mut self) -> &mut bool {
        &mut self.subs_more_open
    }
    pub fn subs_pick_open(&self) -> bool {
        self.subs_pick_open
    }
    pub fn subs_pick_open_mut(&mut self) -> &mut bool {
        &mut self.subs_pick_open
    }
    pub fn intensive_blind(&self) -> bool {
        self.intensive_blind
    }
    pub fn intensive_blind_mut(&mut self) -> &mut bool {
        &mut self.intensive_blind
    }
    pub fn poster_dock_open(&self) -> bool {
        self.poster_dock_open
    }
    pub fn poster_dock_open_mut(&mut self) -> &mut bool {
        &mut self.poster_dock_open
    }
    pub fn poster_dock_shown(&self) -> bool {
        self.poster_dock_shown
    }
    pub fn poster_dock_shown_mut(&mut self) -> &mut bool {
        &mut self.poster_dock_shown
    }
    pub fn poster_dock_gen(&self) -> u64 {
        self.poster_dock_gen
    }
    pub fn poster_dock_gen_mut(&mut self) -> &mut u64 {
        &mut self.poster_dock_gen
    }
    pub fn poster_dock_hover_seq(&self) -> u64 {
        self.poster_dock_hover_seq
    }
    pub fn poster_dock_hover_seq_mut(&mut self) -> &mut u64 {
        &mut self.poster_dock_hover_seq
    }
    pub fn poster_top_open(&self) -> bool {
        self.poster_top_open
    }
    pub fn poster_top_open_mut(&mut self) -> &mut bool {
        &mut self.poster_top_open
    }
    pub fn poster_top_shown(&self) -> bool {
        self.poster_top_shown
    }
    pub fn poster_top_shown_mut(&mut self) -> &mut bool {
        &mut self.poster_top_shown
    }
    pub fn poster_top_gen(&self) -> u64 {
        self.poster_top_gen
    }
    pub fn poster_top_gen_mut(&mut self) -> &mut u64 {
        &mut self.poster_top_gen
    }
    pub fn reader_series_open(&self) -> bool {
        self.reader_series_open
    }
    pub fn reader_series_open_mut(&mut self) -> &mut bool {
        &mut self.reader_series_open
    }
    pub fn reader_notes_open(&self) -> bool {
        self.reader_notes_open
    }
    pub fn reader_notes_open_mut(&mut self) -> &mut bool {
        &mut self.reader_notes_open
    }
    pub fn reader_series_anim(&self) -> u64 {
        self.reader_series_anim
    }
    pub fn reader_series_anim_mut(&mut self) -> &mut u64 {
        &mut self.reader_series_anim
    }
    pub fn reader_notes_anim(&self) -> u64 {
        self.reader_notes_anim
    }
    pub fn reader_notes_anim_mut(&mut self) -> &mut u64 {
        &mut self.reader_notes_anim
    }

    pub fn poster_wall_x(&self) -> f32 {
        self.poster_wall_x
    }
    pub fn poster_wall_x_mut(&mut self) -> &mut f32 {
        &mut self.poster_wall_x
    }
    pub fn poster_wall_shift(&self) -> i32 {
        self.poster_wall_shift
    }
    pub fn poster_wall_shift_mut(&mut self) -> &mut i32 {
        &mut self.poster_wall_shift
    }
    pub fn poster_wall_drag(&self) -> Option<f32> {
        self.poster_wall_drag
    }
    pub fn poster_wall_drag_mut(&mut self) -> &mut Option<f32> {
        &mut self.poster_wall_drag
    }
    pub fn poster_wall_moved(&self) -> bool {
        self.poster_wall_moved
    }
    pub fn poster_wall_moved_mut(&mut self) -> &mut bool {
        &mut self.poster_wall_moved
    }
    pub fn poster_wall_y(&self) -> f32 {
        self.poster_wall_y
    }
    pub fn poster_wall_y_mut(&mut self) -> &mut f32 {
        &mut self.poster_wall_y
    }
    pub fn poster_wall_drag_y(&self) -> Option<f32> {
        self.poster_wall_drag_y
    }
    pub fn poster_wall_drag_y_mut(&mut self) -> &mut Option<f32> {
        &mut self.poster_wall_drag_y
    }
    pub fn poster_wall_drag_t(&self) -> Option<std::time::Instant> {
        self.poster_wall_drag_t
    }
    pub fn poster_wall_drag_t_mut(&mut self) -> &mut Option<std::time::Instant> {
        &mut self.poster_wall_drag_t
    }
    pub fn poster_wall_pending_y(&self) -> f32 {
        self.poster_wall_pending_y
    }
    pub fn poster_wall_pending_y_mut(&mut self) -> &mut f32 {
        &mut self.poster_wall_pending_y
    }
    pub fn poster_wall_mom_x(&self) -> f32 {
        self.poster_wall_mom_x
    }
    pub fn poster_wall_mom_x_mut(&mut self) -> &mut f32 {
        &mut self.poster_wall_mom_x
    }
    pub fn poster_wall_mom_y(&self) -> f32 {
        self.poster_wall_mom_y
    }
    pub fn poster_wall_mom_y_mut(&mut self) -> &mut f32 {
        &mut self.poster_wall_mom_y
    }
    pub fn poster_wall_anim(&self) -> bool {
        self.poster_wall_anim
    }
    pub fn poster_wall_anim_mut(&mut self) -> &mut bool {
        &mut self.poster_wall_anim
    }
    pub fn poster_wall_last(&self) -> Option<std::time::Instant> {
        self.poster_wall_last
    }
    pub fn poster_wall_last_mut(&mut self) -> &mut Option<std::time::Instant> {
        &mut self.poster_wall_last
    }

    pub fn poster_wheel_last(&self) -> Option<std::time::Instant> {
        self.poster_wheel_last
    }

    pub fn poster_wheel_last_mut(&mut self) -> &mut Option<std::time::Instant> {
        &mut self.poster_wheel_last
    }

    pub fn poster_wheel_trackpad(&self) -> bool {
        self.poster_wheel_trackpad
    }

    pub fn poster_wheel_trackpad_mut(&mut self) -> &mut bool {
        &mut self.poster_wheel_trackpad
    }
    pub fn poster_wheel_settle_gen(&self) -> u64 {
        self.poster_wheel_settle_gen
    }
    pub fn poster_wheel_settle_gen_mut(&mut self) -> &mut u64 {
        &mut self.poster_wheel_settle_gen
    }
    pub fn poster_hover_tile(&self) -> Option<usize> {
        self.poster_hover_tile
    }
    pub fn poster_hover_tile_mut(&mut self) -> &mut Option<usize> {
        &mut self.poster_hover_tile
    }
    pub fn poster_peek(&self) -> Option<usize> {
        self.poster_peek
    }
    pub fn poster_peek_mut(&mut self) -> &mut Option<usize> {
        &mut self.poster_peek
    }
    pub fn poster_peek_from(&self) -> Option<(f32, f32, f32, f32)> {
        self.poster_peek_from
    }
    pub fn poster_peek_from_mut(&mut self) -> &mut Option<(f32, f32, f32, f32)> {
        &mut self.poster_peek_from
    }
    pub fn poster_peek_start(&self) -> Option<std::time::Instant> {
        self.poster_peek_start
    }
    pub fn poster_peek_start_mut(&mut self) -> &mut Option<std::time::Instant> {
        &mut self.poster_peek_start
    }
    pub fn poster_peek_close(&self) -> Option<(usize, std::time::Instant)> {
        self.poster_peek_close
    }
    pub fn poster_peek_close_mut(&mut self) -> &mut Option<(usize, std::time::Instant)> {
        &mut self.poster_peek_close
    }
    pub fn poster_center_key(&self) -> Option<usize> {
        self.poster_center_key
    }
    pub fn poster_center_key_mut(&mut self) -> &mut Option<usize> {
        &mut self.poster_center_key
    }
    pub fn poster_layout_w(&self) -> f32 {
        self.poster_layout_w
    }
    pub fn poster_layout_w_mut(&mut self) -> &mut f32 {
        &mut self.poster_layout_w
    }
    pub fn poster_layout_h(&self) -> f32 {
        self.poster_layout_h
    }
    pub fn poster_layout_h_mut(&mut self) -> &mut f32 {
        &mut self.poster_layout_h
    }
    pub fn poster_click_guard(&self) -> bool {
        self.poster_click_guard
    }
    pub fn poster_click_guard_mut(&mut self) -> &mut bool {
        &mut self.poster_click_guard
    }
    pub fn poster_cam(&self) -> Option<(std::time::Instant, f32, f32, f32, f32, i32)> {
        self.poster_cam
    }
    pub fn poster_cam_mut(&mut self) -> &mut Option<(std::time::Instant, f32, f32, f32, f32, i32)> {
        &mut self.poster_cam
    }
    pub fn poster_cover_stage(&self) -> Option<&str> {
        self.poster_cover_stage.as_deref()
    }
    pub fn poster_cover_stage_mut(&mut self) -> &mut Option<String> {
        &mut self.poster_cover_stage
    }
    pub fn poster_cover_stage_gen(&self) -> u64 {
        self.poster_cover_stage_gen
    }
    pub fn poster_cover_stage_gen_mut(&mut self) -> &mut u64 {
        &mut self.poster_cover_stage_gen
    }
    pub fn poster_cover_stage_close(&self) -> Option<&(String, std::time::Instant, u64)> {
        self.poster_cover_stage_close.as_ref()
    }
    pub fn poster_cover_stage_close_mut(
        &mut self,
    ) -> &mut Option<(String, std::time::Instant, u64)> {
        &mut self.poster_cover_stage_close
    }
    pub fn poster_hover_gen(&self) -> u64 {
        self.poster_hover_gen
    }
    pub fn poster_hover_gen_mut(&mut self) -> &mut u64 {
        &mut self.poster_hover_gen
    }
    pub fn poster_peek_seq(&self) -> u64 {
        self.poster_peek_seq
    }
    pub fn poster_peek_seq_mut(&mut self) -> &mut u64 {
        &mut self.poster_peek_seq
    }
    pub fn poster_cursor(&self) -> Option<usize> {
        self.poster_cursor
    }
    pub fn poster_cursor_mut(&mut self) -> &mut Option<usize> {
        &mut self.poster_cursor
    }
    pub fn poster_locate_flash(&self) -> Option<(usize, u64)> {
        self.poster_locate_flash
    }
    pub fn poster_locate_flash_mut(&mut self) -> &mut Option<(usize, u64)> {
        &mut self.poster_locate_flash
    }
    pub fn poster_locate_seq(&self) -> u64 {
        self.poster_locate_seq
    }
    pub fn poster_locate_seq_mut(&mut self) -> &mut u64 {
        &mut self.poster_locate_seq
    }
    pub fn poster_playing_key(&self) -> Option<usize> {
        self.poster_playing_key
    }
    pub fn poster_playing_key_mut(&mut self) -> &mut Option<usize> {
        &mut self.poster_playing_key
    }
    pub fn poster_hover_out(&self) -> &[(usize, std::time::Instant, u64)] {
        &self.poster_hover_out
    }
    pub fn poster_hover_out_mut(&mut self) -> &mut Vec<(usize, std::time::Instant, u64)> {
        &mut self.poster_hover_out
    }
    pub fn poster_enter_sig(&self) -> Option<(u64, crate::theme::Pack)> {
        self.poster_enter_sig
    }
    pub fn poster_enter_sig_mut(&mut self) -> &mut Option<(u64, crate::theme::Pack)> {
        &mut self.poster_enter_sig
    }
    pub fn poster_enter_at(&self) -> Option<std::time::Instant> {
        self.poster_enter_at
    }
    pub fn poster_enter_at_mut(&mut self) -> &mut Option<std::time::Instant> {
        &mut self.poster_enter_at
    }

    pub fn drawer_pending_scroll(&self) -> bool {
        self.drawer_pending_scroll
    }
    pub fn set_drawer_pending_scroll(&mut self, v: bool) {
        self.drawer_pending_scroll = v;
    }
    pub fn reader_scroll(&self) -> &ScrollHandle {
        &self.reader_scroll
    }
    pub fn reader_cue(&self) -> Option<usize> {
        self.reader_cue
    }
    pub fn reader_cue_mut(&mut self) -> &mut Option<usize> {
        &mut self.reader_cue
    }
    pub fn reader_anchor(&self) -> Option<usize> {
        self.reader_anchor
    }
    pub fn scrubbing(&self) -> bool {
        self.scrub.is_some()
    }
    /// 上一次拖动事件的时间（tick 用它判断「手已经松开了」）
    pub fn scrub_at(&self) -> Option<std::time::Instant> {
        self.scrub
    }
    pub fn scrub_touch(&mut self) {
        self.scrub = Some(std::time::Instant::now());
    }
    pub fn scrub_clear(&mut self) {
        self.scrub = None;
    }
    pub fn seek_track(&self) -> &ScrollHandle {
        &self.seek_track
    }
    pub fn video_track(&self) -> &ScrollHandle {
        &self.video_track
    }
    /// 视频进度条拖动节流：点击立即生效，拖动每 180ms 最多 seek 一次
    pub fn video_scrub_allow(&mut self, immediate: bool) -> bool {
        let now = std::time::Instant::now();
        let due = self
            .video_scrub_at
            .is_none_or(|t| now.duration_since(t).as_millis() >= 180);
        if immediate || due {
            self.video_scrub_at = Some(now);
            true
        } else {
            false
        }
    }
    pub fn seek_hover(&self) -> Option<f32> {
        self.seek_hover
    }
    pub fn seek_hover_mut(&mut self) -> &mut Option<f32> {
        &mut self.seek_hover
    }
    pub fn reader_anchor_mut(&mut self) -> &mut Option<usize> {
        &mut self.reader_anchor
    }
    pub fn reader_rows(&self) -> &Vec<f32> {
        &self.reader_rows
    }
    pub fn reader_rows_mut(&mut self) -> &mut Vec<f32> {
        &mut self.reader_rows
    }
    pub fn reader_rows_for(&self) -> &String {
        &self.reader_rows_for
    }
    pub fn reader_rows_for_mut(&mut self) -> &mut String {
        &mut self.reader_rows_for
    }
    pub fn reader_rows_span(&self) -> (usize, usize) {
        self.reader_rows_span
    }
    pub fn reader_rows_span_mut(&mut self) -> &mut (usize, usize) {
        &mut self.reader_rows_span
    }
    pub fn reader_col(&self) -> &ScrollHandle {
        &self.reader_col
    }
    pub fn reader_page_rows(&self) -> &Vec<f32> {
        &self.reader_page_rows
    }
    pub fn reader_page_rows_mut(&mut self) -> &mut Vec<f32> {
        &mut self.reader_page_rows
    }
    pub fn reader_page_for(&self) -> &String {
        &self.reader_page_for
    }
    pub fn reader_page_for_mut(&mut self) -> &mut String {
        &mut self.reader_page_for
    }
    pub fn reader_page_span(&self) -> (usize, usize) {
        self.reader_page_span
    }
    pub fn reader_page_span_mut(&mut self) -> &mut (usize, usize) {
        &mut self.reader_page_span
    }
    pub fn show_rows(&self) -> &ScrollHandle {
        &self.show_rows
    }
    pub fn show_rows_for(&self) -> &String {
        &self.show_rows_for
    }
    pub fn show_rows_for_mut(&mut self) -> &mut String {
        &mut self.show_rows_for
    }
    pub fn show_row_h(&self) -> f32 {
        self.show_row_h
    }
    pub fn show_row_h_mut(&mut self) -> &mut f32 {
        &mut self.show_row_h
    }
    pub fn reader_follow(&self) -> Option<usize> {
        self.reader_follow
    }
    pub fn reader_follow_mut(&mut self) -> &mut Option<usize> {
        &mut self.reader_follow
    }
    pub fn reader_follow_goal(&self) -> f32 {
        self.reader_follow_goal
    }
    pub fn reader_follow_goal_mut(&mut self) -> &mut f32 {
        &mut self.reader_follow_goal
    }
    pub fn live_rows_seen(&self) -> usize {
        self.live_rows_seen
    }
    pub fn live_rows_seen_mut(&mut self) -> &mut usize {
        &mut self.live_rows_seen
    }
    pub fn win_box(&self) -> (f32, f32, f32, f32) {
        self.win_box
    }
    pub fn win_box_mut(&mut self) -> &mut (f32, f32, f32, f32) {
        &mut self.win_box
    }
    pub fn narrow(&self) -> bool {
        self.narrow
    }
    pub fn narrow_mut(&mut self) -> &mut bool {
        &mut self.narrow
    }
    pub fn content_w(&self) -> f32 {
        self.content_w
    }
    pub fn content_w_mut(&mut self) -> &mut f32 {
        &mut self.content_w
    }
    pub fn page_w(&self) -> f32 {
        self.page_w
    }
    pub fn page_w_mut(&mut self) -> &mut f32 {
        &mut self.page_w
    }
    pub fn page_h(&self) -> f32 {
        self.page_h
    }
    pub fn page_h_mut(&mut self) -> &mut f32 {
        &mut self.page_h
    }

    /// 单集页「AI 概览卡」会话状态（读）。
    pub fn ov(&self) -> &OvCard {
        &self.ov
    }

    /// 单集页「AI 概览卡」会话状态（写）。
    pub fn ov_mut(&mut self) -> &mut OvCard {
        &mut self.ov
    }

    /// 阅读页「按说话人浏览」当前筛选（None = 全部）。
    pub fn speaker_filter(&self) -> Option<u16> {
        self.speaker_filter
    }

    pub fn speaker_filter_mut(&mut self) -> &mut Option<u16> {
        &mut self.speaker_filter
    }

    /// 队列页「个人电台」标题。
    pub fn radio_label(&self) -> &String {
        &self.radio_label
    }

    /// 队列页「个人电台」片段列表。
    pub fn radio_segs(&self) -> &Vec<mt_core::radio_edit::RadioSeg> {
        &self.radio_segs
    }

    /// 阅读页说话人改名：正在编辑的 (单集 id, 说话人 id)。
    pub fn spk_edit(&self) -> &Option<(String, u16)> {
        &self.spk_edit
    }

    pub fn spk_edit_mut(&mut self) -> &mut Option<(String, u16)> {
        &mut self.spk_edit
    }

    /// 阅读页说话人改名：输入草稿。
    pub fn spk_draft(&self) -> &String {
        &self.spk_draft
    }

    pub fn spk_draft_mut(&mut self) -> &mut String {
        &mut self.spk_draft
    }

    /// 智能规则改名：正在编辑的规则下标。
    pub fn rule_edit(&self) -> &Option<usize> {
        &self.rule_edit
    }

    pub fn rule_edit_mut(&mut self) -> &mut Option<usize> {
        &mut self.rule_edit
    }

    /// 智能规则改名：输入草稿。
    pub fn rule_draft(&self) -> &String {
        &self.rule_draft
    }

    pub fn rule_draft_mut(&mut self) -> &mut String {
        &mut self.rule_draft
    }

    /// 节目分组改名：正在编辑的分组 id。
    pub fn group_edit(&self) -> &Option<u32> {
        &self.group_edit
    }

    pub fn group_edit_mut(&mut self) -> &mut Option<u32> {
        &mut self.group_edit
    }

    /// 节目分组改名：输入草稿。
    pub fn group_draft(&self) -> &String {
        &self.group_draft
    }

    pub fn group_draft_mut(&mut self) -> &mut String {
        &mut self.group_draft
    }

    /// 金句轮播图导出张数（3–5）。
    pub fn carousel_n(&self) -> usize {
        self.carousel_n
    }

    pub fn carousel_n_mut(&mut self) -> &mut usize {
        &mut self.carousel_n
    }

    /// 写入生成好的个人电台。
    pub(crate) fn set_radio(&mut self, label: String, segs: Vec<mt_core::radio_edit::RadioSeg>) {
        self.radio_label = label;
        self.radio_segs = segs;
    }
}
