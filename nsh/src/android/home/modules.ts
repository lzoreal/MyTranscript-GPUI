// Android home module registry and pure layout rules (visibility, order, style variants,
// persistence encoding). Mirrors the legacy HomeModule / HomeLayoutRules contract, limited
// to modules the current Android home can render from real shared store data.

import { Storage, signal } from "nsh";

export type HomeModuleKey =
  | "Hero"
  | "Resume"
  | "Queue"
  | "Inbox"
  | "Shows"
  | "Latest"
  | "Replay"
  | "Shortcuts"
  | "Discover"
  | "Calendar"
  | "Stats"
  | "Vocab"
  | "Music"
  | "Radio"
  | "Heatmap"
  | "Milestone"
  | "Categories"
  | "Achievements"
  | "YearMonths"
  | "RandomPick";

export type HomeModuleCategory = "content" | "data" | "review" | "tools";

export interface HomeVariant {
  key: string;
  label: string;
  description?: string;
}

export interface HomeModuleDef {
  key: HomeModuleKey;
  label: string;
  defaultOn: boolean;
  category: HomeModuleCategory;
  description: string;
  variants: HomeVariant[];
}

export const HOME_CATEGORIES: Array<{ key: HomeModuleCategory; label: string }> = [
  { key: "content", label: "内容" },
  { key: "data", label: "数据" },
  { key: "review", label: "回顾" },
  { key: "tools", label: "工具" },
];

/** Single placeholder variant for modules without style choices. */
export const SINGLE_VARIANT: HomeVariant = { key: "default", label: "标准" };

export const HOME_MODULES: HomeModuleDef[] = [
  {
    key: "Hero",
    label: "顶部主卡",
    defaultOn: true,
    category: "content",
    description: "正在播放或续播的主卡",
    variants: [],
  },
  {
    key: "Resume",
    label: "继续收听",
    defaultOn: true,
    category: "content",
    description: "听到一半的在库单集",
    variants: [
      { key: "cards", label: "横滑卡片", description: "封面卡横滑，带进度与剩余时长" },
      { key: "stack", label: "叠页主卡", description: "大封面叠页，突出最该续播的一集" },
      { key: "compact", label: "紧凑列表", description: "单行进度，一次看更多" },
    ],
  },
  {
    key: "Queue",
    label: "接下来播放",
    defaultOn: true,
    category: "content",
    description: "队列里排在当前集后面的单集",
    variants: [
      { key: "list", label: "队列列表", description: "紧凑三行队列" },
      { key: "cards", label: "横滑卡片", description: "封面卡横滑预览" },
    ],
  },
  {
    key: "Inbox",
    label: "待听摘要",
    defaultOn: true,
    category: "content",
    description: "订阅节目里待听的新集",
    variants: [],
  },
  {
    key: "Shows",
    label: "你的节目",
    defaultOn: true,
    category: "content",
    description: "已订阅节目的封面横滑",
    variants: [],
  },
  {
    key: "Latest",
    label: "最近更新",
    defaultOn: true,
    category: "content",
    description: "每个节目最新一集",
    variants: [],
  },
  {
    key: "Replay",
    label: "再听一遍",
    defaultOn: true,
    category: "content",
    description: "已听完的单集，回温或重听",
    variants: [],
  },
  {
    key: "Shortcuts",
    label: "快捷入口",
    defaultOn: true,
    category: "tools",
    description: "全部节目、更新日历、收藏与电台",
    variants: [],
  },
  {
    key: "Discover",
    label: "发现新节目",
    defaultOn: true,
    category: "content",
    description: "进入发现页",
    variants: [],
  },
  {
    key: "Calendar",
    label: "更新日历",
    defaultOn: false,
    category: "tools",
    description: "最近即将更新的节目预告",
    variants: [
      { key: "list", label: "更新列表", description: "最近三期预测" },
      { key: "week", label: "近 7 天周历", description: "按日期排布的更新预告" },
    ],
  },
  {
    key: "Stats",
    label: "收听小结",
    defaultOn: true,
    category: "data",
    description: "今日、本月与连续收听，最常听节目",
    variants: [
      { key: "metrics", label: "三列指标", description: "今日 / 本月 / 连续" },
      { key: "ring", label: "单项半环", description: "本周时长与活跃天数" },
      { key: "bars", label: "七日柱状", description: "最近 7 天收听节奏" },
    ],
  },
  {
    key: "Vocab",
    label: "复习生词",
    defaultOn: false,
    category: "review",
    description: "从文字稿收藏的学习中生词",
    variants: [],
  },
  {
    key: "Music",
    label: "音乐",
    defaultOn: true,
    category: "content",
    description: "打开音乐页，未启用音乐插件时隐藏",
    variants: [],
  },
  {
    key: "Radio",
    label: "电台",
    defaultOn: true,
    category: "content",
    description: "最近收听或精选电台",
    variants: [],
  },
  {
    key: "Heatmap",
    label: "收听日历",
    defaultOn: false,
    category: "data",
    description: "最近 18 周每天是否收听",
    variants: [],
  },
  {
    key: "Milestone",
    label: "收听里程碑",
    defaultOn: false,
    category: "data",
    description: "累计收听、听完与连续天数",
    variants: [],
  },
  {
    key: "Categories",
    label: "常听节目",
    defaultOn: false,
    category: "data",
    description: "听得最多的节目分布",
    variants: [],
  },
  {
    key: "Achievements",
    label: "收听成就",
    defaultOn: false,
    category: "review",
    description: "连续与累计收听徽章",
    variants: [],
  },
  {
    key: "YearMonths",
    label: "月度节奏",
    defaultOn: false,
    category: "review",
    description: "今年每个月的收听起伏",
    variants: [],
  },
  {
    key: "RandomPick",
    label: "随机推荐",
    defaultOn: false,
    category: "review",
    description: "随机挑一期，可随时换一期",
    variants: [],
  },
];

/** Declaration order is the default display order (before hiding defaults). */
export const DEFAULT_ORDER: HomeModuleKey[] = HOME_MODULES.map((m) => m.key);

/** Modules that start hidden on a fresh install. */
export const DEFAULT_HIDDEN: Set<HomeModuleKey> = new Set(
  HOME_MODULES.filter((m) => !m.defaultOn).map((m) => m.key),
);

/** The fixed main card stays first and cannot be removed or moved. */
export const FIXED_MODULES: HomeModuleKey[] = ["Hero"];

/** Default-hidden modules that existed in layout v1 (the original 14-module registry). */
export const HIDDEN_DEFAULTS_V1: readonly HomeModuleKey[] = ["Calendar", "Vocab"];

/** Default-hidden modules introduced after layout v1; merged hidden when upgrading v1 configs. */
export const HIDDEN_ADDED_V2: readonly HomeModuleKey[] = [
  "Heatmap",
  "Milestone",
  "Categories",
  "Achievements",
  "YearMonths",
  "RandomPick",
];

/** Bump when new default-hidden modules are appended so upgraded layouts stay hidden. */
export const HIDDEN_DEFAULTS_VERSION = 2;

/** Persisted layout schema version (the storage key itself stays stable across versions). */
export const HOME_LAYOUT_VERSION = 2;

export const HOME_LAYOUT_KEY = "mt.nsh.android.home.modules.v1";

const DEFS = new Map<HomeModuleKey, HomeModuleDef>(HOME_MODULES.map((m) => [m.key, m]));

export function isHomeModuleKey(raw: unknown): raw is HomeModuleKey {
  return typeof raw === "string" && DEFS.has(raw as HomeModuleKey);
}

export function moduleDef(key: HomeModuleKey): HomeModuleDef {
  return DEFS.get(key) ?? HOME_MODULES[0];
}

export function isFixedModule(key: HomeModuleKey): boolean {
  return FIXED_MODULES.includes(key);
}

export function allVariants(key: HomeModuleKey): HomeVariant[] {
  const def = moduleDef(key);
  return def.variants.length > 0 ? def.variants : [SINGLE_VARIANT];
}

export function defaultStyleOf(key: HomeModuleKey): string {
  return allVariants(key)[0].key;
}

export function variantOf(key: HomeModuleKey, styleKey: string | null | undefined): HomeVariant {
  const variants = allVariants(key);
  return variants.find((v) => v.key === styleKey) ?? variants[0];
}

// ---------- Order ----------

/** Normalize into a complete, duplicate-free order: keep the user's relative order,
 * pin fixed modules first and append missing modules in default order. */
export function normalizeOrder(order: readonly string[] | null | undefined): HomeModuleKey[] {
  const raw = Array.isArray(order) ? order : [];
  const known: HomeModuleKey[] = [];
  for (const item of raw) {
    if (isHomeModuleKey(item) && !known.includes(item)) known.push(item);
  }
  const movable = known.filter((k) => !isFixedModule(k));
  const completeMovable = [...movable, ...DEFAULT_ORDER.filter((k) => !isFixedModule(k) && !movable.includes(k))];
  return [...FIXED_MODULES, ...completeMovable];
}

/** Parse a comma-separated module key list; unknown and duplicate keys are dropped. */
export function parseOrder(raw: string | null | undefined): HomeModuleKey[] {
  if (!raw || !raw.trim()) return [...DEFAULT_ORDER];
  return normalizeOrder(raw.split(",").map((part) => part.trim()));
}

export function encodeOrder(order: readonly HomeModuleKey[] | readonly string[]): string {
  return normalizeOrder(order).join(",");
}

// ---------- Visibility ----------

export function parseHidden(raw: readonly string[] | string | null | undefined): Set<HomeModuleKey> {
  const out = new Set<HomeModuleKey>();
  const list = typeof raw === "string" ? raw.split(",") : Array.isArray(raw) ? raw : [];
  for (const item of list) {
    const key = typeof item === "string" ? item.trim() : item;
    if (isHomeModuleKey(key)) out.add(key);
  }
  return out;
}

/** Serialize only known, hideable modules (fixed modules are never hidden). */
export function encodeHidden(hidden: ReadonlySet<HomeModuleKey>): HomeModuleKey[] {
  return HOME_MODULES.filter((m) => hidden.has(m.key) && !isFixedModule(m.key)).map((m) => m.key);
}

export function migrationVersion(raw: number | null | undefined): number {
  return typeof raw === "number" && Number.isFinite(raw) ? raw : 0;
}

/**
 * Old stored data lacks modules introduced later: merge the default-hidden modules each
 * layout version introduced without overriding choices the user already made.
 * - v0 had no hidden list → v1 baseline (Calendar, Vocab) plus the v2 additions.
 * - v1 already stored explicit Calendar / Vocab visibility → only the six v2 additions
 *   are merged hidden, so an upgraded user keeps whatever they enabled before.
 */
export function migrateHidden(stored: ReadonlySet<HomeModuleKey>, storedVersion: number): Set<HomeModuleKey> {
  const out = new Set(stored);
  if (storedVersion < 1) {
    for (const key of HIDDEN_DEFAULTS_V1) out.add(key);
  }
  if (storedVersion < 2) {
    for (const key of HIDDEN_ADDED_V2) out.add(key);
  }
  return out;
}

export function toggleHidden(hidden: ReadonlySet<HomeModuleKey>, key: HomeModuleKey): Set<HomeModuleKey> {
  const next = new Set(hidden);
  if (isFixedModule(key)) return next;
  if (next.has(key)) next.delete(key);
  else next.add(key);
  return next;
}

export function excludedSet(
  hidden: ReadonlySet<HomeModuleKey>,
  blocked?: ReadonlySet<HomeModuleKey>,
): Set<HomeModuleKey> {
  const out = new Set<HomeModuleKey>();
  for (const key of hidden) if (!isFixedModule(key)) out.add(key);
  if (blocked) for (const key of blocked) if (!isFixedModule(key)) out.add(key);
  return out;
}

/** Modules actually rendered: user order minus hidden/blocked modules. */
export function visibleLayout(
  order: readonly HomeModuleKey[] | readonly string[],
  hidden: ReadonlySet<HomeModuleKey>,
): HomeModuleKey[] {
  return normalizeOrder(order).filter((k) => isFixedModule(k) || !hidden.has(k));
}

export function enabledCount(layout: HomeLayoutState, blocked?: ReadonlySet<HomeModuleKey>): number {
  const excluded = excludedSet(parseHidden(layout.hidden), blocked);
  return HOME_MODULES.filter((m) => !excluded.has(m.key)).length;
}

// ---------- Moving ----------

function fixedCount(): number {
  return FIXED_MODULES.length;
}

/** Move a module to a final index; fixed modules and the fixed prefix are never crossed. */
export function moveModuleToIndex(
  order: readonly HomeModuleKey[] | readonly string[],
  key: HomeModuleKey,
  targetIndex: number,
): HomeModuleKey[] {
  const list = normalizeOrder(order);
  if (isFixedModule(key)) return list;
  const from = list.indexOf(key);
  if (from < fixedCount()) return list;
  const lo = fixedCount();
  const hi = list.length - 1;
  const target = Math.max(lo, Math.min(hi, targetIndex));
  if (target === from) return list;
  list.splice(from, 1);
  list.splice(target, 0, key);
  return list;
}

/** Up (delta < 0) / down (delta > 0) by full-order steps; boundaries clamp. */
export function moveModule(
  order: readonly HomeModuleKey[] | readonly string[],
  key: HomeModuleKey,
  delta: number,
): HomeModuleKey[] {
  const list = normalizeOrder(order);
  if (isFixedModule(key)) return list;
  const index = list.indexOf(key);
  if (index < 0) return list;
  return moveModuleToIndex(list, key, index + delta);
}

/**
 * Move by visible steps in the layout editor, skipping hidden/blocked modules.
 * Visual delta matches what the user sees; fixed Hero stays pinned.
 */
export function moveVisible(
  order: readonly HomeModuleKey[] | readonly string[],
  excluded: ReadonlySet<HomeModuleKey>,
  key: HomeModuleKey,
  visibleDelta: number,
): HomeModuleKey[] {
  const list = normalizeOrder(order);
  if (isFixedModule(key)) return list;
  const visible = list.filter((k) => isFixedModule(k) || !excluded.has(k));
  const fromVisible = visible.indexOf(key);
  if (fromVisible < 0) return list;
  const toVisible = Math.max(0, Math.min(visible.length - 1, fromVisible + visibleDelta));
  if (toVisible === fromVisible) return list;
  const targetModule = visible[toVisible];
  if (isFixedModule(targetModule)) return list;
  const targetIndex = list.indexOf(targetModule);
  if (targetIndex < 0) return list;
  return moveModuleToIndex(list, key, targetIndex);
}

/** Drag-and-drop: move [dragged] before/after [target] in the full order. */
export function dropModule(
  order: readonly HomeModuleKey[] | readonly string[],
  dragged: HomeModuleKey,
  target: HomeModuleKey,
  after: boolean,
): HomeModuleKey[] {
  const list = normalizeOrder(order);
  if (isFixedModule(dragged) || dragged === target) return list;
  const targetIndex = list.indexOf(target);
  if (targetIndex < 0) return list;
  const rawTarget = targetIndex + (after ? 1 : 0);
  return moveModuleToIndex(list, dragged, rawTarget);
}

// ---------- Style variants ----------

export function parseStyles(raw: string | null | undefined): Record<string, string> {
  const out: Record<string, string> = {};
  if (!raw || !raw.trim()) return out;
  for (const part of raw.split(",")) {
    const eq = part.indexOf("=");
    if (eq < 0) continue;
    const key = part.slice(0, eq).trim();
    const style = part.slice(eq + 1).trim();
    if (!isHomeModuleKey(key)) continue;
    const valid = allVariants(key).some((v) => v.key === style);
    if (valid && style !== defaultStyleOf(key)) out[key] = style;
  }
  return out;
}

export function normalizeStyles(styles: Record<string, string> | null | undefined): Record<string, string> {
  const out: Record<string, string> = {};
  if (!styles) return out;
  for (const [key, style] of Object.entries(styles)) {
    if (!isHomeModuleKey(key)) continue;
    const valid = allVariants(key).find((v) => v.key === style)?.key;
    if (valid && valid !== defaultStyleOf(key)) out[key] = valid;
  }
  return out;
}

/** Only non-default styles, ordered by declaration order for stable reads across versions. */
export function encodeStyles(styles: Record<string, string> | null | undefined): string {
  const clean = normalizeStyles(styles);
  return DEFAULT_ORDER.filter((k) => clean[k]).map((k) => `${k}=${clean[k]}`).join(",");
}

export function styleOf(styles: Record<string, string> | null | undefined, key: HomeModuleKey): string {
  return normalizeStyles(styles)[key] ?? defaultStyleOf(key);
}

export function setStyle(
  styles: Record<string, string> | null | undefined,
  key: HomeModuleKey,
  styleKey: string,
): Record<string, string> {
  const valid = allVariants(key).find((v) => v.key === styleKey)?.key ?? defaultStyleOf(key);
  const next = normalizeStyles(styles);
  if (valid === defaultStyleOf(key)) delete next[key];
  else next[key] = valid;
  return next;
}

// ---------- Layout state & persistence ----------

export interface HomeLayoutState {
  order: HomeModuleKey[];
  hidden: HomeModuleKey[];
  styles: Record<string, string>;
}

export function defaultHomeLayout(): HomeLayoutState {
  return {
    order: [...DEFAULT_ORDER],
    hidden: encodeHidden(DEFAULT_HIDDEN),
    styles: {},
  };
}

export function isDefaultLayout(layout: HomeLayoutState): boolean {
  return (
    encodeOrder(layout.order) === encodeOrder(DEFAULT_ORDER) &&
    encodeHidden(parseHidden(layout.hidden)).join(",") === encodeHidden(DEFAULT_HIDDEN).join(",") &&
    encodeStyles(layout.styles) === ""
  );
}

export function resetLayout(): HomeLayoutState {
  return defaultHomeLayout();
}

export function encodeLayout(layout: HomeLayoutState): string {
  return JSON.stringify({
    v: HOME_LAYOUT_VERSION,
    order: encodeOrder(layout.order),
    hidden: encodeHidden(parseHidden(layout.hidden)),
    styles: encodeStyles(layout.styles),
  });
}

export function decodeLayout(raw: string | null | undefined): HomeLayoutState {
  if (!raw) return defaultHomeLayout();
  try {
    const parsed = JSON.parse(raw);
    if (!parsed || typeof parsed !== "object") return defaultHomeLayout();
    const version = migrationVersion(parsed.v);
    const order = parseOrder(typeof parsed.order === "string" ? parsed.order : null);
    const storedHidden = parseHidden(Array.isArray(parsed.hidden) ? parsed.hidden : typeof parsed.hidden === "string" ? parsed.hidden : []);
    const hidden = migrateHidden(storedHidden, version);
    const styles = parseStyles(typeof parsed.styles === "string" ? parsed.styles : null);
    return { order, hidden: encodeHidden(hidden), styles };
  } catch {
    return defaultHomeLayout();
  }
}

// ---------- Runtime store (signal + Storage) ----------

export const homeLayoutState = signal<HomeLayoutState>(defaultHomeLayout());
let layoutLoaded = false;
let layoutLoading = false;
let layoutDirty = false;

export function ensureHomeLayout(): void {
  if (layoutLoaded || layoutLoading) return;
  layoutLoading = true;
  void Storage.getItem(HOME_LAYOUT_KEY)
    .then((raw) => {
      if (!raw || layoutDirty) return;
      homeLayoutState.set(decodeLayout(raw));
    })
    .catch(() => {
      /* storage unavailable: keep in-memory defaults */
    })
    .finally(() => {
      layoutLoaded = true;
      layoutLoading = false;
    });
}

function persistLayout(next: HomeLayoutState): void {
  try {
    void Storage.setItem(HOME_LAYOUT_KEY, encodeLayout(next)).catch(() => {});
  } catch {
    /* ignore */
  }
}

function commitLayout(next: HomeLayoutState): void {
  layoutDirty = true;
  homeLayoutState.set(next);
  persistLayout(next);
}

export function toggleHomeModule(key: HomeModuleKey): void {
  if (isFixedModule(key)) return;
  const cur = homeLayoutState();
  const hidden = toggleHidden(parseHidden(cur.hidden), key);
  commitLayout({ ...cur, hidden: encodeHidden(hidden) });
}

export function setHomeModuleStyle(key: HomeModuleKey, styleKey: string): void {
  const cur = homeLayoutState();
  const styles = setStyle(cur.styles, key, styleKey);
  if (encodeStyles(styles) === encodeStyles(cur.styles)) return;
  commitLayout({ ...cur, styles });
}

export function moveHomeModuleVisible(
  key: HomeModuleKey,
  visibleDelta: number,
  blocked?: ReadonlySet<HomeModuleKey>,
): void {
  if (isFixedModule(key)) return;
  const cur = homeLayoutState();
  const excluded = excludedSet(parseHidden(cur.hidden), blocked);
  const order = moveVisible(cur.order, excluded, key, visibleDelta);
  if (encodeOrder(order) === encodeOrder(cur.order)) return;
  commitLayout({ ...cur, order });
}

export function dropHomeModule(dragged: HomeModuleKey, target: HomeModuleKey, after: boolean): void {
  const cur = homeLayoutState();
  const order = dropModule(cur.order, dragged, target, after);
  if (encodeOrder(order) === encodeOrder(cur.order)) return;
  commitLayout({ ...cur, order });
}

export function moveHomeModuleTo(key: HomeModuleKey, targetIndex: number): void {
  if (isFixedModule(key)) return;
  const cur = homeLayoutState();
  const order = moveModuleToIndex(cur.order, key, targetIndex);
  if (encodeOrder(order) === encodeOrder(cur.order)) return;
  commitLayout({ ...cur, order });
}

export function resetHomeModules(): void {
  commitLayout(resetLayout());
}
