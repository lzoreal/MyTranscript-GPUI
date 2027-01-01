//! 纯文本安全截断：全仓共用，避免各模块各写一份字节边界回退。

/// 按字节上限安全截断，绝不切进多字节字符中间。
pub fn clip_utf8(s: &str, max_bytes: usize) -> &str {
    if s.len() <= max_bytes {
        return s;
    }
    let mut end = max_bytes;
    while end > 0 && !s.is_char_boundary(end) {
        end -= 1;
    }
    &s[..end]
}

#[cfg(test)]
mod tests {
    use super::clip_utf8;

    #[test]
    fn clips_on_utf8_boundaries() {
        assert_eq!(clip_utf8("hello", 10), "hello");
        assert_eq!(clip_utf8("héllo", 2), "h");
        assert_eq!(clip_utf8("中文abc", 4), "中");
        assert_eq!(clip_utf8("abc", 0), "");
    }
}
