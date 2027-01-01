import { expect, open, test } from "nsh/test";
import { base64Decode, sha256Hex } from "./src/theme/assets";
import { writeZip } from "./src/theme/zip";
import { utf8Encode } from "./src/theme/assets";

const PNG_B64 = "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==";
const DEFAULT_REPO = "https://github.com/lzoreal/MyTranscript-Themes";
const EXAMPLE_REPO = "https://example.com/themes";
const DEFAULT_CACHE_KEY = "myt.nsh.gallery.repo.3d19ce2100dbcf9a";
const EXAMPLE_CACHE_KEY = "myt.nsh.gallery.repo.8bf33aa081db2a7c";
const PREFS_KEY = "myt.nsh.gallery.v1";
const PREVIEWS_KEY = "myt.nsh.gallery.previews.v1";
const STATE_KEY = "myt.nsh.state.v2";

function catalog(items: any[]): string {
  return JSON.stringify({ schema: 1, items });
}

function playerItem(id: string, name: string, extra: any = {}) {
  return { kind: "player", id, name, author: "Lzoreal", version: 1, preview: `preview/player/${id}.json`, download: `packages/player/${id}.json`, ...extra };
}

function lyricItem(id: string, name: string, extra: any = {}) {
  return { kind: "lyric", id, name, author: "Lzoreal", version: 1, preview: `preview/lyric/${id}.json`, download: `packages/lyric/${id}.json`, ...extra };
}

function themeItem(id: string, name: string, extra: any = {}) {
  return { kind: "theme", id, name, author: "Lzoreal", version: 1, preview: `preview/theme/${id}.json`, download: `packages/theme/${id}.json`, ...extra };
}

function previewBody() {
  return { body: JSON.stringify({ schema: 1, mime: "image/png", data: PNG_B64 }) };
}

async function until(app: any, cond: () => boolean, label = "condition", timeout = 2500): Promise<void> {
  const start = Date.now();
  while (Date.now() - start < timeout) {
    if (cond()) return;
    await app.wait(15);
  }
  throw new Error("timeout waiting for " + label);
}

function prefs(app: any): any {
  const raw = app.storage()[PREFS_KEY];
  return raw ? JSON.parse(raw) : null;
}

async function gotoThemes(app: any): Promise<void> {
  await app.press("id:nav-me");
  await app.press("id:row-themes");
  await app.waitFor("id:gallery-refresh");
}

const REMOTE_THEME_TEXT = JSON.stringify({
  schema: 2,
  id: "remote-night",
  name: "远程夜航",
  author: "Lzoreal",
  light: { bg: "#f3f6fa", panel: "#ffffff", ink: "#0f1e2a", accent: "#11608f" },
  dark: { bg: "#0a1520", panel: "#122230", ink: "#e9f2fa", accent: "#5cc8f0" },
  effects: { background: "scanlines", intensity: 0.4 },
});

test("gallery: multi-repo catalog, preview cache, manual refresh, 6h cache and partial failure fallback", async () => {
  const defaultCatalog = catalog([playerItem("apple", "Apple 播放器")]);
  const exampleCatalog = catalog([
    playerItem("apple", "Example 覆盖"),
    lyricItem("focus", "聚焦歌词"),
    themeItem("remote-night", "远程夜航", {
      version: 2,
      size: new TextEncoder().encode(REMOTE_THEME_TEXT).length,
      sha256: sha256Hex(utf8Encode(REMOTE_THEME_TEXT)),
    }),
  ]);
  let catalogHits = 0;
  let previewHits = 0;
  const network: any = {
    "*": (req: any) => {
      const url: string = req.url;
      if (url.includes("lzoreal/MyTranscript-Themes") && url.endsWith("/catalog.json")) {
        catalogHits++;
        return { body: defaultCatalog };
      }
      if (url.startsWith(EXAMPLE_REPO + "/") && url.endsWith("/catalog.json")) {
        catalogHits++;
        return { body: exampleCatalog };
      }
      if (url.endsWith(".json")) {
        previewHits++;
        return previewBody();
      }
      return { error: "offline" };
    },
  };
  const app = await open("./App.tsx", {
    platform: "windows",
    network,
    storage: {
      [PREFS_KEY]: JSON.stringify({ repos: [DEFAULT_REPO, EXAMPLE_REPO], selectedPlayerId: null, selectedLyricId: null, installedStyles: {} }),
    },
  });
  await gotoThemes(app);
  await app.waitFor("id:gallery-card-player-apple");
  await app.waitFor("id:gallery-card-lyric-focus");
  await app.waitFor("id:gallery-card-theme-remote-night");
  // Duplicate kind:id from the second repo is ignored (first repo wins priority).
  expect(app.count("id:gallery-card-player-apple")).toBe(1);
  // Both repositories were queried (mirrors collapse onto the first reachable mirror).
  expect(catalogHits).toBe(2);
  // Preview cache persisted to storage.
  await until(app, () => Boolean(app.storage()[PREVIEWS_KEY]?.includes("player:apple:v1")), "preview persisted");
  expect(app.storage()[PREVIEWS_KEY]).toContain("\"mime\":\"image/png\"");
  expect(app.count("id:gallery-offline")).toBe(0);

  // Manual refresh bypasses the 6h cache.
  const hitsBefore = catalogHits;
  await app.press("id:gallery-refresh");
  await until(app, () => catalogHits === hitsBefore + 2, "manual refresh");
  await app.wait(40);
  const saved = app.storage();
  app.dispose();

  // Reopen with the saved storage: fresh cache served with zero network requests.
  let reRequests = 0;
  const cachedApp = await open("./App.tsx", {
    platform: "windows",
    network: { "*": () => { reRequests++; return { error: "offline" }; } },
    storage: saved,
  });
  await gotoThemes(cachedApp);
  await cachedApp.waitFor("id:gallery-card-player-apple");
  await cachedApp.waitFor("id:gallery-card-theme-remote-night");
  await cachedApp.wait(80);
  // A fresh cached preview is visible without refetching.
  expect(cachedApp.storage()[PREVIEWS_KEY]).toContain("player:apple:v1");
  expect(reRequests).toBe(0);
  cachedApp.dispose();

  // Stale cache (7h old): default repo fails, example repo succeeds -> partial offline summary.
  const staleStorage = { ...saved };
  for (const key of [DEFAULT_CACHE_KEY, EXAMPLE_CACHE_KEY]) {
    const blob = JSON.parse(staleStorage[key]);
    blob.fetchedAt = Date.now() - 7 * 60 * 60 * 1000;
    staleStorage[key] = JSON.stringify(blob);
  }
  const freshExample = catalog([
    lyricItem("fresh-lyric", "新鲜歌词"),
    playerItem("apple", "Example 覆盖"),
  ]);
  let exampleHits = 0;
  const staleApp = await open("./App.tsx", {
    platform: "windows",
    network: {
      "*": (req: any) => {
        const url: string = req.url;
        if (url.includes("lzoreal/MyTranscript-Themes")) return { error: "offline" };
        if (url.startsWith(EXAMPLE_REPO + "/") && url.endsWith("/catalog.json")) {
          exampleHits++;
          return { body: freshExample };
        }
        if (url.endsWith(".json")) return previewBody();
        return { error: "offline" };
      },
    },
    storage: staleStorage,
  });
  await gotoThemes(staleApp);
  await staleApp.waitFor("id:gallery-card-lyric-fresh-lyric");
  await staleApp.waitFor("id:gallery-offline");
  expect(staleApp.texts()).toContain("1 个仓库未连接，已用缓存");
  // Failed default repo falls back to its cached catalog.
  await staleApp.waitFor("id:gallery-card-player-apple");
  expect(exampleHits).toBeGreaterThanOrEqual(1);
  expect(staleApp.count("id:gallery-catalog-error")).toBe(0);
  staleApp.dispose();
});

test("repos: validation, add, reorder priority, remove fallback to default and in-flight generation discard", async () => {
  let defaultRequests = 0;
  let releaseOld: (() => void) | null = null;
  const oldCatalog = catalog([playerItem("stale-item", "旧结果")]);
  const freshCatalog = catalog([
    playerItem("shared", "Default Shared"),
    playerItem("fresh-default", "新默认"),
  ]);
  const exampleCatalog = catalog([
    playerItem("shared", "Example Shared"),
    playerItem("example-style", "示例样式"),
  ]);
  const network: any = {
    "*": async (req: any) => {
      const url: string = req.url;
      if (url.includes("lzoreal/MyTranscript-Themes") && url.endsWith("/catalog.json")) {
        defaultRequests++;
        if (defaultRequests === 1) {
          await new Promise<void>((resolve) => { releaseOld = resolve; });
          return { body: oldCatalog };
        }
        return { body: freshCatalog };
      }
      if (url.startsWith(EXAMPLE_REPO + "/") && url.endsWith("/catalog.json")) return { body: exampleCatalog };
      if (url.endsWith(".json")) return previewBody();
      return { error: "offline" };
    },
  };
  const app = await open("./App.tsx", { platform: "windows", network });
  await gotoThemes(app);
  await until(app, () => releaseOld !== null, "first catalog request in flight");

  // Invalid repo input shows an error without touching the list.
  await app.type("id:repo-input", "http://not-https");
  await app.press("id:repo-add");
  await app.waitFor("id:repo-error");
  expect(app.texts().join("\n")).toContain("仓库地址无效");
  expect(prefs(app)).toBeNull();

  // Valid repo is appended, resets the catalog and bumps the generation.
  await app.clear("id:repo-input");
  await app.type("id:repo-input", EXAMPLE_REPO + "/");
  await app.press("id:repo-add");
  await app.waitFor("id:gallery-card-player-fresh-default");
  await app.waitFor("id:gallery-card-player-example-style");
  await until(app, () => prefs(app)?.repos?.length === 2, "repos persisted");
  expect(prefs(app).repos).toEqual([DEFAULT_REPO, EXAMPLE_REPO]);

  // Resolve the stale in-flight request: results must be discarded.
  releaseOld!();
  await app.wait(80);
  expect(app.count("id:gallery-card-player-stale-item")).toBe(0);
  expect(app.texts()).toContain("Default Shared");

  // Move default repo down: example repo now has priority for duplicate id.
  await app.press("id:repo-down-0");
  await until(app, () => prefs(app)?.repos?.[0] === EXAMPLE_REPO, "moved down persisted");
  await app.waitFor("id:gallery-card-player-example-style");
  await until(app, () => app.texts().includes("Example Shared"), "example priority");
  expect(app.texts()).not.toContain("Default Shared");

  // Move it back up: default repo wins again.
  await app.press("id:repo-up-1");
  await until(app, () => prefs(app)?.repos?.[0] === DEFAULT_REPO, "moved up persisted");
  await until(app, () => app.texts().includes("Default Shared"), "default priority");

  // Remove default: only example remains.
  await app.press("id:repo-remove-0");
  await until(app, () => prefs(app)?.repos?.length === 1 && prefs(app).repos[0] === EXAMPLE_REPO, "removed default");
  await app.waitFor("id:gallery-card-player-example-style");
  // Remove the last repo: restores the default repository.
  await app.press("id:repo-remove-0");
  await until(app, () => prefs(app)?.repos?.length === 1 && prefs(app).repos[0] === DEFAULT_REPO, "default restored");
  await app.waitFor("id:gallery-card-player-fresh-default");
  app.dispose();
});

test("gallery errors: all repos offline shows error + empty state, manual refresh recovers; repo item failure message", async () => {
  let online = false;
  const exampleCatalog = catalog([playerItem("recover", "恢复样式")]);
  const app = await open("./App.tsx", {
    platform: "windows",
    network: {
      "*": (req: any) => {
        const url: string = req.url;
        if (!online) return { error: "offline" };
        if (url.endsWith("/catalog.json")) return { body: exampleCatalog };
        if (url.includes("packages/player/")) return { error: "offline" };
        if (url.endsWith(".json")) return previewBody();
        return { error: "offline" };
      },
    },
  });
  await gotoThemes(app);
  await app.waitFor("id:gallery-catalog-error");
  expect(app.texts()).toContain("无法连接主题仓库");
  await app.waitFor("id:gallery-empty-player");
  expect(app.texts()).toContain("仓库暂不可用，检查网络后刷新");
  expect(app.count("id:gallery-card-player-recover")).toBe(0);

  online = true;
  await app.press("id:gallery-refresh");
  await app.waitFor("id:gallery-card-player-recover");
  expect(app.count("id:gallery-catalog-error")).toBe(0);

  // Package download failure shows per-kind action error.
  await app.press("id:gallery-card-player-recover");
  await app.waitFor("id:gallery-error-player");
  expect(app.texts()).toContain("下载失败，请检查网络");
  // Card was not marked selected.
  expect(app.accessibility("id:gallery-card-player-recover")?.selected).toBe(false);
  app.dispose();
});

test("remote styles: install player/lyric presets, cache reuse, theme activation, verification errors and persistence", async () => {
  const defaultCatalog = catalog([
    playerItem("apple", "Apple 播放器"),
    lyricItem("focus", "聚焦歌词"),
    themeItem("remote-night", "远程夜航", {
      version: 2,
      size: new TextEncoder().encode(REMOTE_THEME_TEXT).length,
      sha256: sha256Hex(utf8Encode(REMOTE_THEME_TEXT)),
    }),
    themeItem("broken-sha", "损坏主题", { version: 1, size: 0, sha256: "0".repeat(64) }),
    themeItem("bad-size", "大小不符", { version: 1, size: 3, sha256: "" }),
  ]);
  let packageHits = 0;
  const network: any = {
    "*": (req: any) => {
      const url: string = req.url;
      if (url.endsWith("/catalog.json")) return { body: defaultCatalog };
      if (url.endsWith("packages/player/apple.json")) {
        packageHits++;
        return {
          body: JSON.stringify({
            schema: 1, kind: "player", id: "apple", name: "Apple 播放器", style: "apple",
            player_style: { archetype: "poster", progress: "segmented", controls: ["prev", "play", "next"], background: "cover_blur" },
          }),
        };
      }
      if (url.endsWith("packages/lyric/focus.json")) {
        packageHits++;
        return {
          body: JSON.stringify({
            schema: 1, kind: "lyric", id: "focus", name: "聚焦歌词", style: "expressive",
            lyric_style: { layout: "focus", align: "left", highlight: "word_sweep", effect: "snow", effect_intensity: 0.8 },
          }),
        };
      }
      if (url.endsWith("packages/theme/remote-night.json")) return { body: REMOTE_THEME_TEXT };
      if (url.endsWith("packages/theme/broken-sha.json")) {
        return { body: JSON.stringify({ schema: 2, id: "broken-sha", name: "损坏主题", light: { bg: "#ffffff", panel: "#ffffff", ink: "#111111", accent: "#333333" } }) };
      }
      if (url.endsWith("packages/theme/bad-size.json")) {
        return { body: JSON.stringify({ schema: 2, id: "bad-size", name: "大小不符", light: { bg: "#ffffff", panel: "#ffffff", ink: "#111111", accent: "#333333" } }) };
      }
      if (url.endsWith(".json")) return previewBody();
      return { error: "offline" };
    },
  };
  const app = await open("./App.tsx", { platform: "windows", network });
  await gotoThemes(app);
  await app.waitFor("id:gallery-card-player-apple");
  await app.waitFor("id:gallery-card-theme-remote-night");

  // Player style card: downloads, verifies, installs and becomes the independent slot.
  await app.press("id:gallery-card-player-apple");
  await app.waitFor("id:player-slot-remote");
  await app.waitFor("id:preview-progress-segmented");
  await app.waitFor("id:preview-cover-square");
  expect(app.accessibility("id:gallery-card-player-apple")?.selected).toBe(true);
  expect(app.accessibility("id:player-slot-remote")?.selected).toBe(true);
  await until(app, () => prefs(app)?.selectedPlayerId === "apple", "player selection persisted");
  expect(packageHits).toBe(1);

  // Selecting a theme style slot clears the remote preset.
  await app.press("id:player-slot-builtin-console");
  await app.waitFor("id:preview-progress-waveform");
  expect(app.count("id:player-slot-remote")).toBe(0);
  await until(app, () => prefs(app)?.selectedPlayerId === null, "remote player cleared");

  // Pressing the card again reuses the cached package (no second download).
  await app.press("id:gallery-card-player-apple");
  await app.waitFor("id:player-slot-remote");
  expect(packageHits).toBe(1);

  // Lyric style card installs independently.
  await app.press("id:gallery-card-lyric-focus");
  await app.waitFor("id:lyric-slot-remote");
  expect(app.accessibility("id:gallery-card-lyric-focus")?.selected).toBe(true);
  await until(app, () => prefs(app)?.selectedLyricId === "focus", "lyric selection persisted");
  expect(packageHits).toBe(2);

  // Corrupt packages surface verification errors and never install.
  await app.press("id:gallery-card-theme-broken-sha");
  await app.waitFor("id:gallery-error-theme");
  expect(app.texts()).toContain("内容校验失败");
  expect(app.count("id:theme-row-broken-sha")).toBe(0);
  await app.press("id:gallery-card-theme-bad-size");
  await app.waitFor("id:gallery-error-theme");
  expect(app.texts()).toContain("内容校验失败");
  expect(app.count("id:theme-row-bad-size")).toBe(0);

  // Valid remote theme imports and activates.
  await app.press("id:gallery-card-theme-remote-night");
  await app.waitFor("id:theme-row-remote-night");
  expect(app.accessibility("id:theme-row-remote-night")?.selected).toBe(true);
  await until(app, () => Boolean(app.storage()[STATE_KEY]?.includes("remote-night")), "theme persisted");
  await app.wait(60);
  const saved = app.storage();
  app.dispose();

  // Reopen offline with saved storage: presets/styles and theme restored from persistence.
  let reopenRequests = 0;
  const restored = await open("./App.tsx", {
    platform: "windows",
    network: { "*": () => { reopenRequests++; return { error: "offline" }; } },
    storage: saved,
  });
  await gotoThemes(restored);
  await restored.waitFor("id:theme-row-remote-night");
  expect(restored.accessibility("id:theme-row-remote-night")?.selected).toBe(true);
  // Remote style presets restored and applied even with empty catalog.
  await restored.waitFor("id:player-slot-remote");
  await restored.waitFor("id:preview-progress-segmented");
  await restored.waitFor("id:lyric-slot-remote");
  expect(restored.accessibility("id:player-slot-remote")?.selected).toBe(true);
  expect(reopenRequests).toBe(0); // fresh 6h cache prevents any network request
  restored.dispose();
});

function importedThemeSpec() {
  return {
    schema: 2,
    id: "import-pack",
    name: "导入主题包",
    author: "测试",
    light: { bg: "#f5f7fa", panel: "#ffffff", ink: "#101820", accent: "#0b6e99" },
    dark: { bg: "#0b141c", panel: "#122230", ink: "#edf5fb", accent: "#52c7f2" },
    style: {
      radius: 16, card_radius: 20, border_width: 1, shadow: 0.8, blur: 16, serif: false,
      card_background: { asset: "bg", slice: 12, opacity: 0.6 },
    },
    effects: { background: "glow", intensity: 0.5 },
    background: {
      light: { asset: "bg", fit: "cover", opacity: 0.6, dim: 0.2 },
      dark: { asset: "bg", fit: "cover", opacity: 0.4 },
    },
    player_style: { archetype: "cover", cover: "square", controls: ["prev", "play", "next"], progress: "line", background: "asset", background_asset: "bg" },
    lyric_style: { layout: "paper", align: "left", highlight: "line", effect: "glow", effect_intensity: 0.4 },
    assets: [{ id: "bg", kind: "image", path: "bg.png" }],
  };
}

test("theme import/export: ZIP package via picker, validation errors, persistence and runtime glass/background degradation", async () => {
  const spec = importedThemeSpec();
  const png = base64Decode(PNG_B64);
  const zipBytes = writeZip([
    { path: "theme.json", data: utf8Encode(JSON.stringify(spec)) },
    { path: "assets/bg.png", data: png },
  ]);
  const badZip = writeZip([{ path: "theme.json", data: utf8Encode(JSON.stringify(spec)) }]);
  const plainTheme = {
    schema: 2, id: "import-json", name: "JSON 主题",
    light: { bg: "#ffffff", panel: "#f4f4f4", ink: "#111111", accent: "#0a6e99" },
  };
  let nextPick: any[] = [];
  const app = await open("./App.tsx", {
    platform: "windows",
    network: { "*": () => ({ error: "offline" }) },
    modules: {
      "nsh/desktop": { "FileDialog.saveFile": () => null },
    },
  });
  app.onPick(() => nextPick);
  await gotoThemes(app);

  // ZIP package import with verified asset.
  nextPick = [{ name: "import-pack.zip", data: zipBytes }];
  await app.press("id:theme-import");
  await app.waitFor("id:theme-row-import-pack");
  expect(app.texts()).toContain("已导入 · v2 · glow · import-pack");

  // Missing asset ZIP is rejected with a readable error.
  nextPick = [{ name: "broken.zip", data: badZip }];
  await app.press("id:theme-import");
  await until(app, () => app.texts().join("\n").includes("缺少资源：assets/bg.png"), "missing asset toast");

  // Invalid JSON schema error.
  nextPick = [{ name: "old.json", data: utf8Encode(JSON.stringify({ schema: 1, id: "old-one", name: "旧版", light: spec.light, player_style: { archetype: "cover" } })) }];
  await app.press("id:theme-import");
  await until(app, () => app.texts().join("\n").includes("schema 1"), "schema error toast");

  // Plain JSON import works without assets.
  nextPick = [{ name: "plain.json", data: utf8Encode(JSON.stringify(plainTheme)) }];
  await app.press("id:theme-import");
  await app.waitFor("id:theme-row-import-json");

  // Activate imported ZIP theme: glass + background layer resolved at runtime.
  await app.press("id:theme-row-import-pack");
  await app.waitFor("id:theme-backdrop");
  await until(app, () => {
    const style: any = app.viewStyle("id:player-style-preview");
    return style && typeof style.backgroundColor === "string" && /^#[0-9a-f]{8}$/i.test(style.backgroundColor);
  }, "glass preview applied");
  const preview: any = app.viewStyle("id:player-style-preview");
  expect(typeof preview.backgroundColor).toBe("string");
  // Export JSON to clipboard keeps the full v2 payload.
  await app.press("id:theme-export-import-pack");
  const exported = JSON.parse(app.clipboard() || "{}");
  expect(exported.id).toBe("import-pack");
  expect(exported.background.light.asset).toBe("bg");
  expect(exported.player_style.background_asset).toBe("bg");
  // Package export with desktop save dialog cancel (returns false silently).
  await app.press("id:theme-export-zip-import-pack");
  await app.wait(40);
  await until(app, () => Boolean(app.storage()[STATE_KEY]?.includes("import-pack")), "imported theme persisted");
  await until(app, () => Boolean(app.storage()["myt.nsh.theme-assets.v1"]?.includes("import-pack")), "assets persisted");
  await app.wait(60);
  const saved = app.storage();
  app.dispose();

  // Reopen with persisted assets: theme, previews and backdrop restore offline.
  const restored = await open("./App.tsx", {
    platform: "windows",
    network: { "*": () => ({ error: "offline" }) },
    storage: saved,
  });
  await restored.waitFor("id:theme-backdrop");
  await restored.waitFor("id:home-theme-chip");
  await gotoThemes(restored);
  await restored.waitFor("id:theme-row-import-pack");
  expect(restored.accessibility("id:theme-row-import-pack")?.selected).toBe(true);
  await until(restored, () => {
    const style: any = restored.viewStyle("id:player-style-preview");
    return style && typeof style.backgroundColor === "string" && /^#[0-9a-f]{8}$/i.test(style.backgroundColor);
  }, "glass restored");
  restored.dispose();

  // E-Ink persisted a11y: glass, backdrop and effects degrade away.
  const einkState = JSON.parse(saved[STATE_KEY]);
  einkState.a11y = { highContrast: false, eink: true, fontScale: 1, reduceMotion: false };
  const eink = await open("./App.tsx", {
    platform: "windows",
    network: { "*": () => ({ error: "offline" }) },
    storage: { ...saved, [STATE_KEY]: JSON.stringify(einkState) },
  });
  await eink.waitFor("id:home-theme-chip");
  expect(eink.count("id:theme-backdrop")).toBe(0);
  await gotoThemes(eink);
  await eink.wait(60);
  const einkBg: any = (eink.viewStyle("id:player-style-preview") as any)?.backgroundColor;
  // Opaque panel surface: alpha ff means glass translucency was dropped.
  expect(typeof einkBg).toBe("string");
  expect(/^#[0-9a-f]{8}$/i.test(einkBg) && /ff$/i.test(einkBg)).toBe(true);
  eink.dispose();

  // Reduce motion persisted: decorative effects hidden, static theme still loads.
  const calmState = JSON.parse(saved[STATE_KEY]);
  calmState.a11y = { highContrast: false, eink: false, fontScale: 1, reduceMotion: true };
  const calm = await open("./App.tsx", {
    platform: "windows",
    network: { "*": () => ({ error: "offline" }) },
    storage: { ...saved, [STATE_KEY]: JSON.stringify(calmState) },
  });
  await calm.waitFor("id:theme-backdrop");
  await gotoThemes(calm);
  await until(calm, () => {
    const style: any = calm.viewStyle("id:player-style-preview");
    return style && typeof style.backgroundColor === "string" && /^#[0-9a-f]{8}$/i.test(style.backgroundColor);
  }, "reduce motion keeps static glass");
  calm.dispose();
});

test("theme package export: saved through desktop dialog and reports result", async () => {
  const app = await open("./App.tsx", {
    platform: "windows",
    network: { "*": () => ({ error: "offline" }) },
    modules: {
      "nsh/desktop": { "FileDialog.saveFile": () => "D:\\gpui-worktrees\\themes\\out\\nsh-export-test.zip" },
      "fs/promises": { writeFile: () => undefined },
    },
  });
  await gotoThemes(app);
  await app.press("id:theme-export-zip-builtin-spotify");
  await until(app, () => app.texts().join("\n").includes("已导出「Spotify」主题包"), "export toast");
  app.dispose();
});
