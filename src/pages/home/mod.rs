//! 首页五种形态：原型 / 苹果 / Spotify / 报纸 / 播控台，按主题包分派。
//! 按主题形态拆成子模块：dispatch 只做分派，其余每个形态一个文件。

pub(in crate::pages) mod archetype;
mod console;
mod dispatch;
mod liquid;
mod maxi;
mod mono;
mod news;
mod plate;
pub(crate) mod poster;
