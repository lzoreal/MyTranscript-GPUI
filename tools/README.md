# tools/

工程脚本，全部按「可重复执行、只写 `out/`」设计。

| 脚本 | 用途 |
|---|---|
| `snap.ps1` | 启动 app → 落到指定页面/主题/位置 → 截 1680×1050 原图 |
| `shot.ps1` | 坐标点击/拖动后截图（交互验收） |
| `resize.mjs` | 截图缩放到 1120×700（与真壳参考同尺寸） |
| `diff.mjs` | 分带平均差，定位「哪一横条不像」 |
| `gate.mjs` | 逐页 `snap → resize → diff`，输出 `out/gate/gate-report.json`；`--update-self` 重写 `shots/self/` 回归基线；条目可用 `base:` 让多条裁切共用同一张截图 |
| `measure.mjs` | 用 Edge + CDP 量真壳的盒模型（`page-head`、`card` 等） |
| `refshot.mjs` | 起静态服务，截真壳参考图（生成 `shots/`）。前置能力：`--pre-file <json>`（批量塞 `localStorage`，值当字符串）、`--pre <js>`（可多次，先塞后重载）、`--js <expr>`（**可多次**，路由落位后按序执行：点按钮、切页签、读状态）、`--scroll <y>`（截图前滚动）、`--transcript <本地 json>`（把真壳 `transcript.url` 的 GitHub raw 响应用 CDP `Fetch.fulfillRequest` 换成本地文件）、`--theme` / `--wait` / `--width` / `--height` / `--after` |
| `align.py` | 参考图与实现的边缘对齐分析 |
| `stale.mjs` | 截图新鲜度：最新源码 mtime vs `out/gate` 最新截图 mtime（容忍窗 24h），过期报错并给重截命令——`gate --reuse` 的绿灯前提 |
| `color-audit.mjs` | 颜色体检：生产代码禁止裸色值，固定色收口在 `src/theme/` |
| `arch-audit.mjs` | 分层体检：`src/pages` / `src/settings` / `src/player` 禁止直接 `std::fs`、起线程、发网络，统一走 app / services / store |
| `verify.ps1` | fmt + clippy + test + import/schema/color/arch + gate 一条命令 |

约定：产物只写 `out/`（已 gitignore）；不要在仓库根生成 `g-*.png` / `d-*.png`。
