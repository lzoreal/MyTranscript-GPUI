// Theme validation + runtime resolution: theme.json v2 -> ResolvedTheme -> nsh Theme tokens.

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
  LyricStyle,
  PlayerControl,
  PlayerStyle,
  ResolvedLyricStyle,
  ResolvedPalette,
  ResolvedPlayerStyle,
  ResolvedTheme,
  ThemeColors,
  ThemeMode,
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

const ID_RE = /^[A-Za-z0-9][A-Za-z0-9._-]{1,63}$/;

export interface ValidationResult {
  ok: boolean;
  errors: string[];
  spec?: ThemeSpec;
}

function validateColors(raw: any, label: string, errors: string[]) {
  if (!raw || typeof raw !== "object") {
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

function validatePlayerStyle(ps: any, errors: string[]) {
  if (!ps || typeof ps !== "object") {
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
        if (seen.has(c)) errors.push(`player_style.controls 重复项 ${String(c)}`);
        seen.add(c);
      }
      if (!seen.has("play")) errors.push("player_style.controls 必须包含 play");
    }
  }
  if (ps.background === "asset" && typeof ps.background_asset !== "string") {
    errors.push("player_style.background=asset 需要 background_asset");
  }
}

function validateLyricStyle(ls: any, errors: string[]) {
  if (!ls || typeof ls !== "object") {
    errors.push("lyric_style 不是对象");
    return;
  }
  if (ls.layout !== undefined && !LYRIC_LAYOUTS.includes(ls.layout)) errors.push("lyric_style.layout 非法");
  if (ls.align !== undefined && !LYRIC_ALIGNS.includes(ls.align)) errors.push("lyric_style.align 非法");
  if (ls.highlight !== undefined && !LYRIC_HIGHLIGHTS.includes(ls.highlight)) errors.push("lyric_style.highlight 非法");
  if (ls.effect !== undefined && !LYRIC_EFFECTS.includes(ls.effect)) errors.push("lyric_style.effect 非法");
  if (ls.effect_intensity !== undefined && !(typeof ls.effect_intensity === "number" && ls.effect_intensity >= 0 && ls.effect_intensity <= 1)) {
    errors.push("lyric_style.effect_intensity 超出 0..1");
  }
  if (ls.sizes) {
    for (const k of ["current", "other"] as const) {
      const v = ls.sizes[k];
      if (v !== undefined && !(typeof v === "number" && v >= 0.5 && v <= 2.5)) {
        errors.push(`lyric_style.sizes.${k} 超出 0.5..2.5`);
      }
    }
  }
}

/** Validates a parsed theme.json payload against the schema v1/v2 contract. */
export function validateThemeSpec(raw: unknown): ValidationResult {
  const errors: string[] = [];
  if (!raw || typeof raw !== "object" || Array.isArray(raw)) {
    return { ok: false, errors: ["主题必须是 JSON 对象"] };
  }
  const obj = raw as Record<string, any>;
  if (obj.schema !== 1 && obj.schema !== 2) errors.push("schema 只能是 1 或 2");
  if (typeof obj.id !== "string" || !ID_RE.test(obj.id)) errors.push("id 需为 2–64 位字母数字 . _ -");
  if (typeof obj.name !== "string" || obj.name.trim().length === 0) errors.push("name 不能为空");
  if (obj.readonly !== undefined && typeof obj.readonly !== "boolean") errors.push("readonly 必须是布尔值");
  if (!obj.light && !obj.dark) errors.push("light 与 dark 至少给一套");
  if (obj.light) validateColors(obj.light, "light", errors);
  if (obj.dark) validateColors(obj.dark, "dark", errors);
  if (obj.schema === 1 && (obj.player_style !== undefined || obj.lyric_style !== undefined)) {
    errors.push("schema 1 不得携带 player_style / lyric_style（请升级到 schema 2）");
  }
  if (obj.schema === 2) {
    if (obj.player_style !== undefined) validatePlayerStyle(obj.player_style, errors);
    if (obj.lyric_style !== undefined) validateLyricStyle(obj.lyric_style, errors);
  }
  if (errors.length > 0) return { ok: false, errors };
  const spec: ThemeSpec = JSON.parse(JSON.stringify(raw));
  if (spec.style?.sharp) spec.style.radius = 0;
  return { ok: true, errors: [], spec };
}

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
  if (ls.effect_intensity !== undefined) out.effect_intensity = ls.effect_intensity;
  if (ls.sizes) {
    out.sizes = {
      current: ls.sizes.current ?? DEFAULT_LYRIC_STYLE.sizes.current,
      other: ls.sizes.other ?? DEFAULT_LYRIC_STYLE.sizes.other,
    };
  }
  return out;
}

function pickColors(spec: ThemeSpec, mode: ThemeMode): { colors: ThemeColors; dark: boolean } {
  if (spec[mode]) return { colors: spec[mode] as ThemeColors, dark: mode === "dark" };
  const fallbackMode: ThemeMode = spec.dark ? "dark" : "light";
  return { colors: spec[fallbackMode] as ThemeColors, dark: fallbackMode === "dark" };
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
  p.nav_in = colors.nav_in ?? (dark || luminanceOf(p.nav) < 0.5 ? "#ffffff" : "#111111");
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
    p.bright = luminanceOf(p.bg) > 0.5 ? "#000000" : "#ffffff";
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

function luminanceOf(color: string): number {
  // local copy to avoid importing parseColor twice in hot path
  let s = color.replace("#", "");
  if (s.length === 3) s = s.split("").map((c) => c + c).join("");
  if (s.length < 6) return 1;
  const r = parseInt(s.slice(0, 2), 16) / 255;
  const g = parseInt(s.slice(2, 4), 16) / 255;
  const b = parseInt(s.slice(4, 6), 16) / 255;
  const f = (v: number) => (v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4));
  return 0.2126 * f(r) + 0.7152 * f(g) + 0.0722 * f(b);
}

function resolveTypography(spec: ThemeSpec): Typography {
  const st = spec.style ?? {};
  const serif = st.serif === true;
  const sans = "'Segoe UI', 'PingFang SC', 'Noto Sans SC', 'Microsoft YaHei', sans-serif";
  const serifFallback = "Georgia, 'Songti SC', 'Noto Serif SC', serif";
  const mono = "Consolas, 'Cascadia Mono', 'SFMono-Regular', monospace";
  const stack = (name: string | undefined, fallback: string) =>
    name && name.trim() ? `'${name.replace(/'/g, "")}', ${fallback}` : fallback;
  return {
    ui: stack(st.font_ui, sans),
    title: stack(st.font_title, serif ? serifFallback : sans),
    body: stack(st.font_body, serif ? serifFallback : sans),
    mono: stack(st.font_mono, mono),
    serif,
  };
}

export interface ResolveOptions {
  mode: ThemeMode;
  a11y: A11ySettings;
  playerSlot?: ThemeSpec | null;
  lyricSlot?: ThemeSpec | null;
}

/** Resolves a theme spec (plus independent style slots) for rendering. */
export function resolveTheme(spec: ThemeSpec, opts: ResolveOptions): ResolvedTheme {
  const { mode, a11y } = opts;
  const picked = pickColors(spec, mode);
  const palette = resolvePalette(picked.colors, picked.dark, a11y.highContrast, a11y.eink);

  let playerStyle = normalizePlayerStyle(spec.player_style);
  if (opts.playerSlot?.player_style) {
    // Slot only contributes its own player_style; colors and layout stay with the active theme.
    playerStyle = normalizePlayerStyle(opts.playerSlot.player_style);
    const slotAssets = opts.playerSlot.assets ?? [];
    if (playerStyle.background === "asset") {
      const okAsset = slotAssets.some((a) => a.id === playerStyle.background_asset && a.kind === "image");
      if (!okAsset) {
        playerStyle.background = "theme";
        playerStyle.background_asset = undefined;
      }
    }
  } else if (playerStyle.background === "asset") {
    const okAsset = (spec.assets ?? []).some((a) => a.id === playerStyle.background_asset && a.kind === "image");
    if (!okAsset) {
      playerStyle.background = "theme";
      playerStyle.background_asset = undefined;
    }
  }

  let lyricStyle = normalizeLyricStyle(spec.lyric_style);
  if (opts.lyricSlot?.lyric_style) {
    lyricStyle = normalizeLyricStyle(opts.lyricSlot.lyric_style);
  }

  if (a11y.highContrast || a11y.eink) {
    playerStyle = { ...playerStyle, palette: "theme" };
    lyricStyle = {
      ...lyricStyle,
      effect: "none",
      highlight: lyricStyle.highlight === "gradient" ? "line" : lyricStyle.highlight,
    };
  }
  if (a11y.eink) {
    playerStyle = { ...playerStyle, background: "theme", background_asset: undefined, progress: playerStyle.progress };
  }

  const st = spec.style ?? {};
  const radius = st.sharp ? 0 : (st.radius ?? 10);
  const cardRadius = st.sharp ? 0 : (st.card_radius ?? Math.max(radius, 14));
  const shadow = st.shadow ?? 0.6;
  const effects = spec.effects ?? {};

  return {
    spec,
    mode: picked.dark ? "dark" : "light",
    palette,
    playerStyle,
    lyricStyle,
    typography: resolveTypography(spec),
    radius,
    cardRadius,
    shadow,
    effects: {
      background: a11y.eink || a11y.highContrast ? "none" : (effects.background ?? "none"),
      intensity: effects.intensity ?? 0.5,
      coverGlow: a11y.eink || a11y.highContrast ? false : effects.cover_glow === true,
    },
    eink: a11y.eink,
    highContrast: a11y.highContrast,
    reduceMotion: a11y.reduceMotion,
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
