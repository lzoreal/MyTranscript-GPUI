//! JNI 导出契约：Kotlin `RustCore` 声明的每个 `external nativeX` 都必须有同名 JNI 导出，
//! 防止新增能力只在 Kotlin 侧声明、真机上静默回退到 Kotlin 实现。

use std::collections::BTreeSet;
use std::fs;
use std::path::PathBuf;

fn extract_after(src: &str, needle: &str) -> BTreeSet<String> {
    src.match_indices(needle)
        .filter_map(|(i, _)| {
            let rest = &src[i + needle.len()..];
            let name: String = rest
                .chars()
                .take_while(|c| c.is_ascii_alphanumeric() || *c == '_')
                .collect();
            if name.is_empty() { None } else { Some(name) }
        })
        .collect()
}

#[test]
fn every_kotlin_external_has_rust_jni_export() {
    let root = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../..");
    let kt =
        fs::read_to_string(root.join("android/app/src/main/java/com/myt/cover/rust/RustCore.kt"))
            .expect("RustCore.kt");
    let rs = fs::read_to_string(root.join("crates/mt-mobile-jni/src/lib.rs"))
        .expect("mt-mobile-jni lib.rs");

    let declared = extract_after(&kt, "external fun native");
    let exported = extract_after(&rs, "fn Java_com_myt_cover_rust_RustCore_native");
    assert!(
        declared.len() >= 60,
        "expected >=60 JNI externals, got {}",
        declared.len()
    );
    let missing: Vec<_> = declared.difference(&exported).cloned().collect();
    assert!(
        missing.is_empty(),
        "Kotlin externals missing Rust JNI exports: {missing:?}"
    );
}

#[test]
fn every_rust_export_is_declared_in_kotlin() {
    let root = PathBuf::from(env!("CARGO_MANIFEST_DIR")).join("../..");
    let kt =
        fs::read_to_string(root.join("android/app/src/main/java/com/myt/cover/rust/RustCore.kt"))
            .expect("RustCore.kt");
    let rs = fs::read_to_string(root.join("crates/mt-mobile-jni/src/lib.rs"))
        .expect("mt-mobile-jni lib.rs");
    let declared = extract_after(&kt, "external fun native");
    let exported = extract_after(&rs, "fn Java_com_myt_cover_rust_RustCore_native");
    let extra: Vec<_> = exported.difference(&declared).cloned().collect();
    assert!(
        extra.is_empty(),
        "Rust JNI exports not declared in Kotlin: {extra:?}"
    );
}
