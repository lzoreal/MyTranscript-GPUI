//! 电台关键词 / 分类筛选：与 `nsh/src/store.ts` 的 matchesStation 口径一致。

use nsh_core::prelude::*;

/// 电台筛选需要的字段（TS 的 `RadioStation` 可直接传入，其余字段被忽略）。
#[derive(Debug, Clone, PartialEq, JsObject)]
pub struct RadioStationRow {
    pub id: String,
    pub name: String,
    pub tags: String,
    pub country: String,
    pub city: String,
    pub codec: String,
    pub categories: Vec<String>,
    /// TS 字段 `countryCode`。
    pub country_code: String,
}

/// 电台筛选。
#[module]
pub struct Radio;

fn matches_row(row: &RadioStationRow, query: &str, category: &str) -> bool {
    if category != "all" && !row.categories.iter().any(|c| c == category) {
        return false;
    }
    let q = query.trim().to_lowercase();
    if q.is_empty() {
        return true;
    }
    [
        &row.name,
        &row.tags,
        &row.country,
        &row.city,
        &row.country_code,
        &row.codec,
    ]
    .iter()
    .any(|value| value.to_lowercase().contains(&q))
}

#[module]
impl Radio {
    /// 单个电台是否匹配分类与关键词（名称/标签/国家/城市/国家码/编码）。
    pub fn matches(station: RadioStationRow, query: String, category: String) -> bool {
        matches_row(&station, &query, &category)
    }

    /// 按原顺序返回匹配电台的 id。
    pub fn filter(stations: Vec<RadioStationRow>, query: String, category: String) -> Vec<String> {
        stations
            .iter()
            .filter(|row| matches_row(row, &query, &category))
            .map(|row| row.id.clone())
            .collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn row(id: &str, name: &str, tags: &str, cats: &[&str]) -> RadioStationRow {
        RadioStationRow {
            id: id.into(),
            name: name.into(),
            tags: tags.into(),
            country: "中国".into(),
            city: "广州".into(),
            codec: "MP3".into(),
            categories: cats.iter().map(|s| s.to_string()).collect(),
            country_code: "CN".into(),
        }
    }

    #[test]
    fn filters_by_category_and_keyword() {
        let stations = vec![
            row("a", "爵士夜航", "jazz night", &["music"]),
            row("b", "环球新闻", "world news", &["news"]),
        ];
        assert!(Radio::matches(stations[0].clone(), "  爵士 ".into(), "music".into()));
        assert!(!Radio::matches(stations[0].clone(), "爵士".into(), "news".into()));
        assert_eq!(
            Radio::filter(stations.clone(), "cn".into(), "all".into()),
            vec!["a".to_string(), "b".to_string()]
        );
        assert_eq!(Radio::filter(stations, "night".into(), "all".into()), vec!["a".to_string()]);
    }
}
