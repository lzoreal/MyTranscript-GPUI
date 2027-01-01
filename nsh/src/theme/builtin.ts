// Built-in MyTranscript theme.json (schema v2) presets, ported from src/theme/presets.rs and docs/THEME.md.
import type { ThemeSpec } from "./types";

export const DEFAULT_THEME_ID = "builtin-prototype";

export const BUILTIN_THEMES: ThemeSpec[] = [
  {
    "schema": 2,
    "id": "builtin-prototype",
    "name": "纸感",
    "author": "MyTranscript",
    "readonly": false,
    "light": {
      "bg": "#f5f6fb",
      "panel": "#ffffff",
      "panel2": "#f8f9fd",
      "ink": "#17213b",
      "soft": "#4b5770",
      "muted": "#55617a",
      "dim": "#636f89",
      "bright": "#0d1730",
      "line": "#dfe4ef",
      "line2": "#e9edf5",
      "accent": "#6558ee",
      "accent2": "#887bff",
      "accent_ink": "#6558ee",
      "on_accent": "#ffffff",
      "track": "#dce1ec",
      "coverbg": "#e8ecf5",
      "nav": "#11172b",
      "nav2": "#1b2440",
      "nav_in": "#ffffff",
      "nav_muted": "#aab4d0",
      "nav_line": "#ffffff1f"
    },
    "dark": {
      "bg": "#12141b",
      "panel": "#1b1e29",
      "panel2": "#232736",
      "ink": "#eef0f8",
      "soft": "#cfd4e4",
      "muted": "#a3aabf",
      "dim": "#858ca3",
      "bright": "#ffffff",
      "line": "#2d3245",
      "line2": "#232737",
      "accent": "#877df2",
      "accent2": "#a59bff",
      "accent_ink": "#877df2",
      "on_accent": "#000000",
      "track": "#2c3143",
      "coverbg": "#232837",
      "nav": "#0c0e15",
      "nav2": "#151824",
      "nav_in": "#ffffff",
      "nav_muted": "#8e96ae",
      "nav_line": "#ffffff1a"
    },
    "style": {
      "radius": 12,
      "card_radius": 18,
      "shadow": 0.6,
      "serif": true
    },
    "layout": {
      "shell": "side",
      "home": "ledger",
      "library": "grid",
      "player": "dock",
      "transcript": "flow",
      "settings": "sidebar"
    },
    "effects": {
      "background": "none",
      "intensity": 0.5,
      "cover_glow": false
    },
    "player_style": {
      "archetype": "cover",
      "cover": "square",
      "controls": [
        "prev",
        "play",
        "next",
        "like"
      ],
      "progress": "line",
      "palette": "theme",
      "background": "theme"
    },
    "lyric_style": {
      "layout": "paper",
      "align": "center",
      "highlight": "line",
      "effect": "none"
    }
  },
  {
    "schema": 2,
    "id": "builtin-apple",
    "name": "苹果播客",
    "author": "MyTranscript",
    "readonly": false,
    "light": {
      "bg": "#f5f5f7",
      "panel": "#ffffff",
      "panel2": "#fbfbfd",
      "ink": "#1d1d1f",
      "soft": "#3a3a3c",
      "muted": "#5f5f64",
      "dim": "#6e6e73",
      "bright": "#000000",
      "line": "#d2d2d7",
      "line2": "#e8e8ed",
      "accent": "#7d2bbd",
      "accent2": "#9b4bd6",
      "accent_ink": "#7d2bbd",
      "on_accent": "#ffffff",
      "track": "#e5e5ea",
      "coverbg": "#ececf0",
      "nav": "#ffffff",
      "nav2": "#f5f5f7",
      "nav_in": "#1d1d1f",
      "nav_muted": "#6e6e73",
      "nav_line": "#0000001a"
    },
    "dark": {
      "bg": "#12141b",
      "panel": "#1b1e29",
      "panel2": "#232736",
      "ink": "#eef0f8",
      "soft": "#cfd4e4",
      "muted": "#a3aabf",
      "dim": "#858ca3",
      "bright": "#ffffff",
      "line": "#2d3245",
      "line2": "#232737",
      "accent": "#9a5acc",
      "accent2": "#b376e0",
      "accent_ink": "#9a5acc",
      "on_accent": "#000000",
      "track": "#2c3143",
      "coverbg": "#232837",
      "nav": "#0c0e15",
      "nav2": "#151824",
      "nav_in": "#ffffff",
      "nav_muted": "#8e96ae",
      "nav_line": "#ffffff1a"
    },
    "style": {
      "radius": 12,
      "card_radius": 16,
      "shadow": 0.5,
      "serif": false
    },
    "layout": {
      "shell": "side",
      "home": "ledger",
      "library": "grid",
      "player": "dock",
      "transcript": "flow",
      "settings": "sidebar"
    },
    "effects": {
      "background": "none",
      "intensity": 0.5,
      "cover_glow": false
    },
    "player_style": {
      "archetype": "cover",
      "cover": "square",
      "controls": [
        "prev",
        "play",
        "next",
        "queue"
      ],
      "progress": "line",
      "palette": "theme",
      "background": "theme"
    },
    "lyric_style": {
      "layout": "scroll",
      "align": "center",
      "highlight": "word",
      "effect": "none"
    }
  },
  {
    "schema": 2,
    "id": "builtin-spotify",
    "name": "Spotify",
    "author": "MyTranscript",
    "readonly": false,
    "light": {
      "bg": "#f6f6f2",
      "panel": "#ffffff",
      "panel2": "#efefeb",
      "ink": "#191a1c",
      "soft": "#3d4046",
      "muted": "#5f636b",
      "dim": "#7d828b",
      "bright": "#000000",
      "line": "#dadbd7",
      "line2": "#e9eae6",
      "accent": "#147e39",
      "accent2": "#159643",
      "accent_ink": "#147e39",
      "on_accent": "#ffffff",
      "track": "#dcddd9",
      "coverbg": "#ececea",
      "nav": "#fbfbfa",
      "nav2": "#f1f1ee",
      "nav_in": "#1a1b1c",
      "nav_muted": "#6b6e74",
      "nav_line": "#00000018"
    },
    "dark": {
      "bg": "#121212",
      "panel": "#181818",
      "panel2": "#1f1f1f",
      "ink": "#ffffff",
      "soft": "#e8e8e8",
      "muted": "#b3b3b3",
      "dim": "#a7a7a7",
      "bright": "#ffffff",
      "line": "#2a2a2a",
      "line2": "#1f1f1f",
      "accent": "#1db954",
      "accent2": "#1ed760",
      "accent_ink": "#1db954",
      "on_accent": "#000000",
      "track": "#2a2a2a",
      "coverbg": "#282828",
      "nav": "#000000",
      "nav2": "#0a0a0a",
      "nav_in": "#ffffff",
      "nav_muted": "#b3b3b3",
      "nav_line": "#ffffff14"
    },
    "style": {
      "radius": 8,
      "card_radius": 12,
      "shadow": 0.4,
      "serif": false
    },
    "layout": {
      "shell": "side",
      "home": "ledger",
      "library": "grid",
      "player": "dock",
      "transcript": "flow",
      "settings": "sidebar"
    },
    "effects": {
      "background": "none",
      "intensity": 0.5,
      "cover_glow": false
    },
    "player_style": {
      "archetype": "cover",
      "cover": "square",
      "controls": [
        "prev",
        "play",
        "next",
        "shuffle",
        "repeat",
        "like"
      ],
      "progress": "line",
      "palette": "cover",
      "background": "theme"
    },
    "lyric_style": {
      "layout": "scroll",
      "align": "center",
      "highlight": "line",
      "effect": "none"
    }
  },
  {
    "schema": 2,
    "id": "builtin-console",
    "name": "播控台",
    "author": "MyTranscript",
    "readonly": false,
    "light": {
      "bg": "#f6f6f2",
      "panel": "#ffffff",
      "panel2": "#efefeb",
      "ink": "#191a1c",
      "soft": "#3d4046",
      "muted": "#5f636b",
      "dim": "#7d828b",
      "bright": "#000000",
      "line": "#dadbd7",
      "line2": "#e9eae6",
      "accent": "#8c6927",
      "accent2": "#89382a",
      "accent_ink": "#8c6927",
      "on_accent": "#ffffff",
      "track": "#dcddd9",
      "coverbg": "#ececea",
      "nav": "#fbfbfa",
      "nav2": "#f1f1ee",
      "nav_in": "#1a1b1c",
      "nav_muted": "#6b6e74",
      "nav_line": "#00000018"
    },
    "dark": {
      "bg": "#0f1112",
      "panel": "#161a1b",
      "panel2": "#1b2122",
      "ink": "#e9e7df",
      "soft": "#cfccc2",
      "muted": "#9aa2a1",
      "dim": "#7c8584",
      "bright": "#fbf9f2",
      "line": "#2b3132",
      "line2": "#212728",
      "accent": "#d8a33c",
      "accent2": "#c4503c",
      "accent_ink": "#d8a33c",
      "on_accent": "#0f1112",
      "track": "#2b3132",
      "coverbg": "#101415",
      "nav": "#121617",
      "nav2": "#121617",
      "nav_in": "#e9e7df",
      "nav_muted": "#9aa2a1",
      "nav_line": "#2b3132"
    },
    "style": {
      "radius": 0,
      "card_radius": 4,
      "shadow": 0.3,
      "sharp": true,
      "serif": false
    },
    "layout": {
      "shell": "side",
      "home": "ledger",
      "library": "grid",
      "player": "dock",
      "transcript": "flow",
      "settings": "sidebar"
    },
    "effects": {
      "background": "none",
      "intensity": 0.5,
      "cover_glow": false
    },
    "player_style": {
      "archetype": "minimal",
      "cover": "hidden",
      "controls": [
        "shuffle",
        "prev",
        "play",
        "next",
        "repeat",
        "like",
        "queue"
      ],
      "progress": "waveform",
      "palette": "theme",
      "background": "theme"
    },
    "lyric_style": {
      "layout": "focus",
      "align": "left",
      "highlight": "word_sweep",
      "effect": "glow",
      "effect_intensity": 0.35,
      "sizes": {
        "current": 1.2,
        "other": 0.95
      }
    }
  },
  {
    "schema": 2,
    "id": "builtin-pack-folia-poster",
    "name": "海报墙",
    "author": "MyTranscript",
    "readonly": false,
    "light": {
      "bg": "#f6f6f2",
      "panel": "#ffffff",
      "panel2": "#efefeb",
      "ink": "#191a1c",
      "soft": "#3d4046",
      "muted": "#5f636b",
      "dim": "#7d828b",
      "bright": "#000000",
      "line": "#dadbd7",
      "line2": "#e9eae6",
      "accent": "#b64233",
      "accent2": "#64615c",
      "accent_ink": "#b64233",
      "on_accent": "#ffffff",
      "track": "#dcddd9",
      "coverbg": "#ececea",
      "nav": "#fbfbfa",
      "nav2": "#f1f1ee",
      "nav_in": "#1a1b1c",
      "nav_muted": "#6b6e74",
      "nav_line": "#00000018"
    },
    "dark": {
      "bg": "#070708",
      "panel": "#ffffff0b",
      "panel2": "#ffffff12",
      "ink": "#f7f4ee",
      "soft": "#e6e0d6",
      "muted": "#f7f4ee9e",
      "dim": "#f7f4ee61",
      "bright": "#ffffff",
      "line": "#ffffff1a",
      "line2": "#ffffff0e",
      "accent": "#fd5c47",
      "accent2": "#8f8b84",
      "accent_ink": "#fd5c47",
      "on_accent": "#0b0b0c",
      "track": "#ffffff14",
      "coverbg": "#101014",
      "nav": "#00000000",
      "nav2": "#ffffff0a",
      "nav_in": "#f7f4ee",
      "nav_muted": "#f7f4ee8a",
      "nav_line": "#ffffff14"
    },
    "style": {
      "radius": 20,
      "card_radius": 24,
      "shadow": 0.8,
      "serif": false
    },
    "layout": {
      "shell": "side",
      "home": "spotlight",
      "library": "grid",
      "player": "stage",
      "transcript": "focus",
      "settings": "cards"
    },
    "effects": {
      "background": "glow",
      "intensity": 0.35,
      "cover_glow": true
    },
    "player_style": {
      "archetype": "poster",
      "cover": "square",
      "controls": [
        "like",
        "prev",
        "play",
        "next",
        "queue"
      ],
      "progress": "segmented",
      "palette": "cover",
      "background": "cover_blur"
    },
    "lyric_style": {
      "layout": "split",
      "align": "left",
      "highlight": "gradient",
      "effect": "glow",
      "effect_intensity": 0.3,
      "sizes": {
        "current": 1.3,
        "other": 0.95
      }
    }
  },
  {
    "schema": 2,
    "id": "night-study",
    "name": "夜读",
    "author": "MyTranscript",
    "readonly": false,
    "light": {
      "bg": "#f6f3ec",
      "panel": "#fffdf8",
      "ink": "#1c1a16",
      "accent": "#7a4b12"
    },
    "dark": {
      "bg": "#14120f",
      "panel": "#1d1a16",
      "ink": "#efe9dc",
      "accent": "#d8a35a"
    },
    "style": {
      "radius": 10,
      "card_radius": 16,
      "border_width": 1,
      "shadow": 0.8,
      "blur": 0,
      "serif": true,
      "sharp": false,
      "font_ui": "Segoe UI",
      "font_body": "Georgia",
      "font_title": "Georgia",
      "font_mono": "Consolas"
    },
    "layout": {
      "shell": "side",
      "home": "editorial",
      "library": "list",
      "player": "stage",
      "transcript": "paper",
      "settings": "cards",
      "home_modules": [
        "hero",
        "search",
        "continue",
        "latest",
        "shows",
        "picks"
      ],
      "library_modules": [
        "search",
        "tabs",
        "groups",
        "shows",
        "episodes"
      ]
    },
    "effects": {
      "background": "glow",
      "intensity": 0.3,
      "cover_glow": true
    },
    "player_style": {
      "archetype": "vinyl",
      "cover": "disc",
      "controls": [
        "prev",
        "play",
        "next",
        "shuffle",
        "repeat",
        "like",
        "queue"
      ],
      "progress": "waveform",
      "palette": "cover",
      "background": "cover_blur"
    },
    "lyric_style": {
      "layout": "focus",
      "align": "center",
      "highlight": "word_sweep",
      "effect": "snow",
      "effect_intensity": 0.6,
      "sizes": {
        "current": 1.25,
        "other": 1.0
      }
    },
    "assets": []
  }
];

// Runtime v2 enrichment (glass blur, recipes, effects) merged onto the six presets without
// changing their colors, player archetypes or lyric layouts.
const BUILTIN_EXTRAS: Record<string, Partial<ThemeSpec>> = {
  "builtin-prototype": {
    style: { radius: 12, card_radius: 18, shadow: 0.6, serif: true, blur: 0, border_width: 1 },
    recipes: {
      panel: { surface: "panel", border: "panel2", radius: 18, padding: 18, font: "body" },
      card: { surface: "panel", border: "panel2", radius: 18, padding: 12, font: "body" },
      chip: { surface: "panel2", text: "accent", radius: 24 },
      button: { surface: "accent", text: "panel", radius: 24 },
    },
  },
  "builtin-apple": {
    style: { radius: 12, card_radius: 16, shadow: 0.5, serif: false, blur: 16, border_width: 1 },
    recipes: {
      panel: { surface: "panel", border: "panel2", radius: 16, blur: 16, padding: 20 },
      card: { surface: "panel", border: "panel2", radius: 16, padding: 14 },
      button: { surface: "accent", text: "panel", radius: 24 },
    },
    lyric_style: { layout: "scroll", align: "center", highlight: "word", effect: "glow", effect_intensity: 0.35 },
  },
  "builtin-spotify": {
    style: { radius: 10, card_radius: 14, shadow: 0.5, serif: false, blur: 0, border_width: 1 },
    recipes: {
      card: { surface: "panel2", border: "panel2", radius: 14, padding: 14 },
      chip: { surface: "panel2", text: "accent", radius: 24 },
      button: { surface: "accent", text: "panel", radius: 24 },
    },
  },
  "builtin-console": {
    style: { radius: 8, card_radius: 12, shadow: 0.8, serif: false, blur: 8, border_width: 1 },
    recipes: {
      panel: { surface: "panel", border: "panel2", radius: 12, blur: 8, padding: 16 },
      chip: { surface: "panel2", text: "panel", radius: 6 },
      button: { surface: "accent", text: "panel", radius: 6 },
      input: { surface: "panel2", border: "panel2", radius: 8 },
    },
    effects: { background: "scanlines", intensity: 0.3, cover_glow: false },
  },
  "builtin-pack-folia-poster": {
    recipes: {
      card: { surface: "panel", border: "panel2", radius: 16, padding: 16 },
      overlay: { surface: "bg", text: "bg", radius: 16 },
    },
  },
  "night-study": {
    recipes: {
      panel: { surface: "panel", border: "panel2", radius: 16, padding: 20 },
      card: { surface: "panel2", radius: 14, padding: 12 },
    },
  },
};

for (const spec of BUILTIN_THEMES) {
  const extra = BUILTIN_EXTRAS[spec.id];
  if (!extra) continue;
  if (extra.style) spec.style = { ...spec.style, ...extra.style };
  if (extra.recipes) spec.recipes = extra.recipes;
  if (extra.effects) spec.effects = { ...spec.effects, ...extra.effects };
  if (extra.lyric_style) spec.lyric_style = { ...spec.lyric_style, ...extra.lyric_style };
}
