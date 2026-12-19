//! 智能规则列表 / 自动续播 / 节目分组：应用层。
//!
//! 纯筛选/排序逻辑在 `mt_core::rules`；这里只负责从 Library 拼上下文、
//! 维护规则与分组、把命中单集排进队列或续播。

use crate::app::*;
use crate::data::Episode;
use crate::store::{RuleCtx, ShowGroup, SmartRule, apply_rule};
use std::collections::HashMap;

/// 今天（UTC+8）的 (年, 月, 日)。
pub fn today_ymd() -> (i32, u32, u32) {
    let secs = std::time::SystemTime::now()
        .duration_since(std::time::UNIX_EPOCH)
        .map(|d| d.as_secs())
        .unwrap_or(0) as i64
        + 8 * 3600;
    let days = secs.div_euclid(86_400);
    let z = days + 719_468;
    let era = if z >= 0 { z } else { z - 146_096 } / 146_097;
    let doe = z - era * 146_097;
    let yoe = (doe - doe / 1460 + doe / 36_524 - doe / 146_096) / 365;
    let y = yoe + era * 400;
    let doy = doe - (365 * yoe + yoe / 4 - yoe / 100);
    let mp = (5 * doy + 2) / 153;
    let d = doy - (153 * mp + 2) / 5 + 1;
    let m = if mp < 10 { mp + 3 } else { mp - 9 };
    let y = if m <= 2 { y + 1 } else { y };
    (y as i32, m as u32, d as u32)
}

impl AppState {
    /// 规则评估的上下文快照 + 可筛选的单集目录。
    fn rule_env(&self) -> (Vec<Episode>, HashMap<String, f32>) {
        let eps = self.library.episodes().clone();
        let progress: HashMap<String, f32> = self.library.continued().iter().cloned().collect();
        (eps, progress)
    }

    /// 一条规则当前命中的单集 id（按规则排序、截断上限）。
    pub fn rule_hit_ids(&self, rule: &SmartRule) -> Vec<String> {
        let (eps, progress) = self.rule_env();
        let ctx = RuleCtx {
            today: today_ymd(),
            progress: &progress,
            favorites: self.library.favorites(),
            downloaded: self.library.downloaded(),
            indexed: self.library.indexed(),
            subscribed_shows: self.library.subscribed(),
        };
        apply_rule(rule, &eps, &ctx)
    }

    /// 新建一条默认规则（「最近未听 · 最多 5 集」）。
    pub fn rule_add(&mut self, cx: &mut Context<Self>) {
        let id = self.library.rules().iter().map(|r| r.id).max().unwrap_or(0) + 1;
        let name = format!("规则 {id}");
        self.library.rules_mut().push(SmartRule::preset(id, &name));
        self.save();
        self.toast(format!("已新建「{name}」：未听 · 最新优先 · 最多 5 集"), cx);
        cx.notify();
    }

    /// 点规则名旁的 ✎：打开改名输入行，草稿预填当前规则名并聚焦输入框。
    pub fn rule_begin_rename(
        &mut self,
        i: usize,
        window: &mut gpui::Window,
        cx: &mut Context<Self>,
    ) {
        let Some(name) = self.library.rules().get(i).map(|r| r.name.clone()) else {
            return;
        };
        *self.ui.group_edit_mut() = None;
        *self.ui.rule_edit_mut() = Some(i);
        *self.ui.rule_draft_mut() = name.chars().take(24).collect();
        *self.ui.field_focus_mut() = Some(crate::form::Field::RuleName);
        let handle = self.ui.field_handle().clone();
        window.focus(&handle, cx);
        cx.notify();
    }

    /// 「保存」规则新名字（最长 24 字，空名不允许）。
    pub fn rule_rename_commit(&mut self, cx: &mut Context<Self>) {
        let Some(i) = *self.ui.rule_edit() else {
            return;
        };
        let name: String = self.ui.rule_draft().trim().chars().take(24).collect();
        if name.is_empty() {
            self.toast("规则名不能为空", cx);
            cx.notify();
            return;
        }
        let old = self
            .library
            .rules()
            .get(i)
            .map(|r| r.name.clone())
            .unwrap_or_default();
        if let Some(r) = self.library.rules_mut().get_mut(i) {
            r.name = name.clone();
        }
        self.save();
        *self.ui.rule_edit_mut() = None;
        self.ui.rule_draft_mut().clear();
        *self.ui.field_focus_mut() = None;
        if old == name {
            self.toast(format!("规则名仍为「{name}」"), cx);
        } else {
            self.toast(format!("已把「{old}」改名为「{name}」"), cx);
        }
        cx.notify();
    }

    pub fn rule_rename_cancel(&mut self, cx: &mut Context<Self>) {
        *self.ui.rule_edit_mut() = None;
        self.ui.rule_draft_mut().clear();
        *self.ui.field_focus_mut() = None;
        cx.notify();
    }

    pub fn rule_del(&mut self, i: usize, cx: &mut Context<Self>) {
        if i < self.library.rules().len() {
            let r = self.library.rules_mut().remove(i);
            self.save();
            self.toast(format!("已删除规则「{}」", r.name), cx);
            cx.notify();
        }
    }

    pub fn rule_toggle_auto(&mut self, i: usize, cx: &mut Context<Self>) {
        if let Some(r) = self.library.rules_mut().get_mut(i) {
            r.auto_next = !r.auto_next;
            let msg = format!(
                "「{}」{}",
                r.name,
                if r.auto_next {
                    "已设为队列播完自动续播"
                } else {
                    "已关闭自动续播"
                }
            );
            self.save();
            self.toast(msg, cx);
            cx.notify();
        }
    }

    pub fn rule_cycle_days(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(r) = self.library.rules_mut().get_mut(i) else {
            return;
        };
        r.cycle_days();
        let val = if r.days == 0 {
            "不限".to_string()
        } else {
            format!("近 {} 天", r.days)
        };
        let msg = format!("「{}」时间范围：{val}", r.name);
        self.save();
        self.toast(msg, cx);
        cx.notify();
    }
    pub fn rule_cycle_len(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(r) = self.library.rules_mut().get_mut(i) else {
            return;
        };
        r.cycle_len();
        let val = match (r.min_min, r.max_min) {
            (0, 0) => "不限".to_string(),
            (0, mx) => format!("≤{mx} 分钟"),
            (mn, 0) => format!("≥{mn} 分钟"),
            (mn, mx) => format!("{mn}–{mx} 分钟"),
        };
        let msg = format!("「{}」时长：{val}", r.name);
        self.save();
        self.toast(msg, cx);
        cx.notify();
    }
    pub fn rule_cycle_status(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(r) = self.library.rules_mut().get_mut(i) else {
            return;
        };
        r.status = r.status.next();
        let msg = format!("「{}」收听状态：{}", r.name, r.status.label());
        self.save();
        self.toast(msg, cx);
        cx.notify();
    }
    pub fn rule_cycle_sort(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(r) = self.library.rules_mut().get_mut(i) else {
            return;
        };
        r.sort = r.sort.next();
        let msg = format!("「{}」排序：{}", r.name, r.sort.label());
        self.save();
        self.toast(msg, cx);
        cx.notify();
    }

    /// 把规则命中的新单集追加进队列；队列原本为空则直接开播第一集，否则提示追加了几集。
    pub fn rule_apply(&mut self, i: usize, cx: &mut Context<Self>) {
        let Some(rule) = self.library.rules().get(i).cloned() else {
            return;
        };
        let hits = self.rule_hit_ids(&rule);
        let hit_count = hits.len();
        let mut added = 0usize;
        let mut first_new: Option<Episode> = None;
        let eps = self.library.episodes().clone();
        for id in hits {
            if self.library.queue().iter().any(|e| e.id == id) {
                continue;
            }
            if let Some(ep) = eps.iter().find(|e| e.id == id) {
                if first_new.is_none() {
                    first_new = Some(ep.clone());
                }
                self.library.queue_mut().push(ep.clone());
                added += 1;
            }
        }
        if added == 0 {
            let msg = if hit_count == 0 {
                format!("「{}」没有命中单集", rule.name)
            } else {
                format!("「{}」命中的单集都已在队列里", rule.name)
            };
            self.toast(msg, cx);
            return;
        }
        let mut started = false;
        if self.library.queue().len() == added {
            // 队列原本为空：命中第一集直接开播
            if let Some(ep) = first_new {
                self.start_episode(&ep);
                started = true;
            }
        } else if let Some(ep) = first_new {
            // 追加后从新加入的第一集起播，不打断「刚点应用」的预期
            self.start_episode_at(&ep, 0.);
            started = true;
        }
        self.save();
        let msg = if started {
            format!("「{}」已排入 {added} 集，并从第一集开始播放", rule.name)
        } else {
            format!("「{}」已排入 {added} 集", rule.name)
        };
        self.toast(msg, cx);
        cx.notify();
    }

    /// 顺序队列播完：找第一条开了「自动续播」且命中未在队列里的单集，追加并返回 true。
    pub fn rule_auto_next(&mut self) -> bool {
        let rules = self.library.rules().clone();
        for rule in rules.iter().filter(|r| r.auto_next) {
            let hits = self.rule_hit_ids(rule);
            let eps = self.library.episodes().clone();
            for id in hits {
                if self.library.queue().iter().any(|e| e.id == id) {
                    continue;
                }
                if let Some(ep) = eps.iter().find(|e| e.id == id).cloned() {
                    self.library.queue_mut().push(ep);
                    return true;
                }
            }
        }
        false
    }

    // —— 节目分组 ——

    /// 用给定 slug 集合新建一个分组并自动切到该分组筛选。
    pub fn group_add(&mut self, shows: Vec<String>, cx: &mut Context<Self>) {
        if shows.is_empty() {
            self.toast("当前列表没有节目，无法建分组", cx);
            return;
        }
        let id = self
            .library
            .show_groups()
            .iter()
            .map(|g| g.id)
            .max()
            .unwrap_or(0)
            + 1;
        let name = format!("分组 {id}");
        self.library.show_groups_mut().push(ShowGroup {
            id,
            name: name.clone(),
            shows,
        });
        *self.library.group_filter_mut() = Some(id);
        self.save();
        self.toast(format!("已新建「{name}」并筛选"), cx);
        cx.notify();
    }

    /// 点分组旁 ✎：打开分组改名输入行，草稿预填当前分组名并聚焦输入框。
    pub fn group_begin_rename(
        &mut self,
        id: u32,
        window: &mut gpui::Window,
        cx: &mut Context<Self>,
    ) {
        let Some(name) = self
            .library
            .show_groups()
            .iter()
            .find(|g| g.id == id)
            .map(|g| g.name.clone())
        else {
            return;
        };
        *self.ui.rule_edit_mut() = None;
        *self.ui.group_edit_mut() = Some(id);
        *self.ui.group_draft_mut() = name.chars().take(24).collect();
        *self.ui.field_focus_mut() = Some(crate::form::Field::GroupName);
        let handle = self.ui.field_handle().clone();
        window.focus(&handle, cx);
        cx.notify();
    }

    /// 「保存」分组新名字（最长 24 字，空名不允许）。
    pub fn group_rename_commit(&mut self, cx: &mut Context<Self>) {
        let Some(id) = *self.ui.group_edit() else {
            return;
        };
        let name: String = self.ui.group_draft().trim().chars().take(24).collect();
        if name.is_empty() {
            self.toast("分组名不能为空", cx);
            cx.notify();
            return;
        }
        let old = self
            .library
            .show_groups()
            .iter()
            .find(|g| g.id == id)
            .map(|g| g.name.clone())
            .unwrap_or_default();
        if let Some(g) = self
            .library
            .show_groups_mut()
            .iter_mut()
            .find(|g| g.id == id)
        {
            g.name = name.clone();
        }
        self.save();
        *self.ui.group_edit_mut() = None;
        self.ui.group_draft_mut().clear();
        *self.ui.field_focus_mut() = None;
        if old == name {
            self.toast(format!("分组名仍为「{name}」"), cx);
        } else {
            self.toast(format!("已把「{old}」改名为「{name}」"), cx);
        }
        cx.notify();
    }

    pub fn group_rename_cancel(&mut self, cx: &mut Context<Self>) {
        *self.ui.group_edit_mut() = None;
        self.ui.group_draft_mut().clear();
        *self.ui.field_focus_mut() = None;
        cx.notify();
    }

    pub fn group_del(&mut self, id: u32, cx: &mut Context<Self>) {
        if self.ui.group_edit() == &Some(id) {
            *self.ui.group_edit_mut() = None;
            self.ui.group_draft_mut().clear();
            if self.ui.field_focus() == Some(crate::form::Field::GroupName) {
                *self.ui.field_focus_mut() = None;
            }
        }
        self.library.show_groups_mut().retain(|g| g.id != id);
        if self.library.group_filter() == Some(id) {
            *self.library.group_filter_mut() = None;
        }
        self.save();
        cx.notify();
    }

    pub fn group_pick(&mut self, id: Option<u32>, cx: &mut Context<Self>) {
        let exists = id.is_none_or(|i| self.library.show_groups().iter().any(|g| g.id == i));
        *self.library.group_filter_mut() = if exists { id } else { None };
        cx.notify();
    }

    /// 当前生效的分组（若筛选的分组被删则回落 None）。
    pub fn active_group(&self) -> Option<ShowGroup> {
        let id = self.library.group_filter()?;
        self.library
            .show_groups()
            .iter()
            .find(|g| g.id == id)
            .cloned()
    }
}
