//! 设置页：1:1 对齐官方 `#page-settings` —— 左侧 `.settings-menu`（200px 列，13 个 pane 按钮）
//! + 右侧 `.card.card-pad` 面板。行样式取 `.setting-row`（上下 14px、下 1px 线、左 strong 右控件）。

use crate::app::AppState;

use crate::settings::*;

impl AppState {
    /// RSS 面板的 ✕：内置节目退订、自定义 feed 连同已抓单集一起移除。
    pub fn remove_subscription(&mut self, key: &str, cx: &mut Context<Self>) {
        let name = self
            .library
            .catalog()
            .shows
            .iter()
            .find(|s| s.slug == key)
            .map(|s| s.name.clone())
            .or_else(|| {
                self.library
                    .custom()
                    .iter()
                    .find(|c| c.slug() == key)
                    .map(|c| c.name.clone())
            })
            .unwrap_or_else(|| key.to_string());
        let removed = self.library.subscribed_mut().remove(key);
        self.library.custom_mut().retain(|c| c.slug() != key);
        self.sync_custom_episodes();
        self.save();
        if removed {
            self.toast(format!("已移除订阅「{name}」。"), cx);
        }
        cx.notify();
    }

    /// 订阅健康检查（本机、无网络）：重复 feed、非法地址、超过 90 天没更新。
    /// 只检查当前已订阅的节目（含自定义 feed），截止日期按当前日期动态计算。
    pub fn check_subscriptions(&mut self, cx: &mut Context<Self>) {
        let cutoff = stale_cutoff();
        let mut entries: Vec<(String, String)> = Vec::new();
        let episodes = self.library.episodes();
        for s in self.library.catalog().shows.iter() {
            if !self.library.subscribed().contains(&s.slug) {
                continue;
            }
            let latest = episodes
                .iter()
                .filter(|e| e.slug == s.slug)
                .map(|e| e.date.as_str())
                .filter(|d| d.len() >= 10 && *d != "—")
                .max()
                .unwrap_or("")
                .to_string();
            entries.push((s.feed.clone(), latest));
        }
        for c in self.library.custom().iter() {
            let slug = c.slug();
            if !self.library.subscribed().contains(&slug) {
                continue;
            }
            let latest = c
                .items
                .iter()
                .map(|it| it.date.as_str())
                .filter(|d| d.len() >= 10 && *d != "—")
                .max()
                .unwrap_or("")
                .to_string();
            entries.push((c.feed.clone(), latest));
        }
        let mut seen = std::collections::HashSet::new();
        let mut dup = 0;
        let mut bad = 0;
        let mut stale = 0;
        for (feed, latest) in entries.iter() {
            if !seen.insert(feed.clone()) {
                dup += 1;
            }
            if !(feed.starts_with("http://") || feed.starts_with("https://")) {
                bad += 1;
            }
            if latest.len() >= 10 && latest.as_str() < cutoff.as_str() {
                stale += 1;
            }
        }
        let n = entries.len();
        self.toast(
            format!(
                "{n} 个节目：重复 feed {}，非法地址 {}，超过 90 天没更新 {}",
                dup, bad, stale
            ),
            cx,
        );
    }
}

/// 当前 UTC+8 日期往前 90 天的 `YYYY-MM-DD`（与 ISO 日期字符串按字典序比较）。
fn stale_cutoff() -> String {
    let secs = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs() as i64)
        .unwrap_or(0)
        + 8 * 3600;
    iso_date_from_days(secs.div_euclid(86_400) - 90)
}

fn iso_date_from_days(days: i64) -> String {
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let mut y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    if m <= 2 {
        y += 1;
    }
    format!("{y:04}-{m:02}-{d:02}")
}

#[cfg(test)]
mod tests {
    use super::iso_date_from_days;

    #[test]
    fn iso_date_matches_known_dates() {
        assert_eq!(iso_date_from_days(0), "1970-01-01");
        assert_eq!(iso_date_from_days(20_000), "2024-10-04");
        assert_eq!(iso_date_from_days(19_723), "2024-01-01");
    }
}
