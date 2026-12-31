import { expect, test } from "nsh/test";
import { BUILTIN_THEMES } from "./src/theme/builtin";
import {
  DEFAULT_A11Y,
  contrastRatio,
  recipeTokens,
  resolveTheme,
  toNshTheme,
  validateLyricStyleObject,
  validatePlayerStyleObject,
  validateThemeSpec,
} from "./src/theme/runtime";
import { base64Decode, base64Encode, buildStoredAsset, sha256Hex, type ThemeAssetMap } from "./src/theme/assets";
import { buildThemePackage, parseThemeFile, parseThemeText, serializeThemeJson } from "./src/theme/package";
import { isZipBytes, readZip, writeZip } from "./src/theme/zip";
import { DEFAULT_THEME_REPO, normalizeRepoInput, normalizeRepoUrl, repoMirrors } from "./src/repos/repoUrls";
import {
  extractPreviewImageBytes,
  mergeGalleryCatalogs,
  parseGalleryCatalog,
  parseRemoteLyricStyle,
  parseRemotePlayerStyle,
} from "./src/repos/gallery";

const PNG_B64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";
const FONT_BYTES = new Uint8Array([0x00, 0x01, 0x00, 0x00, 0x00, 0x01, 0x02, 0x03, 0x04, 0x05]);
const DEFLATE_ZIP_B64 =
  "UEsDBBQAAAAIAFAqIV41ypfcdwAAAIQAAAAKAAAAdGhlbWUuanNvbhyIuw3CMBQAdznahwQpkOJtHslLYuFYSHEXZYJIdAyRioqOdfiMgey76m5magYbFVcJvsXRWhc02T7ZlBCijobjfVu/r+3zXH+PO0Lw/ZBwM+cex64rIFw1WiinyiL4eMl9LCBo01hMeR30ZHXNsvwBAAD//wMAUEsBAhQAFAAAAAgAUCohXjXKl9x3AAAAhAAAAAoAAAAAAAAAAAAAAAAAAAAAAHRoZW1lLmpzb25QSwUGAAAAAAEAAQA4AAAAnwAAAAAA";

const FULL: any = {
  schema: 2,
  id: "test-full",
  name: "完整主题",
  author: "测试",
  readonly: false,
  light: {
    bg: "#f4f6f8", panel: "#ffffff", panel2: "#eef1f4", ink: "#10202c", soft: "#22323e",
    muted: "#4a5a66", dim: "#6a7a86", bright: "#000000", line: "#d8dde2", line2: "#e8ecef",
    accent: "#0b6e99", accent2: "#2a9dc4", accent_ink: "#0b6e99", on_accent: "#ffffff",
    track: "#d5dbe0", coverbg: "#e5eaee", nav: "#ffffff", nav2: "#f2f5f7", nav_in: "#111111",
    nav_muted: "#5a6a76", nav_line: "#e2e6ea",
  },
  dark: {
    bg: "#0b1620", panel: "#12242f", panel2: "#18303d", ink: "#eaf4fb", soft: "#c2d4e0",
    muted: "#8ea4b3", dim: "#6f8796", bright: "#ffffff", line: "#25404e", line2: "#1b303c",
    accent: "#4cc9f0", accent2: "#7ad8f5", accent_ink: "#4cc9f0", on_accent: "#04141c",
    track: "#203845", coverbg: "#17303e", nav: "#0d1c27", nav2: "#132632", nav_in: "#eaf4fb",
    nav_muted: "#8ea4b3", nav_line: "#1e3542",
  },
  style: {
    radius: 14, card_radius: 18, border_width: 1, shadow: 1, blur: 18, serif: false,
    font_ui: "Inter", font_body: "Inter", font_title: "Inter", font_mono: "JetBrains Mono",
    card_background: { asset: "paper", slice: 24, tile: true, opacity: 0.8 },
  },
  layout: {
    shell: "side", home: "glass", library: "grid", player: "dock", transcript: "paper", settings: "cards",
    home_modules: ["hero", "search", "shows"], library_modules: ["search", "shows"],
  },
  effects: { background: "glow", intensity: 0.7, cover_glow: true },
  recipes: {
    panel: { surface: "panel", border: "panel2", radius: 18, shadow: 1, blur: 12, padding: 20, font: "body" },
    card: { surface: "panel2", radius: 14 },
    button: { surface: "accent", text: "panel", radius: 12 },
  },
  background: {
    light: { asset: "paper", fit: "tile", opacity: 0.5, blur: 4, dim: 0.2 },
    dark: { asset: "paper", fit: "cover", opacity: 0.4 },
  },
  player_style: {
    archetype: "poster", cover: "square", controls: ["prev", "play", "next", "shuffle", "queue"],
    progress: "waveform", palette: "cover", background: "asset", background_asset: "stage",
  },
  lyric_style: {
    layout: "paper", align: "left", font_asset: "font1", highlight: "word_sweep", effect: "snow",
    effect_intensity: 0.8, sizes: { current: 1.3, other: 1.0 },
  },
  assets: [
    { id: "paper", kind: "image", path: "bg/paper.png" },
    { id: "stage", kind: "image", path: "stage.png" },
    { id: "font1", kind: "font", path: "fonts/a.ttf" },
  ],
};

function fullAssets(): ThemeAssetMap {
  const map: ThemeAssetMap = {};
  const png = base64Decode(PNG_B64);
  for (const decl of FULL.assets) {
    const bytes = decl.kind === "font" ? FONT_BYTES : png;
    const built = buildStoredAsset(decl, bytes);
    if (!built.ok) throw new Error(built.error);
    map[decl.id] = built.asset.stored;
  }
  return map;
}

function resolver(map: ThemeAssetMap) {
  return {
    assetUrl: (themeId: string, assetId: string) => {
      if (themeId !== "test-full" || !map[assetId]) return null;
      const a = map[assetId];
      return `data:${a.mime};base64,${a.data}`;
    },
    fontFamily: (themeId: string, assetId: string) => (themeId === "test-full" && assetId === "font1" ? "TestFont" : null),
  };
}

// ---------- schema validation ----------

test("schema v2: full fields validate and unknown keys are stripped", () => {
  const res = validateThemeSpec({ ...FULL, evil: { script: "x" } });
  expect(res.ok).toBe(true);
  expect(res.errors.length).toBe(0);
  expect(res.warnings.length).toBe(0);
  const spec: any = res.spec;
  expect(spec.evil).toBeUndefined();
  expect(spec.recipes.panel.blur).toBe(12);
  expect(spec.background.dark.fit).toBe("cover");
  expect(spec.player_style.background_asset).toBe("stage");
  expect(spec.assets.length).toBe(3);
  expect(spec.schema).toBe(2);
});

test("schema validation: field errors and warnings use readable Chinese messages", () => {
  const lowContrast = validateThemeSpec({
    schema: 2, id: "low-contrast", name: "低对比",
    light: { bg: "#ffffff", panel: "#ffffff", ink: "#f0f0f0", accent: "#eeeeee", on_accent: "#ffffff" },
  });
  expect(lowContrast.ok).toBe(true);
  expect(lowContrast.warnings.length).toBeGreaterThanOrEqual(2);
  expect(lowContrast.warnings.join("\n")).toContain("对比度不足");
  expect(contrastRatio("#000000", "#ffffff")).toBeGreaterThan(20);

  const v1Style = validateThemeSpec({ schema: 1, id: "v1", name: "旧版", light: FULL.light, player_style: { archetype: "cover" } });
  expect(v1Style.ok).toBe(false);
  expect(v1Style.errors.join("\n")).toContain("schema 1");
  expect(v1Style.errors.join("\n")).toContain("player_style");

  const cases: Array<[any, string]> = [
    [{ schema: 3, id: "x", name: "x", light: FULL.light }, "schema"],
    [{ schema: 2, id: "../evil", name: "x", light: FULL.light }, "id"],
    [{ schema: 2, id: "x", name: "", light: FULL.light }, "name"],
    [{ schema: 2, id: "x", name: "x" }, "至少给一套"],
    [{ schema: 2, id: "x", name: "x", light: { bg: "red", panel: "#fff", ink: "#000", accent: "#000" } }, "颜色"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, style: { radius: 99 } }, "radius"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, style: { sharp: true, card_background: { asset: "missing" } } }, "不存在的图片资源"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, layout: { home: "bogus" } }, "layout.home"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, layout: { home_modules: [] } }, "至少保留一个模块"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, layout: { home_modules: ["hero", "hero"] } }, "重复"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, effects: { background: "fire", intensity: 2 } }, "effects.background"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, recipes: { sidebar: { surface: "panel" } } }, "未知组件插槽"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, recipes: { panel: { surface: "soft" } } }, "recipes.panel.surface"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, background: { light: { asset: "nope" } } }, "不存在的图片资源"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, assets: [{ id: "../a", kind: "image", path: "/abs.png" }] }, "资源 id"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, assets: [{ id: "a", kind: "image", path: "../a.png" }] }, "资源路径"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, player_style: { controls: ["prev", "next"] } }, "必须包含 play"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, player_style: { background: "asset" } }, "background_asset"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, lyric_style: { font_asset: "missing" } }, "不存在的字体资源"],
    [{ schema: 2, id: "x", name: "x", light: FULL.light, assets: [{ id: "a", kind: "image", path: "a.png", sha256: "xyz" }] }, "sha256"],
  ];
  for (const [raw, needle] of cases) {
    const res = validateThemeSpec(raw);
    expect(res.ok).toBe(false);
    if (needle) expect(res.errors.join("\n")).toContain(needle);
  }
});

test("schema validation: standalone player/lyric style objects", () => {
  expect(validatePlayerStyleObject({ archetype: "minimal", controls: ["play", "like"], progress: "hidden" }).ok).toBe(true);
  expect(validatePlayerStyleObject({ archetype: "unknown" }).ok).toBe(false);
  expect(validateLyricStyleObject({ layout: "focus", effect: "snow", effect_intensity: 2 }).ok).toBe(false);
  expect(validateLyricStyleObject({ layout: "focus", sizes: { current: 2.4, other: 0.6 } }).ok).toBe(true);
});

// ---------- runtime resolution + degradation ----------

test("runtime: schema v2 fields resolve to recipes, background, card texture, glass and style slots", () => {
  const spec = validateThemeSpec(FULL).spec!;
  const map = fullAssets();
  const r = resolveTheme(spec, { mode: "light", a11y: { ...DEFAULT_A11Y }, ...resolver(map) });
  expect(r.glass.enabled).toBe(true);
  expect(r.glass.blur).toBe(18);
  expect(r.glass.panelOpacity).toBeLessThan(0.8);
  expect(r.glass.material).toBe("regular");
  expect(r.glass.tint).toBe("#0b6e99");
  expect(r.background).not.toBeNull();
  expect(r.background!.url.startsWith("data:image/png;base64,")).toBe(true);
  expect(r.background!.fit).toBe("tile");
  expect(r.background!.opacity).toBe(0.5);
  expect(r.background!.blur).toBe(4);
  expect(r.cardBackground).not.toBeNull();
  expect(r.cardBackground!.slice).toBe(24);
  expect(r.cardBackground!.tile).toBe(true);
  expect(r.cardBackground!.opacity).toBe(0.8);
  expect(r.recipes.panel.padding).toBe(20);
  expect(r.recipes.card.surface).toBe("panel2");
  expect(r.playerStyle.archetype).toBe("poster");
  expect(r.playerStyle.background).toBe("asset");
  expect(r.playerStyle.backgroundAssetUrl?.startsWith("data:image/png")).toBe(true);
  expect(r.lyricStyle.fontFamily).toBe("TestFont");
  expect(r.lyricStyle.layout).toBe("paper");
  expect(r.lyricStyle.effect).toBe("snow");
  expect(r.typography.body.startsWith("'TestFont'")).toBe(true);
  expect(r.effects).toEqual({ background: "glow", intensity: 0.7, coverGlow: true });
  expect(r.borderWidth).toBe(1);
  expect(r.blur).toBe(18);
  expect(r.motion).toEqual({ reduced: false, durationMs: 200 });

  const tokens = recipeTokens(r, "panel", { surface: "#000", padding: 8 });
  expect(tokens.surface).toBe("#ffffff");
  expect(tokens.border).toBe("#eef1f4");
  expect(tokens.padding).toBe(20);
  expect(tokens.shadow).toBe(1);
  expect(tokens.blur).toBe(12);
  expect(recipeTokens(r, "unused", { surface: "#123456" }).surface).toBe("#123456");

  const nshTheme: any = toNshTheme(spec, DEFAULT_A11Y);
  expect(nshTheme.cssVars.light.background).toBe("#f4f6f8");
  expect(nshTheme.cssVars.dark.background).toBe("#0b1620");
  expect(nshTheme.cssVars.theme.radius).toBe("14px");

  const dark = resolveTheme(spec, { mode: "dark", a11y: { ...DEFAULT_A11Y }, ...resolver(map) });
  expect(dark.palette.bg).toBe("#0b1620");
  expect(dark.background!.fit).toBe("cover");
});

test("runtime degradation: eink strips glass, textures, effects and grayscales palette", () => {
  const spec = validateThemeSpec(FULL).spec!;
  const map = fullAssets();
  const r = resolveTheme(spec, { mode: "light", a11y: { ...DEFAULT_A11Y, eink: true }, ...resolver(map) });
  expect(r.glass.enabled).toBe(false);
  expect(r.glass.blur).toBe(0);
  expect(r.glass.panelOpacity).toBe(1);
  expect(r.glass.material).toBe("none");
  expect(r.background).toBeNull();
  expect(r.cardBackground).toBeNull();
  expect(r.playerStyle.palette).toBe("theme");
  expect(r.playerStyle.background).toBe("theme");
  expect(r.playerStyle.backgroundAssetUrl).toBeUndefined();
  expect(r.lyricStyle.effect).toBe("none");
  expect(r.effects).toEqual({ background: "none", intensity: 0.7, coverGlow: false });
  // Grayscale palette: r=g=b for core colors.
  const h = r.palette.bg.replace("#", "");
  expect(h.slice(0, 2)).toBe(h.slice(2, 4));
  expect(h.slice(2, 4)).toBe(h.slice(4, 6));
  expect(r.eink).toBe(true);
});

test("runtime degradation: high contrast drops gradients, glass and decorative effects", () => {
  const spec = validateThemeSpec(FULL).spec!;
  const map = fullAssets();
  const r = resolveTheme(spec, { mode: "light", a11y: { ...DEFAULT_A11Y, highContrast: true }, ...resolver(map) });
  expect(r.glass.enabled).toBe(false);
  expect(r.background).toBeNull();
  expect(r.cardBackground).toBeNull();
  expect(r.effects.background).toBe("none");
  expect(r.effects.coverGlow).toBe(false);
  expect(r.playerStyle.palette).toBe("theme");
  expect(r.lyricStyle.effect).toBe("none");
  expect(r.lyricStyle.highlight).toBe("line");
  expect(r.highContrast).toBe(true);
  expect(contrastRatio(r.palette.ink, r.palette.bg)).toBeGreaterThanOrEqual(12);
  expect(contrastRatio(r.palette.accent, r.palette.bg)).toBeGreaterThanOrEqual(4.5);
});

test("runtime degradation: reduce motion kills lyric effects and motion but keeps static glass", () => {
  const spec = validateThemeSpec(FULL).spec!;
  const map = fullAssets();
  const r = resolveTheme(spec, { mode: "light", a11y: { ...DEFAULT_A11Y, reduceMotion: true }, ...resolver(map) });
  expect(r.lyricStyle.effect).toBe("none");
  expect(r.effects).toEqual({ background: "none", intensity: 0.7, coverGlow: false });
  expect(r.motion).toEqual({ reduced: true, durationMs: 0 });
  expect(r.glass.enabled).toBe(true);
  expect(r.background).not.toBeNull();
  expect(r.playerStyle.palette).toBe("cover");
  expect(r.reduceMotion).toBe(true);
});

test("runtime degradation: missing asset bytes fall back gracefully to theme defaults", () => {
  const spec = validateThemeSpec(FULL).spec!;
  const r = resolveTheme(spec, {
    mode: "light",
    a11y: { ...DEFAULT_A11Y },
    assetUrl: () => null,
    fontFamily: () => null,
  });
  expect(r.background).toBeNull();
  expect(r.cardBackground).toBeNull();
  expect(r.playerStyle.background).toBe("theme");
  expect(r.playerStyle.background_asset).toBeUndefined();
  expect(r.playerStyle.backgroundAssetUrl).toBeUndefined();
  expect(r.lyricStyle.font_asset).toBeUndefined();
  expect(r.lyricStyle.fontFamily).toBeUndefined();
  expect(r.glass.enabled).toBe(true);

  // Runtime still degrades when a declared asset / font reference is absent from the spec.
  const stripped: any = { ...spec, assets: [], player_style: { background: "asset", background_asset: "stage" }, lyric_style: { font_asset: "font1", effect: "glow" } };
  const r2 = resolveTheme(stripped, { mode: "light", a11y: { ...DEFAULT_A11Y } });
  expect(r2.background).toBeNull();
  expect(r2.cardBackground).toBeNull();
  expect(r2.playerStyle.background).toBe("theme");
  expect(r2.lyricStyle.font_asset).toBeUndefined();
  expect(r2.lyricStyle.effect).toBe("glow");
});

test("runtime: single-mode themes fall back to the only palette; sharp zeroes radius", () => {
  const spec = validateThemeSpec({
    schema: 2, id: "only-dark", name: "仅暗色",
    dark: { bg: "#0b1620", panel: "#12242f", ink: "#eaf4fb", accent: "#4cc9f0" },
    style: { sharp: true, radius: 20, card_radius: 24 },
  }).spec!;
  expect(spec.style!.radius).toBe(0);
  const r = resolveTheme(spec, { mode: "light", a11y: { ...DEFAULT_A11Y } });
  expect(r.mode).toBe("dark");
  expect(r.palette.bg).toBe("#0b1620");
  expect(r.radius).toBe(0);
  expect(r.cardRadius).toBe(0);
  const nsh: any = toNshTheme(spec, DEFAULT_A11Y);
  expect(nsh.cssVars.theme.radius).toBe("0px");
});

test("built-in six themes validate and expose distinct runtime effects/styles", () => {
  expect(BUILTIN_THEMES.length).toBe(6);
  const seen = new Set<string>();
  for (const spec of BUILTIN_THEMES) {
    const res = validateThemeSpec(spec);
    if (!res.ok) throw new Error(spec.id + ": " + res.errors.join(" | "));
    expect(res.ok).toBe(true);
    expect(res.errors.length).toBe(0);
    seen.add(spec.id);
    const r = resolveTheme(spec, { mode: "dark", a11y: { ...DEFAULT_A11Y } });
    expect(r.playerStyle.controls.includes("play")).toBe(true);
    expect(r.lyricStyle.sizes.current).toBeGreaterThanOrEqual(1);
  }
  expect(seen.size).toBe(6);
  const specOf = (id: string) => BUILTIN_THEMES.find((t) => t.id === id)!;
  const apple = resolveTheme(specOf("builtin-apple"), { mode: "dark", a11y: { ...DEFAULT_A11Y } });
  expect(apple.glass.enabled).toBe(true);
  expect(apple.glass.blur).toBe(16);
  expect(apple.lyricStyle.effect).toBe("glow");
  const consoleTheme = resolveTheme(specOf("builtin-console"), { mode: "dark", a11y: { ...DEFAULT_A11Y } });
  expect(consoleTheme.effects.background).toBe("scanlines");
  expect(consoleTheme.glass.enabled).toBe(true);
  const consoleEink = resolveTheme(specOf("builtin-console"), { mode: "dark", a11y: { ...DEFAULT_A11Y, eink: true } });
  expect(consoleEink.glass.enabled).toBe(false);
  expect(consoleEink.effects.background).toBe("none");
  const folia = resolveTheme(specOf("builtin-pack-folia-poster"), { mode: "dark", a11y: { ...DEFAULT_A11Y } });
  expect(folia.effects.background).toBe("glow");
  expect(folia.lyricStyle.effect).toBe("glow");
  const night = resolveTheme(specOf("night-study"), { mode: "light", a11y: { ...DEFAULT_A11Y } });
  expect(night.effects.background).toBe("glow");
  expect(night.playerStyle.archetype).toBe("vinyl");
  const proto = resolveTheme(specOf("builtin-prototype"), { mode: "light", a11y: { ...DEFAULT_A11Y } });
  expect(proto.typography.serif).toBe(true);
  expect(proto.recipes.panel).toBeDefined();
  expect(proto.glass.enabled).toBe(false);
});

// ---------- ZIP / theme packages ----------

test("zip: stored archive round-trips; deflate archive inflates", () => {
  const bytes = writeZip([
    { path: "a/b.txt", data: new TextEncoder().encode("你好 zip") },
    { path: "theme.json", data: new TextEncoder().encode('{"schema":2}') },
  ]);
  expect(isZipBytes(bytes)).toBe(true);
  const entries = readZip(bytes);
  expect(entries.length).toBe(2);
  expect(new TextDecoder().decode(entries[0].data)).toBe("你好 zip");
  // Malicious path rejected.
  let rejected = false;
  try {
    readZip(writeZip([{ path: "../evil.txt", data: new Uint8Array([1, 2]) }]));
  } catch {
    rejected = true;
  }
  expect(rejected).toBe(true);

  const deflated = base64Decode(DEFLATE_ZIP_B64);
  const parsedEntries = readZip(deflated);
  expect(parsedEntries.length).toBe(1);
  const text = new TextDecoder().decode(parsedEntries[0].data);
  expect(text).toContain("deflate-test");
  const themeRes = parseThemeFile(deflated);
  expect(themeRes.ok).toBe(true);
  if (themeRes.ok) expect(themeRes.spec.id).toBe("deflate-test");
});

test("theme package: build ZIP, import with verified assets, errors for corrupt packages", () => {
  const spec = validateThemeSpec(FULL).spec!;
  const map = fullAssets();
  const built = buildThemePackage(spec, map);
  expect(built.ok).toBe(true);
  if (!built.ok) return;
  expect(isZipBytes(built.bytes)).toBe(true);
  expect(built.spec.assets!.every((a) => a.sha256 && a.bytes && a.bytes > 0)).toBe(true);

  const imported = parseThemeFile(built.bytes);
  expect(imported.ok).toBe(true);
  if (imported.ok) {
    expect(imported.spec.id).toBe("test-full");
    expect(imported.spec.player_style?.background).toBe("asset");
    expect(imported.assets.paper.kind).toBe("image");
    expect(imported.assets.paper.mime).toBe("image/png");
    expect(imported.assets.font1.kind).toBe("font");
    expect(imported.assets.font1.sha256).toBe(sha256Hex(FONT_BYTES));
    expect(imported.spec.assets!.find((a) => a.id === "paper")!.sha256).toBe(sha256Hex(base64Decode(PNG_B64)));
  }

  const png = base64Decode(PNG_B64);
  // Wrong sha256 for an asset.
  const badShaSpec = {
    ...spec,
    assets: spec.assets!.map((a) => (a.id === "paper" ? { ...a, sha256: "0".repeat(64) } : a)),
  };
  const badShaZip = writeZip([
    { path: "theme.json", data: new TextEncoder().encode(JSON.stringify(badShaSpec)) },
    { path: "assets/bg/paper.png", data: png },
  ]);
  const badSha = parseThemeFile(badShaZip);
  expect(badSha.ok).toBe(false);
  if (!badSha.ok) expect(badSha.error).toContain("校验失败");

  // Missing asset file.
  const missingZip = writeZip([{ path: "theme.json", data: new TextEncoder().encode(JSON.stringify(spec)) }]);
  const missing = parseThemeFile(missingZip);
  expect(missing.ok).toBe(false);
  if (!missing.ok) expect(missing.error).toContain("缺少资源");

  // Wrong image magic.
  const wrongMagicSpec = spec;
  const wrongMagicZip = writeZip([
    { path: "theme.json", data: new TextEncoder().encode(JSON.stringify(wrongMagicSpec)) },
    { path: "assets/bg/paper.png", data: new TextEncoder().encode("not an image") },
  ]);
  const wrongMagic = parseThemeFile(wrongMagicZip);
  expect(wrongMagic.ok).toBe(false);
  if (!wrongMagic.ok) expect(wrongMagic.error).toContain("图片格式不支持");

  // ZIP without theme.json and nested theme folder.
  const noTheme = parseThemeFile(writeZip([{ path: "readme.txt", data: new Uint8Array([1]) }]));
  expect(noTheme.ok).toBe(false);
  if (!noTheme.ok) expect(noTheme.error).toContain("缺少 theme.json");
  const nestedZip = writeZip([
    { path: "pack/theme.json", data: new TextEncoder().encode(JSON.stringify(FULL)) },
    { path: "pack/assets/bg/paper.png", data: png },
    { path: "pack/assets/stage.png", data: png },
    { path: "pack/assets/fonts/a.ttf", data: FONT_BYTES },
  ]);
  const nested = parseThemeFile(nestedZip);
  expect(nested.ok).toBe(true);
  if (nested.ok) expect(Object.keys(nested.assets).sort()).toEqual(["font1", "paper", "stage"]);

  // All three assets missing -> Chinese error mentions relative path.
  const onlyPng = writeZip([
    { path: "theme.json", data: new TextEncoder().encode(JSON.stringify(FULL)) },
    { path: "assets/bg/paper.png", data: png },
  ]);
  const partial = parseThemeFile(onlyPng);
  expect(partial.ok).toBe(false);
  if (!partial.ok) expect(partial.error).toContain("assets/stage.png");
});

test("theme JSON import/export: plain JSON rejects asset-bearing themes; serialization keeps v2 fields", () => {
  const plain: any = {
    ...FULL,
    assets: [],
    background: undefined,
    style: { ...FULL.style, card_background: undefined },
    player_style: { ...FULL.player_style, background: "theme", background_asset: undefined },
    lyric_style: { ...FULL.lyric_style, font_asset: undefined },
  };
  const res = parseThemeText(JSON.stringify(plain));
  expect(res.ok).toBe(true);
  if (!res.ok) return;
  const text = serializeThemeJson(res.spec);
  const parsed = JSON.parse(text);
  expect(parsed.recipes.panel.blur).toBe(12);
  expect(parsed.player_style.progress).toBe("waveform");
  expect(parsed.lyric_style.layout).toBe("paper");
  expect(parsed.effects.background).toBe("glow");

  const withAssets = parseThemeText(JSON.stringify(FULL));
  expect(withAssets.ok).toBe(false);
  if (!withAssets.ok) expect(withAssets.error).toContain("主题包 ZIP");

  expect(parseThemeText("{not json").ok).toBe(false);
  const invalid = parseThemeText(JSON.stringify({ schema: 2, id: "x", name: "x", light: { bg: "nope" } }));
  expect(invalid.ok).toBe(false);
});

// ---------- repo URLs / catalog / remote packages ----------

test("repoUrls: normalize, default fallback and GitHub mirror expansion", () => {
  expect(normalizeRepoUrl("https://github.com/lzoreal/MyTranscript-Themes/")).toBe(DEFAULT_THEME_REPO);
  expect(normalizeRepoUrl("https://github.com/lzoreal/MyTranscript-Themes.git")).toBe(DEFAULT_THEME_REPO);
  expect(normalizeRepoUrl("https://github.com/lzoreal/MyTranscript-Themes/tree/dev/themes/")).toBe(
    "https://github.com/lzoreal/MyTranscript-Themes/tree/dev/themes",
  );
  expect(normalizeRepoUrl("https://example.com/themes/")).toBe("https://example.com/themes");
  expect(normalizeRepoUrl("http://example.com/themes")).toBeNull();
  expect(normalizeRepoUrl("https://user@github.com/a/b")).toBeNull();
  expect(normalizeRepoUrl("https://github.com/a/b?x=1")).toBeNull();
  expect(normalizeRepoUrl("https://github.com/a/b/issues")).toBeNull();
  expect(normalizeRepoUrl("https://github.com/only-owner")).toBeNull();
  expect(normalizeRepoInput("   ")).toBe(DEFAULT_THEME_REPO);
  expect(normalizeRepoInput("ftp://x")).toBeNull();

  expect(repoMirrors(DEFAULT_THEME_REPO)).toEqual([
    "https://cdn.jsdelivr.net/gh/lzoreal/MyTranscript-Themes@main/",
    "https://fastly.jsdelivr.net/gh/lzoreal/MyTranscript-Themes@main/",
    "https://raw.githubusercontent.com/lzoreal/MyTranscript-Themes/main/",
  ]);
  expect(repoMirrors("https://github.com/a/b/tree/dev")).toEqual([
    "https://cdn.jsdelivr.net/gh/a/b@dev/",
    "https://fastly.jsdelivr.net/gh/a/b@dev/",
    "https://raw.githubusercontent.com/a/b/dev/",
  ]);
  expect(repoMirrors("https://example.com/themes")).toEqual(["https://example.com/themes/"]);
  expect(repoMirrors("http://bad")).toEqual([]);
});

test("gallery catalog: schema check, invalid entries skipped, merge order wins", () => {
  expect(() => parseGalleryCatalog("{}")).toThrow();
  expect(() => parseGalleryCatalog('{"schema":2,"items":[]}')).toThrow();
  const cat = parseGalleryCatalog(
    JSON.stringify({
      schema: 1,
      items: [
        { kind: "player", id: "apple", name: "Apple", author: "A", version: 2, preview: "preview/player/apple.json", download: "packages/player/apple.json", size: 100, sha256: "ab" },
        { kind: "LYRIC", id: "lyric_focus", preview: "p.json", download: "d.json" },
        { kind: "player", id: "apple", name: "Duplicate" },
        { kind: "player", id: "Bad Upper", preview: "p", download: "d" },
        { kind: "player", id: "traversal", preview: "../p.json", download: "d.json" },
        { kind: "player", id: "abs", preview: "/p.json", download: "d.json" },
        { kind: "theme", id: "night-2", preview: "preview/theme/night.json", download: "packages/theme/night.zip" },
        { kind: "plugin", id: "ignored", preview: "p", download: "d" },
        "garbage",
      ],
    }),
    "https://a.example/repo",
  );
  expect(cat.map((i) => i.kind + ":" + i.id)).toEqual(["player:apple", "lyric:lyric_focus", "theme:night-2"]);
  expect(cat[0].name).toBe("Apple");
  expect(cat[1].name).toBe("lyric_focus");
  expect(cat[0].repoUrl).toBe("https://a.example/repo");

  const merged = mergeGalleryCatalogs([
    ["https://repo1", cat.slice(0, 1).map((i) => ({ ...i, repoUrl: "https://repo1" }))],
    ["https://repo2", [{ ...cat[0], name: "Later", repoUrl: "https://repo2" }, { ...cat[2], repoUrl: "https://repo2" }]],
  ]);
  expect(merged.length).toBe(2);
  expect(merged[0].name).toBe("Apple");
  expect(merged[0].repoUrl).toBe("https://repo1");
  expect(merged[1].repoUrl).toBe("https://repo2");
});

test("remote styles: player and lyric packages map to schema v2 styles and validate", () => {
  const player = parseRemotePlayerStyle(
    JSON.stringify({ schema: 1, kind: "player", id: "apple", name: "Apple 播放器", style: "apple" }),
    "apple",
  );
  expect(player.name).toBe("Apple 播放器");
  expect(player.style.archetype).toBe("cover");
  expect(player.style.progress).toBe("line");
  expect(player.style.controls).toContain("play");

  const custom = parseRemotePlayerStyle(
    JSON.stringify({
      schema: 1, kind: "player", id: "custom", style: "expressive",
      player_style: { archetype: "poster", progress: "segmented", controls: ["play", "next"], background: "cover_blur" },
    }),
    "custom",
  );
  expect(custom.style.archetype).toBe("poster");
  expect(custom.style.progress).toBe("segmented");
  expect(custom.style.background).toBe("cover_blur");

  // Invalid embedded spec is ignored, base mapping survives.
  const lax = parseRemotePlayerStyle(
    JSON.stringify({ schema: 1, kind: "player", id: "lax", style: "circle", player_style: { controls: ["next"], progress: "bad" } }),
    "lax",
  );
  expect(lax.style.archetype).toBe("vinyl");
  expect(lax.style.progress).toBe("line");

  expect(() => parseRemotePlayerStyle('{"schema":2,"kind":"player","id":"a","style":"apple"}', "a")).toThrow();
  expect(() => parseRemotePlayerStyle('{"schema":1,"kind":"lyric","id":"a","style":"apple"}', "a")).toThrow();
  expect(() => parseRemotePlayerStyle('{"schema":1,"kind":"player","id":"b","style":"apple"}', "a")).toThrow();
  expect(() => parseRemotePlayerStyle('{"schema":1,"kind":"player","id":"a","style":"nope"}', "a")).toThrow();

  const auto = parseRemoteLyricStyle(JSON.stringify({ schema: 1, kind: "lyric", id: "l1", style: "auto" }), "l1");
  expect(auto.followPlayer).toBe(true);
  expect(auto.style).toBeUndefined();
  const follow = parseRemoteLyricStyle(JSON.stringify({ schema: 1, kind: "lyric", id: "l2", style: "apple", follow_player: true }), "l2");
  expect(follow.followPlayer).toBe(true);

  const lyric = parseRemoteLyricStyle(
    JSON.stringify({ schema: 1, kind: "lyric", id: "l3", name: "聚焦", style: "expressive" }),
    "l3",
  );
  expect(lyric.followPlayer).toBe(false);
  expect(lyric.style!.layout).toBe("focus");
  expect(lyric.style!.effect).toBe("glow");
  const lyricSpec = parseRemoteLyricStyle(
    JSON.stringify({
      schema: 1, kind: "lyric", id: "l4", style: "immersive",
      lyric_style: { layout: "split", align: "left", highlight: "word_sweep", effect: "sand", effect_intensity: 0.9 },
    }),
    "l4",
  );
  expect(lyricSpec.style!.layout).toBe("split");
  expect(lyricSpec.style!.effect).toBe("sand");
});

test("preview payload extraction: JSON wrapper and raw image bytes", () => {
  const png = base64Decode(PNG_B64);
  const json = new TextEncoder().encode(JSON.stringify({ schema: 1, mime: "image/png", data: base64Encode(png) }));
  const extracted = extractPreviewImageBytes(json);
  expect(extracted.length).toBe(png.length);
  expect(extracted[0]).toBe(0x89);
  // Leading whitespace before JSON is tolerated.
  const spaced = new TextEncoder().encode('  \n {"schema":1,"data":"' + base64Encode(png) + '"}');
  expect(extractPreviewImageBytes(spaced).length).toBe(png.length);
  expect(extractPreviewImageBytes(png).length).toBe(png.length);
  expect(() => extractPreviewImageBytes(new TextEncoder().encode('{"schema":2,"data":"AA=="}'))).toThrow();
  expect(() => extractPreviewImageBytes(new TextEncoder().encode('{"schema":1,"data":""}'))).toThrow();
});
