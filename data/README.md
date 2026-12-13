# data/

`extra-shows.json`：站内 `catalog.json` 没有、但真壳订阅里有的节目（例如 Crime Junkie），
由 `scripts/fetch-extra.mjs` 抓 RSS 生成，`src/data.rs` 在加载目录后并入。

数据是**只读输入**，不要在这里放运行时产物（存档在 `%LOCALAPPDATA%\myt-gpui\`）。
改完用 `cargo test -p mt-core` + 首页/播客库截图确认。
