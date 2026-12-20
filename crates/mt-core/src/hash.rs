//! 稳定的 64 位 FNV-1a 指纹：用于封面缓存键、用户订阅 slug 与磁盘文件名。
//! 同一输入永远同一输出（跨进程、跨版本），不要换成 `DefaultHasher`。

fn fnv1a64(input: &str) -> u64 {
    let mut h: u64 = 0xcbf29ce484222325;
    for b in input.as_bytes() {
        h ^= *b as u64;
        h = h.wrapping_mul(0x100000001b3);
    }
    h
}

pub fn hash_key(input: &str) -> String {
    format!("{:016x}", fnv1a64(input))
}

/// 稳定的单射文件名 stem：普通 id（纯 `[A-Za-z0-9_-]` 且不超长）原样保留，
/// 其余 id 用「短安全前缀~64 位哈希」；`~` 不会出现在普通 id 里，避免两类名字相撞。
pub fn safe_id(id: &str) -> String {
    let simple = !id.is_empty()
        && id.len() <= 80
        && id
            .bytes()
            .all(|b| b.is_ascii_alphanumeric() || b == b'-' || b == b'_');
    if simple {
        return id.to_string();
    }
    let mut prefix = String::new();
    for c in id.chars() {
        if prefix.len() >= 24 {
            break;
        }
        if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
            prefix.push(c);
        }
    }
    if prefix.is_empty() {
        prefix.push_str("ep");
    }
    format!("{prefix}~{:016x}", fnv1a64(id))
}

/// 同一单集的「新命名 + 旧版净化名」一对候选：统一封装，避免调用方成对传递两个字符串。
#[derive(Clone, Debug, PartialEq, Eq)]
pub struct SafeStem {
    pub canonical: String,
    pub legacy: String,
}

impl SafeStem {
    pub fn new(id: &str) -> Self {
        Self {
            canonical: safe_id(id),
            legacy: legacy_safe_id(id),
        }
    }

    pub fn candidates(&self) -> [&str; 2] {
        [&self.canonical, &self.legacy]
    }

    pub fn matches(&self, stem: &str) -> bool {
        self.canonical == stem || self.legacy == stem
    }
}

/// 旧版「所有非法字符都换成 `_`」的命名，只用于回退读取历史缓存/已下载文件。
pub fn legacy_safe_id(id: &str) -> String {
    id.chars()
        .map(|c| {
            if c.is_ascii_alphanumeric() || c == '-' || c == '_' {
                c
            } else {
                '_'
            }
        })
        .collect()
}

#[cfg(test)]
mod tests {
    #[test]
    fn stable_and_distinct() {
        assert_eq!(super::hash_key("abc"), super::hash_key("abc"));
        assert_ne!(super::hash_key("abc"), super::hash_key("abd"));
        assert_eq!(super::hash_key("abc").len(), 16);
    }

    #[test]
    fn safe_id_stays_injective_and_bounded_for_url_guids() {
        use super::{legacy_safe_id, safe_id};
        assert_eq!(safe_id("guid-123_abc"), "guid-123_abc");
        let a = safe_id("https://cdn.example/ep?id=1");
        let b = safe_id("https://cdn.example/ep?id=2");
        assert_ne!(a, b, "旧版会把两个 URL GUID 都净化成同一个名字");
        assert!(a.len() <= 48);
        assert!(!a.contains(['/', ':', '?', '#']));
        assert!(a.contains('~'));
        assert_ne!(safe_id(""), safe_id("a"));
        // 普通 id 里不含 `~`，不会与哈希名撞类。
        assert!(!safe_id("a_b-c").contains('~'));
        assert!(!legacy_safe_id("https://x/1").is_empty());
        let names = super::SafeStem::new("https://cdn.example/ep?id=1");
        let legacy = legacy_safe_id("https://cdn.example/ep?id=1");
        assert!(names.matches(&a));
        assert_eq!(names.candidates(), [a.as_str(), legacy.as_str()]);
    }
}
