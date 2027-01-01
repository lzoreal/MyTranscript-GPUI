// Pure Android dock layout rules, isomorphic to the old DockLayoutRules:
// parse / normalize / encode, move, visibility toggles, search button and the
// persistence codec. Kept free of nsh imports so the rules stay testable on their own.

import type { TabId } from "../../store";

/** Dock destinations that can appear in the Android bottom bar (old DockItem model). */
export type DockItem = "home" | "radio" | "discover" | "music";

export interface DockConfig {
  order: DockItem[];
  hidden: DockItem[];
  searchVisible: boolean;
}

const DOCK_ITEM_KEYS: readonly DockItem[] = ["home", "radio", "discover", "music"];

export const DEFAULT_ORDER: readonly DockItem[] = DOCK_ITEM_KEYS;
export const DEFAULT_HIDDEN: readonly DockItem[] = [];
export const DEFAULT_SEARCH_VISIBLE = true;

/** App landing tab: can be reordered but never hidden. */
export const FIXED_ITEM: DockItem = "home";

/** Four-tab config key (round 7). */
export const DOCK_CONFIG_STORAGE_KEY = "mt.nsh.android.dock.v2";
/** Round 5/6 config key that still carried library/me entries; migrated once into the v2 key. */
export const LEGACY_DOCK_CONFIG_STORAGE_KEY = "mt.nsh.android.dock.v1";

export function fromKey(key: unknown): DockItem | null {
  return typeof key === "string" && (DOCK_ITEM_KEYS as readonly string[]).includes(key) ? (key as DockItem) : null;
}

export function isDockItem(value: unknown): value is DockItem {
  return fromKey(value) !== null;
}

/** Normalizes to a complete duplicate-free order: keeps known relative order, appends missing defaults. */
export function normalizeOrder(order: readonly unknown[]): DockItem[] {
  const seen = new Set<DockItem>();
  const out: DockItem[] = [];
  for (const raw of order) {
    const item = fromKey(raw);
    if (item && !seen.has(item)) {
      seen.add(item);
      out.push(item);
    }
  }
  for (const item of DEFAULT_ORDER) {
    if (!seen.has(item)) out.push(item);
  }
  return out;
}

/** Parses a comma-separated order key; unknown and duplicate keys are dropped, missing tabs appended. */
export function parseOrder(raw: unknown): DockItem[] {
  if (typeof raw === "string") {
    if (!raw.trim()) return normalizeOrder([]);
    return normalizeOrder(raw.split(",").map((part) => part.trim()));
  }
  if (Array.isArray(raw)) return normalizeOrder(raw);
  return normalizeOrder([]);
}

export function encodeOrder(order: readonly DockItem[]): string {
  return normalizeOrder(order).join(",");
}

/** Parses hidden keys; the fixed landing tab is always dropped so dirty data can never hide home. */
export function parseHidden(raw: unknown): DockItem[] {
  let values: unknown[];
  if (typeof raw === "string") values = raw.split(",").map((part) => part.trim());
  else if (Array.isArray(raw)) values = raw;
  else if (raw instanceof Set) values = Array.from(raw);
  else values = [];
  const seen = new Set<DockItem>();
  const out: DockItem[] = [];
  for (const value of values) {
    const item = fromKey(value);
    if (item && item !== FIXED_ITEM && !seen.has(item)) {
      seen.add(item);
      out.push(item);
    }
  }
  return out;
}

export function encodeHidden(hidden: readonly unknown[]): string[] {
  const set = new Set(parseHidden(hidden));
  return DEFAULT_ORDER.filter((item) => item !== FIXED_ITEM && set.has(item));
}

/**
 * Tabs the shell can actually render right now: home/radio always, discover only while the
 * Discover module is available, music only while a callable media.home plugin is enabled.
 */
export function available(discoverOn: boolean, musicOn: boolean): DockItem[] {
  const out: DockItem[] = ["home", "radio"];
  if (discoverOn) out.push("discover");
  if (musicOn) out.push("music");
  return out;
}

/** Rendered order: user order filtered by availability and hidden state; the fixed tab always stays. */
export function visibleOrder(
  order: readonly unknown[],
  hidden: readonly unknown[],
  availableItems: readonly unknown[] = DOCK_ITEM_KEYS,
): DockItem[] {
  const hiddenSet = new Set(parseHidden(hidden));
  const availableSet = new Set<DockItem>();
  for (const raw of availableItems) {
    const item = fromKey(raw);
    if (item) availableSet.add(item);
  }
  return normalizeOrder(order).filter(
    (item) => item === FIXED_ITEM || (availableSet.has(item) && !hiddenSet.has(item)),
  );
}

export function isVisible(
  item: DockItem,
  order: readonly unknown[],
  hidden: readonly unknown[],
  availableItems: readonly unknown[] = DOCK_ITEM_KEYS,
): boolean {
  return visibleOrder(order, hidden, availableItems).includes(item);
}

/** Fixed tabs and currently unavailable tabs cannot be toggled. */
export function canToggle(item: DockItem, availableItems: readonly unknown[] = DOCK_ITEM_KEYS): boolean {
  if (item === FIXED_ITEM) return false;
  return availableItems.some((raw) => fromKey(raw) === item);
}

/** Toggles one tab; fixed or unavailable tabs return the hidden list unchanged. */
export function toggleHidden(
  hidden: readonly unknown[],
  item: DockItem,
  availableItems: readonly unknown[] = DOCK_ITEM_KEYS,
): DockItem[] {
  const current = parseHidden(hidden);
  if (!canToggle(item, availableItems)) return current;
  return current.includes(item) ? current.filter((entry) => entry !== item) : [...current, item];
}

/** Moves a tab by delta slots (negative = up, positive = down); boundary moves are no-ops. */
export function move(order: readonly DockItem[], item: DockItem, delta: number): DockItem[] {
  const list = normalizeOrder(order);
  const index = list.indexOf(item);
  if (index < 0) return list;
  const step = Number.isFinite(delta) ? Math.trunc(delta) : 0;
  const target = Math.max(0, Math.min(list.length - 1, index + step));
  if (target === index) return list;
  list.splice(index, 1);
  list.splice(target, 0, item);
  return list;
}

/**
 * Resolves the dock selection for the active tab:
 * - non-dock pages (library/me) keep no selected tab (the lens fades out, like the old shell);
 * - a dock page that is hidden or unavailable falls back to the fixed landing tab.
 */
export function resolveActiveItem(active: TabId, visible: readonly DockItem[]): DockItem | null {
  if (!isDockItem(active)) return null;
  return visible.includes(active) ? active : FIXED_ITEM;
}

export function defaultDockConfig(): DockConfig {
  return { order: [...DEFAULT_ORDER], hidden: [...DEFAULT_HIDDEN], searchVisible: DEFAULT_SEARCH_VISIBLE };
}

export function normalizeDockConfig(raw: unknown): DockConfig {
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) return defaultDockConfig();
  const obj = raw as Record<string, unknown>;
  const hiddenSource = obj.hidden !== undefined ? obj.hidden : obj.hiddenKeys;
  const searchSource = typeof obj.searchVisible === "boolean" ? obj.searchVisible : obj.search;
  return {
    order: parseOrder(obj.order),
    hidden: parseHidden(hiddenSource),
    searchVisible: typeof searchSource === "boolean" ? searchSource : DEFAULT_SEARCH_VISIBLE,
  };
}

/** Parses both the current and the legacy v1 format: unknown keys (library/me) are dropped and missing
 * four-tab entries appended in default order while keeping the user's home/radio order and hidden prefs. */
export function parseDockConfig(raw: string | null | undefined): DockConfig {
  if (typeof raw !== "string" || !raw.trim()) return defaultDockConfig();
  try {
    return normalizeDockConfig(JSON.parse(raw));
  } catch {
    return defaultDockConfig();
  }
}

export function encodeDockConfig(config: DockConfig): string {
  const normalized = normalizeDockConfig(config);
  return JSON.stringify({
    order: encodeOrder(normalized.order),
    hidden: encodeHidden(normalized.hidden),
    searchVisible: normalized.searchVisible,
  });
}

export function sameDockConfig(a: DockConfig, b: DockConfig): boolean {
  return (
    encodeOrder(a.order) === encodeOrder(b.order) &&
    encodeHidden(a.hidden).join(",") === encodeHidden(b.hidden).join(",") &&
    a.searchVisible === b.searchVisible
  );
}

export function isDefaultDockConfig(config: DockConfig): boolean {
  return sameDockConfig(config, defaultDockConfig());
}
