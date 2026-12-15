//! 用户偏好：主题、播放、阅读、翻译、ASR、模块开关。

use crate::store::Saved;
use crate::theme::{Kind, Pack};

#[derive(Clone, Debug, PartialEq)]
pub struct Prefs {
    // —— 外观 ——
    pub kind: Kind,
    pub pack: Pack,
    pub theme_name: String,
    pub theme_mobile: String,
    pub skeleton: String,
    pub css_override: String,
    pub html_override: String,
    pub region_json: String,
    pub sidebar: bool,

    // —— 播放 ——
    pub auto_next: bool,
    pub advance_secs: u32,
    pub single_stream: bool,
    pub remember: bool,
    pub lang: String,
    pub queue_order: String,
    pub vol_cap: f32,
    pub skip_ads: bool,
    pub skip_level: u8,
    pub skip_chapter_ads: bool,
    pub skip_silence: bool,
    pub loudness: bool,
    pub speed: f32,
    pub sleep_min: u32,
    pub cont_mode: u8,
    pub sleep_episode: bool,
    pub station: Option<usize>,
    pub mode: usize,

    // —— 阅读 / 字幕 / 翻译 ——
    pub reader_scale: f32,
    pub reader_lh: f32,
    pub reader_w: f32,
    pub reader_gap: f32,
    pub reader_pending: f32,
    pub reader_ls: f32,
    pub rd_segment: bool,
    pub font_size: f32,
    pub bilingual: bool,
    pub word_mode: bool,
    pub subtitles_on: bool,
    pub study_lang: u8,
    pub translate_auto: bool,
    pub tr_engine: String,
    pub tr_target: String,
    pub tr_endpoint: String,
    pub tr_key: String,
    pub tr_region: String,
    pub tr_model: String,

    // —— AI / 识别模型 ——
    pub ai_key: String,
    pub ai_base: String,
    pub ai_model: String,
    pub ai_provider: String,
    pub proxy: String,
    pub asr_model: String,

    // —— 模块与导航 ——
    pub off_modules: Vec<String>,
    pub nav_hidden: Vec<String>,
    pub sidebar_order: Vec<String>,
    pub auto_refresh_h: u32,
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
            sidebar: true,

            auto_next: false,
            advance_secs: 60,
            single_stream: true,
            remember: true,
            lang: "both".into(),
            queue_order: "sequential".into(),
            vol_cap: 1.,
            skip_ads: false,
            skip_level: 2,
            skip_chapter_ads: false,
            skip_silence: false,
            loudness: false,
            speed: 1.0,
            sleep_min: 0,
            cont_mode: 1,
            sleep_episode: false,
            station: None,
            mode: 0,

            reader_scale: 100.,
            reader_lh: 1.78,
            reader_w: 720.,
            reader_gap: 10.,
            reader_pending: 38.,
            reader_ls: 0.06,
            rd_segment: true,
            font_size: 17.,
            bilingual: false,
            word_mode: true,
            subtitles_on: true,
            study_lang: 0,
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
        }
    }
}

/// 存档 → 偏好：**这里是唯一的读档映射点**，clamp 规则也集中在这里。
impl Prefs {
    pub fn from_saved(s: &Saved) -> Self {
        Self {
            kind: Kind::from_id(&s.kind),
            pack: Pack::from_id(&s.pack),
            theme_name: s.theme_name.clone(),
            theme_mobile: s.theme_mobile.clone(),
            skeleton: s.skeleton.clone(),
            css_override: s.css_override.clone(),
            html_override: s.html_override.clone(),
            region_json: s.region_json.clone(),
            sidebar: s.sidebar,

            auto_next: s.auto_next,
            advance_secs: s.advance_secs.min(600),
            single_stream: s.single_stream,
            remember: s.remember,
            lang: s.lang.clone(),
            queue_order: s.queue_order.clone(),
            vol_cap: s.vol_cap.clamp(0.5, 1.),
            skip_ads: s.skip_ads,
            skip_level: s.skip_level.clamp(1, 3),
            skip_chapter_ads: s.skip_chapter_ads,
            skip_silence: s.skip_silence,
            loudness: s.loudness,
            speed: s.speed.clamp(0.5, 2.),
            sleep_min: s.sleep_min,
            cont_mode: s.cont_mode.min(2),
            sleep_episode: s.sleep_episode,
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
            study_lang: s.study_lang.min(2),
            translate_auto: s.translate_auto,
            tr_engine: s.tr_engine.clone(),
            tr_target: s.tr_target.clone(),
            tr_endpoint: s.tr_endpoint.clone(),
            tr_key: s.tr_key.clone(),
            tr_region: s.tr_region.clone(),
            tr_model: s.tr_model.clone(),

            ai_key: s.ai_key.clone(),
            ai_base: s.ai_base.clone(),
            ai_model: s.ai_model.clone(),
            ai_provider: s.ai_provider.clone(),
            proxy: s.proxy.clone(),
            asr_model: s.asr_model.clone(),

            off_modules: s.off_modules.clone(),
            nav_hidden: s.nav_hidden.clone(),
            sidebar_order: s.sidebar_order.clone(),
            auto_refresh_h: s.auto_refresh_h,
        }
    }

    /// 偏好 → 存档：唯一的落盘映射点。新增字段必须在这里出现，否则重启就丢。
    pub fn fill_saved(&self, s: &mut Saved) {
        s.kind = self.kind.id().to_string();
        s.pack = self.pack.id().to_string();
        s.theme_name = self.theme_name.clone();
        s.theme_mobile = self.theme_mobile.clone();
        s.skeleton = self.skeleton.clone();
        s.css_override = self.css_override.clone();
        s.html_override = self.html_override.clone();
        s.region_json = self.region_json.clone();
        s.sidebar = self.sidebar;

        s.auto_next = self.auto_next;
        s.advance_secs = self.advance_secs;
        s.single_stream = self.single_stream;
        s.remember = self.remember;
        s.lang = self.lang.clone();
        s.queue_order = self.queue_order.clone();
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
        assert_eq!(p.reader_w, 720.);
        assert!(p.sidebar);
    }

    /// 每个字段都必须能存进去再读回来；漏一个就在重启后丢设置。
    #[test]
    fn every_field_round_trips_through_saved() {
        let p = Prefs {
            kind: Kind::Console,
            pack: Pack::MonoTech,
            theme_name: "t".into(),
            theme_mobile: "tm".into(),
            skeleton: "sk".into(),
            css_override: "css".into(),
            html_override: "html".into(),
            region_json: "rj".into(),
            sidebar: false,
            auto_next: true,
            advance_secs: 12,
            single_stream: false,
            remember: false,
            lang: "zh".into(),
            queue_order: "shuffle".into(),
            vol_cap: 0.7,
            skip_ads: true,
            skip_level: 3,
            skip_chapter_ads: true,
            skip_silence: true,
            loudness: true,
            speed: 1.75,
            sleep_min: 30,
            cont_mode: 2,
            sleep_episode: true,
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
            study_lang: 2,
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
        };
        let mut saved = Saved::default();
        p.fill_saved(&mut saved);
        assert_eq!(Prefs::from_saved(&saved), p);
    }

    #[test]
    fn clamps_are_applied_on_load() {
        let s = Saved {
            speed: 9.,
            advance_secs: 9999,
            vol_cap: 0.1,
            skip_level: 9,
            reader_w: 100.,
            ..Default::default()
        };
        let p = Prefs::from_saved(&s);
        assert_eq!(p.speed, 2.);
        assert_eq!(p.advance_secs, 600);
        assert_eq!(p.vol_cap, 0.5);
        assert_eq!(p.skip_level, 3);
        assert_eq!(p.reader_w, 560.);
    }
}
