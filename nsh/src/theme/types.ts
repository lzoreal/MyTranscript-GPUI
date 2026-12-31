// MyTranscript theme.json schema v1/v2 domain model (mirrors crates/mt-core/src/theme).
// Theme packages stay declarative: no CSS, HTML or scripts.

export type ThemeMode = "light" | "dark";

export interface ThemeColors {
  bg: string;
  panel: string;
  panel2?: string;
  ink: string;
  soft?: string;
  muted?: string;
  dim?: string;
  bright?: string;
  line?: string;
  line2?: string;
  accent: string;
  accent2?: string;
  accent_ink?: string;
  on_accent?: string;
  track?: string;
  coverbg?: string;
  nav?: string;
  nav2?: string;
  nav_in?: string;
  nav_muted?: string;
  nav_line?: string;
}

export interface ThemeStyle {
  radius?: number;
  card_radius?: number;
  border_width?: number;
  shadow?: number;
  blur?: number;
  serif?: boolean;
  sharp?: boolean;
  font_ui?: string;
  font_body?: string;
  font_title?: string;
  font_mono?: string;
  card_background?: { asset?: string; slice?: number; tile?: boolean; opacity?: number };
}

export interface ThemeLayout {
  shell?: "side" | "top";
  home?: string;
  library?: string;
  player?: string;
  transcript?: string;
  settings?: string;
  home_modules?: string[];
  library_modules?: string[];
}

export interface ThemeEffects {
  background?: "none" | "glow" | "scanlines" | "grain" | "ripple";
  intensity?: number;
  cover_glow?: boolean;
}

export interface ThemeRecipe {
  surface?: string;
  border?: string;
  text?: string;
  radius?: number;
  border_width?: number;
  shadow?: number;
  blur?: number;
  padding?: number;
  font?: "ui" | "body" | "title" | "mono";
}

export interface ThemeBackground {
  light?: { asset?: string; fit?: string; opacity?: number; blur?: number; dim?: number; tile?: boolean };
  dark?: { asset?: string; fit?: string; opacity?: number; blur?: number; dim?: number; tile?: boolean };
}

export type PlayerControl = "prev" | "play" | "next" | "shuffle" | "repeat" | "like" | "queue";

export interface PlayerStyle {
  archetype?: "cover" | "vinyl" | "poster" | "minimal";
  cover?: "square" | "circle" | "disc" | "hidden";
  controls?: PlayerControl[];
  progress?: "line" | "waveform" | "segmented" | "hidden";
  palette?: "theme" | "cover";
  background?: "theme" | "cover_blur" | "asset";
  background_asset?: string;
}

export interface LyricStyle {
  layout?: "scroll" | "focus" | "split" | "paper";
  align?: "center" | "left";
  font_asset?: string;
  highlight?: "line" | "word" | "word_sweep" | "gradient";
  effect?: "none" | "glow" | "snow" | "sand" | "ripple" | "wave";
  effect_intensity?: number;
  sizes?: { current?: number; other?: number };
}

export interface ThemeAsset {
  id: string;
  kind: "image" | "font";
  path: string;
  bytes?: number;
  sha256?: string;
}

export interface ThemeSpec {
  schema: 1 | 2;
  id: string;
  name: string;
  author?: string;
  readonly?: boolean;
  light?: ThemeColors;
  dark?: ThemeColors;
  style?: ThemeStyle;
  layout?: ThemeLayout;
  effects?: ThemeEffects;
  recipes?: Record<string, ThemeRecipe>;
  background?: ThemeBackground;
  player_style?: PlayerStyle;
  lyric_style?: LyricStyle;
  assets?: ThemeAsset[];
}

export interface ResolvedPalette {
  bg: string;
  panel: string;
  panel2: string;
  ink: string;
  soft: string;
  muted: string;
  dim: string;
  bright: string;
  line: string;
  line2: string;
  accent: string;
  accent2: string;
  accent_ink: string;
  on_accent: string;
  track: string;
  coverbg: string;
  nav: string;
  nav2: string;
  nav_in: string;
  nav_muted: string;
  nav_line: string;
}

export interface ResolvedPlayerStyle {
  archetype: "cover" | "vinyl" | "poster" | "minimal";
  cover: "square" | "circle" | "disc" | "hidden";
  controls: PlayerControl[];
  progress: "line" | "waveform" | "segmented" | "hidden";
  palette: "theme" | "cover";
  background: "theme" | "cover_blur" | "asset";
  background_asset?: string;
}

export interface ResolvedLyricStyle {
  layout: "scroll" | "focus" | "split" | "paper";
  align: "center" | "left";
  font_asset?: string;
  highlight: "line" | "word" | "word_sweep" | "gradient";
  effect: "none" | "glow" | "snow" | "sand" | "ripple" | "wave";
  effect_intensity: number;
  sizes: { current: number; other: number };
}

export interface Typography {
  ui: string;
  title: string;
  body: string;
  mono: string;
  serif: boolean;
}

export interface ResolvedTheme {
  spec: ThemeSpec;
  mode: ThemeMode;
  palette: ResolvedPalette;
  playerStyle: ResolvedPlayerStyle;
  lyricStyle: ResolvedLyricStyle;
  typography: Typography;
  radius: number;
  cardRadius: number;
  shadow: number;
  effects: { background: string; intensity: number; coverGlow: boolean };
  eink: boolean;
  highContrast: boolean;
  reduceMotion: boolean;
}

export interface A11ySettings {
  highContrast: boolean;
  eink: boolean;
  fontScale: number;
  reduceMotion: boolean;
}
