//! AI 学英语浮层（真壳 `#studySheet`，`site/player.css` 的 `.study-sheet`）。
//!
//! 定位照抄：`position:fixed; right:clamp(12px,2vw,26px); top:58px;
//! bottom:calc(dock + 14px); width:min(430px,92vw)`；圆角 8、`1px var(--edge)` 描边、
//! `panel 97%` 底、`0 30px 70px -34px rgba(0,0,0,.9)` 阴影、`overflow:hidden`。
//!
//! 六个 tab 与真壳同序：当前句 / 整集 / 问答 / 复习 / 练习 / 生词本。
//!
//! 按视图分文件，各有各的真壳出处：
//! - `vocab.rs`  生词本（`study/ui.js:833`）
//! - `review.rs` 复习 SRS（`study/ui.js:893`）
//! - `card.rs`   当前句（`study/ui.js:770`）
//! - `practice.rs` 填空 / 听写（`study/ui.js:939` / `1000`，纯本地，不调模型）
//!
//! 整集 / 问答两屏要模型，等 LLM 通道接上再落到 `ai.rs`。

mod actions;
mod ask;
mod card;
mod current;
mod episode;
mod frame;
mod practice;
mod quote_card;
mod review;
mod vocab;
mod widgets;

/// 评分按钮的悬停过渡 trait 定义在 `widgets`，`review` 等屏按 `super::GradeHover` 用，
/// 所以在这里再导出一层（避免每个屏都写 `super::widgets::GradeHover`）。
pub(crate) use widgets::GradeHover;

use gpui::prelude::*;
use gpui::*;

use crate::app::AppState;
use crate::icons;
use crate::pages::MONO;
use crate::state::ui::StudyView;
use crate::theme::Palette;

/// 面板宽：真壳 `width:min(430px,92vw)`。
const W: f32 = 430.;
/// `.study-body` 字号（`--fs-caption`）。
const FS: f32 = 12.5;
/// `.study-body` 行高（`1.65`）。
const LH: f32 = 20.6;
