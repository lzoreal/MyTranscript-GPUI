//! 工具抽屉「外观与主题」快切按钮记住的最近浅色/深色主题（真壳 `myt-theme-light` / `myt-theme-dark`）。
//! 真壳默认 `lastLight='news'`、`lastDark='spotify'`；点一下按钮在当前明暗之间切换。

use super::{Kind, Pack};

#[derive(Clone, Copy, Debug, PartialEq, Eq)]
pub struct Pair {
    pub light: (Kind, Pack),
    pub dark: (Kind, Pack),
}

impl Default for Pair {
    fn default() -> Self {
        Self {
            light: (Kind::News, Pack::None),
            dark: (Kind::Spotify, Pack::None),
        }
    }
}

fn enc(t: (Kind, Pack)) -> String {
    format!("{}|{}", t.0.id(), t.1.id())
}

fn dec(s: &str) -> Option<(Kind, Pack)> {
    let (k, p) = s.split_once('|')?;
    if !Kind::ALL.iter().any(|x| x.id() == k) {
        return None;
    }
    let pack = if p.is_empty() {
        Pack::None
    } else if Pack::ALL.iter().any(|x| x.id() == p) {
        Pack::from_id(p)
    } else {
        return None;
    };
    Some((Kind::from_id(k), pack))
}

impl Pair {
    /// 旧 `theme_pair.json` 里的两条编码引用（文件不存在或无效时返回 None）。
    pub fn load_encoded() -> Option<(String, String)> {
        let path = crate::store::dir().join("theme_pair.json");
        let text = std::fs::read_to_string(path).ok()?;
        let v = serde_json::from_str::<serde_json::Value>(&text).ok()?;
        let light = v.get("light").and_then(|x| x.as_str()).and_then(dec)?;
        let dark = v.get("dark").and_then(|x| x.as_str()).and_then(dec)?;
        Some((enc(light), enc(dark)))
    }

    /// 解析内置引用 `kind|pack`。
    pub fn parse_builtin(s: &str) -> Option<(Kind, Pack)> {
        dec(s.trim())
    }

    pub fn builtin_ref(t: (Kind, Pack)) -> String {
        enc(t)
    }

    pub fn remove_legacy_file() {
        let path = crate::store::dir().join("theme_pair.json");
        let _ = std::fs::remove_file(path);
    }

    pub fn load() -> Self {
        let mut pair = Self::default();
        let path = crate::store::dir().join("theme_pair.json");
        let Ok(text) = std::fs::read_to_string(path) else {
            return pair;
        };
        let Ok(v) = serde_json::from_str::<serde_json::Value>(&text) else {
            return pair;
        };
        if let Some(t) = v.get("light").and_then(|x| x.as_str()).and_then(dec) {
            pair.light = t;
        }
        if let Some(t) = v.get("dark").and_then(|x| x.as_str()).and_then(dec) {
            pair.dark = t;
        }
        pair
    }

    pub fn save(&self) {
        let body = serde_json::json!({
            "light": enc(self.light),
            "dark": enc(self.dark),
        });
        let path = crate::store::dir().join("theme_pair.json");
        let _ = std::fs::write(path, body.to_string());
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn pair_defaults_match_shell() {
        let p = Pair::default();
        assert_eq!(p.light, (Kind::News, Pack::None));
        assert_eq!(p.dark, (Kind::Spotify, Pack::None));
    }

    #[test]
    fn enc_dec_round_trips() {
        for k in Kind::ALL {
            for pk in Pack::ALL {
                assert_eq!(dec(&enc((k, pk))), Some((k, pk)));
            }
        }
        assert_eq!(dec("bogus|"), None);
        assert_eq!(dec("news|bogus"), None);
    }
}
