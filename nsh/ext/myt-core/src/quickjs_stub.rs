//! 非原生平台（Web / iOS 等未编入 QuickJS 的目标）的显式降级：不编入 QuickJS 引擎。

pub fn available() -> bool {
    false
}

pub fn activate(_config_json: &str) -> Result<String, String> {
    Err("原生 QuickJS 运行时不可用：当前平台未编入 QuickJS 引擎".to_string())
}

pub fn deactivate(_plugin_id: &str) -> bool {
    false
}

pub fn invoke(_plugin_id: &str, method: &str, _params_json: &str) -> Result<String, String> {
    Err(format!("原生 QuickJS 运行时不可用，无法调用 {method}"))
}

pub fn update_grants(_plugin_id: &str, _grants_json: &str) -> bool {
    false
}

pub fn is_active(_plugin_id: &str) -> bool {
    false
}
