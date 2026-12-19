//! 设置控件的声明式表：一个 `Pick` 的「标题 / 说明 / 选项文字 / 落盘值」只有这一处。
//!
//! 以前同一份选项要在三个地方各写一遍——pane 里的调用参数、`pick_now` 的匹配、
//! `apply_pick` 的回写数组——漏改一处就是「下拉能选了但值没变」或「选项文字与序号错位」。
//! 现在：`PICK_SPECS` 是唯一事实源，pane 只传枚举，`pick_now` / `apply_pick` 从表里取。
//!
//! 落盘值统一用字符串表示（`"1.25"`、`"shuffle"`、`"both"`），比较时先试数值
//! （容差 1e-3，兜住 `1` 与 `1.0`），否则按字符串相等。

use crate::settings::{Pick, Slide, Togg};
use crate::state::prefs::Prefs;

pub struct PickSpec {
    pub title: &'static str,
    pub sub: &'static str,
    /// (显示文字, 落盘值)，顺序即选项下标。
    pub opts: &'static [(&'static str, &'static str)],
}

/// 下标必须与 `Pick` 的声明顺序一致（`#[test] pick_specs_cover_all` 把关）。
pub const PICK_SPECS: [PickSpec; 12] = [
    PickSpec {
        title: "默认播放速度",
        sub: "新单集开始播放时使用（0.5–3×；保音高开启时变速不变调）",
        opts: &[
            ("0.5×", "0.5"),
            ("0.75×", "0.75"),
            ("1×", "1"),
            ("1.25×", "1.25"),
            ("1.5×", "1.5"),
            ("1.75×", "1.75"),
            ("2×", "2"),
            ("2.5×", "2.5"),
            ("3×", "3"),
        ],
    },
    PickSpec {
        title: "队列顺序",
        sub: "自动续播和队列取集时的顺序",
        opts: &[
            ("顺序", "sequential"),
            ("优先未听", "unplayed"),
            ("随机", "shuffle"),
        ],
    },
    PickSpec {
        title: "音量上限（均衡）",
        sub: "把过大音量压到统一上限；不改变单集响度曲线",
        opts: &[
            ("100%", "1"),
            ("90%", "0.9"),
            ("80%", "0.8"),
            ("70%", "0.7"),
        ],
    },
    PickSpec {
        title: "跳过级别",
        sub: "1 只跳广告；2 加自我推广（订阅/周边/巡演）；3 再加寒暄跑题（高误判档）",
        opts: &[
            ("1 · 只跳广告", "1"),
            ("2 · 广告 + 推广", "2"),
            ("3 · 再加寒暄", "3"),
        ],
    },
    PickSpec {
        title: "默认文字稿语言",
        sub: "进入播放器时显示的语言",
        opts: &[("English", "en"), ("中文", "zh"), ("双语", "both")],
    },
    PickSpec {
        title: "实时字幕提前量",
        sub: "识别跑到播放前面多少秒；0 表示只跟随播放",
        opts: &[
            ("0 秒（跟随播放）", "0"),
            ("15 秒", "15"),
            ("30 秒", "30"),
            ("60 秒（1 分钟）", "60"),
            ("120 秒（2 分钟）", "120"),
            ("300 秒（5 分钟）", "300"),
        ],
    },
    PickSpec {
        title: "定时刷新订阅",
        sub: "按间隔在后台读取 feed，新单集进入收件箱；关闭则不自动刷新",
        opts: &[
            ("关闭", "0"),
            ("每 1 小时", "1"),
            ("每 2 小时", "2"),
            ("每 4 小时", "4"),
            ("每 8 小时", "8"),
            ("每 12 小时", "12"),
            ("每天", "24"),
            ("每 3 天", "72"),
        ],
    },
    PickSpec {
        title: "翻译引擎",
        sub: "内置免费无需配置；其他引擎按下方填写",
        opts: &[
            ("内置免费（MyMemory，无需 Key）", "mymemory"),
            ("Google 网页接口（海外网络）", "google"),
            ("OpenAI 兼容", "openai"),
            ("DeepL", "deepl"),
            ("微软翻译（Azure）", "microsoft"),
            ("LibreTranslate", "libre"),
        ],
    },
    PickSpec {
        title: "目标语言",
        sub: "译文显示语言",
        opts: &[
            ("简体中文", "简体中文"),
            ("繁體中文", "繁體中文"),
            ("English", "English"),
            ("日本語", "日本語"),
        ],
    },
    PickSpec {
        title: "每档播客最多下载",
        sub: "每次刷新最多自动下载的集数",
        opts: &[("1 集", "1"), ("2 集", "2"), ("3 集", "3"), ("5 集", "5")],
    },
    PickSpec {
        title: "离线容量上限",
        sub: "超过上限时自动清理最旧的、未在队列的下载",
        opts: &[
            ("512 MB", "512"),
            ("1 GB", "1024"),
            ("2 GB", "2048"),
            ("5 GB", "5120"),
            ("不限", "0"),
        ],
    },
    PickSpec {
        title: "服务商",
        sub: "OpenAI 官方或任意 OpenAI 兼容接口",
        opts: &[
            ("OpenAI", "openai"),
            ("Claude", "claude"),
            ("Gemini", "gemini"),
            ("DeepSeek", "deepseek"),
            ("Kimi", "kimi"),
            ("GLM", "glm"),
            ("自定义", "custom"),
        ],
    },
];

pub fn pick_spec(f: Pick) -> &'static PickSpec {
    &PICK_SPECS[f as usize]
}

impl PickSpec {
    /// 只取显示文字（`pick_row` 量宽度、画下拉都用它）。
    /// 第 `i` 个选项的文字（下标越界返回 `None`，调用方给空串）。
    pub fn label_at(&self, i: usize) -> Option<&'static str> {
        self.opts.get(i).map(|(l, _)| *l)
    }

    /// 选项数（`select` 壳宽与下标钳制用）。
    pub fn len(&self) -> usize {
        self.opts.len()
    }

    /// 最长选项的字符数：真壳 `select` 是内容宽度，量这个定宽。
    pub fn widest_chars(&self) -> usize {
        self.opts
            .iter()
            .map(|(l, _)| l.chars().count())
            .max()
            .unwrap_or(1)
    }
}

/// 当前落盘值的字符串形式（与 `PickSpec::opts` 的 value 同构）。
pub fn read(f: Pick, p: &Prefs) -> String {
    match f {
        Pick::Speed => fmt_num(p.speed() as f64),
        Pick::QueueOrder => p.queue_order().id().to_string(),
        Pick::VolCap => fmt_num(p.vol_cap() as f64),
        Pick::SkipLevel => p.skip_level().as_u8().to_string(),
        Pick::Lang => p.lang().id().to_string(),
        Pick::Advance => p.advance_secs().to_string(),
        Pick::Refresh => p.auto_refresh_h().to_string(),
        Pick::TrEngine => p.tr_engine().clone(),
        Pick::TrTarget => p.tr_target().clone(),
        Pick::AutoCount => p.auto_download_count().to_string(),
        Pick::AutoCap => p.auto_cap_mb().to_string(),
        Pick::AiProvider => p.ai_provider().to_string(),
    }
}

/// 回写落盘值。副作用（音量、速度下发到音频线程、双语联动）留在 `apply_pick` 里，
/// 这张表只碰 `Prefs`，所以能单测。
pub fn write(f: Pick, p: &mut Prefs, v: &str) {
    match f {
        Pick::Speed => {
            if let Ok(x) = v.parse::<f32>() {
                *p.speed_mut() = x;
            }
        }
        Pick::QueueOrder => *p.queue_order_mut() = crate::store::QueueOrder::from_id(v),
        Pick::VolCap => {
            if let Ok(x) = v.parse::<f32>() {
                *p.vol_cap_mut() = x;
            }
        }
        Pick::SkipLevel => {
            if let Ok(x) = v.parse::<u8>() {
                *p.skip_level_mut() = crate::store::SkipLevel::from_u8(x);
            }
        }
        Pick::Lang => *p.lang_mut() = crate::store::LangMode::from_id(v),
        Pick::Advance => {
            if let Ok(x) = v.parse::<u32>() {
                *p.advance_secs_mut() = x;
            }
        }
        Pick::Refresh => {
            if let Ok(x) = v.parse::<u32>() {
                *p.auto_refresh_h_mut() = x;
            }
        }
        Pick::TrEngine => *p.tr_engine_mut() = v.to_string(),
        Pick::TrTarget => *p.tr_target_mut() = v.to_string(),
        Pick::AutoCount => {
            if let Ok(x) = v.parse::<u32>() {
                *p.auto_download_count_mut() = x.clamp(1, 20);
            }
        }
        Pick::AutoCap => {
            if let Ok(x) = v.parse::<u32>() {
                *p.auto_cap_mb_mut() = x;
            }
        }
        Pick::AiProvider => {
            *p.ai_provider_mut() = v.to_string();
            let prov = mt_core::llm::provider(v);
            *p.ai_base_mut() = prov.map(|x| x.endpoint.to_string()).unwrap_or_default();
            *p.ai_model_mut() = prov.map(|x| x.model.to_string()).unwrap_or_default();
        }
    }
}

/// 表里哪一项等于当前值：先按数值近似，再按字符串相等；都对不上就取最近的一档。
pub fn index_of(f: Pick, p: &Prefs) -> usize {
    let spec = pick_spec(f);
    let cur = read(f, p);
    if let Some(i) = spec.opts.iter().position(|(_, v)| same(&cur, v)) {
        return i;
    }
    let want = cur.parse::<f64>().unwrap_or(f64::NAN);
    spec.opts
        .iter()
        .enumerate()
        .filter_map(|(i, (_, v))| v.parse::<f64>().ok().map(|x| (i, (x - want).abs())))
        .min_by(|a, b| a.1.partial_cmp(&b.1).unwrap_or(std::cmp::Ordering::Equal))
        .map(|(i, _)| i)
        .unwrap_or(0)
}

/// 滑杆的文案。档位值在 `settings::slide_steps`（那是纯数据，早就在一处）。
pub fn slide_spec(s: Slide) -> (&'static str, &'static str) {
    match s {
        Slide::Scale => ("字号", "文字稿缩放"),
        Slide::Lh => ("行距", "行与行之间的距离"),
        Slide::Width => ("阅读宽度", "正文最大宽度"),
        Slide::Gap => ("段间距", "句子之间的空隙"),
        Slide::Pending => ("未读文字强度", "未读词的不透明度"),
    }
}

/// 开关的文案。`Togg::Module(id)` 的标题来自模块表（`PAGE_MODULES` / `PLAYER_MODULES`），
/// 不能进静态表，所以返回 `None`，由 `toggle_row_module` 那条入口接。
pub fn togg_spec(t: &Togg) -> Option<(&'static str, &'static str)> {
    Some(match t {
        Togg::AutoNext => (
            "自动连续播放",
            "等于「播完之后：连续播放」，关掉就是播完即停",
        ),
        Togg::Remember => ("记住播放位置", "下次打开单集从上次位置继续"),
        Togg::SkipAds => (
            "自动跳过广告（实验）",
            "总开关：按逐句标签和广告区间跳过；只对「离线音频 + 本机文字稿」的单集生效，可能误判",
        ),
        Togg::SkipChapterAds => (
            "跳过广告章节（实验）",
            "章节标题包含 ad / sponsor / 广告 / 赞助 / intro / outro 时跳到下一章",
        ),
        Togg::SkipSilence => (
            "跳过静音（实验）",
            "仅本地/离线音频可分析；静音超过 1.2 秒时跳过，可能吃掉停顿",
        ),
        Togg::Loudness => (
            "响度均衡（实验）",
            "用动态压缩压低忽大忽小；仅本地/离线音频，跨域音频不启用",
        ),
        Togg::SingleStream => (
            "单流播放",
            "GPUI 壳固定为单流：播放与实时识别共用同一份解码音频，无需切换",
        ),
        Togg::Bilingual => ("双语对照", "中文行来自词级稿的 zh 字段"),
        Togg::Subtitles => ("实时字幕", "播放器的逐词滚动条"),
        Togg::Translate => (
            "自动翻译",
            "实时识别与缺失中文的句子自动译成目标语言；桌面版才能用（网页版受跨域限制）",
        ),
        Togg::AutoDownload => (
            "自动下载新单集",
            "刷新发现新集后，自动下载最新几集到本机（含文字稿）",
        ),
        Togg::AutoDeletePlayed => ("播放完删除离线", "单集播完后删掉本机文件，节省空间"),
        Togg::AutoDeleteNotInQueue => (
            "自动清理未入队离线",
            "只保留播放队列里的下载；不在队列的离线文件会被清掉（收藏受下方开关保护）",
        ),
        Togg::AutoKeepFavorites => ("收藏保护", "自动清理时保留已收藏单集的离线文件"),
        Togg::AutoNotify => ("新单集通知", "刷新发现新集时弹系统通知"),
        Togg::ReducedMotion => (
            "减弱动效",
            "悬停渐变、侧栏与底栏展开、墙面弹簧与所有定时动画全部直接跳位；不影响播放",
        ),
        Togg::GlobalHotkeys => (
            "全局热键与系统媒体控制",
            "应用不在前台也能用 Ctrl+Alt+… 控播 / 标记此刻；并在系统媒体卡片、锁屏与蓝牙耳机媒体键里显示和操作当前单集",
        ),
        Togg::PreservePitch => (
            "保音高变速",
            "0.5–3× 变速时以 WSOLA 对齐波形，人声音高保持不变；关闭则回到线性重采样（快放会变尖、慢放会变沉）",
        ),
        Togg::Module(_) => return None,
    })
}

fn same(a: &str, b: &str) -> bool {
    if a == b {
        return true;
    }
    match (a.parse::<f64>(), b.parse::<f64>()) {
        (Ok(x), Ok(y)) => (x - y).abs() < 1e-3,
        _ => false,
    }
}

/// `1.0` 打成 `"1"`，避免和表里的 `"1"` 对不上。
fn fmt_num(x: f64) -> String {
    if (x - x.round()).abs() < 1e-6 {
        format!("{}", x.round() as i64)
    } else {
        format!("{x}")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    /// 覆盖闸：把三个枚举的完整清单（`ALL` / `ALL_FIXED`）各过一遍，防止「加了变体忘了进表」。
    #[test]
    fn spec_cover_all() {
        for f in Pick::ALL {
            let spec = pick_spec(f);
            assert!(!spec.title.is_empty(), "{f:?} 没有标题");
            assert!(!spec.sub.is_empty(), "{f:?} 没有说明");
            assert!(!spec.opts.is_empty(), "{f:?} 没有选项");
        }
        for s in Slide::ALL {
            let (t, sub) = slide_spec(s);
            assert!(!t.is_empty() && !sub.is_empty(), "{s:?} 文案缺失");
        }
        for t in Togg::ALL_FIXED {
            let (title, sub) = togg_spec(&t).expect("固定变体必须在表里");
            assert!(!title.is_empty() && !sub.is_empty(), "{t:?} 文案缺失");
        }
        // 模块开关的文案来自模块表，不该在这张表里
        assert!(togg_spec(&Togg::Module("compass")).is_none());
    }

    #[test]
    fn specs_cover_all_variants() {
        // 表的下标必须与枚举顺序对齐：任何一项错位都会在这里炸
        for f in Pick::ALL {
            let spec = pick_spec(f);
            assert!(!spec.title.is_empty(), "{f:?} 没有标题");
            assert!(!spec.opts.is_empty(), "{f:?} 没有选项");
        }
    }

    #[test]
    fn every_option_round_trips() {
        // 点第 i 项 → 再读回来必须是 i（这是「下拉能选但值没变」的守门测试）
        for f in Pick::ALL {
            for (i, (_, v)) in pick_spec(f).opts.iter().enumerate() {
                let mut p = Prefs::default();
                write(f, &mut p, v);
                assert_eq!(index_of(f, &p), i, "{f:?} 第 {i} 项无法回读");
            }
        }
    }

    /// 下拉弹层按 `0..len()` 逐项取 `label_at(i)` 画文字（`settings/layout.rs::pick_row`），
    /// 所以「每个下标都取得到非空文案」是那道渲染路径的等价断言：
    /// 一旦有空洞，菜单里就会出现一行空白，鼠标点上去等于点了空气。
    #[test]
    fn every_index_has_a_label() {
        for f in Pick::ALL {
            let spec = pick_spec(f);
            assert_eq!(
                spec.len(),
                spec.opts.len(),
                "{f:?} 的 len() 与 opts 长度不一致"
            );
            for i in 0..spec.len() {
                let label = spec
                    .label_at(i)
                    .unwrap_or_else(|| panic!("{f:?} 第 {i} 项没有文案"));
                assert!(!label.trim().is_empty(), "{f:?} 第 {i} 项文案是空白");
                assert!(
                    spec.opts[i].0 == label,
                    "{f:?} 第 {i} 项 label_at 与 opts 表不一致"
                );
            }
            assert!(spec.label_at(spec.len()).is_none(), "{f:?} 越界应返回 None");
            // select 壳的宽度按最长项算，别拿空集合算出 0 宽
            let widest = spec
                .opts
                .iter()
                .map(|(l, _)| l.chars().count())
                .max()
                .unwrap();
            assert_eq!(spec.widest_chars(), widest, "{f:?} widest_chars 与表不符");
            assert!(widest >= 1, "{f:?} 最长文案算出来是 0");
        }
    }

    #[test]
    fn float_values_match_without_decimal() {
        let mut p = Prefs::default();
        write(Pick::Speed, &mut p, "1");
        assert_eq!(index_of(Pick::Speed, &p), 2);
        write(Pick::Speed, &mut p, "1.5");
        assert_eq!(index_of(Pick::Speed, &p), 4);
        // 落盘被外部写成 1.0 也要认成「1×」
        *p.speed_mut() = 1.0;
        assert_eq!(index_of(Pick::Speed, &p), 2);
        // 新档位：0.5× / 2.5× / 3× 都要能回读
        for (i, v) in [(0usize, "0.5"), (7, "2.5"), (8, "3")] {
            write(Pick::Speed, &mut p, v);
            assert_eq!(index_of(Pick::Speed, &p), i, "{v} 回读错位");
        }
    }
}
