# ADR 0002 — `AppState` 四域拆分（设计已定，分步落地）

- 状态：设计已定，迁移进行中
- 相关：`docs/ARCHITECTURE.md` §4

## 背景

`AppState` 有 186 个 `pub` 字段，`app.rs / player.rs / settings.rs / pages/*` 直接读写。
字段重命名是全局改动；页面函数无法脱离窗口线程做单测；`save()` 在一个 2k 行的函数里
手工拼接 80+ 字段，漏一个就丢数据。

## 决策

不改成 18 个 `Entity`（GPUI 的 `Context<Self>` 会碎成 18 份，事件转发成本高），
而是在 `AppState` 内按生命周期分四块：

```rust
pub struct AppState {
    pub prefs: Prefs,     // 落盘：设置半区
    pub data: Library,    // 落盘：收藏/订阅/队列/笔记/播放列表/流水
    pub ui: Ui,           // 不落盘：page/sheet/tab/query/focus/toast/几何
    pub rt: Runtime,      // 不落盘：audio/graph/rx/timers/art/chrome
    // 仅剩真正跨域的胶水：saved 缓存、last_save
}
```

### 字段归属（迁移时的唯一依据）

- `Prefs`：`kind pack auto_next advance_secs single_stream remember lang queue_order vol_cap
  skip_ads skip_level skip_chapter_ads skip_silence loudness off_modules nav_hidden sidebar_order
  auto_refresh_h reader_scale reader_lh reader_w reader_gap reader_pending reader_ls rd_segment
  ai_key ai_base ai_model proxy css_override html_override region_json theme_name theme_mobile
  skeleton tr_engine tr_target tr_endpoint tr_key tr_region tr_model asr_model translate_auto
  speed sleep_min bilingual word_mode font_size subtitles_on sidebar mode station cont_mode
  sleep_episode study_lang`
- `Library`：`catalog episodes queue current playing elapsed favorites bookmarks subscribed
  downloaded videos video_i show_slug local_files notes cue_favs playlists custom listen_log
  intensive radio_favs my_stations radio_rows radio_key radio_q radio_tag show_tab show_all
  show_desc indexed progress_seed continued history_clear note_title?`（草稿类归 `Ui`）
- `Ui`：`page sheet tab disc_* radio_tab search_tab query search_hits searching search_err
  note_* st_* pl_name feed_url float_open win_box narrow content_w page_w player_open toast
  toast_hide_at sel_menu sel_rect field_* focus keys scroll caret t_first no_chapters`
- `Runtime`：`audio graph graph_* loud_gain ai_probe tr_* rx/inflight asr_* vid* doc* feed_rx
  search_rx art_seen chrome_for sleep_until last_save log_seen saved`

> 边界有歧义的（`note_title`、`feed_url`）按「是否随窗口销毁」判断：随窗口销毁 → `Ui`。

### 迁移步骤（每步独立可回滚）

1. 建 `Prefs`（`Default` + `From<&Saved>`/`to_saved`），脚本把 `self.<field>` → `self.prefs.<field>`；
   `save()/restore()` 改走 `Saved <-> Prefs`，跑 `cargo test --workspace` + `gate --reuse`。
2. 同法搬 `Library`；页面只读，写入口收敛到方法。
3. 搬 `Ui`（风险最高：字段在闭包里被 `this` 改，脚本漏改会编译报错，按错误逐条修）。
4. 搬 `Runtime`；此后 `AppState` 本体只剩胶水字段。
5. 收紧可见性：`pub(crate)` + `#[deny(missing_docs)]`?（先不做，避免噪音）。

### 脚本约束

- 只替换 `self.<字段>` / `this.<字段>` / 结构体字面量里的字段名，必须用「精确字段表」生成正则，
  不做泛化 `self\.[a-z_]+` 替换（会误伤方法调用与局部变量）。
- 每步结束必须 `cargo fmt`，保持 diff 可读。

## 结果（预期）

- `Prefs`/`Library` 可在无 GPUI 环境构造，页面渲染逻辑可用「给定快照 → 断言文案」测试；
- 字段改名只在子结构内发生；
- `save()` 缩成两行映射，漏字段由 serde 默认值 + migrate 测试兜底。

## 风险

- 闭包里的 `this.field` 是主要漏网点；靠编译错误清单逐条修，不靠肉眼。
- `save/restore` 的字段映射必须 1:1，迁移后先跑一次真实启动 + 退出，比对 state.json 前后差异。

## 2026-12-15 补记：可见性收紧

第 5 步「收紧可见性」按更强的一档落地：`Prefs` / `Library` / `Ui` / `Runtime` 的字段全部私有，
各自 state 文件末尾生成访问器：Copy 字段 `fn x(&self) -> T`，其余 `fn x(&self) -> &T`，
写一律 `fn x_mut(&mut self) -> &mut T`（`Runtime.writer` 因类型 `pub(crate)` 只给 `pub(crate)` 读访问）。
约 1573 处读 / 839 处写改走访问器；`_mut()` 当左值时写 `*x.f_mut() = v`。
嵌套会话数据（`StudySheet` / `Practice` / `AskPanel` / `StudyAi` …）保留 `pub` 字段，
访问器只覆盖四个域结构的顶层字段。
