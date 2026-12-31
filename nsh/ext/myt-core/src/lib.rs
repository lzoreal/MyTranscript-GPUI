//! MyTranscript 共享领域核心的 nshm 扩展：把 `crates/mt-core` 的纯逻辑（哈希、文本、歌词、
//! 音频片段选择、主题校验、电台筛选、插件清单校验等）暴露为 TSX 可直接导入的类型化 API。
//! 纯计算模块不碰 UI、文件 IO 与网络；`MediaAudio`/`MediaVideo`/`MediaAsr` 会读取本地媒体、
//! 调用本机 ffmpeg/Python 子进程，但仍不联网、不碰 UI（见 `nsh/src/media/README.md`）。

use nsh_core::prelude::*;

mod color;
mod media_asr;
mod media_audio;
mod media_probe;
mod media_util;
mod media_video;
mod plugin;
mod quickjs;
mod radio;
mod radio_edit;
mod theme;

use color::Color;
use media_asr::MediaAsr;
use media_audio::MediaAudio;
use media_video::MediaVideo;
use plugin::Plugin;
use quickjs::QuickJs;
use radio::Radio;
use radio_edit::RadioEdit;
use theme::Theme;

/// 注册给 TSX 的导出集合，导入说明符为 `myt-core`。
#[native_module("myt-core")]
fn native(registry: &mut Registry) {
    registry
        .module::<Hash>()
        .module::<Text>()
        .module::<Format>()
        .module::<Lyrics>()
        .module::<Color>()
        .module::<Radio>()
        .module::<RadioEdit>()
        .module::<Theme>()
        .module::<Plugin>()
        .module::<QuickJs>()
        .module::<MediaAudio>()
        .module::<MediaVideo>()
        .module::<MediaAsr>();
}

/// 稳定哈希与文件名工具（FNV-1a 64 位）。
#[module]
pub struct Hash;

#[module]
impl Hash {
    /// 稳定 64 位 FNV-1a 指纹，16 位小写十六进制。
    pub fn hash_key(input: String) -> String {
        mt_core::hash::hash_key(&input)
    }

    /// 稳定的单射文件名 stem：普通 id 原样保留，其余用「短前缀~哈希」。
    pub fn safe_id(id: String) -> String {
        mt_core::hash::safe_id(&id)
    }

    /// 旧版净化名（非法字符替换为 `_`），只用于回退读取历史缓存。
    pub fn legacy_safe_id(id: String) -> String {
        mt_core::hash::legacy_safe_id(&id)
    }
}

/// 文本安全截断。
#[module]
pub struct Text;

#[module]
impl Text {
    /// 按 UTF-8 字节上限截断，不切断多字节字符。
    pub fn clip_utf8(input: String, max_bytes: u32) -> String {
        mt_core::text::clip_utf8(&input, max_bytes as usize).to_string()
    }
}

/// 目录展示格式化（时间码、时长、日期）。
#[module]
pub struct Format;

#[module]
impl Format {
    /// 节目时长标签："—" / "N 分钟" / "N 小时 MM 分"。
    pub fn duration_label(seconds: u32) -> String {
        mt_core::catalog::duration_label(seconds)
    }

    /// 播放时间码：mm:ss，满一小时为 h:mm:ss。
    pub fn clock(seconds: f64) -> String {
        mt_core::catalog::clock(seconds as f32)
    }

    /// ISO / RSS 日期 -> "M月D日"。
    pub fn short_date(raw: String) -> String {
        mt_core::catalog::short_date(&raw)
    }

    /// 日期原样或占位 "—"。
    pub fn relative_day(date: String) -> String {
        mt_core::catalog::relative_day(&date)
    }
}

/// 解析后的歌词行；`timeMs` 毫秒时间戳。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct LrcLine {
    /// 毫秒时间戳。
    pub time_ms: u64,
    /// 歌词文本。
    pub text: String,
}

/// LRC 歌词解析与当前行定位。
#[module]
pub struct Lyrics;

#[module]
impl Lyrics {
    /// 解析 LRC 文本：支持一行多时间标签、毫秒/厘秒时间戳，忽略元数据标签与空行。
    pub fn parse_lrc(raw: String) -> Vec<LrcLine> {
        mt_core::lyrics::parse_lrc(&raw)
            .into_iter()
            .map(|line| LrcLine {
                time_ms: line.time_ms,
                text: line.text,
            })
            .collect()
    }

    /// 当前时间对应的歌词行下标（最后一个 `timeMs <= positionMs` 的行）；没有则 -1。
    pub fn active_line(times_ms: Vec<u64>, position_ms: u64) -> i64 {
        let lines: Vec<mt_core::lyrics::LyricLine> = times_ms
            .into_iter()
            .map(|time_ms| mt_core::lyrics::LyricLine {
                time_ms,
                text: String::new(),
            })
            .collect();
        match mt_core::lyrics::active_line(&lines, position_ms) {
            Some(index) => index as i64,
            None => -1,
        }
    }
}
