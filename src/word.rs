//! 查词（真壳 `lookupWord` + `captions_lookup_word`）。
//!
//! 数据源是 `api.dictionaryapi.dev` 的英文词典条目，**没有本地离线词典**——真壳
//! 失败文案写的是「离线词典源不可用」，实际也是这个公开接口挂了。这里照同一句话，
//! 免得用户以为是本机缺文件。
//!
//! 与 UI 的分工：本模块只做「清洗 / 请求 / 解析 / 生词本落盘」，不碰 `AppState`；
//! 面板状态与渲染在 `player/wordpanel.rs`。

use std::io::Read;
use std::path::PathBuf;

use serde::{Deserialize, Serialize};

/// 一条释义：词性 + 最多两条定义（真壳 `meanings.slice(0,4)`，每条 `definitions.slice(0,2)`）。
#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Sense {
    pub pos: String,
    pub defs: Vec<String>,
}

#[derive(Clone, Debug, Default, PartialEq, Serialize, Deserialize)]
pub struct Entry {
    pub word: String,
    pub phonetic: String,
    pub senses: Vec<Sense>,
    /// 来自 AI 语义释义（否则为公开英文词典）
    #[serde(default)]
    pub ai: bool,
    /// AI 给的例句与中文翻译（词典结果为空）
    #[serde(default)]
    pub example: String,
    #[serde(default)]
    pub example_zh: String,
}

/// 真壳 `cleanWord`：只留 ASCII 字母、`'`、`-`，转小写。
/// 返回 `None` 表示这一下点到的不是英文单词（数字、标点、空）。
pub fn clean_word(raw: &str) -> Option<String> {
    // 真壳是逐词点击，传进来的本来就该是单词；带空格直接判废（否则会被拼成一个怪词）
    if raw.chars().any(|c| c.is_whitespace()) {
        return None;
    }
    // 词形归一与 mt-core 的生词本共用一套规则，避免「查的词」和「存的词」对不上
    mt_core::study::clean(raw)
}

/// 存进生词本的那段释义：第一条义项的第一条定义（真壳 `wordCurrentMeaning`）。
pub fn meaning_of(entry: &Entry) -> String {
    entry
        .senses
        .iter()
        .flat_map(|s| s.defs.iter())
        .next()
        .cloned()
        .unwrap_or_default()
}

/// 当前毫秒时间戳（真壳 `Date.now()`）。系统时钟倒退时给 0，不让 `due` 变成负数。
pub fn now_ms() -> u64 {
    std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_millis() as u64)
        .unwrap_or(0)
}

/// 同步查一次。给后台线程用，**不要在 UI 线程直接调**（最坏 12 秒）。
pub fn lookup(word: &str) -> crate::error::AppResult<Entry> {
    let url = format!("https://api.dictionaryapi.dev/api/v2/entries/en/{word}");
    let body = match ureq::get(&url)
        .timeout(std::time::Duration::from_secs(12))
        .call()
    {
        Ok(resp) => {
            let mut s = String::new();
            resp.into_reader()
                .take(512 * 1024)
                .read_to_string(&mut s)
                .map_err(|e| format!("读响应失败：{e}"))?;
            s
        }
        Err(ureq::Error::Status(404, _)) => {
            return Err("查不到这个词（离线词典源不可用）。".into());
        }
        Err(e) => return Err(format!("查词请求失败：{e}").into()),
    };
    parse(word, &body)
}

/// 解析词典 JSON。抽出来是为了能单测（真壳 `lookupWord` 里那段 `meanings` 映射）。
pub fn parse(word: &str, body: &str) -> crate::error::AppResult<Entry> {
    let v: serde_json::Value =
        serde_json::from_str(body).map_err(|e| format!("解析词典结果失败：{e}"))?;
    let first = v.get(0).cloned().unwrap_or(serde_json::Value::Null);
    if first.is_null() {
        return Err("查不到这个词（离线词典源不可用）。".into());
    }
    // 音标：先 `/…/` 字段，再 `phonetics[].text` 里第一个非空（真壳同序）
    let phonetic = first["phonetic"]
        .as_str()
        .map(|s| s.to_string())
        .filter(|s| !s.is_empty())
        .or_else(|| {
            first["phonetics"].as_array().and_then(|a| {
                a.iter()
                    .find_map(|p| p["text"].as_str().map(|s| s.to_string()))
            })
        })
        .unwrap_or_default();

    let mut senses = Vec::new();
    if let Some(arr) = first["meanings"].as_array() {
        for m in arr.iter().take(4) {
            let pos = m["partOfSpeech"].as_str().unwrap_or("").to_string();
            let mut defs = Vec::new();
            if let Some(d) = m["definitions"].as_array() {
                for def in d.iter().take(2) {
                    if let Some(text) = def["definition"].as_str()
                        && !text.is_empty()
                    {
                        defs.push(text.to_string());
                    }
                }
            }
            if !defs.is_empty() {
                senses.push(Sense { pos, defs });
            }
        }
    }
    Ok(Entry {
        word: word.to_string(),
        phonetic,
        senses,
        ai: false,
        example: String::new(),
        example_zh: String::new(),
    })
}

/// 生词缓存键（`study_store.cache` 里按词缓存，与模型/语言解耦：查过的词离线也能再看）。
pub fn cache_key(word: &str) -> String {
    format!("word:{word}")
}

/// 让 AI 按「当前语境 + 中文讲解」查词；提示词与解析都在 `mt_core::ai_extra`。
pub fn ai_lookup(
    word: &str,
    context: &str,
    cfg: &crate::ai::LlmConfig,
    lang: &str,
) -> crate::error::AppResult<Entry> {
    let raw = crate::ai::chat(
        cfg,
        &mt_core::ai_extra::word_system(lang),
        &mt_core::ai_extra::word_user(word, context),
    )?;
    let w = mt_core::ai_extra::parse_word(&raw)
        .ok_or_else(|| crate::error::AppError::ai("AI 查词没有返回可用的释义。"))?;
    let phonetic = if w.phonetic.is_empty() {
        String::new()
    } else {
        format!("/{}/", w.phonetic.trim_matches('/'))
    };
    Ok(Entry {
        word: word.to_string(),
        phonetic,
        senses: w
            .senses
            .into_iter()
            .map(|s| Sense {
                pos: s.pos,
                defs: s.defs,
            })
            .collect(),
        ai: true,
        example: w.example,
        example_zh: w.example_zh,
    })
}

/// 查词主入口：配置好 AI 时先走 AI（中文语境释义更贴合学习），失败再退回公开词典；
/// 没配 AI 或 AI 失败且词典也失败时，把两边的失败原因都带回去，方便排查。
pub fn smart_lookup(
    word: &str,
    context: &str,
    cfg: Option<&crate::ai::LlmConfig>,
    lang: &str,
) -> crate::error::AppResult<Entry> {
    if let Some(cfg) = cfg {
        match ai_lookup(word, context, cfg, lang) {
            Ok(e) => return Ok(e),
            Err(ai_err) => {
                crate::log_warn!("word", "AI 查词失败，已回退词典：{}", ai_err);
                match lookup(word) {
                    Ok(e) => return Ok(e),
                    Err(dict_err) => {
                        return Err(format!("AI：{ai_err}；词典：{dict_err}").into());
                    }
                }
            }
        }
    }
    lookup(word)
}

/// 老生词本文件：`%LOCALAPPDATA%\myt-gpui\vocab.json`。
///
/// 第一版查词把生词写在这里；现在生词本是存档里的 `mt_core::study::Study`（要带 SRS 字段）。
/// 这个文件只在升级时读一次，读完改名 `vocab.json.imported` —— 不删用户数据，也不再写它。
pub fn legacy_vocab_path() -> PathBuf {
    crate::store::dir().join("vocab.json")
}

/// 把老的 `vocab.json`（`[{word, meaning, at}]`，`at` 是秒）并进 `study`，返回导入条数。
pub fn import_legacy_vocab(study: &mut crate::store::Study) -> usize {
    let file = legacy_vocab_path();
    let Ok(raw) = std::fs::read_to_string(&file) else {
        return 0;
    };
    let Ok(arr) = serde_json::from_str::<Vec<serde_json::Value>>(&raw) else {
        return 0;
    };
    let mut n = 0;
    for v in arr {
        let Some(word) = v["word"].as_str() else {
            continue;
        };
        let at_ms = v["at"].as_u64().unwrap_or(0) * 1000;
        let mut item = crate::store::VocabItem::new(word, at_ms);
        item.meaning = v["meaning"].as_str().unwrap_or("").to_string();
        item.source = "旧生词本".to_string();
        if study.add(item) {
            n += 1;
        }
    }
    let _ = std::fs::rename(&file, file.with_extension("json.imported"));
    n
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn clean_word_keeps_letters_and_strips_junk() {
        assert_eq!(clean_word("Hello,").as_deref(), Some("hello"));
        assert_eq!(clean_word("don't").as_deref(), Some("don't"));
        assert_eq!(clean_word("well-known").as_deref(), Some("well-known"));
        assert_eq!(clean_word("123"), None);
        assert_eq!(clean_word("——"), None);
        assert_eq!(clean_word("").as_deref(), None);
        assert_eq!(clean_word("two words").as_deref(), None);
    }

    #[test]
    fn parse_takes_four_senses_two_defs_each() {
        let body = r#"[{"word":"hello","phonetic":"/həˈləʊ/",
            "meanings":[
              {"partOfSpeech":"noun","definitions":[{"definition":"a"},{"definition":"b"},{"definition":"c"}]},
              {"partOfSpeech":"verb","definitions":[{"definition":"d"}]},
              {"partOfSpeech":"adj","definitions":[{"definition":"e"}]},
              {"partOfSpeech":"int","definitions":[{"definition":"f"}]},
              {"partOfSpeech":"adv","definitions":[{"definition":"g"}]}
            ]}]"#;
        let e = parse("hello", body).expect("能解析");
        assert_eq!(e.phonetic, "/həˈləʊ/");
        assert_eq!(e.senses.len(), 4, "最多 4 条义项");
        assert_eq!(e.senses[0].defs.len(), 2, "每条义项最多 2 个定义");
        assert_eq!(e.senses[0].pos, "noun");
    }

    #[test]
    fn parse_falls_back_to_phonetics_array() {
        let body = r#"[{"phonetics":[{"text":"/x/"},{"text":"/y/"}],
            "meanings":[{"partOfSpeech":"n","definitions":[{"definition":"z"}]}]}]"#;
        let e = parse("w", body).unwrap();
        assert_eq!(e.phonetic, "/x/");
    }

    #[test]
    fn parse_flags_empty_body() {
        assert!(parse("w", "{}").is_err());
        assert!(parse("w", "not json").is_err());
    }
}
