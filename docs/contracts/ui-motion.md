# UI 动效契约（改 hover / 动画 / 浮层时按需读）

> 从 `docs/ARCHITECTURE.md §7.1` 拆出（2026-12-24）。原文规则之外，2026-12-24 起 `.hover(` 已由 `tools/arch-audit.mjs` 硬拦，新增 `Motion::hover_lerp` 用于透明度/位移类 hover。

## 动效表

| 场景 | 时长/曲线 | 实现 |
|---|---|---|
| 换页 | 180ms `ease_out_quint`，淡入 + 上移 8px | `render.rs`：`body.with_animation(("page-in", ui.page_gen))` |
| 阅读页 / 播放器展开 | 220ms，淡入 + 上移 10–12px | 同上，key 走 `page_gen` |
| 浮层（sheet） | 面板 200ms 上浮 14px、背板 160ms 淡入 | `player/sheet.rs`，key 走 `sheet_gen` |
| toast | 220ms 淡入 + 上浮 10px | `chrome_mini.rs`，key 走 `toast_gen` |
| 播放进度 | 20fps（`tick_delay` 50ms） | 进度条按 `elapsed` 重绘 |
| 导航 hover | 临界阻尼 180ms 洗底淡入淡出 | `motion.rs`：`Motion::set_hovered` 写 `Runtime.motion` 实例表 + `with_spring(eid, spring(target))`，`chrome_nav.rs` / `chrome_bar.rs` 用绝对定位 overlay 画底色 |
| 导航按下 | 即时一档（无过渡） | `.active()` 叠一层 `ink 4%`，只做点击确认 |
| 播放进度条 | 50ms 线性补间（两次 tick 之间插值） | `ui::meter_anim`：上一帧比例 → 本次比例，`Motion::ratio` 存状态并给每次变化一个新的 animation id |
| 控件 hover（描边/字色） | 约 180ms 指数逼近 | `motion.hover_fade(key, 边框from/to, 字色from/to)`（`self.rt.motion`）：进度存在 `Motion` 的 fade 表，`tick` 调 `self.rt.motion.advance(0.05)` 推进，`tick_delay` 在动画期间切 16ms；元素仍是 `Div` |
| 控件 hover（透明度/位移等数值） | 同一条 180ms fade 曲线 | `motion.hover_lerp(key, from, to)` 读当前进度插值（配合 `hover_probe` 或已有的 `hover_wash` 探针） |

## 规则

1. **动画世代字段**（`ui.page_gen / sheet_gen / toast_gen`）只在 `render()` 头部比较并自增，不要在 24 个 `ui.page = ...` 调用点各写一遍（必漏）。
2. 动画只用 `with_animation`，禁止在 `render()` 里 `spawn` 定时器或 `sleep`；动画结束态必须与无动画时**像素一致**（`opacity=1`、偏移归零），否则门禁会漂。
3. 新增浮层必须给唯一的 animation key（带 `sheet_gen`），否则同一浮层开着会反复播。
4. 动画默认 `< 250ms`，不做弹簧过冲（门禁按像素比对，过冲会扫到相邻元素）。
5. **hover 渐变不能用 `.hover()`**（它是样式瞬切；`tools/arch-audit.mjs` 会拦 `src` 里除 `motion.rs` 外的 GPUI 原生 `.hover(|…)`）：
   - 洗底：`motion.hover_wash(key, color, radius)`（`self.rt.motion`，自由函数里传 `&Motion`），父元素 `.relative()`，overlay 作为第一个 child；
   - 描边/字色：`motion.hover_fade(key, 边框from/to, 字色from/to)(div()...)`，工厂包最外层，它内部挂一层透明 `hover_probe` 接鼠标（`on_hover` 只能挂在 Stateful 上，探针保证主角仍是 `Div`）。
   - 透明度/位移等非颜色属性：`motion.hover_lerp(key, from, to)` + `hover_probe`（或复用同 key 的 `hover_wash` 探针）。
   - 闭包必须 `'static`：颜色先拷成局部 `Hsla`，不能把 `&Palette` 借进去。
6. **进度条别用裸 `flex_grow` 逐 tick 跳**：播控条一律用 `ui::meter_anim`（线性补间，结束态与 `meter` 像素一致）。`motion::ratio` 的 key 在同一屏只能对应一个进度条，复用了会互相抢「上一帧值」。
7. **列表内的 hover 键必须带索引或标签**：`hover_wash` 的 key 在 `Runtime.motion` 的表里是全局键空间，循环里共用同一个键会让整列同时点亮（`format!("cs-item-{i}")`、`format!("tool-{label}")`）。
8. **条件态按钮只渐变描边，字色别跟着动**：`text_color` 由 `if on {..} else {..}` 决定时，字色的 from/to 传同一个值即可，`hover_fade(key, line, ink, fg, fg)` 退化成常量插值（`settings/pane_model.rs` 的「已选用/设为实时」、「转写当前集」）。
9. **独立窗口自己推渐变**：`floatwin` 迷你窗不在主窗 `tick` 里，`Mini::new` 的循环里自己调 `motion::advance(dt)`，并把间隔从 120ms 收到 16ms —— 少了这步，窗口内的 hover 永远停在 0。
10. **`position:fixed` 语义的浮层挂窗口根，不挂页面内**：阅读页的长稿会把页面根撑到内容高，挂在里面的 `bottom:109px` 会落到视口外（查词面板第一版就是这么丢的）。做法：浮层由 `render()` 在最外层 `root.child(self.xxx_layer(...))` 挂载，页面函数里不出现它。
11. **子元素要吃掉一次点击，就在 `on_mouse_down` 里 `stop_propagation`**：GPUI 的 `ClickEvent` 没有 `stop_propagation`，父级的 `on_click` 靠自己的 mouse-down 记录判定；子元素停掉 down，父级就不会 emit click（点单词查词不 seek 整句，就是靠这条）。浮层本身要接住内部点击，也在自己的根上挂一张 `on_mouse_down` + `stop_propagation`。