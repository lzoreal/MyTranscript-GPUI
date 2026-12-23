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
| `arch-audit.mjs` | 分层体检：`src/pages` / `src/settings` / `src/player` 禁止直接 `std::fs`、起线程、发网络、`store::save`；hover 体检：`src` 全域（除 `motion.rs`）禁止 GPUI 原生 `.hover(\|…)`，统一走 `motion.hover_wash/hover_fade/hover_color/hover_lerp` |
| `state-audit.mjs` | 全局可变状态体检：`static …: Mutex`、`OnceLock/LazyLock<Mutex>`、`static mut`、新的 `mpsc::channel` 一律失败；跨窗口邮箱/TTL 缓存等确需保留的，在声明行（或前两行）写 `// state-ok: 理由` 登记 |
| `core-audit.mjs` | 内核纯度体检：`crates/mt-core` 源码禁 `std::fs`/`std::net`/`std::process`/`std::thread`/`ureq`/`reqwest`/`gpui`，`Cargo.toml` 的 `[dependencies]` 只允许 `serde` / `serde_json` |
| `literal-audit.mjs` | 版心字面量体检：生产代码禁止写死 `1120` / `1440` / `1068`，从 `layout.rs` 常量或 `Palette` 取（`layout.rs` 定义处、`place.rs` 与测试豁免；`feed/` 与 `pane_misc.rs` 的 1440 视为分钟数） |
| `hygiene-audit.mjs` | 仓库根卫生体检：根目录只允许白名单条目，图片/日志/脚本/压缩包/临时文件一律留在 `out/` |
| `rs-scan.mjs` | 上面几个 `*-audit.mjs` 共用的扫描工具（抹注释/字符串、识别 `#[cfg(test)]`、行号换算、`state-ok` 登记判断），不单独运行 |
| `verify.ps1` | 15 步一条命令：fmt → clippy → test → cargo-audit → import → schema → color → arch → state → core → literal → hygiene → stale → gate → android；`-SkipGate -SkipAndroid -SkipClippy` 可快跑 |

约定：产物只写 `out/`（已 gitignore）；不要在仓库根生成 `g-*.png` / `d-*.png`。
