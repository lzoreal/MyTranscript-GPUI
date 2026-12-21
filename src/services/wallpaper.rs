//! 全屏壁纸样式：纯数据模型 + 读写边界。
//!
//! 文件仍是存档目录下的 `wallpaper.json`（真壳 localStorage `myt-wallpaper-style`
//! 的桌面落盘），但读写集中在这里：坏字段各自回默认，写入走 `store` 的原子写。

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WpSize {
    S,
    M,
    L,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WpAlign {
    Left,
    Center,
    Right,
}

#[derive(Clone, Copy, PartialEq, Eq, Debug)]
pub enum WpShade {
    Cover,
    Deep,
    Plain,
}

#[derive(Clone, Debug, PartialEq)]
pub struct WpStyle {
    pub size: WpSize,
    pub lines: u8,
    pub align: WpAlign,
    pub shade: WpShade,
    pub title: bool,
}

impl Default for WpStyle {
    fn default() -> Self {
        Self {
            size: WpSize::M,
            lines: 7,
            align: WpAlign::Left,
            shade: WpShade::Cover,
            title: true,
        }
    }
}

impl WpStyle {
    pub fn path() -> std::path::PathBuf {
        crate::store::dir().join("wallpaper.json")
    }

    /// 容错读档（与真壳 `try{JSON.parse(localStorage…)}` 同口径：坏字段各自回默认）。
    pub fn load() -> Self {
        let mut s = Self::default();
        let Ok(raw) = std::fs::read_to_string(Self::path()) else {
            return s;
        };
        let Ok(v) = serde_json::from_str::<serde_json::Value>(&raw) else {
            return s;
        };
        match v.get("size").and_then(|x| x.as_str()) {
            Some("s") => s.size = WpSize::S,
            Some("l") => s.size = WpSize::L,
            _ => {}
        }
        if let Some(n) = v.get("lines").and_then(|x| x.as_u64())
            && matches!(n, 3 | 5 | 7)
        {
            s.lines = n as u8;
        }
        match v.get("align").and_then(|x| x.as_str()) {
            Some("center") => s.align = WpAlign::Center,
            Some("right") => s.align = WpAlign::Right,
            _ => {}
        }
        match v.get("shade").and_then(|x| x.as_str()) {
            Some("deep") => s.shade = WpShade::Deep,
            Some("plain") => s.shade = WpShade::Plain,
            _ => {}
        }
        if let Some(b) = v.get("title").and_then(|x| x.as_bool()) {
            s.title = b;
        }
        s
    }

    pub fn save(&self) {
        let title = if self.title { "on" } else { "off" };
        let (size, align, shade) = (
            match self.size {
                WpSize::S => "s",
                WpSize::M => "m",
                WpSize::L => "l",
            },
            match self.align {
                WpAlign::Left => "left",
                WpAlign::Center => "center",
                WpAlign::Right => "right",
            },
            match self.shade {
                WpShade::Cover => "cover",
                WpShade::Deep => "deep",
                WpShade::Plain => "plain",
            },
        );
        let body = format!(
            "{{\"size\":\"{size}\",\"lines\":{},\"align\":\"{align}\",\"shade\":\"{shade}\",\"title\":\"{title}\"}}",
            self.lines
        );
        let _ = crate::store::write_text_file(&Self::path(), &body);
    }

    /// 真壳 `setWallpaperStyle(key, val)`。
    pub fn set(&mut self, key: &str, val: &str) -> bool {
        match key {
            "size" => match val {
                "s" => self.size = WpSize::S,
                "m" => self.size = WpSize::M,
                "l" => self.size = WpSize::L,
                _ => return false,
            },
            "lines" => match val {
                "3" => self.lines = 3,
                "5" => self.lines = 5,
                "7" => self.lines = 7,
                _ => return false,
            },
            "align" => match val {
                "left" => self.align = WpAlign::Left,
                "center" => self.align = WpAlign::Center,
                "right" => self.align = WpAlign::Right,
                _ => return false,
            },
            "shade" => match val {
                "cover" => self.shade = WpShade::Cover,
                "deep" => self.shade = WpShade::Deep,
                "plain" => self.shade = WpShade::Plain,
                _ => return false,
            },
            "title" => match val {
                "on" => self.title = true,
                "off" => self.title = false,
                _ => return false,
            },
            _ => return false,
        }
        true
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn set_accepts_known_keys_and_rejects_unknown() {
        let mut s = WpStyle::default();
        assert!(s.set("size", "l"));
        assert_eq!(s.size, WpSize::L);
        assert!(s.set("lines", "5"));
        assert_eq!(s.lines, 5);
        assert!(s.set("align", "center"));
        assert_eq!(s.align, WpAlign::Center);
        assert!(s.set("shade", "plain"));
        assert_eq!(s.shade, WpShade::Plain);
        assert!(s.set("title", "off"));
        assert!(!s.title);
        assert!(!s.set("lines", "4"));
        assert!(!s.set("unknown", "x"));
    }
}
