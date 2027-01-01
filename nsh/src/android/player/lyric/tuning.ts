// User-level lyric typography tuning: pure rules for merging a user override on top of the
// resolved theme lyric style, normalizing/validating persisted values, summary text and
// storage encoding. Mirrors the old Android ExpressiveLyricTuningSheet / ExLyricTuning model.

import type { ResolvedLyricStyle, ResolvedTheme } from "../../../theme/types";

export type LyricLayout = "scroll" | "focus" | "split" | "paper";
export type LyricAlign = "center" | "left";
export type LyricHighlight = "line" | "word" | "word_sweep" | "gradient";
export type LyricEffect = "none" | "glow" | "snow" | "sand" | "ripple" | "wave";

export const LYRIC_LAYOUTS: LyricLayout[] = ["scroll", "focus", "split", "paper"];
export const LYRIC_ALIGNS: LyricAlign[] = ["center", "left"];
export const LYRIC_HIGHLIGHTS: LyricHighlight[] = ["line", "word", "word_sweep", "gradient"];
export const LYRIC_EFFECTS: LyricEffect[] = ["none", "glow", "snow", "sand", "ripple", "wave"];

export const LAYOUT_OPTIONS: ReadonlyArray<{ value: LyricLayout; label: string }> = [
  { value: "scroll", label: "滚动" },
  { value: "focus", label: "专注" },
  { value: "split", label: "分栏" },
  { value: "paper", label: "纸张" },
];

export const ALIGN_OPTIONS: ReadonlyArray<{ value: LyricAlign; label: string }> = [
  { value: "center", label: "居中" },
  { value: "left", label: "左对齐" },
];

export const HIGHLIGHT_OPTIONS: ReadonlyArray<{ value: LyricHighlight; label: string }> = [
  { value: "line", label: "整行" },
  { value: "word", label: "逐词" },
  { value: "word_sweep", label: "逐词扫亮" },
  { value: "gradient", label: "渐变" },
];

export const EFFECT_OPTIONS: ReadonlyArray<{ value: LyricEffect; label: string }> = [
  { value: "none", label: "无" },
  { value: "glow", label: "光晕" },
  { value: "snow", label: "飘雪" },
  { value: "sand", label: "流沙" },
  { value: "ripple", label: "涟漪" },
  { value: "wave", label: "波浪" },
];

// Old Android tuning ranges (steps of 0.05).
export const CURRENT_MIN = 0.8;
export const CURRENT_MAX = 2.0;
export const OTHER_MIN = 0.55;
export const OTHER_MAX = 1.5;
export const GAP_MIN = 0.7;
export const GAP_MAX = 1.8;
export const INTENSITY_MIN = 0;
export const INTENSITY_MAX = 1;
export const TUNING_STEP = 0.05;

export const DEFAULT_LAYOUT: LyricLayout = "scroll";
export const DEFAULT_ALIGN: LyricAlign = "center";
export const DEFAULT_HIGHLIGHT: LyricHighlight = "line";
export const DEFAULT_EFFECT: LyricEffect = "none";
export const DEFAULT_INTENSITY = 0.5;
export const DEFAULT_CURRENT_SCALE = 1.15;
export const DEFAULT_OTHER_SCALE = 1.0;
export const DEFAULT_GAP_SCALE = 1.0;

/** Partial user override; absent fields keep following the active lyric style package. */
export interface LyricTuning {
  layout?: LyricLayout;
  align?: LyricAlign;
  highlight?: LyricHighlight;
  effect?: LyricEffect;
  effectIntensity?: number;
  currentScale?: number;
  otherScale?: number;
  lineGapScale?: number;
}

/** Effective lyric typography after merging the resolved theme style with the user override. */
export interface EffectiveLyricTuning {
  layout: LyricLayout;
  align: LyricAlign;
  highlight: LyricHighlight;
  effect: LyricEffect;
  effectIntensity: number;
  currentScale: number;
  otherScale: number;
  lineGapScale: number;
}

/** What the accessibility/theme guards let the lyric renderer actually draw. */
export interface LyricTuningCaps {
  effects: boolean;
  richHighlight: boolean;
}

export type LyricStyleBase = Pick<ResolvedLyricStyle, "layout" | "align" | "highlight" | "effect" | "effect_intensity" | "sizes"> & {
  lineGapScale?: number;
};

const ALIASES: Record<string, string> = {
  scroll: "scroll",
  focus: "focus",
  split: "split",
  paper: "paper",
  center: "center",
  start: "left",
  left: "left",
  line: "line",
  word: "word",
  wordsweep: "word_sweep",
  word_sweep: "word_sweep",
  gradient: "gradient",
  none: "none",
  glow: "glow",
  snow: "snow",
  sand: "sand",
  ripple: "ripple",
  wave: "wave",
};

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function enumValue<T extends string>(value: unknown, allowed: readonly T[]): T | undefined {
  if (typeof value !== "string") return undefined;
  const raw = value.trim();
  if (!raw) return undefined;
  const direct = allowed.find((item) => item === raw);
  if (direct) return direct;
  const normalized = ALIASES[raw.toLowerCase().replace(/[\s-]+/g, "_")] ?? ALIASES[raw.toLowerCase()];
  if (normalized && (allowed as readonly string[]).includes(normalized)) return normalized as T;
  return undefined;
}

function finiteNumber(value: unknown): number | undefined {
  if (typeof value === "number") return Number.isFinite(value) ? value : undefined;
  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : undefined;
  }
  return undefined;
}

function clampFinite(value: unknown, min: number, max: number): number | undefined {
  const n = finiteNumber(value);
  if (n === undefined) return undefined;
  return Math.max(min, Math.min(max, n));
}

/** Clamps a slider value and snaps it onto the old Android 0.05 grid anchored at `origin`. */
export function snapTuning(value: number, origin: number): number {
  const v = Number.isFinite(value) ? value : origin;
  const snapped = Math.trunc((v - origin) / TUNING_STEP) * TUNING_STEP + origin;
  return Math.round(snapped * 100) / 100;
}

/** Drops unknown keys and invalid values, clamps numeric ranges; never throws. */
export function normalizeLyricTuning(raw: unknown): LyricTuning {
  if (!isRecord(raw)) return {};
  const out: LyricTuning = {};

  const layout = enumValue(raw.layout, LYRIC_LAYOUTS);
  if (layout) out.layout = layout;
  const align = enumValue(raw.align, LYRIC_ALIGNS);
  if (align) out.align = align;
  const highlight = enumValue(raw.highlight, LYRIC_HIGHLIGHTS);
  if (highlight) out.highlight = highlight;
  const effect = enumValue(raw.effect, LYRIC_EFFECTS);
  if (effect) out.effect = effect;

  const intensity = clampFinite(raw.effectIntensity, INTENSITY_MIN, INTENSITY_MAX);
  if (intensity !== undefined) out.effectIntensity = intensity;
  const currentScale = clampFinite(raw.currentScale, CURRENT_MIN, CURRENT_MAX);
  if (currentScale !== undefined) out.currentScale = currentScale;
  const otherScale = clampFinite(raw.otherScale, OTHER_MIN, OTHER_MAX);
  if (otherScale !== undefined) out.otherScale = otherScale;
  const lineGapScale = clampFinite(raw.lineGapScale, GAP_MIN, GAP_MAX);
  if (lineGapScale !== undefined) out.lineGapScale = lineGapScale;

  return out;
}

export function isDefaultLyricTuning(tuning: LyricTuning | null | undefined): boolean {
  return Object.keys(normalizeLyricTuning(tuning)).length === 0;
}

/** Encodes the override for nsh Storage; the default override encodes as `null` (remove the key). */
export function serializeLyricTuning(tuning: LyricTuning | null | undefined): string | null {
  const normalized = normalizeLyricTuning(tuning);
  if (Object.keys(normalized).length === 0) return null;
  return JSON.stringify(normalized);
}

/**
 * Decodes persisted tuning. Accepts the JSON encoding above and the old Android
 * "layout=Focus;align=Start;gap=1.20" string; corrupt or unknown data degrades to `{}`.
 */
export function parseLyricTuning(raw: string | null | undefined): LyricTuning {
  if (typeof raw !== "string") return {};
  const text = raw.trim();
  if (!text) return {};
  if (text.startsWith("{")) {
    try {
      return normalizeLyricTuning(JSON.parse(text));
    } catch {
      return {};
    }
  }
  const map: Record<string, string> = {};
  for (const part of text.split(";")) {
    const idx = part.indexOf("=");
    if (idx <= 0) continue;
    map[part.slice(0, idx).trim()] = part.slice(idx + 1).trim();
  }
  return normalizeLyricTuning({
    layout: map.layout,
    align: map.align,
    highlight: map.highlight,
    effect: map.effect,
    effectIntensity: map.intensity,
    currentScale: map.current,
    otherScale: map.other,
    lineGapScale: map.gap,
  });
}

function normalizeBase(base: LyricStyleBase | null | undefined): EffectiveLyricTuning {
  const b: any = base && typeof base === "object" ? base : {};
  const sizes = b.sizes && typeof b.sizes === "object" ? b.sizes : {};
  return {
    layout: enumValue(b.layout, LYRIC_LAYOUTS) ?? DEFAULT_LAYOUT,
    align: enumValue(b.align, LYRIC_ALIGNS) ?? DEFAULT_ALIGN,
    highlight: enumValue(b.highlight, LYRIC_HIGHLIGHTS) ?? DEFAULT_HIGHLIGHT,
    effect: enumValue(b.effect, LYRIC_EFFECTS) ?? DEFAULT_EFFECT,
    effectIntensity: clampFinite(b.effect_intensity, INTENSITY_MIN, INTENSITY_MAX) ?? DEFAULT_INTENSITY,
    currentScale: clampFinite(sizes.current, 0.5, 2.5) ?? DEFAULT_CURRENT_SCALE,
    otherScale: clampFinite(sizes.other, 0.5, 2.5) ?? DEFAULT_OTHER_SCALE,
    lineGapScale: clampFinite(b.lineGapScale, GAP_MIN, GAP_MAX) ?? DEFAULT_GAP_SCALE,
  };
}

/** Accessibility/theme guard: e-ink/high contrast disable effects and rich highlights; reduced motion disables effects. */
export function lyricTuningCaps(theme: Pick<ResolvedTheme, "highContrast" | "eink" | "reduceMotion">): LyricTuningCaps {
  const vision = Boolean(theme.highContrast || theme.eink);
  return {
    effects: !vision && !theme.reduceMotion,
    richHighlight: !vision,
  };
}

/** Merges the resolved theme lyric style with the user override, normalizing both sides. */
export function effectiveLyricTuning(
  base: LyricStyleBase | null | undefined,
  override: LyricTuning | null | undefined,
  caps?: LyricTuningCaps,
): EffectiveLyricTuning {
  const b = normalizeBase(base);
  const o = normalizeLyricTuning(override);

  let highlight: LyricHighlight = o.highlight ?? b.highlight;
  if (caps && !caps.richHighlight && (highlight === "gradient" || highlight === "word_sweep")) {
    highlight = "line";
  }
  let effect: LyricEffect = o.effect ?? b.effect;
  if (caps && !caps.effects) effect = "none";

  return {
    layout: o.layout ?? b.layout,
    align: o.align ?? b.align,
    highlight,
    effect,
    effectIntensity: o.effectIntensity ?? b.effectIntensity,
    currentScale: o.currentScale ?? b.currentScale,
    otherScale: o.otherScale ?? b.otherScale,
    lineGapScale: o.lineGapScale ?? b.lineGapScale,
  };
}

export function lyricLayoutLabel(layout: LyricLayout): string {
  return LAYOUT_OPTIONS.find((o) => o.value === layout)?.label ?? "滚动";
}

export function lyricAlignLabel(align: LyricAlign): string {
  return align === "left" ? "左对齐" : "居中";
}

/** Entry/sheet summary: "布局 · 对齐 · 行距 1.00×" using effective values. */
export function lyricTuningSummary(effective: EffectiveLyricTuning): string {
  const e = effectiveLyricTuning(null, effective);
  const gap = Number.isFinite(e.lineGapScale) ? e.lineGapScale.toFixed(2) : "1.00";
  return `${lyricLayoutLabel(e.layout)} · ${lyricAlignLabel(e.align)} · 行距 ${gap}×`;
}
