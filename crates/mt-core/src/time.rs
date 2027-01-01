//! 时间与时长格式化：与 UI 主题无关，纯函数，可直接单测。

/// 官方 `fmtHours()`：0 → —，<1 小时 → N 分钟（至少 1），否则 X.X 小时
pub fn fmt_hours(sec: u32) -> String {
    if sec == 0 {
        "—".to_string()
    } else if sec < 3600 {
        format!("{} 分钟", (sec / 60).max(1))
    } else {
        format!("{:.1} 小时", sec as f32 / 3600.)
    }
}

/// 毫秒 → (年, 月, 日)，Howard Hinnant 的 civil_from_days。
///
/// 只做 UTC 拆日；需要本地时区时由调用方先加偏移（见 `pages::cn_today`）。
pub fn ymd(ms: u64) -> (i32, u32, u32) {
    let z = (ms / 86_400_000) as i64 + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = (z - era * 146_097) as u64;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe as i64 + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    ((y + if m <= 2 { 1 } else { 0 }) as i32, m as u32, d as u32)
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn hours_matches_shell() {
        assert_eq!(fmt_hours(0), "—");
        assert_eq!(fmt_hours(59), "1 分钟");
        assert_eq!(fmt_hours(3600 - 1), "59 分钟");
        assert_eq!(fmt_hours(3600), "1.0 小时");
        assert_eq!(fmt_hours(5400), "1.5 小时");
    }

    #[test]
    fn ymd_known_dates() {
        assert_eq!(ymd(0), (1970, 1, 1));
        // 2026-12-14T00:00:00Z
        assert_eq!(ymd(1_797_206_400_000), (2026, 12, 14));
    }

    #[test]
    fn ymd_leap_day() {
        // 2024-02-29T00:00:00Z
        assert_eq!(ymd(1_709_164_800_000), (2024, 2, 29));
    }
}
