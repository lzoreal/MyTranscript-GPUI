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

export type SurfaceRole = "bg" | "panel" | "panel2" | "accent" | "accent2" | "nav" | "track" | "transparent";
export type FontRole = "ui" | "body" | "title" | "mono";
export type BackgroundFit = "cover" | "contain" | "stretch" | "tile";
export type EffectKind = "none" | "glow" | "scanlines" | "grain" | "ripple";
export type ShellLayout = "side" | "top";
export type HomeLayout = "ledger" | "editorial" | "shelf" | "console" | "spotlight" | "terminal" | "glass";
export type LibraryLayout = "grid" | "list" | "console" | "spotlight" | "terminal" | "glass";
export type PlayerLayout = "dock" | "stage" | "split" | "minimal";
export type TranscriptLayout = "flow" | "split" | "focus" | "paper";
export type SettingsLayout = "sidebar" | "tabs" | "cards";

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
  card_background?: { asset: string; slice?: number; tile?: boolean; opacity?: number };
}

export interface ThemeLayout {
  shell?: ShellLayout;
  home?: HomeLayout;
  library?: LibraryLayout;
  player?: PlayerLayout;
  transcript?: TranscriptLayout;
  settings?: SettingsLayout;
  home_modules?: string[];
  library_modules?: string[];
}

export interface ThemeEffects {
  background?: EffectKind;
  intensity?: number;
  cover_glow?: boolean;
}

export interface ThemeRecipe {
  surface?: SurfaceRole;
  border?: SurfaceRole;
  text?: SurfaceRole;
  radius?: number;
  border_width?: number;
  shadow?: number;
  blur?: number;
  padding?: number;
  font?: FontRole;
}

export interface BackgroundLayer {
  asset: string;
  fit?: BackgroundFit;
  opacity?: number;
  blur?: number;
  dim?: number;
}

export interface ThemeBackground {
  light?: BackgroundLayer;
  dark?: BackgroundLayer;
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
  backgroundAssetUrl?: string;
}

export interface ResolvedLyricStyle {
  layout: "scroll" | "focus" | "split" | "paper";
  align: "center" | "left";
  font_asset?: string;
  fontFamily?: string;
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

export interface ResolvedRecipe {
  slot: string;
  surface?: SurfaceRole;
  border?: SurfaceRole;
  text?: SurfaceRole;
  radius?: number;
  borderWidth?: number;
  shadow?: number;
  blur?: number;
  padding?: number;
  font?: FontRole;
}

export interface ResolvedBackground {
  asset: string;
  url: string;
  fit: BackgroundFit;
  opacity: number;
  blur: number;
  dim: number;
}

export interface ResolvedCardBackground {
  asset: string;
  url: string;
  slice: number;
  tile: boolean;
  opacity: number;
}

/** Glass material tokens derived from style.blur and the a11y guardrails. */
export interface ResolvedGlass {
  enabled: boolean;
  /** Backdrop blur radius in points (0 when disabled). */
  blur: number;
  /** Alpha applied to panel surfaces over the backdrop (1 when disabled). */
  panelOpacity: number;
  /** Optional system glass material hint for supporting platforms. */
  material: "none" | "regular" | "clear";
  tint?: string;
}

export interface ResolvedMotion {
  reduced: boolean;
  /** Transition duration in ms; 0 when the user asked for reduced motion. */
  durationMs: number;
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
  borderWidth: number;
  shadow: number;
  blur: number;
  recipes: Record<string, ResolvedRecipe>;
  background: ResolvedBackground | null;
  cardBackground: ResolvedCardBackground | null;
  glass: ResolvedGlass;
  effects: { background: EffectKind; intensity: number; coverGlow: boolean };
  motion: ResolvedMotion;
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
