# ADR 0001 — 引入 `crates/mt-core`，把 IO 留在应用层

- 状态：已落地（2026-12-14）
- 相关：`docs/ARCHITECTURE.md` §2、§3、§6

## 背景

仓库是单 crate，`src/data.rs` 同时承担「模型 + 解析 + 读盘 + 演示数据 + 格式化」，
`src/store.rs` 同时承担「schema + 迁移 + 原子写 + 坏档隔离」。后果：

- 改日期格式化要读一遍文件路径候选逻辑；
- 迁移测试必须碰临时目录；
- 无法保证领域代码不依赖 GPUI（未来随手 `use gpui` 就把可测性毁掉）。

## 决策

新增 `crates/mt-core`，只依赖 `std + serde + serde_json`：

- `models.rs`：数据形状；
- `catalog.rs`：`parse_catalog` / `demo` / 日期与时长的纯格式化；
- `store.rs`：`Saved`、`SCHEMA`、`migrate`、`parse`；
- `time.rs` / `hash.rs`：纯算法。

应用层保留薄 IO：

- `src/data.rs`：路径候选、`fs::read_to_string`、`merge_extra`，并 re-export `mt-core`；
- `src/store.rs`：`dir()/path()`、原子写、`.bad-<ts>` 隔离。

## 结果

- `cargo test -p mt-core` 14 项、0.00s，可在无窗口/无网络环境跑；
- 领域层不可能误用 gpui（Cargo 依赖图就是防火墙）；
- 老代码路径 `crate::data::Episode` 等不变（re-export），迁移成本接近零。

## 被否掉的方案

1. **一次性把 28k 行全拆成 workspace 五 crate**：迁移面过大，且 `pages/player/settings` 互相调用
   `AppState`，先拆 crate 会把临时耦合固化成跨 crate 依赖。
2. **只靠 CI grep 禁 `use gpui`**：靠人守规矩，不可靠；crate 依赖图才可执行。
3. **把 store 的 fs 也放进 core**：让领域层碰盘，迁移测试要处理目录与权限，违背「纯函数」目标。
