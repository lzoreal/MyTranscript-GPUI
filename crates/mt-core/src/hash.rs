//! 稳定的 64 位 FNV-1a 指纹：用于封面缓存键、用户订阅 slug。
//! 同一输入永远同一输出（跨进程、跨版本），不要换成 `DefaultHasher`。

pub fn hash_key(input: &str) -> String {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in input.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    format!("{h:016x}")
}

#[cfg(test)]
mod tests {
    #[test]
    fn stable_and_distinct() {
        assert_eq!(super::hash_key("abc"), super::hash_key("abc"));
        assert_ne!(super::hash_key("abc"), super::hash_key("abd"));
        assert_eq!(super::hash_key("abc").len(), 16);
    }
}
