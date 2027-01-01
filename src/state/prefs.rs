//! 用户偏好：主题、播放、阅读、翻译、ASR、模块开关。

use crate::store::{ContMode, LangMode, QueueOrder, Saved, SkipLevel, StudyLang};
use crate::theme::{Kind, Pack};

#[derive(Clone, Debug, PartialEq)]
pub struct Prefs {
    // —— 外观 ——
    kind: Kind,
    pack: Pack,
    theme_name: String,
    theme_mobile: String,
    skeleton: String,
    css_override: String,
    html_override: String,
    region_json: String,
    theme_library: mt_core::theme::ThemeLibrary,
    sidebar: bool,
    /// 减弱动效（AES-14）：等价 prefers-reduced-motion，落盘；环境变量 `MYT_REDUCED_MOTION` 仍可强制开启。
    reduced_motion: bool,
    /// 无障碍：高对比度令牌覆盖。
    high_contrast: bool,
    /// 无障碍：E-Ink 模式（灰度化、高对比、关闭背景与特效）。
    eink: bool,
    /// 无障碍：全局字体缩放（0.8..=1.6）。
    font_scale: f32,
    /// 全局热键与系统媒体控制（SMTC）：关掉后热键不响应、媒体卡片清空。
    global_hotkeys: bool,
    /// 保音高变速：倍速 ≠ 1 时用 WSOLA 保持音高（关掉回到线性重采样）。
    preserve_pitch: bool,

    // —— 播放 ——
    auto_next: bool,
    advance_secs: u32,
    single_stream: bool,
    remember: bool,
    lang: LangMode,
    queue_order: QueueOrder,
    vol_cap: f32,
    skip_ads: bool,
    skip_level: SkipLevel,
    skip_chapter_ads: bool,
    skip_silence: bool,
    loudness: bool,
    speed: f32,
    sleep_min: u32,
    cont_mode: ContMode,
    sleep_episode: bool,
    sleep_chapter: bool,
    station: Option<usize>,
    mode: usize,

    // —— 阅读 / 字幕 / 翻译 ——
    reader_scale: f32,
    reader_lh: f32,
    reader_w: f32,
    reader_gap: f32,
    reader_pending: f32,
    reader_ls: f32,
    rd_segment: bool,
    font_size: f32,
    bilingual: bool,
    word_mode: bool,
    subtitles_on: bool,
    study_lang: StudyLang,
    translate_auto: bool,
    tr_engine: String,
    tr_target: String,
    tr_endpoint: String,
    tr_key: String,
    tr_region: String,
    tr_model: String,

    // —— AI / 识别模型 ——
    ai_key: String,
    ai_base: String,
    ai_model: String,
    ai_provider: String,
    proxy: String,
    asr_model: String,

    // —— 模块与导航 ——
    off_modules: Vec<String>,
    nav_hidden: Vec<String>,
    sidebar_order: Vec<String>,
    auto_refresh_h: u32,
    auto_download: bool,
    auto_download_count: u32,
    auto_delete_played: bool,
    auto_delete_not_in_queue: bool,
    auto_keep_favorites: bool,
    auto_cap_mb: u32,
    auto_notify: bool,
    last_refresh_at: u64,
}

impl Default for Prefs {
    fn default() -> Self {
        Self {
            kind: Kind::Prototype,
            pack: Pack::None,
            theme_name: String::new(),
            theme_mobile: String::new(),
            skeleton: "base".to_string(),
            css_override: String::new(),
            html_override: String::new(),
            region_json: String::new(),
            theme_library: mt_core::theme::ThemeLibrary::default(),
            sidebar: true,
            reduced_motion: false,
            high_contrast: false,
            eink: false,
            font_scale: 1.0,
            global_hotkeys: true,
            preserve_pitch: true,

            auto_next: true,
            advance_secs: 60,
            single_stream: true,
            remember: true,
            lang: LangMode::En,
            queue_order: QueueOrder::Sequential,
            vol_cap: 1.,
            skip_ads: false,
            skip_level: SkipLevel::AdsPromo,
            skip_chapter_ads: false,
            skip_silence: false,
            loudness: false,
            speed: 1.0,
            sleep_min: 0,
            cont_mode: ContMode::Continuous,
            sleep_episode: false,
            sleep_chapter: false,
            station: None,
            mode: 0,

            reader_scale: 100.,
            reader_lh: 1.78,
            reader_w: 780.,
            reader_gap: 4.,
            reader_pending: 42.,
            reader_ls: 0.06,
            rd_segment: true,
            font_size: 17.,
            bilingual: false,
            word_mode: true,
            subtitles_on: true,
            study_lang: StudyLang::ZhHans,
            translate_auto: false,
            tr_engine: "mymemory".into(),
            tr_target: "简体中文".into(),
            tr_endpoint: String::new(),
            tr_key: String::new(),
            tr_region: String::new(),
            tr_model: String::new(),

            ai_key: String::new(),
            ai_base: String::new(),
            ai_model: String::new(),
            ai_provider: "openai".to_string(),
            proxy: String::new(),
            asr_model: "en-mini".to_string(),

            off_modules: Vec::new(),
            nav_hidden: Vec::new(),
            sidebar_order: Vec::new(),
            auto_refresh_h: 0,
            auto_download: false,
            auto_download_count: 1,
            auto_delete_played: false,
            auto_delete_not_in_queue: false,
            auto_keep_favorites: true,
            auto_cap_mb: 2048,
            auto_notify: true,
            last_refresh_at: 0,
        }
    }
}

/// 存档 → 偏好：**这里是唯一的读档映射点**，clamp 规则也集中在这里。
impl Prefs {
    pub fn from_saved(s: &Saved) -> Self {
        Self {
            kind: s.kind.into(),
            pack: s.pack.into(),
            theme_name: s.theme_name.clone(),
            theme_mobile: s.theme_mobile.clone(),
            skeleton: s.skeleton.clone(),
            css_override: s.css_override.clone(),
            html_override: s.html_override.clone(),
            region_json: s.region_json.clone(),
            theme_library: s.theme_library.clone(),
            sidebar: s.sidebar,
            reduced_motion: s.reduced_motion,
            high_contrast: s.high_contrast,
            eink: s.eink,
            font_scale: mt_core::theme::clamp_font_scale(s.font_scale),
            global_hotkeys: s.global_hotkeys,
            preserve_pitch: s.preserve_pitch,

            auto_next: s.auto_next,
            advance_secs: s.advance_secs.min(600),
            single_stream: s.single_stream,
            remember: s.remember,
            lang: s.lang,
            queue_order: s.queue_order,
            vol_cap: s.vol_cap.clamp(0.5, 1.),
            skip_ads: s.skip_ads,
            skip_level: s.skip_level,
            skip_chapter_ads: s.skip_chapter_ads,
            skip_silence: s.skip_silence,
            loudness: s.loudness,
            speed: s.speed.clamp(0.5, 3.),
            sleep_min: s.sleep_min,
            cont_mode: s.cont_mode,
            sleep_episode: s.sleep_episode,
            sleep_chapter: s.sleep_chapter,
            station: s.station,
            mode: s.mode,

            reader_scale: s.reader_scale.clamp(85., 140.),
            reader_lh: s.reader_lh.clamp(1.4, 2.2),
            reader_w: s.reader_w.clamp(560., 1100.),
            reader_gap: s.reader_gap.clamp(0., 32.),
            reader_pending: s.reader_pending.clamp(15., 80.),
            reader_ls: s.reader_ls.clamp(0., 2.),
            rd_segment: s.rd_segment,
            font_size: s.font_size,
            bilingual: s.bilingual,
            word_mode: s.word_mode,
            subtitles_on: s.subtitles_on,
            study_lang: s.study_lang,
            translate_auto: s.translate_auto,
            tr_engine: match s.tr_engine.as_str() {
                "azure" => "microsoft".to_string(),
                other => other.to_string(),
            },
            tr_target: s.tr_target.clone(),
            tr_endpoint: s.tr_endpoint.clone(),
            tr_key: s.tr_key.clone(),
            tr_region: s.tr_region.clone(),
            tr_model: s.tr_model.clone(),

            ai_key: s.ai_key.clone(),
            ai_base: s.ai_base.clone(),
            ai_model: if s.ai_provider == "gemini" && s.ai_model == "gemini-2.5-flash" {
                "gemini-3.5-flash-lite".to_string()
            } else {
                s.ai_model.clone()
            },
            ai_provider: s.ai_provider.clone(),
            proxy: s.proxy.clone(),
            asr_model: s.asr_model.clone(),

            off_modules: s.off_modules.clone(),
            nav_hidden: s.nav_hidden.clone(),
            sidebar_order: s.sidebar_order.clone(),
            auto_refresh_h: s.auto_refresh_h,
            auto_download: s.auto_download,
            auto_download_count: s.auto_download_count.clamp(1, 20),
            auto_delete_played: s.auto_delete_played,
            auto_delete_not_in_queue: s.auto_delete_not_in_queue,
            auto_keep_favorites: s.auto_keep_favorites,
            auto_cap_mb: s.auto_cap_mb,
            auto_notify: s.auto_notify,
            last_refresh_at: s.last_refresh_at,
        }
    }

    /// 偏好 → 存档：唯一的落盘映射点。新增字段必须在这里出现，否则重启就丢。
    pub fn fill_saved(&self, s: &mut Saved) {
        s.kind = self.kind.into();
        s.pack = self.pack.into();
        s.theme_name = self.theme_name.clone();
        s.theme_mobile = self.theme_mobile.clone();
        s.skeleton = self.skeleton.clone();
        s.css_override = self.css_override.clone();
        s.html_override = self.html_override.clone();
        s.region_json = self.region_json.clone();
        s.theme_library = self.theme_library.clone();
        s.sidebar = self.sidebar;
        s.reduced_motion = self.reduced_motion;
        s.high_contrast = self.high_contrast;
        s.eink = self.eink;
        s.font_scale = self.font_scale;
        s.global_hotkeys = self.global_hotkeys;
        s.preserve_pitch = self.preserve_pitch;

        s.auto_next = self.auto_next;
        s.advance_secs = self.advance_secs;
        s.single_stream = self.single_stream;
        s.remember = self.remember;
        s.lang = self.lang;
        s.queue_order = self.queue_order;
        s.vol_cap = self.vol_cap;
        s.skip_ads = self.skip_ads;
        s.skip_level = self.skip_level;
        s.skip_chapter_ads = self.skip_chapter_ads;
        s.skip_silence = self.skip_silence;
        s.loudness = self.loudness;
        s.speed = self.speed;
        s.sleep_min = self.sleep_min;
        s.cont_mode = self.cont_mode;
        s.sleep_episode = self.sleep_episode;
        s.sleep_chapter = self.sleep_chapter;
        s.station = self.station;
        s.mode = self.mode;

        s.reader_scale = self.reader_scale;
        s.reader_lh = self.reader_lh;
        s.reader_w = self.reader_w;
        s.reader_gap = self.reader_gap;
        s.reader_pending = self.reader_pending;
        s.reader_ls = self.reader_ls;
        s.rd_segment = self.rd_segment;
        s.font_size = self.font_size;
        s.bilingual = self.bilingual;
        s.word_mode = self.word_mode;
        s.subtitles_on = self.subtitles_on;
        s.study_lang = self.study_lang;
        s.translate_auto = self.translate_auto;
        s.tr_engine = self.tr_engine.clone();
        s.tr_target = self.tr_target.clone();
        s.tr_endpoint = self.tr_endpoint.clone();
        s.tr_key = self.tr_key.clone();
        s.tr_region = self.tr_region.clone();
        s.tr_model = self.tr_model.clone();

        s.ai_key = self.ai_key.clone();
        s.ai_base = self.ai_base.clone();
        s.ai_model = self.ai_model.clone();
        s.ai_provider = self.ai_provider.clone();
        s.proxy = self.proxy.clone();
        s.asr_model = self.asr_model.clone();

        s.off_modules = self.off_modules.clone();
        s.nav_hidden = self.nav_hidden.clone();
        s.sidebar_order = self.sidebar_order.clone();
        s.auto_refresh_h = self.auto_refresh_h;
        s.auto_download = self.auto_download;
        s.auto_download_count = self.auto_download_count;
        s.auto_delete_played = self.auto_delete_played;
        s.auto_delete_not_in_queue = self.auto_delete_not_in_queue;
        s.auto_keep_favorites = self.auto_keep_favorites;
        s.auto_cap_mb = self.auto_cap_mb;
        s.auto_notify = self.auto_notify;
        s.last_refresh_at = self.last_refresh_at;
    }
}

// ---------------------------------------------------------------------------
// 访问器：字段私有，读写一律走方法（getter / `_mut`），外部模块不能绕过方法直接动状态。
// ---------------------------------------------------------------------------
impl Prefs {
    pub fn kind(&self) -> Kind {
        self.kind
    }
    pub fn kind_mut(&mut self) -> &mut Kind {
        &mut self.kind
    }
    pub fn pack(&self) -> Pack {
        self.pack
    }
    pub fn pack_mut(&mut self) -> &mut Pack {
        &mut self.pack
    }
    pub fn theme_name(&self) -> &String {
        &self.theme_name
    }
    pub fn theme_name_mut(&mut self) -> &mut String {
        &mut self.theme_name
    }
    pub fn theme_mobile(&self) -> &String {
        &self.theme_mobile
    }
    pub fn theme_mobile_mut(&mut self) -> &mut String {
        &mut self.theme_mobile
    }
    pub fn skeleton(&self) -> &String {
        &self.skeleton
    }
    pub fn css_override(&self) -> &String {
        &self.css_override
    }
    pub fn css_override_mut(&mut self) -> &mut String {
        &mut self.css_override
    }
    pub fn html_override(&self) -> &String {
        &self.html_override
    }
    pub fn html_override_mut(&mut self) -> &mut String {
        &mut self.html_override
    }
    pub fn region_json(&self) -> &String {
        &self.region_json
    }
    pub fn region_json_mut(&mut self) -> &mut String {
        &mut self.region_json
    }
    pub fn theme_library(&self) -> &mt_core::theme::ThemeLibrary {
        &self.theme_library
    }
    pub fn theme_library_mut(&mut self) -> &mut mt_core::theme::ThemeLibrary {
        &mut self.theme_library
    }
    pub fn sidebar(&self) -> bool {
        self.sidebar
    }
    pub fn sidebar_mut(&mut self) -> &mut bool {
        &mut self.sidebar
    }
    pub fn reduced_motion(&self) -> bool {
        self.reduced_motion
    }
    pub fn reduced_motion_mut(&mut self) -> &mut bool {
        &mut self.reduced_motion
    }
    pub fn high_contrast(&self) -> bool {
        self.high_contrast
    }
    pub fn high_contrast_mut(&mut self) -> &mut bool {
        &mut self.high_contrast
    }
    pub fn eink(&self) -> bool {
        self.eink
    }
    pub fn eink_mut(&mut self) -> &mut bool {
        &mut self.eink
    }
    pub fn font_scale(&self) -> f32 {
        self.font_scale
    }
    pub fn font_scale_mut(&mut self) -> &mut f32 {
        &mut self.font_scale
    }
    /// 当前无障碍选项（供主题解析与渲染层读取）。
    pub fn accessibility(&self) -> mt_core::theme::AccessibilityOptions {
        mt_core::theme::AccessibilityOptions {
            high_contrast: self.high_contrast,
            eink: self.eink,
            font_scale: mt_core::theme::clamp_font_scale(self.font_scale),
        }
    }
    pub fn global_hotkeys(&self) -> bool {
        self.global_hotkeys
    }
    pub fn global_hotkeys_mut(&mut self) -> &mut bool {
        &mut self.global_hotkeys
    }
    pub fn preserve_pitch(&self) -> bool {
        self.preserve_pitch
    }
    pub fn preserve_pitch_mut(&mut self) -> &mut bool {
        &mut self.preserve_pitch
    }
    pub fn auto_next(&self) -> bool {
        self.auto_next
    }
    pub fn auto_next_mut(&mut self) -> &mut bool {
        &mut self.auto_next
    }
    pub fn advance_secs(&self) -> u32 {
        self.advance_secs
    }
    pub fn advance_secs_mut(&mut self) -> &mut u32 {
        &mut self.advance_secs
    }
    pub fn single_stream(&self) -> bool {
        self.single_stream
    }
    pub fn single_stream_mut(&mut self) -> &mut bool {
        &mut self.single_stream
    }
    pub fn remember(&self) -> bool {
        self.remember
    }
    pub fn remember_mut(&mut self) -> &mut bool {
        &mut self.remember
    }
    pub fn lang(&self) -> LangMode {
        self.lang
    }
    pub fn lang_mut(&mut self) -> &mut LangMode {
        &mut self.lang
    }
    pub fn queue_order(&self) -> QueueOrder {
        self.queue_order
    }
    pub fn queue_order_mut(&mut self) -> &mut QueueOrder {
        &mut self.queue_order
    }
    pub fn vol_cap(&self) -> f32 {
        self.vol_cap
    }
    pub fn vol_cap_mut(&mut self) -> &mut f32 {
        &mut self.vol_cap
    }
    pub fn skip_ads(&self) -> bool {
        self.skip_ads
    }
    pub fn skip_ads_mut(&mut self) -> &mut bool {
        &mut self.skip_ads
    }
    pub fn skip_level(&self) -> SkipLevel {
        self.skip_level
    }
    pub fn skip_level_mut(&mut self) -> &mut SkipLevel {
        &mut self.skip_level
    }
    pub fn skip_chapter_ads(&self) -> bool {
        self.skip_chapter_ads
    }
    pub fn skip_chapter_ads_mut(&mut self) -> &mut bool {
        &mut self.skip_chapter_ads
    }
    pub fn skip_silence(&self) -> bool {
        self.skip_silence
    }
    pub fn skip_silence_mut(&mut self) -> &mut bool {
        &mut self.skip_silence
    }
    pub fn loudness(&self) -> bool {
        self.loudness
    }
    pub fn loudness_mut(&mut self) -> &mut bool {
        &mut self.loudness
    }
    pub fn speed(&self) -> f32 {
        self.speed
    }
    pub fn speed_mut(&mut self) -> &mut f32 {
        &mut self.speed
    }
    pub fn sleep_min(&self) -> u32 {
        self.sleep_min
    }
    pub fn sleep_min_mut(&mut self) -> &mut u32 {
        &mut self.sleep_min
    }
    pub fn cont_mode(&self) -> ContMode {
        self.cont_mode
    }
    pub fn cont_mode_mut(&mut self) -> &mut ContMode {
        &mut self.cont_mode
    }
    pub fn sleep_episode(&self) -> bool {
        self.sleep_episode
    }
    pub fn sleep_episode_mut(&mut self) -> &mut bool {
        &mut self.sleep_episode
    }
    pub fn sleep_chapter(&self) -> bool {
        self.sleep_chapter
    }
    pub fn sleep_chapter_mut(&mut self) -> &mut bool {
        &mut self.sleep_chapter
    }
    pub fn station(&self) -> Option<usize> {
        self.station
    }
    pub fn station_mut(&mut self) -> &mut Option<usize> {
        &mut self.station
    }
    pub fn mode(&self) -> usize {
        self.mode
    }
    pub fn mode_mut(&mut self) -> &mut usize {
        &mut self.mode
    }
    pub fn reader_scale(&self) -> f32 {
        self.reader_scale
    }
    pub fn reader_scale_mut(&mut self) -> &mut f32 {
        &mut self.reader_scale
    }
    pub fn reader_lh(&self) -> f32 {
        self.reader_lh
    }
    pub fn reader_lh_mut(&mut self) -> &mut f32 {
        &mut self.reader_lh
    }
    pub fn reader_w(&self) -> f32 {
        self.reader_w
    }
    pub fn reader_w_mut(&mut self) -> &mut f32 {
        &mut self.reader_w
    }
    pub fn reader_gap(&self) -> f32 {
        self.reader_gap
    }
    pub fn reader_gap_mut(&mut self) -> &mut f32 {
        &mut self.reader_gap
    }
    pub fn reader_pending(&self) -> f32 {
        self.reader_pending
    }
    pub fn reader_pending_mut(&mut self) -> &mut f32 {
        &mut self.reader_pending
    }
    pub fn reader_ls(&self) -> f32 {
        self.reader_ls
    }
    pub fn reader_ls_mut(&mut self) -> &mut f32 {
        &mut self.reader_ls
    }
    pub fn rd_segment(&self) -> bool {
        self.rd_segment
    }
    pub fn rd_segment_mut(&mut self) -> &mut bool {
        &mut self.rd_segment
    }
    pub fn font_size(&self) -> f32 {
        self.font_size
    }
    pub fn bilingual(&self) -> bool {
        self.bilingual
    }
    pub fn bilingual_mut(&mut self) -> &mut bool {
        &mut self.bilingual
    }
    pub fn word_mode(&self) -> bool {
        self.word_mode
    }
    pub fn word_mode_mut(&mut self) -> &mut bool {
        &mut self.word_mode
    }
    pub fn subtitles_on(&self) -> bool {
        self.subtitles_on
    }
    pub fn subtitles_on_mut(&mut self) -> &mut bool {
        &mut self.subtitles_on
    }
    pub fn study_lang(&self) -> StudyLang {
        self.study_lang
    }
    pub fn study_lang_mut(&mut self) -> &mut StudyLang {
        &mut self.study_lang
    }
    pub fn translate_auto(&self) -> bool {
        self.translate_auto
    }
    pub fn translate_auto_mut(&mut self) -> &mut bool {
        &mut self.translate_auto
    }
    pub fn tr_engine(&self) -> &String {
        &self.tr_engine
    }
    pub fn tr_engine_mut(&mut self) -> &mut String {
        &mut self.tr_engine
    }
    pub fn tr_target(&self) -> &String {
        &self.tr_target
    }
    pub fn tr_target_mut(&mut self) -> &mut String {
        &mut self.tr_target
    }
    pub fn tr_endpoint(&self) -> &String {
        &self.tr_endpoint
    }
    pub fn tr_endpoint_mut(&mut self) -> &mut String {
        &mut self.tr_endpoint
    }
    pub fn tr_key(&self) -> &String {
        &self.tr_key
    }
    pub fn tr_key_mut(&mut self) -> &mut String {
        &mut self.tr_key
    }
    pub fn tr_region(&self) -> &String {
        &self.tr_region
    }
    pub fn tr_region_mut(&mut self) -> &mut String {
        &mut self.tr_region
    }
    pub fn tr_model(&self) -> &String {
        &self.tr_model
    }
    pub fn tr_model_mut(&mut self) -> &mut String {
        &mut self.tr_model
    }
    pub fn ai_key(&self) -> &String {
        &self.ai_key
    }
    pub fn ai_key_mut(&mut self) -> &mut String {
        &mut self.ai_key
    }
    pub fn ai_base(&self) -> &String {
        &self.ai_base
    }
    pub fn ai_base_mut(&mut self) -> &mut String {
        &mut self.ai_base
    }
    pub fn ai_model(&self) -> &String {
        &self.ai_model
    }
    pub fn ai_model_mut(&mut self) -> &mut String {
        &mut self.ai_model
    }
    pub fn ai_provider(&self) -> &String {
        &self.ai_provider
    }
    pub fn ai_provider_mut(&mut self) -> &mut String {
        &mut self.ai_provider
    }
    pub fn proxy(&self) -> &String {
        &self.proxy
    }
    pub fn proxy_mut(&mut self) -> &mut String {
        &mut self.proxy
    }
    pub fn asr_model(&self) -> &String {
        &self.asr_model
    }
    pub fn asr_model_mut(&mut self) -> &mut String {
        &mut self.asr_model
    }
    pub fn off_modules(&self) -> &Vec<String> {
        &self.off_modules
    }
    pub fn off_modules_mut(&mut self) -> &mut Vec<String> {
        &mut self.off_modules
    }
    pub fn nav_hidden(&self) -> &Vec<String> {
        &self.nav_hidden
    }
    pub fn nav_hidden_mut(&mut self) -> &mut Vec<String> {
        &mut self.nav_hidden
    }
    pub fn sidebar_order(&self) -> &Vec<String> {
        &self.sidebar_order
    }
    pub fn sidebar_order_mut(&mut self) -> &mut Vec<String> {
        &mut self.sidebar_order
    }
    pub fn auto_refresh_h(&self) -> u32 {
        self.auto_refresh_h
    }
    pub fn auto_refresh_h_mut(&mut self) -> &mut u32 {
        &mut self.auto_refresh_h
    }
    pub fn auto_download(&self) -> bool {
        self.auto_download
    }
    pub fn auto_download_mut(&mut self) -> &mut bool {
        &mut self.auto_download
    }
    pub fn auto_download_count(&self) -> u32 {
        self.auto_download_count
    }
    pub fn auto_download_count_mut(&mut self) -> &mut u32 {
        &mut self.auto_download_count
    }
    pub fn auto_delete_played(&self) -> bool {
        self.auto_delete_played
    }
    pub fn auto_delete_played_mut(&mut self) -> &mut bool {
        &mut self.auto_delete_played
    }
    pub fn auto_delete_not_in_queue(&self) -> bool {
        self.auto_delete_not_in_queue
    }
    pub fn auto_delete_not_in_queue_mut(&mut self) -> &mut bool {
        &mut self.auto_delete_not_in_queue
    }
    pub fn auto_keep_favorites(&self) -> bool {
        self.auto_keep_favorites
    }
    pub fn auto_keep_favorites_mut(&mut self) -> &mut bool {
        &mut self.auto_keep_favorites
    }
    pub fn auto_cap_mb(&self) -> u32 {
        self.auto_cap_mb
    }
    pub fn auto_cap_mb_mut(&mut self) -> &mut u32 {
        &mut self.auto_cap_mb
    }
    pub fn auto_notify(&self) -> bool {
        self.auto_notify
    }
    pub fn auto_notify_mut(&mut self) -> &mut bool {
        &mut self.auto_notify
    }
    pub fn last_refresh_at(&self) -> u64 {
        self.last_refresh_at
    }
    pub fn last_refresh_at_mut(&mut self) -> &mut u64 {
        &mut self.last_refresh_at
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn defaults_match_first_run() {
        let p = Prefs::default();
        assert_eq!(p.kind, Kind::Prototype);
        assert_eq!(p.speed, 1.0);
        assert!(!p.bilingual, "首启是单语（真壳 dock 写着 EN）");
        assert_eq!(p.reader_w, 780.);
        assert!(p.sidebar);
    }

    /// 每个字段都必须能存进去再读回来；漏一个就在重启后丢设置。
    #[test]
    fn every_field_round_trips_through_saved() {
        let mut theme = mt_core::theme::ThemeSpec::new("t1", "测试主题");
        theme.light = Some(mt_core::theme::ThemeTokens {
            bg: Some("#ffffff".into()),
            panel: Some("#fafafa".into()),
            ink: Some("#111111".into()),
            accent: Some("#7a4b12".into()),
            ..Default::default()
        });
        let mut library = mt_core::theme::ThemeLibrary::default();
        library.upsert(theme);
        library.activate("t1", mt_core::theme::ThemeMode::Dark);
        let p = Prefs {
            kind: Kind::Console,
            pack: Pack::MonoTech,
            theme_name: "t".into(),
            theme_mobile: "tm".into(),
            skeleton: "sk".into(),
            css_override: "css".into(),
            html_override: "html".into(),
            region_json: "rj".into(),
            theme_library: library,
            sidebar: false,
            reduced_motion: true,
            high_contrast: true,
            eink: true,
            font_scale: 1.25,
            global_hotkeys: false,
            preserve_pitch: false,
            auto_next: true,
            advance_secs: 12,
            single_stream: false,
            remember: false,
            lang: LangMode::Zh,
            queue_order: QueueOrder::Shuffle,
            vol_cap: 0.7,
            skip_ads: true,
            skip_level: SkipLevel::All,
            skip_chapter_ads: true,
            skip_silence: true,
            loudness: true,
            speed: 1.75,
            sleep_min: 30,
            cont_mode: ContMode::SameShow,
            sleep_episode: true,
            sleep_chapter: true,
            station: Some(3),
            mode: 2,
            reader_scale: 120.,
            reader_lh: 2.0,
            reader_w: 900.,
            reader_gap: 20.,
            reader_pending: 50.,
            reader_ls: 0.3,
            rd_segment: false,
            font_size: 20.,
            bilingual: true,
            word_mode: false,
            subtitles_on: false,
            study_lang: StudyLang::English,
            translate_auto: true,
            tr_engine: "google".into(),
            tr_target: "English".into(),
            tr_endpoint: "ep".into(),
            tr_key: "tk".into(),
            tr_region: "rg".into(),
            tr_model: "md".into(),
            ai_key: "ak".into(),
            ai_base: "ab".into(),
            ai_model: "am".into(),
            ai_provider: "deepseek".into(),
            proxy: "px".into(),
            asr_model: "large".into(),
            off_modules: vec!["a".into()],
            nav_hidden: vec!["b".into()],
            sidebar_order: vec!["c".into()],
            auto_refresh_h: 6,
            auto_download: true,
            auto_download_count: 3,
            auto_delete_played: true,
            auto_delete_not_in_queue: true,
            auto_keep_favorites: false,
            auto_cap_mb: 512,
            auto_notify: false,
            last_refresh_at: 12345,
        };
        let mut saved = Saved::default();
        p.fill_saved(&mut saved);
        assert_eq!(Prefs::from_saved(&saved), p);
    }

    #[test]
    fn clamps_are_applied_on_load() {
        // 越界值从 JSON 进来（`skip_level: 9` 只有老档里才会出现）：枚举反序列化按旧
        // clamp 规则落到边界档，其余数值字段在 `from_saved` 里 clamp。
        let s = crate::store::parse(
            r#"{"speed":9.0,"advance_secs":9999,"vol_cap":0.1,"skip_level":9,"reader_w":100.0}"#,
        )
        .expect("越界数值也要能读");
        let p = Prefs::from_saved(&s);
        assert_eq!(p.speed, 3., "倍速上限 3×（0.5–3×）");
        assert_eq!(p.advance_secs, 600);
        assert_eq!(p.vol_cap, 0.5);
        assert_eq!(p.skip_level, SkipLevel::All);
        assert_eq!(p.reader_w, 560.);
    }
}
