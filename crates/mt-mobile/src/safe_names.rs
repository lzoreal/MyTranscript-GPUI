//! 共享文件名规则：与桌面端 `mt-core::hash::{safe_id, legacy_safe_id}` 同一口径。

pub fn stem(id: &str) -> String {
    mt_core::hash::safe_id(id)
}

#[cfg(test)]
mod tests {
    #[test]
    fn stem_is_stable_and_injective() {
        assert_eq!(super::stem("guid-123_abc"), "guid-123_abc");
        let a = super::stem("https://cdn.example/ep?id=1");
        let b = super::stem("https://cdn.example/ep?id=2");
        assert_ne!(a, b);
        assert!(a.contains('~'));
    }
}
