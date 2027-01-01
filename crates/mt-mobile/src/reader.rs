//! 阅读排版尺寸（与 Android `ReaderStyle.metrics` 同口径，f32 运算保持一致）：
//! 当前句比普通句略大，中文比英文小一档；字号 / 行距先钳到允许区间。

use serde::{Deserialize, Serialize};

pub const MIN_FONT_SP: f32 = 16.0;
pub const MAX_FONT_SP: f32 = 28.0;
pub const MIN_LEAD: f32 = 1.3;
pub const MAX_LEAD: f32 = 1.65;

pub fn clamp_font(sp: f32) -> f32 {
    sp.clamp(MIN_FONT_SP, MAX_FONT_SP)
}

pub fn clamp_lead(lead: f32) -> f32 {
    lead.clamp(MIN_LEAD, MAX_LEAD)
}

/// 各类句子的字号与行高（单位 sp）；线上键名是 Kotlin 侧字段名（camelCase）。
#[derive(Clone, Copy, Debug, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Metrics {
    pub current_en_sp: f32,
    pub normal_en_sp: f32,
    pub current_zh_sp: f32,
    pub normal_zh_sp: f32,
    pub current_en_line_height_sp: f32,
    pub normal_en_line_height_sp: f32,
    pub current_zh_line_height_sp: f32,
    pub normal_zh_line_height_sp: f32,
}

pub fn metrics(font_sp: f32, lead: f32) -> Metrics {
    let base = clamp_font(font_sp);
    let line_lead = clamp_lead(lead);
    let normal_zh = (base * 0.7).max(12.0);
    let current_en = base + 4.0;
    let current_zh = normal_zh + 2.0;
    Metrics {
        current_en_sp: current_en,
        normal_en_sp: base,
        current_zh_sp: current_zh,
        normal_zh_sp: normal_zh,
        current_en_line_height_sp: current_en * line_lead,
        normal_en_line_height_sp: base * line_lead,
        current_zh_line_height_sp: current_zh * line_lead,
        normal_zh_line_height_sp: normal_zh * line_lead,
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn close(a: f32, b: f32) -> bool {
        (a - b).abs() < 0.01
    }

    #[test]
    fn default_metrics_keep_current_line_larger_and_chinese_smaller() {
        let m = metrics(20.0, 1.45);
        assert!(close(m.normal_en_sp, 20.0));
        assert!(close(m.current_en_sp, 24.0));
        assert!(close(m.normal_zh_sp, 14.0));
        assert!(close(m.current_zh_sp, 16.0));
        assert!(close(m.normal_en_line_height_sp, 29.0));
        assert!(close(m.current_en_line_height_sp, 34.8));
        assert!(close(m.normal_zh_line_height_sp, 20.3));
        assert!(close(m.current_zh_line_height_sp, 23.2));
    }

    #[test]
    fn metrics_clamp_out_of_range_inputs() {
        let large = metrics(100.0, 99.0);
        let max = metrics(MAX_FONT_SP, MAX_LEAD);
        assert!(close(max.normal_en_sp, large.normal_en_sp));
        assert!(close(
            max.current_en_line_height_sp,
            large.current_en_line_height_sp
        ));

        let tiny = metrics(1.0, 0.1);
        let min = metrics(MIN_FONT_SP, MIN_LEAD);
        assert!(close(min.normal_en_sp, tiny.normal_en_sp));
        assert!(close(
            min.normal_en_line_height_sp,
            tiny.normal_en_line_height_sp
        ));
        // 小字号下中文也不低于 12sp 可读下限
        assert!(close(tiny.normal_zh_sp, 12.0));
    }

    #[test]
    fn metrics_wire_is_camel_case() {
        let json = serde_json::to_value(metrics(20.0, 1.45)).unwrap();
        assert_eq!(json["normalEnSp"], 20.0);
        assert!((json["currentEnLineHeightSp"].as_f64().unwrap() - 34.8).abs() < 0.01);
    }
}
