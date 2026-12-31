// Theme validation + runtime resolution: theme.json v1/v2 -> ResolvedTheme -> nsh Theme tokens.

import type { Theme } from "nsh";
import {
  alpha,
  bestOn,
  ensureContrast,
  grayscale,
  isColor,
  mix,
} from "./color";
import type {
  A11ySettings,
  BackgroundFit,
  BackgroundLayer,
  EffectKind,
  FontRole,
  LyricStyle,
  PlayerControl,
  PlayerStyle,
  ResolvedBackground,
  ResolvedCardBackground,
  ResolvedGlass,
  ResolvedLyricStyle,
  ResolvedPalette,
  ResolvedPlayerStyle,
  ResolvedRecipe,
  ResolvedTheme,
  SurfaceRole,
  ThemeColors,
  ThemeMode,
  ThemeRecipe,
  ThemeSpec,
  Typography,
} from "./types";

export const DEFAULT_PLAYER_STYLE: ResolvedPlayerStyle = {
  archetype: "cover",
  cover: "square",
  controls: ["prev", "play", "next"],
  progress: "line",
  palette: "theme",
  background: "theme",
};

export const DEFAULT_LYRIC_STYLE: ResolvedLyricStyle = {
  layout: "scroll",
  align: "center",
  highlight: "line",
  effect: "none",
  effect_intensity: 0.5,
  sizes: { current: 1.15, other: 1.0 },
};

export const DEFAULT_A11Y: A11ySettings = {
  highContrast: false,
  eink: false,
  fontScale: 1,
  reduceMotion: false,
};

export const RECIPE_SLOTS = [
  "panel", "card", "button", "chip", "input", "nav", "dock", "overlay", "badge", "tab",
] as const;

const SURFACE_ROLES: SurfaceRole[] = ["bg", "panel", "panel2", "accent", "accent2", "nav", "track", "transparent"];
const FONT_ROLES: FontRole[] = ["ui", "body", "title", "mono"];
const EFFECT_KINDS: EffectKind[] = ["none", "glow", "scanlines", "grain", "ripple"];
const BACKGROUND_FITS: BackgroundFit[] = ["cover", "contain", "stretch", "tile"];
const SHELL_LAYOUTS = ["side", "top"] as const;
const HOME_LAYOUTS = ["ledger", "editorial", "shelf", "console", "spotlight", "terminal", "glass"] as const;
const LIBRARY_LAYOUTS = ["grid", "list", "console", "spotlight", "terminal", "glass"] as const;
const PLAYER_LAYOUTS = ["dock", "stage", "split", "minimal"] as const;
const TRANSCRIPT_LAYOUTS = ["flow", "split", "focus", "paper"] as const;
const SETTINGS_LAYOUTS = ["sidebar", "tabs", "cards"] as const;
const HOME_MODULES = ["hero", "search", "continue", "latest", "shows", "picks"] as const;
const LIBRARY_MODULES = ["search", "tabs", "groups", "shows", "episodes"] as const;

const ARCHETYPES = ["cover", "vinyl", "poster", "minimal"] as const;
const COVERS = ["square", "circle", "disc", "hidden"] as const;
const CONTROLS: PlayerControl[] = ["prev", "play", "next", "shuffle", "repeat", "like", "queue"];
const PROGRESS = ["line", "waveform", "segmented", "hidden"] as const;
const PALETTES = ["theme", "cover"] as const;
const BACKGROUNDS = ["theme", "cover_blur", "asset"] as const;
const LYRIC_LAYOUTS = ["scroll", "focus", "split", "paper"] as const;
const LYRIC_ALIGNS = ["center", "left"] as const;
const LYRIC_HIGHLIGHTS = ["line", "word", "word_sweep", "gradient"] as const;
const LYRIC_EFFECTS = ["none", "glow", "snow", "sand", "ripple", "wave"] as const;

const REQUIRED_COLORS = ["bg", "panel", "ink", "accent"] as const;
const OPTIONAL_COLORS = [
  "panel2", "soft", "muted", "dim", "bright", "line", "line2", "accent2",
  "accent_ink", "on_accent", "track", "coverbg", "nav", "nav2", "nav_in", "nav_muted", "nav_line",
] as const;

const ID_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{0,63}$/;
const ASSET_ID_RE = /^[A-Za-z0-9._/-]{1,64}$/;

export interface ValidationResult {
  ok: boolean;
  errors: string[];
  warnings: string[];
  spec?: ThemeSpec;
}

function isRecord(v: unknown): v is Record<string, any> {
  return Boolean(v) && typeof v === "object" && !Array.isArray(v);
}

function isFiniteNumber(v: unknown): v is number {
  return typeof v === "number" && Number.isFinite(v);
}

function checkRange(errors: string[], field: string, value: unknown, lo: number, hi: number): void {
  if (value === undefined) return;
  if (!isFiniteNumber(value) || value < lo || value > hi) {
    errors.push(`${field} 必须在 ${lo}–${hi} 之间，收到 ${String(value)}`);
  }
}

function checkFontName(errors: string[], field: string, value: unknown): void {
  if (value === undefined) return;
  if (typeof value !== "string" || value.trim().length === 0) {
    errors.push(`${field} 字体名不能为空`);
  } else if (value.length > 80) {
    errors.push(`${field} 字体名不能超过 80 个字符`);
  } else if (/[\u0000-\u001f\u007f]/.test(value)) {
    errors.push(`${field} 字体名不能包含控制字符`);
  }
}

function checkAssetId(id: string): string | null {
  if (id.length === 0) return "资源 id 不能为空";
  if (id.length > 64) return "资源 id 不能超过 64 个字符";
  if (!ASSET_ID_RE.test(id)) return "资源 id 只能包含 ASCII 字母、数字、-、_、.、/";
  if (id.startsWith("/") || id.includes("..")) return "资源 id 不能以 / 开头或包含 ..";
  return null;
}

function checkAssetPath(path: string): string | null {
  const p = path.trim();
  if (p.length === 0) return "资源路径不能为空";
  if (p.length > 200) return "资源路径不能超过 200 个字符";
  if (p.includes("\\")) return "资源路径必须使用 / 分隔";
  if (p.startsWith("/") || p.includes(":")) return "资源路径必须是相对路径";
  if (/[\u0000-\u001f\u007f]/.test(p)) return "资源路径不能包含控制字符";
  for (const part of p.split("/")) {
    if (part === "" || part === "." || part === "..") return "资源路径不能包含空段、. 或 ..";
  }
  return null;
}

/** Checks the Rust ThemeSpec id rule (ASCII alnum first, then alnum . _ -). */
export function checkThemeId(id: unknown): string | null {
  if (typeof id !== "string") return "主题 id 不能为空";
  if (id.length === 0) return "主题 id 不能为空";
  if (id.length > 64) return "主题 id 不能超过 64 个字符";
  if (id.includes("..")) return "主题 id 不能包含 ..";
  if (!/^[A-Za-z0-9]/.test(id)) return "主题 id 必须以 ASCII 字母或数字开头";
  if (!ID_RE.test(id)) return "主题 id 只能包含 ASCII 字母、数字、-、_、.";
  return null;
}

function validateColors(raw: any, label: string, errors: string[]) {
  if (!isRecord(raw)) {
    errors.push(`${label} 缺少配色`);
    return;
  }
  for (const k of REQUIRED_COLORS) {
    if (!isColor(raw[k])) errors.push(`${label}.${k} 不是合法颜色`);
  }
  for (const k of OPTIONAL_COLORS) {
    if (raw[k] !== undefined && !isColor(raw[k])) errors.push(`${label}.${k} 不是合法颜色`);
  }
}

function validateModules(errors: string[], field: string, value: unknown, allowed: readonly string[]): void {
  if (value === undefined) return;
  if (!Array.isArray(value)) {
    errors.push(`${field} 必须是数组`);
    return;
  }
  if (value.length === 0) {
    errors.push(`${field} 至少保留一个模块`);
    return;
  }
  const seen = new Set<string>();
  for (const item of value) {
    if (typeof item !== "string" || !allowed.includes(item)) {
      errors.push(`${field} 含未知模块 ${String(item)}`);
      continue;
    }
    if (seen.has(item)) {
      errors.push(`${field} 模块重复：${item}（每个模块只能出现一次）`);
      break;
    }
    seen.add(item);
  }
}

function validateLayout(layout: any, errors: string[]): void {
  if (!isRecord(layout)) {
    errors.push("layout 不是对象");
    return;
  }
  const enumField = (key: string, allowed: readonly string[]) => {
    if (layout[key] !== undefined && !allowed.includes(layout[key])) {
      errors.push(`layout.${key} 非法：${String(layout[key])}`);
    }
  };
  enumField("shell", SHELL_LAYOUTS);
  enumField("home", HOME_LAYOUTS);
  enumField("library", LIBRARY_LAYOUTS);
  enumField("player", PLAYER_LAYOUTS);
  enumField("transcript", TRANSCRIPT_LAYOUTS);
  enumField("settings", SETTINGS_LAYOUTS);
  validateModules(errors, "layout.home_modules", layout.home_modules, HOME_MODULES);
  validateModules(errors, "layout.library_modules", layout.library_modules, LIBRARY_MODULES);
}

function validateEffects(effects: any, errors: string[], warnings: string[]): void {
  if (!isRecord(effects)) {
    errors.push("effects 不是对象");
    return;
  }
  if (effects.background !== undefined && !EFFECT_KINDS.includes(effects.background)) {
    errors.push(`effects.background 非法：${String(effects.background)}`);
  }
  checkRange(errors, "effects.intensity", effects.intensity, 0, 1);
  if (effects.cover_glow !== undefined && typeof effects.cover_glow !== "boolean") {
    errors.push("effects.cover_glow 必须是布尔值");
  }
  if (effects.background !== undefined && effects.background !== "none" && isFiniteNumber(effects.intensity) && effects.intensity <= 0) {
    warnings.push("effects.intensity 背景特效强度为 0，不会产生可见效果");
  }
}

function validateRecipes(recipes: any, errors: string[]): void {
  if (!isRecord(recipes)) {
    errors.push("recipes 不是对象");
    return;
  }
  for (const [slot, raw] of Object.entries(recipes)) {
    const field = `recipes.${slot}`;
    if (!(RECIPE_SLOTS as readonly string[]).includes(slot)) {
      errors.push(`${field} 未知组件插槽，可用：${RECIPE_SLOTS.join(", ")}`);
      continue;
    }
    if (!isRecord(raw)) {
      errors.push(`${field} 不是对象`);
      continue;
    }
    for (const role of ["surface", "border", "text"] as const) {
      if (raw[role] !== undefined && !SURFACE_ROLES.includes(raw[role])) {
        errors.push(`${field}.${role} 非法：${String(raw[role])}`);
      }
    }
    if (raw.font !== undefined && !FONT_ROLES.includes(raw.font)) {
      errors.push(`${field}.font 非法：${String(raw.font)}`);
    }
    checkRange(errors, `${field}.radius`, raw.radius, 0, 48);
    checkRange(errors, `${field}.border_width`, raw.border_width, 0, 4);
    checkRange(errors, `${field}.shadow`, raw.shadow, 0, 4);
    checkRange(errors, `${field}.blur`, raw.blur, 0, 40);
    checkRange(errors, `${field}.padding`, raw.padding, 0, 64);
  }
}

function validateAssets(assets: any, errors: string[]): { imageIds: string[]; fontIds: string[] } {
  const imageIds: string[] = [];
  const fontIds: string[] = [];
  if (assets === undefined) return { imageIds, fontIds };
  if (!Array.isArray(assets)) {
    errors.push("assets 必须是数组");
    return { imageIds, fontIds };
  }
  const seen = new Set<string>();
  assets.forEach((asset: any, i: number) => {
    const base = `assets[${i}]`;
    if (!isRecord(asset)) {
      errors.push(`${base} 不是对象`);
      return;
    }
    if (typeof asset.id !== "string") {
      errors.push(`${base}.id 资源 id 不能为空`);
    } else {
      const idErr = checkAssetId(asset.id);
      if (idErr) errors.push(`${base}.id ${idErr}`);
      else if (seen.has(asset.id)) errors.push(`${base}.id 资源 id 重复：${asset.id}`);
      else {
        seen.add(asset.id);
        if (asset.kind === "image") imageIds.push(asset.id);
        else if (asset.kind === "font") fontIds.push(asset.id);
      }
    }
    if (asset.kind !== "image" && asset.kind !== "font") {
      errors.push(`${base}.kind 只能是 image 或 font`);
    }
    if (typeof asset.path !== "string") {
      errors.push(`${base}.path 资源路径不能为空`);
    } else {
      const pErr = checkAssetPath(asset.path);
      if (pErr) errors.push(`${base}.path ${pErr}`);
    }
    if (asset.sha256 !== undefined) {
      if (typeof asset.sha256 !== "string" || asset.sha256.length !== 64 || !/^[0-9a-fA-F]{64}$/.test(asset.sha256)) {
        errors.push(`${base}.sha256 必须是 64 位十六进制`);
      }
    }
    if (asset.bytes !== undefined) {
      if (!isFiniteNumber(asset.bytes) || asset.bytes < 0) errors.push(`${base}.bytes 必须是非负数字`);
      else if (asset.bytes > 512 * 1024 * 1024) errors.push(`${base}.bytes 资源体积不能超过 512MB`);
    }
  });
  return { imageIds, fontIds };
}

function checkAssetRef(errors: string[], field: string, assetId: unknown, ids: string[], kindLabel: string): void {
  if (typeof assetId !== "string" || assetId.trim().length === 0) {
    errors.push(`${field} 未填写引用资源 id`);
  } else if (!ids.includes(assetId)) {
    errors.push(`${field} 引用了不存在的${kindLabel}：${assetId}`);
  }
}

function validateBackground(raw: any, errors: string[], imageIds: string[]): void {
  if (!isRecord(raw)) {
    errors.push("background 不是对象");
    return;
  }
  for (const mode of ["light", "dark"] as const) {
    const layer = raw[mode];
    if (layer === undefined) continue;
    const field = `background.${mode}`;
    if (!isRecord(layer)) {
      errors.push(`${field} 不是对象`);
      continue;
    }
    checkAssetRef(errors, `${field}.asset`, layer.asset, imageIds, "图片资源");
    if (layer.fit !== undefined && !BACKGROUND_FITS.includes(layer.fit)) {
      errors.push(`${field}.fit 非法：${String(layer.fit)}`);
    }
    checkRange(errors, `${field}.opacity`, layer.opacity, 0, 1);
    checkRange(errors, `${field}.blur`, layer.blur, 0, 40);
    checkRange(errors, `${field}.dim`, layer.dim, 0, 1);
  }
}

function validateStyle(raw: any, errors: string[], imageIds: string[]): void {
  if (!isRecord(raw)) {
    errors.push("style 不是对象");
    return;
  }
  checkRange(errors, "style.radius", raw.radius, 0, 48);
  checkRange(errors, "style.card_radius", raw.card_radius, 0, 48);
  checkRange(errors, "style.border_width", raw.border_width, 0, 4);
  checkRange(errors, "style.shadow", raw.shadow, 0, 4);
  checkRange(errors, "style.blur", raw.blur, 0, 40);
  if (raw.serif !== undefined && typeof raw.serif !== "boolean") errors.push("style.serif 必须是布尔值");
  if (raw.sharp !== undefined && typeof raw.sharp !== "boolean") errors.push("style.sharp 必须是布尔值");
  checkFontName(errors, "style.font_ui", raw.font_ui);
  checkFontName(errors, "style.font_body", raw.font_body);
  checkFontName(errors, "style.font_title", raw.font_title);
  checkFontName(errors, "style.font_mono", raw.font_mono);
  if (raw.card_background !== undefined) {
    const cb = raw.card_background;
    if (!isRecord(cb)) {
      errors.push("style.card_background 不是对象");
    } else {
      checkAssetRef(errors, "style.card_background.asset", cb.asset, imageIds, "图片资源");
      checkRange(errors, "style.card_background.slice", cb.slice, 1, 128);
      checkRange(errors, "style.card_background.opacity", cb.opacity, 0, 1);
      if (cb.tile !== undefined && typeof cb.tile !== "boolean") errors.push("style.card_background.tile 必须是布尔值");
    }
  }
}

function validatePlayerStyle(ps: any, errors: string[], imageIds: string[]): void {
  if (!isRecord(ps)) {
    errors.push("player_style 不是对象");
    return;
  }
  if (ps.archetype !== undefined && !ARCHETYPES.includes(ps.archetype)) errors.push("player_style.archetype 非法");
  if (ps.cover !== undefined && !COVERS.includes(ps.cover)) errors.push("player_style.cover 非法");
  if (ps.progress !== undefined && !PROGRESS.includes(ps.progress)) errors.push("player_style.progress 非法");
  if (ps.palette !== undefined && !PALETTES.includes(ps.palette)) errors.push("player_style.palette 非法");
  if (ps.background !== undefined && !BACKGROUNDS.includes(ps.background)) errors.push("player_style.background 非法");
  if (ps.controls !== undefined) {
    if (!Array.isArray(ps.controls) || ps.controls.length === 0) {
      errors.push("player_style.controls 不能为空");
    } else {
      const seen = new Set<string>();
      for (const c of ps.controls) {
        if (!CONTROLS.includes(c)) errors.push(`player_style.controls 含未知项 ${String(c)}`);
        else if (seen.has(c)) errors.push(`player_style.controls 重复项 ${String(c)}`);
        seen.add(c);
      }
      if (!seen.has("play")) errors.push("player_style.controls 必须包含 play");
    }
  }
  if (ps.background === "asset") {
    checkAssetRef(errors, "player_style.background_asset", ps.background_asset, imageIds, "图片资源");
  } else if (ps.background_asset !== undefined && typeof ps.background_asset !== "string") {
    errors.push("player_style.background_asset 必须是字符串");
  }
}

function validateLyricStyle(ls: any, errors: string[], fontIds: string[]): void {
  if (!isRecord(ls)) {
    errors.push("lyric_style 不是对象");
    return;
  }
  if (ls.layout !== undefined && !LYRIC_LAYOUTS.includes(ls.layout)) errors.push("lyric_style.layout 非法");
  if (ls.align !== undefined && !LYRIC_ALIGNS.includes(ls.align)) errors.push("lyric_style.align 非法");
  if (ls.highlight !== undefined && !LYRIC_HIGHLIGHTS.includes(ls.highlight)) errors.push("lyric_style.highlight 非法");
  if (ls.effect !== undefined && !LYRIC_EFFECTS.includes(ls.effect)) errors.push("lyric_style.effect 非法");
  checkRange(errors, "lyric_style.effect_intensity", ls.effect_intensity, 0, 1);
  if (ls.sizes !== undefined) {
    if (!isRecord(ls.sizes)) {
      errors.push("lyric_style.sizes 不是对象");
    } else {
      for (const k of ["current", "other"] as const) {
        checkRange(errors, `lyric_style.sizes.${k}`, ls.sizes[k], 0.5, 2.5);
      }
    }
  }
  if (ls.font_asset !== undefined) {
    checkAssetRef(errors, "lyric_style.font_asset", ls.font_asset, fontIds, "字体资源");
  }
}

// ---------- contrast helpers ----------

function srgbLuminance(color: string): number {
  let s = color.replace("#", "");
  if (s.length === 3) s = s.split("").map((c) => c + c).join("");
  if (s.length < 6) return 1;
  const r = parseInt(s.slice(0, 2), 16) / 255;
  const g = parseInt(s.slice(2, 4), 16) / 255;
  const b = parseInt(s.slice(4, 6), 16) / 255;
  const f = (v: number) => (v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
}

export function contrastRatio(a: string, b: string): number {
  if (!isColor(a) || !isColor(b)) return 21;
  const la = srgbLuminance(a);
  const lb = srgbLuminance(b);
  const hi = Math.max(la, lb);
  const lo = Math.min(la, lb);
  return (hi + 0.05) / (lo + 0.05);
}

function contrastWarnings(colors: ThemeColors, label: string, warnings: string[]): void {
  if (!isRecord(colors) || !isColor(colors.bg) || !isColor(colors.ink)) return;
  if (contrastRatio(colors.ink, colors.bg) < 4.5) {
    warnings.push(`${label}.ink 与 ${label}.bg 对比度不足 4.5:1`);
  }
  if (isColor(colors.accent) && contrastRatio(colors.accent, colors.bg) < 3) {
    warnings.push(`${label}.accent 与 ${label}.bg 对比度不足 3:1`);
  }
  if (isColor(colors.on_accent) && isColor(colors.accent) && contrastRatio(colors.on_accent, colors.accent) < 3) {
    warnings.push(`${label}.on_accent 与 ${label}.accent 对比度不足 3:1`);
  }
}

/** Validates a parsed theme.json payload against the schema v1/v2 contract. */
export function validateThemeSpec(raw: unknown): ValidationResult {
  const errors: string[] = [];
  const warnings: string[] = [];
  if (!isRecord(raw)) {
    return { ok: false, errors: ["主题必须是 JSON 对象"], warnings };
  }
  const obj = raw as Record<string, any>;
  if (obj.schema !== 1 && obj.schema !== 2) errors.push("schema 只能是 1 或 2");
  const idErr = checkThemeId(obj.id);
  if (idErr) errors.push(idErr);
  if (typeof obj.name !== "string" || obj.name.trim().length === 0) errors.push("name 不能为空");
  else if (obj.name.length > 80) errors.push("name 不能超过 80 个字符");
  if (obj.author !== undefined) {
    if (typeof obj.author !== "string") errors.push("author 必须是字符串");
    else if (obj.author.length > 80) errors.push("author 不能超过 80 个字符");
  }
  if (obj.readonly !== undefined && typeof obj.readonly !== "boolean") errors.push("readonly 必须是布尔值");
  if (!obj.light && !obj.dark) errors.push("light 与 dark 至少给一套");
  if (obj.light) validateColors(obj.light, "light", errors);
  if (obj.dark) validateColors(obj.dark, "dark", errors);
  if (obj.light && isRecord(obj.light)) contrastWarnings(obj.light as ThemeColors, "light", warnings);
  if (obj.dark && isRecord(obj.dark)) contrastWarnings(obj.dark as ThemeColors, "dark", warnings);

  const assets = validateAssets(obj.assets, errors);
  if (obj.style !== undefined) validateStyle(obj.style, errors, assets.imageIds);
  if (obj.layout !== undefined) validateLayout(obj.layout, errors);
  if (obj.effects !== undefined) validateEffects(obj.effects, errors, warnings);
  if (obj.recipes !== undefined) validateRecipes(obj.recipes, errors);
  if (obj.background !== undefined) validateBackground(obj.background, errors, assets.imageIds);

  if (obj.schema === 1 && (obj.player_style !== undefined || obj.lyric_style !== undefined)) {
    errors.push("schema 1 不得携带 player_style / lyric_style（请升级到 schema 2）");
  }
  if (obj.schema === 2) {
    if (obj.player_style !== undefined) validatePlayerStyle(obj.player_style, errors, assets.imageIds);
    if (obj.lyric_style !== undefined) validateLyricStyle(obj.lyric_style, errors, assets.fontIds);
  }
  if (errors.length > 0) return { ok: false, errors, warnings };
  const spec: ThemeSpec = sanitizeSpec(JSON.parse(JSON.stringify(raw)));
  if (spec.style?.sharp) spec.style.radius = 0;
  return { ok: true, errors: [], warnings, spec };
}

/** Keeps only declared schema fields (drops arbitrary unknown keys before persistence/export). */
function sanitizeSpec(raw: ThemeSpec): ThemeSpec {
  const out: ThemeSpec = { schema: raw.schema, id: raw.id, name: raw.name.trim() };
  if (raw.author !== undefined) out.author = raw.author;
  if (raw.readonly !== undefined) out.readonly = raw.readonly;
  if (raw.light) out.light = raw.light;
  if (raw.dark) out.dark = raw.dark;
  if (raw.style) out.style = raw.style;
  if (raw.layout) out.layout = raw.layout;
  if (raw.effects) out.effects = raw.effects;
  if (raw.recipes) out.recipes = raw.recipes;
  if (raw.background) out.background = raw.background;
  if (raw.assets) out.assets = raw.assets;
  if (raw.schema === 2) {
    if (raw.player_style) out.player_style = raw.player_style;
    if (raw.lyric_style) out.lyric_style = raw.lyric_style;
  }
  return out;
}

// ---------- resolution ----------

function normalizePlayerStyle(ps?: PlayerStyle): ResolvedPlayerStyle {
  const out: ResolvedPlayerStyle = { ...DEFAULT_PLAYER_STYLE, controls: [...DEFAULT_PLAYER_STYLE.controls] };
  if (!ps) return out;
  if (ps.archetype) out.archetype = ps.archetype;
  if (ps.cover) out.cover = ps.cover;
  if (ps.controls && ps.controls.length > 0 && ps.controls.includes("play")) out.controls = [...ps.controls];
  if (ps.progress) out.progress = ps.progress;
  if (ps.palette) out.palette = ps.palette;
  if (ps.background) out.background = ps.background;
  if (ps.background_asset) out.background_asset = ps.background_asset;
  return out;
}

function normalizeLyricStyle(ls?: LyricStyle): ResolvedLyricStyle {
  const out: ResolvedLyricStyle = { ...DEFAULT_LYRIC_STYLE, sizes: { ...DEFAULT_LYRIC_STYLE.sizes } };
  if (!ls) return out;
  if (ls.layout) out.layout = ls.layout;
  if (ls.align) out.align = ls.align;
  if (ls.font_asset) out.font_asset = ls.font_asset;
  if (ls.highlight) out.highlight = ls.highlight;
  if (ls.effect) out.effect = ls.effect;
  if (ls.effect_intensity !== undefined) out.effect_intensity = Math.max(0, Math.min(1, ls.effect_intensity));
  if (ls.sizes) {
    out.sizes = {
      current: Math.max(0.5, Math.min(2.5, ls.sizes.current ?? DEFAULT_LYRIC_STYLE.sizes.current)),
      other: Math.max(0.5, Math.min(2.5, ls.sizes.other ?? DEFAULT_LYRIC_STYLE.sizes.other)),
    };
  }
  return out;
}

function resolveRecipes(raw: Record<string, ThemeRecipe> | undefined): Record<string, ResolvedRecipe> {
  const out: Record<string, ResolvedRecipe> = {};
  if (!raw) return out;
  for (const [slot, r] of Object.entries(raw)) {
    if (!(RECIPE_SLOTS as readonly string[]).includes(slot) || !isRecord(r)) continue;
    const item: ResolvedRecipe = { slot };
    if (r.surface && SURFACE_ROLES.includes(r.surface)) item.surface = r.surface;
    if (r.border && SURFACE_ROLES.includes(r.border)) item.border = r.border;
    if (r.text && SURFACE_ROLES.includes(r.text)) item.text = r.text;
    if (isFiniteNumber(r.radius)) item.radius = Math.max(0, Math.min(48, r.radius));
    if (isFiniteNumber(r.border_width)) item.borderWidth = Math.max(0, Math.min(4, r.border_width));
    if (isFiniteNumber(r.shadow)) item.shadow = Math.max(0, Math.min(4, r.shadow));
    if (isFiniteNumber(r.blur)) item.blur = Math.max(0, Math.min(40, r.blur));
    if (isFiniteNumber(r.padding)) item.padding = Math.max(0, Math.min(64, r.padding));
    if (r.font && FONT_ROLES.includes(r.font)) item.font = r.font;
    out[slot] = item;
  }
  return out;
}

function pickColors(spec: ThemeSpec, mode: ThemeMode): { colors: ThemeColors; dark: boolean; fallback: boolean } {
  if (spec[mode]) return { colors: spec[mode] as ThemeColors, dark: mode === "dark", fallback: false };
  const fallbackMode: ThemeMode = spec.dark ? "dark" : "light";
  const dark = fallbackMode === "dark";
  // Single-mode themes fall back to the only palette; the dark flag still describes the actual colors.
  return { colors: spec[fallbackMode] as ThemeColors, dark, fallback: true };
}

function resolvePalette(colors: ThemeColors, dark: boolean, highContrast: boolean, eink: boolean): ResolvedPalette {
  const bg = colors.bg;
  const panel = colors.panel ?? (dark ? mix(bg, "#ffffff", 0.07) : mix(bg, "#ffffff", 0.78));
  const ink = colors.ink;
  const accent = colors.accent;
  let p: ResolvedPalette = {
    bg,
    panel,
    panel2: colors.panel2 ?? mix(panel, bg, 0.5),
    ink,
    soft: colors.soft ?? mix(ink, bg, 0.2),
    muted: colors.muted ?? mix(ink, bg, 0.42),
    dim: colors.dim ?? mix(ink, bg, 0.56),
    bright: colors.bright ?? (dark ? "#ffffff" : "#000000"),
    line: colors.line ?? mix(bg, ink, dark ? 0.18 : 0.12),
    line2: colors.line2 ?? mix(bg, ink, dark ? 0.1 : 0.06),
    accent,
    accent2: colors.accent2 ?? mix(accent, dark ? "#ffffff" : "#000000", dark ? 0.2 : 0.12),
    accent_ink: colors.accent_ink ?? accent,
    on_accent: colors.on_accent ?? bestOn(accent),
    track: colors.track ?? mix(bg, ink, dark ? 0.2 : 0.14),
    coverbg: colors.coverbg ?? mix(panel, ink, 0.05),
    nav: colors.nav ?? (dark ? mix(bg, "#000000", 0.32) : mix(panel, bg, 0.35)),
    nav2: colors.nav2 ?? "",
    nav_in: colors.nav_in ?? "",
    nav_muted: colors.nav_muted ?? "",
    nav_line: colors.nav_line ?? "",
  };
  p.nav2 = colors.nav2 ?? mix(p.nav, p.ink, 0.07);
  p.nav_in = colors.nav_in ?? (dark || srgbLuminance(p.nav) < 0.5 ? "#ffffff" : "#111111");
  p.nav_muted = colors.nav_muted ?? mix(p.nav_in, p.nav, 0.42);
  p.nav_line = colors.nav_line ?? alpha(p.nav_in, 0.12);

  if (eink) {
    const keys: (keyof ResolvedPalette)[] = [
      "bg", "panel", "panel2", "ink", "soft", "muted", "dim", "bright", "line", "line2",
      "accent", "accent2", "accent_ink", "on_accent", "track", "coverbg", "nav", "nav2", "nav_in", "nav_muted", "nav_line",
    ];
    for (const k of keys) p[k] = grayscale(p[k]);
  }
  if (highContrast || eink) {
    p.ink = ensureContrast(p.ink, p.bg, 12);
    p.bright = srgbLuminance(p.bg) > 0.5 ? "#000000" : "#ffffff";
    p.soft = ensureContrast(p.soft, p.bg, 9);
    p.muted = ensureContrast(p.muted, p.bg, 7);
    p.dim = ensureContrast(p.dim, p.bg, 5);
    p.accent = ensureContrast(p.accent, p.bg, 4.5);
    p.accent_ink = ensureContrast(p.accent_ink, p.bg, 4.5);
    p.on_accent = ensureContrast(p.on_accent, p.accent, 4.5);
    p.line = mix(p.bg, p.ink, 0.42);
    p.line2 = mix(p.bg, p.ink, 0.26);
    p.track = mix(p.bg, p.ink, 0.3);
    p.nav_in = ensureContrast(p.nav_in, p.nav, 12);
  }
  return p;
}

function resolveTypography(spec: ThemeSpec, registeredFont?: string): Typography {
  const st = spec.style ?? {};
  const serif = st.serif === true;
  const sans = "'Segoe UI', 'PingFang SC', 'Noto Sans SC', 'Microsoft YaHei', sans-serif";
  const serifFallback = "Georgia, 'Songti SC', 'Noto Serif SC', serif";
  const mono = "Consolas, 'Cascadia Mono', 'SFMono-Regular', monospace";
  const stack = (name: string | undefined, fallback: string) =>
    name && name.trim() ? `'${name.replace(/'/g, "")}', ${fallback}` : fallback;
  return {
    ui: registeredFont ? `'${registeredFont.replace(/'/g, "")}', ${stack(st.font_ui, sans)}` : stack(st.font_ui, sans),
    title: stack(st.font_title, serif ? serifFallback : sans),
    body: registeredFont ? `'${registeredFont.replace(/'/g, "")}', ${stack(st.font_body, serif ? serifFallback : sans)}` : stack(st.font_body, serif ? serifFallback : sans),
    mono: stack(st.font_mono, mono),
    serif,
  };
}

export interface ResolveOptions {
  mode: ThemeMode;
  a11y: A11ySettings;
  playerSlot?: ThemeSpec | null;
  lyricSlot?: ThemeSpec | null;
  /** Resolves a declared asset to a usable src (data: URL or network URL); null when the bytes are missing. */
  assetUrl?: (themeId: string, assetId: string) => string | null;
  /** Resolves a registered font asset to its font family; null when it could not be registered. */
  fontFamily?: (themeId: string, assetId: string) => string | null;
}

function resolveBackground(
  spec: ThemeSpec,
  mode: ThemeMode,
  disabled: boolean,
  opts: ResolveOptions,
): ResolvedBackground | null {
  if (disabled) return null;
  const bg = spec.background;
  if (!bg) return null;
  const layer: BackgroundLayer | undefined = bg[mode] ?? bg.light ?? bg.dark;
  if (!layer) return null;
  const decl = (spec.assets ?? []).find((a) => a.id === layer.asset && a.kind === "image");
  if (!decl) return null;
  let url = "";
  if (opts.assetUrl) {
    const found = opts.assetUrl(spec.id, layer.asset);
    if (!found) return null;
    url = found;
  }
  return {
    asset: layer.asset,
    url,
    fit: BACKGROUND_FITS.includes(layer.fit as BackgroundFit) ? (layer.fit as BackgroundFit) : "cover",
    opacity: Math.max(0, Math.min(1, layer.opacity ?? 1)),
    blur: Math.max(0, Math.min(40, layer.blur ?? 0)),
    dim: Math.max(0, Math.min(1, layer.dim ?? 0)),
  };
}

function resolveCardBackground(spec: ThemeSpec, disabled: boolean, opts: ResolveOptions): ResolvedCardBackground | null {
  if (disabled) return null;
  const cb = spec.style?.card_background;
  if (!cb) return null;
  const decl = (spec.assets ?? []).find((a) => a.id === cb.asset && a.kind === "image");
  if (!decl) return null;
  let url = "";
  if (opts.assetUrl) {
    const found = opts.assetUrl(spec.id, cb.asset);
    if (!found) return null;
    url = found;
  }
  return {
    asset: cb.asset,
    url,
    slice: Math.max(1, Math.min(128, cb.slice ?? 16)),
    tile: cb.tile === true,
    opacity: Math.max(0, Math.min(1, cb.opacity ?? 1)),
  };
}

function resolveGlass(blur: number, a11y: A11ySettings, accent: string): ResolvedGlass {
  const enabled = blur > 0 && !a11y.eink && !a11y.highContrast;
  if (!enabled) {
    return { enabled: false, blur: 0, panelOpacity: 1, material: "none" };
  }
  // More blur lets the panel be clearer while text stays legible on the theme bg.
  const panelOpacity = Math.round(Math.max(0.5, Math.min(0.88, 0.86 - blur * 0.012)) * 100) / 100;
  return {
    enabled: true,
    blur,
    panelOpacity,
    material: blur >= 12 ? "regular" : "clear",
    tint: accent,
  };
}

/** Resolves a theme spec (plus independent style slots) for rendering. */
export function resolveTheme(spec: ThemeSpec, opts: ResolveOptions): ResolvedTheme {
  const { mode, a11y } = opts;
  const picked = pickColors(spec, mode);
  const palette = resolvePalette(picked.colors, picked.dark, a11y.highContrast, a11y.eink);
  const visionGuard = a11y.highContrast || a11y.eink;

  // Independent player style slot: only contributes player_style + its own assets.
  const playerOwner = opts.playerSlot?.player_style ? opts.playerSlot : spec;
  let playerStyle = normalizePlayerStyle(playerOwner.player_style);
  if (playerStyle.background === "asset") {
    const id = playerStyle.background_asset ?? "";
    const decl = (playerOwner.assets ?? []).find((a) => a.id === id && a.kind === "image");
    let url = "";
    let missingBytes = false;
    if (decl && opts.assetUrl) {
      const found = opts.assetUrl(playerOwner.id, id);
      if (found) url = found;
      else missingBytes = true;
    }
    if (!decl || missingBytes) {
      playerStyle.background = "theme";
      playerStyle.background_asset = undefined;
    } else if (url) {
      playerStyle.backgroundAssetUrl = url;
    }
  } else {
    playerStyle.background_asset = undefined;
  }

  const lyricOwner = opts.lyricSlot?.lyric_style ? opts.lyricSlot : spec;
  let lyricStyle = normalizeLyricStyle(lyricOwner.lyric_style);
  if (lyricStyle.font_asset) {
    const id = lyricStyle.font_asset;
    const decl = (lyricOwner.assets ?? []).find((a) => a.id === id && a.kind === "font");
    if (!decl) {
      lyricStyle.font_asset = undefined;
    } else if (opts.fontFamily) {
      const family = opts.fontFamily(lyricOwner.id, id);
      if (family) lyricStyle.fontFamily = family;
      else lyricStyle.font_asset = undefined;
    }
  }

  if (visionGuard) {
    playerStyle = { ...playerStyle, palette: "theme" };
    lyricStyle = {
      ...lyricStyle,
      effect: "none",
      highlight: lyricStyle.highlight === "gradient" || lyricStyle.highlight === "word_sweep" ? "line" : lyricStyle.highlight,
    };
  }
  if (a11y.reduceMotion) {
    lyricStyle = { ...lyricStyle, effect: "none" };
  }
  if (a11y.eink) {
    playerStyle = { ...playerStyle, background: "theme", background_asset: undefined, backgroundAssetUrl: undefined };
  }

  const st = spec.style ?? {};
  const radius = st.sharp ? 0 : (st.radius ?? 10);
  const cardRadius = st.sharp ? 0 : (st.card_radius ?? Math.max(radius, 14));
  const borderWidth = Math.max(0, Math.min(4, st.border_width ?? 1));
  const shadow = Math.max(0, Math.min(4, st.shadow ?? 0.6));
  const blur = Math.max(0, Math.min(40, st.blur ?? 0));
  const effects = spec.effects ?? {};
  const effectOff = visionGuard || a11y.reduceMotion;
  const backgroundKind: EffectKind = effectOff ? "none" : (EFFECT_KINDS.includes(effects.background as EffectKind) ? (effects.background as EffectKind) : "none");

  const glass = resolveGlass(blur, a11y, palette.accent);
  const background = resolveBackground(spec, picked.dark ? "dark" : "light", visionGuard, opts);
  const cardBackground = resolveCardBackground(spec, visionGuard, opts);

  return {
    spec,
    mode: picked.dark ? "dark" : "light",
    palette,
    playerStyle,
    lyricStyle,
    typography: resolveTypography(spec, lyricStyle.fontFamily),
    radius,
    cardRadius,
    borderWidth,
    shadow,
    blur,
    recipes: resolveRecipes(spec.recipes),
    background,
    cardBackground,
    glass,
    effects: {
      background: backgroundKind,
      intensity: Math.max(0, Math.min(1, effects.intensity ?? 0.5)),
      coverGlow: effectOff ? false : effects.cover_glow === true,
    },
    motion: { reduced: a11y.reduceMotion, durationMs: a11y.reduceMotion ? 0 : 200 },
    eink: a11y.eink,
    highContrast: a11y.highContrast,
    reduceMotion: a11y.reduceMotion,
  };
}

/** Resolves a recipe slot into concrete tokens; falls back to the provided defaults when undeclared. */
export function recipeTokens(
  r: ResolvedTheme,
  slot: string,
  defaults?: { surface?: string; border?: string; text?: string; radius?: number; borderWidth?: number; padding?: number },
): {
  surface: string;
  border: string;
  text: string;
  radius: number;
  borderWidth: number;
  shadow: number;
  blur: number;
  padding: number;
  font: string;
} {
  const p = r.palette;
  const colorOf = (role: SurfaceRole | undefined, fallback: string): string => {
    switch (role) {
      case "bg": return p.bg;
      case "panel": return p.panel;
      case "panel2": return p.panel2;
      case "accent": return p.accent;
      case "accent2": return p.accent2;
      case "nav": return p.nav;
      case "track": return p.track;
      case "transparent": return "transparent";
      default: return fallback;
    }
  };
  const recipe = r.recipes[slot];
  const fontMap: Record<FontRole, string> = {
    ui: r.typography.ui,
    body: r.typography.body,
    title: r.typography.title,
    mono: r.typography.mono,
  };
  const baseSurface = defaults?.surface ?? p.panel;
  const baseRadius = defaults?.radius ?? r.cardRadius;
  const baseBorderWidth = defaults?.borderWidth ?? r.borderWidth;
  return {
    surface: colorOf(recipe?.surface, baseSurface),
    border: colorOf(recipe?.border, defaults?.border ?? p.line),
    text: colorOf(recipe?.text, defaults?.text ?? p.ink),
    radius: recipe?.radius ?? baseRadius,
    borderWidth: recipe?.borderWidth ?? baseBorderWidth,
    shadow: recipe?.shadow ?? r.shadow,
    blur: recipe?.blur ?? r.blur,
    padding: recipe?.padding ?? defaults?.padding ?? 16,
    font: recipe?.font ? fontMap[recipe.font] : r.typography.ui,
  };
}

function paletteVars(p: ResolvedPalette, radius: number): Record<string, string | number> {
  return {
    background: p.bg,
    foreground: p.ink,
    card: p.panel,
    "card-foreground": p.ink,
    popover: p.panel,
    "popover-foreground": p.ink,
    primary: p.accent,
    "primary-foreground": p.on_accent,
    secondary: p.panel2,
    "secondary-foreground": p.ink,
    muted: p.panel2,
    "muted-foreground": p.muted,
    accent: p.panel2,
    "accent-foreground": p.ink,
    border: p.line,
    input: p.line,
    ring: p.accent,
    destructive: "#d64541",
    "destructive-foreground": "#ffffff",
    sidebar: p.nav,
    "sidebar-foreground": p.nav_in,
    "sidebar-primary": p.accent,
    "sidebar-primary-foreground": p.on_accent,
    "sidebar-accent": p.nav2,
    "sidebar-accent-foreground": p.nav_in,
    "sidebar-border": p.nav_line,
    "sidebar-ring": p.accent,
    radius: `${radius}px`,
  };
}

/** Builds the nsh Theme for `setTheme`: both appearances are derived from the spec. */
export function toNshTheme(spec: ThemeSpec, a11y: A11ySettings): Theme {
  const lightPicked = pickColors(spec, "light");
  const darkPicked = pickColors(spec, "dark");
  const lightPalette = resolvePalette(lightPicked.colors, lightPicked.dark, a11y.highContrast, a11y.eink);
  const darkPalette = resolvePalette(darkPicked.colors, darkPicked.dark, a11y.highContrast, a11y.eink);
  const st = spec.style ?? {};
  const radius = st.sharp ? 0 : (st.radius ?? 10);
  return {
    cssVars: {
      theme: { radius: `${radius}px` },
      light: paletteVars(lightPalette, radius),
      dark: paletteVars(darkPalette, radius),
    },
  };
}

export function themeHasPlayerStyle(spec: ThemeSpec): boolean {
  return spec.player_style !== undefined;
}

export function themeHasLyricStyle(spec: ThemeSpec): boolean {
  return spec.lyric_style !== undefined;
}

/** Validates a standalone player_style object (remote style packages carry no assets). */
export function validatePlayerStyleObject(raw: unknown): { ok: boolean; errors: string[]; style?: PlayerStyle } {
  const errors: string[] = [];
  validatePlayerStyle(raw, errors, []);
  return errors.length > 0 ? { ok: false, errors } : { ok: true, errors: [], style: JSON.parse(JSON.stringify(raw)) as PlayerStyle };
}

/** Validates a standalone lyric_style object (remote style packages carry no assets). */
export function validateLyricStyleObject(raw: unknown): { ok: boolean; errors: string[]; style?: LyricStyle } {
  const errors: string[] = [];
  validateLyricStyle(raw, errors, []);
  return errors.length > 0 ? { ok: false, errors } : { ok: true, errors: [], style: JSON.parse(JSON.stringify(raw)) as LyricStyle };
}
