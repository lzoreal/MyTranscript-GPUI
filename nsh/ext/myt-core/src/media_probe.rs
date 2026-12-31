//! 媒体容器探测（纯 Rust，无外部依赖）：解析 MP4/MOV/M4A、WebM/MKV、WAV、MP3、
//! FLAC、OGG(Vorbis/Opus) 的时长、轨道、编解码器、分辨率与采样参数。
//!
//! 只读字节，不进行任何解码；伪造/截断的盒子与长度字段全部走边界检查，不 panic。

use nsh_core::prelude::*;

use crate::media_util::MediaFailure;

#[derive(Debug, Clone, Default, PartialEq, JsObject)]
/// 媒体容器里的一条轨道。
pub struct MediaStreamInfo {
    /// `"video"` 或 `"audio"`。
    pub kind: String,
    /// 规范化编解码器名：`h264` / `hevc` / `vp9` / `av1` / `aac` / `opus` / `mp3` / `pcm` …
    pub codec: String,
    /// 该轨时长（秒；未知为 0）。
    pub duration_secs: f64,
    /// 视频宽度（像素；非视频为 0）。
    pub width: u32,
    /// 视频高度（像素；非视频为 0）。
    pub height: u32,
    /// 音频采样率（Hz；非音频为 0）。
    pub sample_rate: u32,
    /// 音频声道数（非音频为 0）。
    pub channels: u32,
    /// 音频位深（非音频或未知为 0）。
    pub bit_depth: u32,
    /// 码率（kbps；未解析为 0）。
    pub bitrate_kbps: u32,
}

#[derive(Debug, Clone, Default, JsObject)]
/// 媒体探测结果；失败时 `ok=false`，`errorCode` 为机器可读原因。
pub struct MediaProbeResult {
    pub ok: bool,
    pub error_code: String,
    pub error: String,
    /// 容器短名：`mp4` / `mov` / `m4a` / `m4v` / `webm` / `mkv` / `wav` / `mp3` / `flac` / `ogg`。
    pub format: String,
    pub container: String,
    pub mime: String,
    pub duration_secs: f64,
    pub size_bytes: u64,
    pub streams: Vec<MediaStreamInfo>,
}

#[derive(Debug, Clone)]
pub struct ProbeMeta {
    pub format: String,
    pub container: String,
    pub mime: String,
    pub duration_secs: f64,
    pub streams: Vec<MediaStreamInfo>,
}

impl ProbeMeta {
    pub fn into_result(self, size_bytes: u64) -> MediaProbeResult {
        MediaProbeResult {
            ok: true,
            error_code: String::new(),
            error: String::new(),
            format: self.format,
            container: self.container,
            mime: self.mime,
            duration_secs: self.duration_secs,
            size_bytes,
            streams: self.streams,
        }
    }
}

pub fn fail_result(f: MediaFailure, size_bytes: u64) -> MediaProbeResult {
    MediaProbeResult {
        ok: false,
        error_code: f.code,
        error: f.message,
        size_bytes,
        ..Default::default()
    }
}

/// 根据魔数给解码器一个格式名（用于音频分析结果里的 `format` 字段）。
pub fn detect_format_name(bytes: &[u8]) -> String {
    if bytes.len() >= 12 && &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WAVE" {
        return "wav".into();
    }
    if bytes.starts_with(b"fLaC") {
        return "flac".into();
    }
    if bytes.starts_with(b"OggS") {
        return "ogg".into();
    }
    if bytes.len() >= 8 && &bytes[4..8] == b"ftyp" {
        return mp4_brand_format(&bytes[8..bytes.len().min(20)])
            .0
            .to_string();
    }
    if bytes.starts_with(b"ID3") || (bytes.len() >= 2 && bytes[0] == 0xff && bytes[1] & 0xe0 == 0xe0) {
        return "mp3".into();
    }
    if bytes.starts_with(&[0x1a, 0x45, 0xdf, 0xa3]) {
        return "webm".into();
    }
    "unknown".into()
}

/// 探测内存里的媒体字节；`name_hint` 只用来填默认格式，不参与安全判断。
pub fn probe_bytes(bytes: &[u8], name_hint: &str) -> MediaProbeResult {
    let size = bytes.len() as u64;
    match probe(bytes, name_hint) {
        Ok(meta) => meta.into_result(size),
        Err(f) => fail_result(f, size),
    }
}

fn probe(bytes: &[u8], _name_hint: &str) -> Result<ProbeMeta, MediaFailure> {
    if bytes.len() < 12 {
        return Err(MediaFailure::new("invalid_media", "文件过短，无法识别媒体格式"));
    }
    if &bytes[0..4] == b"RIFF" && &bytes[8..12] == b"WAVE" {
        return parse_wav(bytes);
    }
    if bytes.starts_with(b"fLaC") {
        return parse_flac(bytes);
    }
    if bytes.starts_with(b"OggS") {
        return parse_ogg(bytes);
    }
    if bytes.len() >= 8 && (&bytes[4..8] == b"ftyp" || is_mp4_leading_box(bytes)) {
        return parse_mp4(bytes);
    }
    if bytes.starts_with(&[0x1a, 0x45, 0xdf, 0xa3]) {
        return parse_webm(bytes);
    }
    if bytes.starts_with(b"ID3")
        || (bytes[0] == 0xff && bytes[1] & 0xe0 == 0xe0)
    {
        return parse_mp3(bytes);
    }
    Err(MediaFailure::new(
        "unsupported_format",
        "无法识别的媒体格式（支持 MP4/MOV/M4A、WebM/MKV、WAV、MP3、FLAC、OGG）",
    ))
}

fn is_mp4_leading_box(bytes: &[u8]) -> bool {
    if bytes.len() < 8 {
        return false;
    }
    matches!(&bytes[4..8], b"moov" | b"mdat" | b"free" | b"wide" | b"skip")
}

// ───────────────────────────── MP4 / MOV / M4A / M4V ─────────────────────────────

struct BoxHeader {
    typ: [u8; 4],
    header_len: usize,
    size: usize,
}

fn read_box_header(data: &[u8], offset: usize) -> Option<BoxHeader> {
    if offset + 8 > data.len() {
        return None;
    }
    let size32 = u32::from_be_bytes(data[offset..offset + 4].try_into().ok()?) as u64;
    let mut typ = [0u8; 4];
    typ.copy_from_slice(&data[offset + 4..offset + 8]);
    let (size, header_len) = if size32 == 1 {
        if offset + 16 > data.len() {
            return None;
        }
        let s = u64::from_be_bytes(data[offset + 8..offset + 16].try_into().ok()?);
        (s, 16usize)
    } else if size32 == 0 {
        (data.len().saturating_sub(offset) as u64, 8usize)
    } else {
        (size32, 8usize)
    };
    if size < header_len as u64 || size > (data.len() - offset) as u64 {
        return None;
    }
    Some(BoxHeader {
        typ,
        header_len,
        size: size as usize,
    })
}

/// 遍历一段容器负载里的连续盒子；遇到损坏的头部停止（不 panic）。
fn walk_boxes<'a>(data: &'a [u8], mut f: impl FnMut(&[u8; 4], &'a [u8])) {
    let mut offset = 0usize;
    let mut guard = 0usize;
    while let Some(h) = read_box_header(data, offset) {
        let payload = &data[offset + h.header_len..offset + h.size];
        f(&h.typ, payload);
        offset += h.size;
        guard += 1;
        if guard > 100_000 || offset == 0 {
            break;
        }
    }
}

fn mp4_brand_format(body: &[u8]) -> (&'static str, &'static str, &'static str) {
    let brand = body.get(0..4).unwrap_or(b"    ");
    match brand {
        b"qt  " => ("mov", "QuickTime", "video/quicktime"),
        b"M4A " => ("m4a", "MPEG-4 Audio", "audio/mp4"),
        b"M4B " => ("m4b", "MPEG-4 Audiobook", "audio/mp4"),
        b"M4V " => ("m4v", "MPEG-4 Video", "video/mp4"),
        _ => ("mp4", "MPEG-4", "video/mp4"),
    }
}

fn parse_mp4(bytes: &[u8]) -> Result<ProbeMeta, MediaFailure> {
    let mut format = "mp4";
    let mut container = "MPEG-4";
    let mut mime = "video/mp4";
    let mut saw_ftyp = false;
    let mut saw_moov = false;
    let mut movie_timescale = 0f64;
    let mut movie_duration = 0f64;
    let mut streams: Vec<MediaStreamInfo> = Vec::new();
    let mut corrupted = false;

    let mut offset = 0usize;
    while offset + 8 <= bytes.len() {
        let Some(h) = read_box_header(bytes, offset) else {
            corrupted = true;
            break;
        };
        let payload = &bytes[offset + h.header_len..offset + h.size];
        match &h.typ {
            b"ftyp" => {
                saw_ftyp = true;
                let (f, c, m) = mp4_brand_format(payload);
                format = f;
                container = c;
                mime = m;
            }
            b"moov" => {
                saw_moov = true;
                parse_moov(payload, &mut movie_timescale, &mut movie_duration, &mut streams);
            }
            _ => {}
        }
        offset += h.size;
    }
    if !saw_ftyp && !saw_moov {
        return Err(if corrupted {
            MediaFailure::new("invalid_media", "MP4 盒子结构损坏")
        } else {
            MediaFailure::new("invalid_media", "不是有效的 MP4/MOV 文件")
        });
    }
    let has_video = streams.iter().any(|s| s.kind == "video");
    if !has_video && format == "mp4" {
        mime = "audio/mp4";
    }
    if streams.is_empty() && saw_moov {
        return Err(MediaFailure::new("invalid_media", "MP4 里没有解析到音视频轨道"));
    }
    if !saw_moov {
        return Err(MediaFailure::new("invalid_media", "MP4 缺少 moov 元数据（文件可能截断）"));
    }
    Ok(ProbeMeta {
        format: format.to_string(),
        container: container.to_string(),
        mime: mime.to_string(),
        duration_secs: movie_duration,
        streams,
    })
}

fn parse_moov(
    payload: &[u8],
    movie_timescale: &mut f64,
    movie_duration: &mut f64,
    streams: &mut Vec<MediaStreamInfo>,
) {
    let mvhd = std::cell::RefCell::new((0f64, 0f64));
    let mut traks: Vec<&[u8]> = Vec::new();
    walk_boxes(payload, |typ, body| {
        match typ {
            b"mvhd" => {
                if let Some((ts, dur)) = parse_mvhd(body) {
                    *mvhd.borrow_mut() = (ts, dur);
                }
            }
            b"trak" => traks.push(body),
            _ => {}
        }
    });
    let (ts, dur) = *mvhd.borrow();
    *movie_timescale = ts;
    *movie_duration = dur;
    for trak in traks {
        if let Some(stream) = parse_trak(trak, ts, dur) {
            streams.push(stream);
        }
    }
}

fn be_u32(b: &[u8], o: usize) -> Option<u32> {
    b.get(o..o + 4).map(|s| u32::from_be_bytes(s.try_into().unwrap()))
}
fn be_u64(b: &[u8], o: usize) -> Option<u64> {
    b.get(o..o + 8).map(|s| u64::from_be_bytes(s.try_into().unwrap()))
}
fn be_u16(b: &[u8], o: usize) -> Option<u16> {
    b.get(o..o + 2).map(|s| u16::from_be_bytes(s.try_into().unwrap()))
}

fn raw_duration(ts: u32, dur: u64) -> Option<f64> {
    if ts == 0 || dur == 0 || dur == u32::MAX as u64 || dur == u64::MAX {
        return None;
    }
    Some(dur as f64 / ts as f64)
}

fn parse_mvhd(b: &[u8]) -> Option<(f64, f64)> {
    let version = *b.first()?;
    let (ts, dur) = if version == 1 {
        (be_u32(b, 20)?, be_u64(b, 24)?)
    } else {
        (be_u32(b, 12)?, be_u32(b, 16)? as u64)
    };
    let secs = raw_duration(ts, dur)?;
    Some((ts as f64, secs))
}

struct Tkhd {
    width: f64,
    height: f64,
    duration: Option<f64>,
}

fn parse_tkhd(b: &[u8], movie_timescale: f64) -> Option<Tkhd> {
    let version = *b.first()?;
    let (dur_raw, width_off, height_off) = if version == 1 {
        (be_u64(b, 28)?, 88usize, 92usize)
    } else {
        (be_u32(b, 20)? as u64, 76usize, 80usize)
    };
    let width = be_u32(b, width_off).unwrap_or(0) as f64 / 65536.0;
    let height = be_u32(b, height_off).unwrap_or(0) as f64 / 65536.0;
    let duration = if movie_timescale > 0.0 && dur_raw > 0 && dur_raw != u32::MAX as u64 {
        Some(dur_raw as f64 / movie_timescale)
    } else {
        None
    };
    Some(Tkhd {
        width,
        height,
        duration,
    })
}

fn parse_trak(b: &[u8], movie_timescale: f64, movie_duration: f64) -> Option<MediaStreamInfo> {
    let mut tkhd: Option<Tkhd> = None;
    let mut mdia: Option<&[u8]> = None;
    walk_boxes(b, |typ, body| match typ {
        b"tkhd" => tkhd = parse_tkhd(body, movie_timescale),
        b"mdia" => mdia = Some(body),
        _ => {}
    });
    let mdia = mdia?;
    let mut mdhd_ts = 0u32;
    let mut mdhd_dur = 0u64;
    let mut handler = String::new();
    let mut stbl: Option<&[u8]> = None;
    walk_boxes(mdia, |typ, body| match typ {
        b"mdhd" => {
            if let Some(version) = body.first() {
                if *version == 1 {
                    if let (Some(ts), Some(d)) = (be_u32(body, 20), be_u64(body, 24)) {
                        mdhd_ts = ts;
                        mdhd_dur = d;
                    }
                } else if let (Some(ts), Some(d)) = (be_u32(body, 12), be_u32(body, 16)) {
                    mdhd_ts = ts;
                    mdhd_dur = d as u64;
                }
            }
        }
        b"hdlr" => {
            if let Some(t) = body.get(8..12) {
                handler = String::from_utf8_lossy(t).to_string();
            }
        }
        b"minf" => {
            walk_boxes(body, |typ2, body2| {
                if typ2 == b"stbl" {
                    stbl = Some(body2);
                }
            });
        }
        _ => {}
    });
    let kind = match handler.as_str() {
        "vide" => "video",
        "soun" => "audio",
        "subt" | "text" | "sbtl" | "clcp" => "subtitle",
        _ => {
            if handler.is_empty() {
                "unknown"
            } else {
                return None;
            }
        }
    };
    let mut fourcc = String::new();
    let mut entry_width = 0u32;
    let mut entry_height = 0u32;
    let mut entry_rate = 0u32;
    let mut entry_channels = 0u32;
    let mut entry_bits = 0u32;
    if let Some(stbl) = stbl {
        walk_boxes(stbl, |typ, body| {
            if typ != b"stsd" {
                return;
            }
            // fullbox header 4 + entry_count 4
            let mut off = 8usize;
            while off + 8 <= body.len() {
                let size = be_u32(body, off).unwrap_or(0) as usize;
                if size < 8 || off + size > body.len() {
                    break;
                }
                let entry = &body[off..off + size];
                let fcc = String::from_utf8_lossy(&entry[4..8]).to_string();
                if kind == "video" {
                    let w = be_u16(entry, 32).unwrap_or(0) as u32;
                    let h = be_u16(entry, 34).unwrap_or(0) as u32;
                    if fourcc.is_empty() {
                        fourcc = fcc.clone();
                        entry_width = w;
                        entry_height = h;
                    }
                } else if kind == "audio" {
                    // AudioSampleEntry: header 8 + reserved[6]+dref(8) + version/rev/vendor(8)
                    // -> channels @24, sample_size @26, sample_rate(16.16) @32
                    let ch = be_u16(entry, 24).unwrap_or(0) as u32;
                    let bits = be_u16(entry, 26).unwrap_or(0) as u32;
                    let rate = be_u32(entry, 32).unwrap_or(0) >> 16;
                    if fourcc.is_empty() {
                        fourcc = fcc.clone();
                        entry_channels = ch;
                        entry_bits = bits;
                        entry_rate = rate;
                    }
                } else if fourcc.is_empty() {
                    fourcc = fcc;
                }
                off += size;
            }
        });
    }
    let duration = raw_duration(mdhd_ts, mdhd_dur)
        .or(tkhd.as_ref().and_then(|t| t.duration))
        .or(if movie_duration > 0.0 { Some(movie_duration) } else { None })
        .unwrap_or(0.0);
    let codec = mp4_codec(&fourcc);
    let (width, height) = match &tkhd {
        Some(t) if t.width > 0.0 || t.height > 0.0 => (t.width.round() as u32, t.height.round() as u32),
        _ => (entry_width, entry_height),
    };
    if kind == "unknown" {
        return None;
    }
    Some(MediaStreamInfo {
        kind: kind.to_string(),
        codec,
        duration_secs: duration,
        width: if kind == "video" { width } else { 0 },
        height: if kind == "video" { height } else { 0 },
        sample_rate: if kind == "audio" {
            if entry_rate > 0 { entry_rate } else { 0 }
        } else {
            0
        },
        channels: if kind == "audio" { entry_channels } else { 0 },
        bit_depth: if kind == "audio" { entry_bits } else { 0 },
        bitrate_kbps: 0,
    })
}

fn mp4_codec(fourcc: &str) -> String {
    match fourcc {
        "avc1" | "avc3" | "avc2" | "avc4" => "h264",
        "hvc1" | "hev1" => "hevc",
        "h264" => "h264",
        "vp09" => "vp9",
        "vp08" => "vp8",
        "av01" => "av1",
        "mp4v" => "mpeg4",
        "mp4a" => "aac",
        "alac" => "alac",
        "Opus" | "opus" => "opus",
        "fLaC" | "flac" => "flac",
        "ac-3" => "ac3",
        "ec-3" => "eac3",
        "mp3 " => "mp3",
        ".mp3" => "mp3",
        "text" | "tx3g" | "wvtt" | "stpp" => "subtitle",
        _ if fourcc.is_empty() => "unknown",
        other => other,
    }
    .to_string()
}

// ───────────────────────────── WebM / MKV (EBML) ─────────────────────────────

fn read_ebml_id(data: &[u8], pos: &mut usize) -> Option<u64> {
    let first = *data.get(*pos)?;
    if first == 0 {
        return None;
    }
    let len = first.leading_zeros() as usize + 1;
    if len > 4 || *pos + len > data.len() {
        return None;
    }
    let mut value = 0u64;
    for i in 0..len {
        value = (value << 8) | data[*pos + i] as u64;
    }
    *pos += len;
    Some(value)
}

fn read_ebml_size(data: &[u8], pos: &mut usize) -> Option<(u64, bool)> {
    let first = *data.get(*pos)?;
    if first == 0 {
        return None;
    }
    let len = first.leading_zeros() as usize + 1;
    if len > 8 || *pos + len > data.len() {
        return None;
    }
    let marker = 1u8 << (8 - len);
    let mut value = (first & !marker) as u64;
    for i in 1..len {
        value = (value << 8) | data[*pos + i] as u64;
    }
    let all_ones = value == ((1u64 << (7 * len)) - 1);
    *pos += len;
    Some((value, all_ones))
}

fn ebml_uint(data: &[u8]) -> u64 {
    let mut v = 0u64;
    for &b in data.iter().take(8) {
        v = (v << 8) | b as u64;
    }
    v
}

fn ebml_float(data: &[u8]) -> Option<f64> {
    match data.len() {
        4 => Some(f32::from_be_bytes(data.try_into().ok()?) as f64),
        8 => Some(f64::from_be_bytes(data.try_into().ok()?)),
        0 => Some(0.0),
        _ => None,
    }
}

fn walk_ebml(data: &[u8], mut f: impl FnMut(u64, &[u8])) -> bool {
    let mut pos = 0usize;
    let mut guard = 0usize;
    while pos < data.len() {
        let Some(id) = read_ebml_id(data, &mut pos) else {
            return false;
        };
        let Some((size, unknown)) = read_ebml_size(data, &mut pos) else {
            return false;
        };
        let end = if unknown {
            data.len()
        } else {
            match pos.checked_add(size as usize) {
                Some(e) if e <= data.len() => e,
                _ => return false,
            }
        };
        f(id, &data[pos..end]);
        pos = end;
        guard += 1;
        if guard > 200_000 {
            return false;
        }
    }
    true
}

fn parse_webm(bytes: &[u8]) -> Result<ProbeMeta, MediaFailure> {
    const ID_EBML: u64 = 0x1A45_DFA3;
    const ID_DOCTYPE: u64 = 0x4282;
    const ID_SEGMENT: u64 = 0x1853_8067;
    const ID_INFO: u64 = 0x1549_A966;
    const ID_TIMESTAMP_SCALE: u64 = 0x2AD7_B1;
    const ID_DURATION: u64 = 0x4489;
    const ID_TRACKS: u64 = 0x1654_AE6B;
    const ID_TRACK_ENTRY: u64 = 0xAE;
    const ID_TRACK_TYPE: u64 = 0x83;
    const ID_CODEC_ID: u64 = 0x86;
    const ID_VIDEO: u64 = 0xE0;
    const ID_PIXEL_WIDTH: u64 = 0xB0;
    const ID_PIXEL_HEIGHT: u64 = 0xBA;
    const ID_AUDIO: u64 = 0xE1;
    const ID_SAMPLING_FREQ: u64 = 0xB5;
    const ID_CHANNELS: u64 = 0x9F;
    const ID_DISPLAY_WIDTH: u64 = 0x54B0;
    const ID_DISPLAY_HEIGHT: u64 = 0x54BA;

    #[derive(Default)]
    struct Track {
        kind: u32,
        codec: String,
        width: u32,
        height: u32,
        sample_rate: u32,
        channels: u32,
    }
    let mut doc_type = String::from("webm");
    let mut timestamp_scale = 1_000_000u64;
    let mut duration_ticks: Option<f64> = None;
    let mut tracks: Vec<Track> = Vec::new();
    let mut saw_ebml = false;
    let mut saw_segment = false;
    let ok = walk_ebml(bytes, |id, body| {
        if id == ID_EBML {
            saw_ebml = true;
            walk_ebml(body, |id2, b2| {
                if id2 == ID_DOCTYPE {
                    doc_type = String::from_utf8_lossy(b2).trim_matches('\0').to_string();
                }
            });
        } else if id == ID_SEGMENT {
            saw_segment = true;
            walk_ebml(body, |id2, b2| {
                if id2 == ID_INFO {
                    walk_ebml(b2, |id3, b3| {
                        if id3 == ID_TIMESTAMP_SCALE {
                            let v = ebml_uint(b3);
                            if v > 0 {
                                timestamp_scale = v;
                            }
                        } else if id3 == ID_DURATION {
                            duration_ticks = ebml_float(b3);
                        }
                    });
                } else if id2 == ID_TRACKS {
                    walk_ebml(b2, |id3, b3| {
                        if id3 != ID_TRACK_ENTRY {
                            return;
                        }
                        let mut tr = Track::default();
                        walk_ebml(b3, |id4, b4| match id4 {
                            ID_TRACK_TYPE => tr.kind = ebml_uint(b4) as u32,
                            ID_CODEC_ID => {
                                tr.codec = String::from_utf8_lossy(b4).trim_matches('\0').to_string()
                            }
                            ID_VIDEO => {
                                walk_ebml(b4, |id5, b5| match id5 {
                                    ID_PIXEL_WIDTH | ID_DISPLAY_WIDTH => {
                                        tr.width = ebml_uint(b5) as u32
                                    }
                                    ID_PIXEL_HEIGHT | ID_DISPLAY_HEIGHT => {
                                        tr.height = ebml_uint(b5) as u32
                                    }
                                    _ => {}
                                });
                            }
                            ID_AUDIO => {
                                walk_ebml(b4, |id5, b5| match id5 {
                                    ID_SAMPLING_FREQ => {
                                        tr.sample_rate =
                                            ebml_float(b5).unwrap_or(0.0).round() as u32
                                    }
                                    ID_CHANNELS => tr.channels = ebml_uint(b5) as u32,
                                    _ => {}
                                });
                            }
                            _ => {}
                        });
                        tracks.push(tr);
                    });
                }
            });
        }
    });
    if !saw_ebml || !saw_segment || !ok {
        return Err(MediaFailure::new("invalid_media", "WebM/Matroska 结构无法解析"));
    }
    let duration_secs = duration_ticks
        .map(|d| d * timestamp_scale as f64 / 1_000_000_000.0)
        .filter(|d| *d > 0.0)
        .unwrap_or(0.0);
    let streams: Vec<MediaStreamInfo> = tracks
        .into_iter()
        .filter_map(|t| {
            let kind = match t.kind {
                1 => "video",
                2 => "audio",
                17 => "subtitle",
                _ => return None,
            };
            Some(MediaStreamInfo {
                kind: kind.to_string(),
                codec: ebml_codec(&t.codec),
                duration_secs,
                width: if kind == "video" { t.width } else { 0 },
                height: if kind == "video" { t.height } else { 0 },
                sample_rate: if kind == "audio" { t.sample_rate } else { 0 },
                channels: if kind == "audio" { t.channels } else { 0 },
                bit_depth: 0,
                bitrate_kbps: 0,
            })
        })
        .collect();
    if streams.is_empty() {
        return Err(MediaFailure::new("invalid_media", "WebM/MKV 里没有解析到音视频轨道"));
    }
    let is_webm = doc_type.eq_ignore_ascii_case("webm");
    let has_video = streams.iter().any(|s| s.kind == "video");
    Ok(ProbeMeta {
        format: if is_webm { "webm" } else { "mkv" }.to_string(),
        container: if is_webm { "WebM" } else { "Matroska" }.to_string(),
        mime: if is_webm {
            if has_video { "video/webm" } else { "audio/webm" }
        } else {
            "video/x-matroska"
        }
        .to_string(),
        duration_secs,
        streams,
    })
}

fn ebml_codec(codec_id: &str) -> String {
    let c = codec_id.to_ascii_uppercase();
    if c.contains("VP9") {
        "vp9".into()
    } else if c.contains("VP8") {
        "vp8".into()
    } else if c.contains("AV1") {
        "av1".into()
    } else if c.contains("HEVC") {
        "hevc".into()
    } else if c.contains("AVC") {
        "h264".into()
    } else if c.contains("OPUS") {
        "opus".into()
    } else if c.contains("VORBIS") {
        "vorbis".into()
    } else if c.contains("AAC") {
        "aac".into()
    } else if c.contains("MPEG/L3") || c.contains("MP3") {
        "mp3".into()
    } else if c.contains("FLAC") {
        "flac".into()
    } else if codec_id.is_empty() {
        "unknown".into()
    } else {
        codec_id.to_string()
    }
}

// ───────────────────────────── WAV ─────────────────────────────

fn parse_wav(bytes: &[u8]) -> Result<ProbeMeta, MediaFailure> {
    let mut pos = 12usize;
    let mut saw_fmt = false;
    let mut format_tag = 0u16;
    let mut channels = 0u32;
    let mut sample_rate = 0u32;
    let mut byte_rate = 0u32;
    let mut bits = 0u32;
    let mut data_len: Option<u64> = None;
    while pos + 8 <= bytes.len() {
        let id = &bytes[pos..pos + 4];
        let size = u32::from_le_bytes(bytes[pos + 4..pos + 8].try_into().unwrap()) as u64;
        let body = pos + 8;
        let avail = (bytes.len() - body) as u64;
        if id == b"fmt " {
            if size < 16 || avail < 16 {
                return Err(MediaFailure::new("invalid_media", "WAV fmt 块过短"));
            }
            format_tag = u16::from_le_bytes(bytes[body..body + 2].try_into().unwrap());
            channels = u16::from_le_bytes(bytes[body + 2..body + 4].try_into().unwrap()) as u32;
            sample_rate = u32::from_le_bytes(bytes[body + 4..body + 8].try_into().unwrap());
            byte_rate = u32::from_le_bytes(bytes[body + 8..body + 12].try_into().unwrap());
            bits = u16::from_le_bytes(bytes[body + 14..body + 16].try_into().unwrap()) as u32;
            if channels == 0 || channels > 64 || sample_rate == 0 || sample_rate > 768_000 {
                return Err(MediaFailure::new("invalid_media", "WAV 声道数或采样率不合法"));
            }
            saw_fmt = true;
        } else if id == b"data" {
            // 流式 WAV 常把 data 长度写成 0/0xFFFFFFFF：夹到文件尾。
            let len = if size == 0 || size == u32::MAX as u64 || size > avail {
                avail
            } else {
                size
            };
            data_len = Some(len);
            if saw_fmt {
                break;
            }
        }
        let step = size.saturating_add(size & 1).saturating_add(8);
        if step == 0 || pos as u64 + step > bytes.len() as u64 {
            break;
        }
        pos += step as usize;
    }
    if !saw_fmt {
        return Err(MediaFailure::new("invalid_media", "WAV 缺少 fmt 块"));
    }
    let data_len = data_len.ok_or_else(|| MediaFailure::new("invalid_media", "WAV 缺少 data 块"))?;
    let bps = byte_rate.max(sample_rate.saturating_mul(channels).saturating_mul(bits.max(8) / 8));
    let duration = if bps > 0 {
        data_len as f64 / bps as f64
    } else {
        0.0
    };
    let codec = match (format_tag, bits) {
        (3, 32) => "pcm_f32le",
        (3, 64) => "pcm_f64le",
        (1, 8) => "pcm_u8",
        (1, 24) => "pcm_s24le",
        (1, 32) => "pcm_s32le",
        (1, 16) => "pcm_s16le",
        (0xFFFE, 16) => "pcm_s16le",
        (0xFFFE, 24) => "pcm_s24le",
        (1, _) | (0xFFFE, _) => "pcm",
        _ => "pcm_adpcm",
    };
    Ok(ProbeMeta {
        format: "wav".into(),
        container: "WAV".into(),
        mime: "audio/wav".into(),
        duration_secs: duration,
        streams: vec![MediaStreamInfo {
            kind: "audio".into(),
            codec: codec.into(),
            duration_secs: duration,
            width: 0,
            height: 0,
            sample_rate,
            channels,
            bit_depth: bits,
            bitrate_kbps: (byte_rate * 8 / 1000) as u32,
        }],
    })
}

// ───────────────────────────── MP3 ─────────────────────────────

fn parse_mp3(bytes: &[u8]) -> Result<ProbeMeta, MediaFailure> {
    let mut start = 0usize;
    if bytes.starts_with(b"ID3") && bytes.len() >= 10 {
        let size = ((bytes[6] as usize & 0x7f) << 21)
            | ((bytes[7] as usize & 0x7f) << 14)
            | ((bytes[8] as usize & 0x7f) << 7)
            | (bytes[9] as usize & 0x7f);
        start = 10 + size;
        if bytes.get(5).map(|f| f & 0x10 != 0).unwrap_or(false) {
            start += 10;
        }
    }
    let mut frame_at = None;
    let mut i = start.min(bytes.len());
    while i + 4 <= bytes.len() {
        if bytes[i] == 0xff && bytes[i + 1] & 0xe0 == 0xe0 {
            let b1 = bytes[i + 1];
            let b2 = bytes[i + 2];
            let version = (b1 >> 3) & 3;
            let layer = (b1 >> 1) & 3;
            let bitrate_idx = (b2 >> 4) & 0xf;
            let rate_idx = (b2 >> 2) & 3;
            if version != 1 && layer != 0 && bitrate_idx != 0 && bitrate_idx != 15 && rate_idx != 3
            {
                frame_at = Some(i);
                break;
            }
        }
        i += 1;
    }
    let at = frame_at.ok_or_else(|| MediaFailure::new("invalid_media", "找不到有效的 MP3 帧头"))?;
    let b1 = bytes[at + 1];
    let b2 = bytes[at + 2];
    let version = (b1 >> 3) & 3; // 3=MPEG1, 2=MPEG2, 0=MPEG2.5
    let layer = (b1 >> 1) & 3; // 1=III, 2=II, 3=I
    let bitrate_idx = (b2 >> 4) & 0xf;
    let rate_idx = (b2 >> 2) & 3;
    let channel_mode = (bytes[at + 3] >> 6) & 3;
    let channels = if channel_mode == 3 { 1 } else { 2 };
    let sample_rate = match version {
        3 => [44100u32, 48000, 32000][rate_idx as usize],
        2 => [22050u32, 24000, 16000][rate_idx as usize],
        _ => [11025u32, 12000, 8000][rate_idx as usize],
    };
    let bitrate_kbps = if version == 3 {
        if layer == 3 {
            [0u32, 32, 64, 96, 128, 160, 192, 224, 256, 288, 320, 352, 384, 416, 448][bitrate_idx as usize]
        } else {
            [0u32, 32, 40, 48, 56, 64, 80, 96, 112, 128, 160, 192, 224, 256, 320][bitrate_idx as usize]
        }
    } else if layer == 3 {
        [0u32, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160][bitrate_idx as usize]
    } else {
        [0u32, 8, 16, 24, 32, 40, 48, 56, 64, 80, 96, 112, 128, 144, 160][bitrate_idx as usize]
    };
    if bitrate_kbps == 0 {
        return Err(MediaFailure::new("invalid_media", "MP3 码率无效"));
    }
    let audio_bytes = bytes.len().saturating_sub(at) as f64;
    let duration = audio_bytes * 8.0 / (bitrate_kbps as f64 * 1000.0);
    let layer_name = match layer {
        3 => "MPEG Layer I",
        2 => "MPEG Layer II",
        _ => "MPEG Layer III",
    };
    Ok(ProbeMeta {
        format: "mp3".into(),
        container: layer_name.into(),
        mime: "audio/mpeg".into(),
        duration_secs: duration,
        streams: vec![MediaStreamInfo {
            kind: "audio".into(),
            codec: "mp3".into(),
            duration_secs: duration,
            width: 0,
            height: 0,
            sample_rate,
            channels,
            bit_depth: 0,
            bitrate_kbps,
        }],
    })
}

// ───────────────────────────── FLAC ─────────────────────────────

fn parse_flac(bytes: &[u8]) -> Result<ProbeMeta, MediaFailure> {
    let mut pos = 4usize;
    let mut sample_rate = 0u32;
    let mut channels = 0u32;
    let mut bits = 0u32;
    let mut total_samples = 0u64;
    let mut found = false;
    while pos + 4 <= bytes.len() {
        let header = bytes[pos];
        let last = header & 0x80 != 0;
        let block_type = header & 0x7f;
        let len = ((bytes[pos + 1] as usize) << 16)
            | ((bytes[pos + 2] as usize) << 8)
            | bytes[pos + 3] as usize;
        pos += 4;
        if pos + len > bytes.len() {
            break;
        }
        if block_type == 0 && len >= 34 {
            let b = &bytes[pos..pos + 34];
            // bytes 10..18: sample_rate(20) channels-1(3) bits-1(5) total_samples(36)
            let packed = u64::from_be_bytes(b[10..18].try_into().unwrap());
            sample_rate = ((packed >> 44) & 0xF_FFFF) as u32;
            channels = (((packed >> 41) & 0x7) as u32) + 1;
            bits = (((packed >> 36) & 0x1F) as u32) + 1;
            total_samples = packed & 0xF_FFFF_FFFF;
            found = true;
            break;
        }
        pos += len;
        if last {
            break;
        }
    }
    if !found || sample_rate == 0 {
        return Err(MediaFailure::new("invalid_media", "FLAC 缺少有效的 STREAMINFO"));
    }
    let duration = total_samples as f64 / sample_rate as f64;
    Ok(ProbeMeta {
        format: "flac".into(),
        container: "FLAC".into(),
        mime: "audio/flac".into(),
        duration_secs: duration,
        streams: vec![MediaStreamInfo {
            kind: "audio".into(),
            codec: "flac".into(),
            duration_secs: duration,
            width: 0,
            height: 0,
            sample_rate,
            channels,
            bit_depth: bits,
            bitrate_kbps: 0,
        }],
    })
}

// ───────────────────────────── OGG (Vorbis / Opus) ─────────────────────────────

fn parse_ogg(bytes: &[u8]) -> Result<ProbeMeta, MediaFailure> {
    if bytes.len() < 28 || &bytes[0..4] != b"OggS" {
        return Err(MediaFailure::new("invalid_media", "OGG 页头无效"));
    }
    let page_segments = bytes[26] as usize;
    let payload_at = 27 + page_segments;
    if payload_at >= bytes.len() {
        return Err(MediaFailure::new("invalid_media", "OGG 首页负载缺失"));
    }
    let mut payload_end = bytes.len();
    let mut cur = payload_at;
    for i in 0..page_segments {
        let Some(l) = bytes.get(27 + i) else { break };
        cur += *l as usize;
        if i + 1 == page_segments {
            payload_end = cur.min(bytes.len());
        }
    }
    let payload = &bytes[payload_at..payload_end.max(payload_at)];
    let (codec, sample_rate, channels, pre_skip) = if payload.starts_with(b"\x01vorbis") && payload.len() >= 16 {
        let ch = payload[11] as u32;
        let rate = u32::from_le_bytes(payload[12..16].try_into().unwrap());
        ("vorbis", rate, ch, 0u64)
    } else if payload.starts_with(b"OpusHead") && payload.len() >= 12 {
        let ch = payload[9] as u32;
        let skip = u16::from_le_bytes(payload[10..12].try_into().unwrap()) as u64;
        ("opus", 48000u32, ch, skip)
    } else {
        return Err(MediaFailure::new(
            "unsupported_format",
            "OGG 里不是 Vorbis/Opus 音频",
        ));
    };
    if sample_rate == 0 {
        return Err(MediaFailure::new("invalid_media", "OGG 采样率无效"));
    }
    let granule = last_ogg_granule(bytes).unwrap_or(0);
    let audio_frames = granule.saturating_sub(pre_skip);
    let duration = audio_frames as f64 / sample_rate as f64;
    Ok(ProbeMeta {
        format: "ogg".into(),
        container: "Ogg".into(),
        mime: if codec == "opus" {
            "audio/ogg; codecs=opus"
        } else {
            "audio/ogg"
        }
        .into(),
        duration_secs: duration,
        streams: vec![MediaStreamInfo {
            kind: "audio".into(),
            codec: codec.into(),
            duration_secs: duration,
            width: 0,
            height: 0,
            sample_rate,
            channels,
            bit_depth: 0,
            bitrate_kbps: 0,
        }],
    })
}

fn last_ogg_granule(bytes: &[u8]) -> Option<u64> {
    let start = bytes.len().saturating_sub(65_536);
    let mut i = bytes.len();
    while i >= start + 27 {
        i -= 1;
        if i + 14 <= bytes.len() && &bytes[i..i + 4] == b"OggS" && bytes[i + 4] == 0 {
            let g = u64::from_le_bytes(bytes[i + 6..i + 14].try_into().ok()?);
            if g != u64::MAX {
                return Some(g);
            }
        }
    }
    None
}

#[cfg(test)]
mod tests {
    use super::*;

    fn be32(v: u32) -> [u8; 4] {
        v.to_be_bytes()
    }

    fn bx(typ: &[u8; 4], payload: &[u8]) -> Vec<u8> {
        let mut out = Vec::new();
        out.extend(be32((8 + payload.len()) as u32));
        out.extend(typ);
        out.extend(payload);
        out
    }

    fn fullbox(version: u8, payload: &[u8]) -> Vec<u8> {
        let mut v = vec![version, 0, 0, 0];
        v.extend(payload);
        v
    }

    fn build_mp4_fixture() -> Vec<u8> {
        let mut ftyp_payload = Vec::new();
        ftyp_payload.extend(b"isom");
        ftyp_payload.extend(be32(512));
        ftyp_payload.extend(b"isommp42");
        let ftyp = bx(b"ftyp", &ftyp_payload);

        // mvhd: timescale=1000, duration=9000 (9s)
        let mut mvhd_p = Vec::new();
        mvhd_p.extend(be32(0)); // creation
        mvhd_p.extend(be32(0)); // modification
        mvhd_p.extend(be32(1000));
        mvhd_p.extend(be32(9000));
        mvhd_p.extend([0u8; 80]);
        let mvhd = bx(b"mvhd", &fullbox(0, &mvhd_p));

        // video trak
        let mut tkhd_p = Vec::new();
        tkhd_p.extend(be32(0));
        tkhd_p.extend(be32(0));
        tkhd_p.extend(be32(1)); // track id
        tkhd_p.extend(be32(0));
        tkhd_p.extend(be32(9000)); // duration
        tkhd_p.extend([0u8; 8]);
        tkhd_p.extend([0u8; 8]); // layer/alt/volume/reserved
        tkhd_p.extend([0u8; 36]); // matrix
        tkhd_p.extend(be32(1280 << 16)); // width 1280
        tkhd_p.extend(be32(720 << 16)); // height 720
        let tkhd = bx(b"tkhd", &fullbox(0, &tkhd_p));

        let mut mdhd_p = Vec::new();
        mdhd_p.extend(be32(0));
        mdhd_p.extend(be32(0));
        mdhd_p.extend(be32(9000));
        mdhd_p.extend(be32(9000));
        mdhd_p.extend([0u8; 4]);
        let mdhd = bx(b"mdhd", &fullbox(0, &mdhd_p));
        let mut hdlr_p = Vec::new();
        hdlr_p.extend(be32(0));
        hdlr_p.extend(b"vide");
        hdlr_p.extend([0u8; 12]);
        hdlr_p.extend(b"VideoHandler\0");
        let hdlr = bx(b"hdlr", &fullbox(0, &hdlr_p));

        let mut avc1 = vec![0u8; 78];
        avc1[0..4].copy_from_slice(be32(78).as_slice());
        avc1[4..8].copy_from_slice(b"avc1");
        avc1[32..34].copy_from_slice(&(1280u16).to_be_bytes());
        avc1[34..36].copy_from_slice(&(720u16).to_be_bytes());
        let mut stsd_p = Vec::new();
        stsd_p.extend(be32(1));
        stsd_p.extend(&avc1);
        let stsd = bx(b"stsd", &fullbox(0, &stsd_p));
        let stbl = bx(b"stbl", &stsd);
        let minf = bx(b"minf", &stbl);
        let mut mdia_p = Vec::new();
        mdia_p.extend(mdhd);
        mdia_p.extend(hdlr);
        mdia_p.extend(minf);
        let mdia = bx(b"mdia", &mdia_p);
        let mut trak_p = Vec::new();
        trak_p.extend(tkhd);
        trak_p.extend(mdia);
        let trak_v = bx(b"trak", &trak_p);

        // audio trak
        let mut tkhd_p = Vec::new();
        tkhd_p.extend(be32(0));
        tkhd_p.extend(be32(0));
        tkhd_p.extend(be32(2));
        tkhd_p.extend(be32(0));
        tkhd_p.extend(be32(9000));
        tkhd_p.extend([0u8; 8]);
        tkhd_p.extend([0u8; 8]);
        tkhd_p.extend([0u8; 36]);
        tkhd_p.extend(be32(0));
        tkhd_p.extend(be32(0));
        let tkhd_a = bx(b"tkhd", &fullbox(0, &tkhd_p));
        let mut mdhd_p = Vec::new();
        mdhd_p.extend(be32(0));
        mdhd_p.extend(be32(0));
        mdhd_p.extend(be32(48000));
        mdhd_p.extend(be32(48000 * 9));
        mdhd_p.extend([0u8; 4]);
        let mdhd_a = bx(b"mdhd", &fullbox(0, &mdhd_p));
        let mut hdlr_p = Vec::new();
        hdlr_p.extend(be32(0));
        hdlr_p.extend(b"soun");
        hdlr_p.extend([0u8; 12]);
        hdlr_p.extend(b"SoundHandler\0");
        let hdlr_a = bx(b"hdlr", &fullbox(0, &hdlr_p));
        let mut mp4a = vec![0u8; 44];
        mp4a[0..4].copy_from_slice(be32(44).as_slice());
        mp4a[4..8].copy_from_slice(b"mp4a");
        mp4a[24..26].copy_from_slice(&(2u16).to_be_bytes());
        mp4a[26..28].copy_from_slice(&(16u16).to_be_bytes());
        mp4a[32..36].copy_from_slice(&(48000u32 << 16).to_be_bytes());
        let mut stsd_a_p = Vec::new();
        stsd_a_p.extend(be32(1));
        stsd_a_p.extend(&mp4a);
        let stsd_a = bx(b"stsd", &fullbox(0, &stsd_a_p));
        let stbl_a = bx(b"stbl", &stsd_a);
        let minf_a = bx(b"minf", &stbl_a);
        let mut mdia_a_p = Vec::new();
        mdia_a_p.extend(mdhd_a);
        mdia_a_p.extend(hdlr_a);
        mdia_a_p.extend(minf_a);
        let mdia_a = bx(b"mdia", &mdia_a_p);
        let mut trak_a_p = Vec::new();
        trak_a_p.extend(tkhd_a);
        trak_a_p.extend(mdia_a);
        let trak_a = bx(b"trak", &trak_a_p);

        let mut moov_p = Vec::new();
        moov_p.extend(mvhd);
        moov_p.extend(trak_v);
        moov_p.extend(trak_a);
        let moov = bx(b"moov", &moov_p);
        let mut out = ftyp;
        out.extend(moov);
        out
    }

    fn build_wav() -> Vec<u8> {
        let rate = 16_000u32;
        let samples = vec![0i16; 1600];
        let data_len = (samples.len() * 2) as u32;
        let mut wav = Vec::new();
        wav.extend(b"RIFF");
        wav.extend(&(36 + data_len).to_le_bytes());
        wav.extend(b"WAVEfmt ");
        wav.extend(&16u32.to_le_bytes());
        wav.extend(&1u16.to_le_bytes());
        wav.extend(&1u16.to_le_bytes());
        wav.extend(&rate.to_le_bytes());
        wav.extend(&(rate * 2).to_le_bytes());
        wav.extend(&2u16.to_le_bytes());
        wav.extend(&16u16.to_le_bytes());
        wav.extend(b"data");
        wav.extend(&data_len.to_le_bytes());
        for s in &samples {
            wav.extend(&s.to_le_bytes());
        }
        wav
    }

    #[test]
    fn probes_minimal_mp4_with_video_and_audio_tracks() {
        let bytes = build_mp4_fixture();
        let r = probe_bytes(&bytes, "fixture.mp4");
        assert!(r.ok, "{:?}", r);
        assert_eq!(r.format, "mp4");
        assert!((r.duration_secs - 9.0).abs() < 0.01);
        assert_eq!(r.streams.len(), 2);
        let video = &r.streams[0];
        assert_eq!(video.kind, "video");
        assert_eq!(video.codec, "h264");
        assert_eq!((video.width, video.height), (1280, 720));
        let audio = &r.streams[1];
        assert_eq!(audio.kind, "audio");
        assert_eq!(audio.codec, "aac");
        assert_eq!((audio.sample_rate, audio.channels, audio.bit_depth), (48000, 2, 16));
        assert!((audio.duration_secs - 9.0).abs() < 0.01);
    }

    #[test]
    fn probes_wav_and_rejects_garbage() {
        let r = probe_bytes(&build_wav(), "test.wav");
        assert!(r.ok);
        assert_eq!(r.format, "wav");
        assert!((r.duration_secs - 0.1).abs() < 0.001);
        let s = &r.streams[0];
        assert_eq!((s.kind.as_str(), s.codec.as_str(), s.sample_rate, s.channels), ("audio", "pcm_s16le", 16000, 1));
        let bad = probe_bytes(&[0u8; 32], "x.bin");
        assert!(!bad.ok);
        assert_eq!(bad.error_code, "unsupported_format");
        let short = probe_bytes(&[1, 2, 3], "x.bin");
        assert!(!short.ok);
        assert_eq!(short.error_code, "invalid_media");
    }

    #[test]
    fn truncated_boxes_do_not_panic() {
        let mut bytes = build_mp4_fixture();
        bytes.truncate(bytes.len() / 2);
        let r = probe_bytes(&bytes, "cut.mp4");
        // 截断后 moov 读不到完整轨道，必须报错但不 panic
        assert!(!r.ok || !r.streams.is_empty());
    }

    #[test]
    fn format_detection_uses_magic() {
        let mp4 = build_mp4_fixture();
        assert_eq!(detect_format_name(&mp4), "mp4");
        assert_eq!(detect_format_name(&build_wav()), "wav");
    }
}
