//! 跨页服务：把「多页面共享、带缓存/线程」的东西收在这里，别散成全局 static。

pub mod audio_plugins;
pub mod feed;
pub mod fs;
pub mod media;
pub mod plugin_audio;
pub mod plugin_capabilities;
pub mod plugin_media;
pub mod plugins;
pub mod radio_catalog;
pub mod wallpaper;
pub mod year_end;
