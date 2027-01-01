//! 播客库：播控台版、剧集页、节目页。
//! 按页面族拆：console（播控台库页）、page（通用库页）、rows（剧集行 + 打开节目）、
//! show_a（节目详情）、misc（打开最新 / 索引）。

pub(in crate::pages) mod archetype;
mod console;
mod liquid;
mod maxi;
mod misc;
mod mono;
mod page;
mod rows;
mod show_a;
mod show_b;
mod show_c;
mod show_poster;
