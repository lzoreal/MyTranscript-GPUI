# ADR 0003 — 服务门面：FeedService / AppError / 日志

- 状态：已采纳（2026-12-14）
- 关联：ADR 0002（AppState 四域）、`docs/ARCHITECTURE.md` §5 §9 §10

## 背景

1. `feed.rs` 用 4 个 `OnceLock<Mutex<..>>` + 原子位做榜单/电台/搜索缓存。测试之间会串扰，
   也没法在单测里注入假数据；`discover/radio/search` 三页只能通过全局路径访问。
2. 失败路径只有 `String`：`store::save` 返回 `bool` 或静默 `eprintln`，网络失败的分类
   （网络/解析/无结果）在 UI 侧无法区分。
3. 没有统一日志：`println!/eprintln!` 散落，`[T]` 打点只在 `new()` 里，无法按 target 过滤。

## 决策

### 1. `FeedService`（`src/services/feed.rs`）

- 8 个 `Arc` 字段：`top / top_loading / top_genre / radio / radio_loading / search / search_term / search_busy`。
- `Runtime::new()` 里 `FeedService::new()`，随 `rt.feed` 生命周期归 `AppState` 所有；后台线程用
  `let me = self.clone()` 回写，`cx.notify` 仍由页面 `tick` 触发。
- 方法：`top_cached/top_loading/ensure_top/force_top`、`radio_cached/radio_loading/ensure_radio`、
  `search_cached/search_busy/search_term/run_search`。
- `feed.rs` 只保留纯函数：`fetch_top/fetch_radio/fetch_radio_url/radio_*_url/itunes_search/fetch_feed`。
  **规则**：任何新的全局可变缓存都不允许再进 `feed.rs`，需要缓存就进 `FeedService` 或新建服务。

### 2. `AppError`（`src/error.rs`）

- 枚举 `Io / Net / Parse / Audio / Ai / NotFound / Other`，`kind()` 返回稳定分类名（日志/埋点用，不改文案）。
- `AppResult<T> = Result<T, AppError>`；实现 `From<io::Error>`、`From<serde_json::Error>`、`Display`。
- 现状：`store::save -> AppResult<()>` 已迁移；`AppState::save()` 用 `log_error!` 记错并保留旧档。
  **规则**：新写的 IO/网络入口返回 `AppResult`，禁止再自造 `Result<T, String>`。

### 3. 日志门面（`src/log.rs`）

- 级别 `Error < Warn < Info < Debug`；`MYT_LOG=debug|info|warn|error|off` 决定输出级别，默认 `warn`。
- 宏在 crate 根导出：`crate::log_error!/log_warn!/log_info!/log_debug!(target, fmt, args...)`，
  输出 `[LEVEL] target: msg` 到 stderr。
- 现状：`app::run()` 首行 `init_from_env()`；`store` 坏档/写档、`feed` 三处结果条数已接。
  **规则**：新代码禁止裸 `println!/eprintln!`（一次性诊断可用 `MYT_*` 开关 + `log_debug!`）。
- 不引入 `tracing` crate：当前需求（分级 + target + 环境变量）用 ~60 行即可，
  避免为日志增加依赖面；若将来需要 span/JSON 输出，可在 `log.rs` 内部换实现而不动调用点。

## 后果

- 测试可构造 `FeedService` 实例，页面依赖 `self.rt.feed`（编译期就能看出跨域访问）。
- 错误分类进入日志后，`out/logs/` 里可按 `[ERROR] store:` 直接筛。
- 代价：`Runtime` 体积增大（多 8 个 `Arc`），克隆成本仍是引用计数级别。

## 迁移检查表（下次改这块照着做）

1. 新增缓存 → 加 `FeedService` 字段 + `ensure_*` 方法，页面只调方法。
2. 新增错误分支 → 先想 `AppError::kind()`，再写 UI 文案。
3. 新增日志 → 选 target（`store/feed/app/player/settings`），用宏，不拼字符串。
