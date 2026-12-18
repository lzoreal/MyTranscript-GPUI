# ADR 0004 — 单通道写档（state.json 与 study-cache.json 共用一条队列）

- 状态：已采纳（2026-12-15）
- 关联：ADR 0003（`AppError` / 日志）、`docs/ARCHITECTURE.md` §5 §6 §10

## 背景

两份存档原先各走各的路，两个毛病都是真实踩过的：

1. **`state.json` 用「门闩 + 跳过本轮」**。`save()` 里拿 `AtomicBool SAVING`，上一个写线程
   没结束就 `return`。5s 一次的写档一旦撞上长写（冷盘 / 杀软扫描），这一轮静默消失，
   日志只有一行 `store: 上一轮写档未完成，跳过本轮`。
2. **`study-cache.json` 用「主线程同步写」**。为了不丢断点，`study_save()` 直接
   `fs::write` + `rename`（1–2ms）。能接受，但和 `state.json` 是两个写路径：两份文件各自
   `tmp → rename`，同时写时互相踩 tmp 名、各自留 `.bak`，出问题时无法判断是「哪一份的快照」。

## 决策

新增 `src/app/writer.rs`：**一个后台写线程 + 每类只留最新一份**。

- `push_state(Saved)` / `push_study(&StudyStore)` 只把快照放进对应 slot（后来的覆盖先前的）。
- 写线程取走两个 slot、串行落盘（`store::save` / `store::study_save`），写完 `notify_all`。
- `flush(timeout)`：等队列排空（slot 空且不在写）。关窗路径（`chrome_bar` 的 ✕、`reader_top` 的退出）
  先 `flush_store()` 再 `cx.quit()`，最多 1.5s。
- 线程起不来（极端受限环境）→ `ensure_worker()` 返回 false，入队处**就地同步写**，
  宁可卡一帧也不静默丢数据。
- 锁中毒 → 停下不写：内存态已不可信时，写出去只会覆盖掉一份好的旧档。

为什么「覆盖」不是「丢」：入队的那份永远来自最新内存态（`self.library.study_store` / 刚构造的
`Saved`），被覆盖的上一份本来就已经过时。断点因此不会再像旧门闩那样「永远停在第 1 块」。

## 后果

- 两份文件顺序写、永不同时 rename；`MYT_LOG=debug` 能看到
  `store: 入队（队列 1）` → `store: 写档完成 6ms` / `store: 缓存落盘 1ms`。
- 主线程只剩「构造快照」的成本（`Saved` 克隆 + `StudyStore` 克隆），没有 fs 调用。
- 进程被强杀（自动化验收里的 `Stop-Process`）最多丢一份待写快照；正常退出经 `flush` 不丢。
- 单测：`write_and_study_share_one_queue`（临时 `MYT_STATE_DIR`，断言两个文件都落到盘上）、
  `flush_on_idle_queue_is_instant`。

## 迁移检查表

1. 新增一份要落盘的数据 → 进 `Slots` 加一个字段 + `push_*` + `flush` 的判空条件，**不要**新开写线程。
2. 任何「写完才算成功」的交互 → 先 `push_*`，需要强一致的场合再 `flush`。
3. 新的退出路径 → 先 `flush_store()` 再 `quit()`。
## 2026-12-15 补记

`Writer` 不再有模块级单例（原 `OnceLock<Writer>` + free functions 已删）：由 `Runtime.writer: Arc<Writer>`
持有，调用点一律 `self.rt.writer.push_state/push_study/flush`；`worker: OnceLock<bool>` 留在实例字段里
只做「写线程是否已起」的初始化闩。
