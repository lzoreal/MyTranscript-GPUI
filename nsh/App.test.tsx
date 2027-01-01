import { expect, open, test } from "nsh/test";
import { RADIO_STATIONS } from "./src/data/radio";

function findNode(app: any, testID: string): any {
  const walk = (nodes: any[]): any => {
    for (const n of nodes ?? []) {
      if (n.testID === testID) return n;
      const hit = walk(n.children ?? []);
      if (hit) return hit;
    }
    return null;
  };
  return walk(app.layoutTree());
}

test("home boots with hero, plugins and compact tabs", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  const texts = app.texts();
  expect(texts).toContain("MyTranscript");
  expect(texts).toContain("纸感");
  expect(texts).toContain("夜航");
  expect(texts).toContain("环球新闻");
  expect(texts).toContain("深夜爵士");
  expect(app.viewStyle("id:home-hero")).not.toBeNull();
  expect(app.viewStyle("id:bottom-tabs")).not.toBeNull();
  expect(app.viewStyle("id:mini-player")).toBeNull();
  expect(app.viewStyle("id:sidebar-theme")).toBeNull();
});

test("radio search, category filter and follow", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-radio");
  await app.waitFor("id:radio-list");
  expect(app.texts()).toContain("电台");
  expect(app.texts("id:radio-count")[0]).toBe(`${RADIO_STATIONS.length} / ${RADIO_STATIONS.length} 个`);

  await app.press("id:radio-cat-music");
  const musicCount = app.texts("id:radio-count")[0];
  expect(musicCount).not.toBe(`${RADIO_STATIONS.length} / ${RADIO_STATIONS.length} 个`);

  await app.press("id:radio-cat-all");
  await app.type("id:radio-search", "zzzzzz-no-such-station");
  await app.waitFor("text:没有匹配的电台");
  await app.press("id:radio-clear-filter");
  expect(app.texts()).not.toContain("没有匹配的电台");
  expect(app.texts("id:radio-count")[0]).toBe(`${RADIO_STATIONS.length} / ${RADIO_STATIONS.length} 个`);

  const first = RADIO_STATIONS[1];
  expect(first).toBeTruthy();
  await app.press(`id:station-follow-${first.id}`);
  await app.press("id:nav-library");
  await app.waitFor("id:library-tab-followed");
  expect(app.texts()).toContain(first.name);
  expect(app.texts()).toContain("订阅 4");
});

test("playing a station opens player, pauses, resumes and floats mini player", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  const first = RADIO_STATIONS[0];
  await app.press("id:nav-radio");
  await app.waitFor(`id:station-play-${first.id}`);
  await app.press(`id:station-play-${first.id}`);
  await app.waitFor("id:player-title");
  expect(app.texts("id:player-title")[0]).toBe(first.name);
  expect(app.texts()).toContain("直播");

  const calls = app.audio();
  expect(calls.some((c) => c.command === "open" && c.src === first.url)).toBe(true);
  expect(calls.some((c) => c.command === "resume")).toBe(true);

  const liveBefore = app.texts("id:player-live-status")[0];
  console.log("LIVE STATUS", liveBefore);

  await app.press("id:player-toggle");
  await app.waitFor("text:已暂停");
  expect(app.audio().some((c) => c.command === "pause")).toBe(true);

  await app.press("id:player-toggle");
  expect(app.audio().filter((c) => c.command === "resume").length).toBeGreaterThanOrEqual(2);

  await app.press("id:header-back");
  await app.waitFor("id:mini-player");
  const style: any = app.viewStyle("id:mini-player");
  expect(style.cornerRadii[0]).toBe(999);
  expect(style.boxShadow?.length).toBeGreaterThan(0);
  expect(style.backgroundColor).toBeTruthy();
  expect(app.texts("id:mini-title")[0]).toBe(first.name);
  const mini = findNode(app, "mini-player");
  console.log("MINI FRAME", JSON.stringify(mini.frame), "ROOT", JSON.stringify(app.layoutTree()[0]?.frame));
  expect(mini.frame.x).toBeGreaterThan(0);
  expect(mini.frame.width).toBeGreaterThanOrEqual(220);
  expect(mini.frame.height).toBe(56);

  await app.press("id:mini-play-toggle");
  expect(app.texts("id:mini-status")[0]).toBe("已暂停");
});

test("demo track: lyrics seek, transcript tab, style slots", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:hero-play");
  await app.waitFor("id:player-title");
  expect(app.texts("id:player-title")[0]).toBe("夜航");
  expect(app.texts()).toContain("内置试听");
  await app.waitFor("id:lyric-active");
  expect(app.texts("id:lyric-active")[0]).toBe("夜色缓缓合上城市的窗");
  expect(app.audio().some((c) => c.command === "open" && c.src.includes("night-flight"))).toBe(true);

  await app.press("id:lyric-line-4");
  const seeks = app.audio().filter((c) => c.command === "seek");
  expect(seeks.some((c) => c.position === 16)).toBe(true);
  await app.waitFor("text:夜航的人不问终点");
  expect(app.texts("id:lyric-active")[0]).toBe("夜航的人不问终点");

  await app.press("id:player-tab-transcript");
  await app.waitFor("id:transcript-active");
  expect(app.texts()).toContain("主持人");
  await app.press("id:transcript-line-5");
  expect(app.audio().filter((c) => c.command === "seek").some((c) => c.position === 25)).toBe(true);
  await app.waitFor("text:感谢收听，晚安。");
  expect(app.texts("id:transcript-active")[0]).toBe("感谢收听，晚安。");

  await app.press("id:header-back");
  await app.waitFor("id:mini-player");
  expect(app.viewStyle("id:mini-player")).not.toBeNull();
});

test("lyric highlighting only re-renders rows when the active line index changes", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:hero-play");
  await app.waitFor("id:lyric-active");
  await app.wait(100);

  // Seeking inside the line that is already active must not rebuild the lyric rows.
  const beforeSame = app.workCounts();
  await app.press("id:lyric-line-0");
  const same = app.workCounts();
  expect(app.texts("id:lyric-active")[0]).toBe("夜色缓缓合上城市的窗");
  expect(same.textMeasures - beforeSame.textMeasures).toBe(0);
  const sameMounts = same.mountItems - beforeSame.mountItems;

  // Moving to another line updates the highlight and only then remeasures/re-mounts rows.
  await app.press("id:lyric-line-4");
  await app.waitFor("text:夜航的人不问终点");
  const changed = app.workCounts();
  expect(app.texts("id:lyric-active")[0]).toBe("夜航的人不问终点");
  expect(changed.textMeasures - same.textMeasures).toBeGreaterThan(0);
  expect(changed.mountItems - same.mountItems).toBeGreaterThan(sameMounts);
});

test("themes: built-in switching updates player style preview and slots", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.press("id:row-themes");
  await app.waitFor("id:theme-list");
  for (const name of ["纸感", "苹果播客", "Spotify", "播控台", "海报墙", "夜读"]) {
    expect(app.texts()).toContain(name);
  }
  await app.waitFor("id:preview-progress-line");
  await app.press("id:theme-row-builtin-console");
  await app.waitFor("id:preview-progress-waveform");
  expect(app.viewStyle("id:preview-cover-hidden")).toBeNull();
  expect(app.viewStyle("id:preview-cover-square")).toBeNull();

  await app.press("id:player-slot-builtin-pack-folia-poster");
  await app.waitFor("id:preview-progress-segmented");
  await app.waitFor("id:preview-cover-square");

  await app.press("id:lyric-slot-night-study");
  await app.wait(40);
  expect(app.accessibility("id:lyric-slot-night-study")?.selected).toBe(true);
  const lyricStyle: any = app.viewStyle("id:lyric-preview-current");
  expect(lyricStyle).not.toBeNull();

  await app.press("id:theme-row-builtin-spotify");
  expect(app.accessibility("id:theme-row-builtin-spotify")?.selected).toBe(true);
  await app.press("id:player-slot-follow");
  await app.press("id:lyric-slot-follow");
  await app.waitFor("id:preview-progress-line");

  await app.press("id:theme-export-builtin-spotify");
  const copied = app.clipboard();
  expect(copied).not.toBeNull();
  const exported = JSON.parse(copied || "{}");
  expect(exported.id).toBe("builtin-spotify");
  expect(exported.schema).toBe(2);
});

test("custom theme restored from storage can be applied and removed", async () => {
  const custom = {
    schema: 2,
    id: "user-aurora",
    name: "极光测试",
    readonly: false,
    light: { bg: "#f2f7fb", panel: "#ffffff", ink: "#10202c", accent: "#0b6e99" },
    dark: { bg: "#0b1620", panel: "#12242f", ink: "#eaf4fb", accent: "#4cc9f0" },
    player_style: { archetype: "vinyl", cover: "circle", controls: ["prev", "play", "next"], progress: "line" },
    lyric_style: { layout: "scroll", align: "center", highlight: "line", effect: "none" },
  };
  const app = await open("./App.tsx", {
    platform: "windows",
    storage: {
      "myt.nsh.state.v1": JSON.stringify({
        appearance: "dark",
        a11y: { highContrast: false, eink: false, fontScale: 1.1, reduceMotion: true },
        activeThemeId: "user-aurora",
        playerStyleSlot: null,
        lyricStyleSlot: null,
        customThemes: [custom],
        followed: [],
        favorites: [],
        history: [],
      }),
    },
  });
  await app.waitFor("id:home-theme-chip");
  expect(app.accessibility("id:home-theme-chip")?.label).toContain("极光测试");

  await app.press("id:home-theme-chip");
  await app.waitFor("id:theme-row-user-aurora");
  expect(app.texts()).toContain("已导入 · v2 · user-aurora");
  expect(app.accessibility("id:theme-row-user-aurora")?.selected).toBe(true);

  await app.press("id:theme-remove-user-aurora");
  expect(app.viewStyle("id:theme-row-user-aurora")).toBeNull();
  expect(app.accessibility("id:home-theme-chip")?.label ?? "").not.toContain("极光测试");
});

test("plugins: toggling a declarative plugin removes its home slot; native quickjs runtime is available", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.waitFor("id:plugin-slot-myt.deep-night-radio");
  expect(app.viewStyle("id:plugin-slot-myt.world-news")).not.toBeNull();

  await app.press("id:nav-me");
  await app.press("id:row-plugins");
  await app.waitFor("id:plugin-row-myt.deep-night-radio");
  expect(app.texts("id:plugin-status-myt.deep-night-radio")[0]).toBe("运行中 · declarative");
  expect(app.texts("id:plugin-status-music-home")[0]).toBe("未启用 · quickjs");
  expect(app.accessibility("id:plugin-switch-myt.deep-night-radio")?.checked).toBe("true");
  // 桌面端已接入原生 QuickJS 运行时，未启用的 QuickJS 插件可通过权限确认启用。
  expect(app.accessibility("id:plugin-switch-music-home")?.disabled).not.toBe(true);
  await app.press("id:plugin-switch-music-home");
  await app.waitFor("id:plugin-auth-dialog-music-home");
  await app.press("id:plugin-auth-cancel-music-home");
  await app.waitUntil(() => !app.shows("id:plugin-auth-dialog-music-home"));

  await app.press("id:plugin-switch-myt.deep-night-radio");
  await app.waitFor("id:plugin-status-myt.deep-night-radio");
  expect(app.texts("id:plugin-status-myt.deep-night-radio")[0]).toBe("未启用 · declarative");
  expect(app.accessibility("id:plugin-switch-myt.deep-night-radio")?.checked).toBe("false");

  await app.press("id:header-back");
  await app.press("id:nav-home");
  await app.waitFor("id:home-hero");
  expect(app.viewStyle("id:plugin-slot-myt.deep-night-radio")).toBeNull();
  expect(app.viewStyle("id:plugin-slot-myt.world-news")).not.toBeNull();
});

test("appearance settings: mode, high contrast, eink, font scale reset", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:nav-me");
  await app.press("id:row-appearance");
  await app.waitFor("id:appearance-mode-dark");
  expect(app.accessibility("id:appearance-mode-system")?.selected).toBe(true);

  await app.press("id:appearance-mode-dark");
  expect(app.accessibility("id:appearance-mode-dark")?.selected).toBe(true);
  await app.press("id:a11y-high-contrast");
  await app.press("id:a11y-eink");
  await app.press("id:a11y-reduce-motion");

  await app.press("id:reset-appearance");
  expect(app.accessibility("id:appearance-mode-system")?.selected).toBe(true);
  expect(app.texts("id:font-scale-value")[0]).toBe("100%");
});

test("appearance switches repaint the palette and reset restores it", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.waitFor("id:home-hero");
  const lightAccent = (app.viewStyle("id:home-hero") as any).backgroundColor;

  await app.press("id:nav-me");
  await app.press("id:row-appearance");
  await app.waitFor("id:appearance-mode-dark");
  await app.press("id:appearance-mode-dark");
  await app.press("id:a11y-eink");
  await app.press("id:header-back");
  await app.press("id:nav-home");
  await app.waitFor("id:home-hero");
  const darkAccent = (app.viewStyle("id:home-hero") as any).backgroundColor;
  expect(darkAccent).not.toBe(lightAccent);

  await app.press("id:nav-me");
  await app.press("id:row-appearance");
  await app.waitFor("id:reset-appearance");
  await app.press("id:reset-appearance");
  await app.press("id:header-back");
  await app.press("id:nav-home");
  await app.waitFor("id:home-hero");
  expect((app.viewStyle("id:home-hero") as any).backgroundColor).toBe(lightAccent);
});

test("wide desktop layout uses sidebar instead of bottom tabs", async () => {
  const app = await open("./App.tsx", { width: 1200, height: 800, platform: "windows" });
  await app.waitFor("id:sidebar-theme");
  expect(app.viewStyle("id:bottom-tabs")).toBeNull();
  expect(app.texts()).toContain("MyTranscript");
  await app.press("id:nav-radio");
  await app.waitFor("id:radio-list");
  const first = RADIO_STATIONS[1];
  await app.press(`id:station-play-${first.id}`);
  await app.waitFor("id:player-title");
  await app.press("id:header-back");
  await app.waitFor("id:mini-player");
  const mini = findNode(app, "mini-player");
  const root = app.layoutTree()[0]?.frame;
  console.log("WIDE MINI", JSON.stringify(mini.frame), "ROOT", JSON.stringify(root));
  expect(Math.round(mini.frame.x + mini.frame.width + 26)).toBe(1200);
  expect(Math.round(mini.frame.y + mini.frame.height + 22)).toBe(800);
  expect(mini.frame.width).toBe(320);
});
