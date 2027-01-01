// Round 7 workflow 7: four-tab dock parity (播客/电台/发现/音乐), availability-backed
// discover/music tabs, non-dock library/me page states and legacy v1 config migration.
import { expect, open, test } from "nsh/test";
import { HOME_LAYOUT_KEY, defaultHomeLayout, encodeLayout } from "../home/modules";
import { PLUGIN_REGISTRY_KEY } from "../../plugins/registry";
import { DOCK_CONFIG_STORAGE_KEY, LEGACY_DOCK_CONFIG_STORAGE_KEY } from "../shell/dockConfig";

const APP = "../../../App.tsx";
const TEST_MUSIC_PLUGIN_ID = "test.music-home";
// Minimal runnable media.home plugin script: activates cleanly under native QuickJS.
const TEST_MUSIC_SCRIPT_B64 =
  "ZXhwb3J0IGRlZmF1bHQgeyBhY3RpdmF0ZShhcGkpIHsgYXBpLnByb3ZpZGVycy5yZWdpc3RlcigibWVkaWEuaG9tZSIsIHt9KTsgfSB9Ow==";

function testMusicPluginRegistry(): string {
  return JSON.stringify({
    schemaVersion: 1,
    trustPolicy: { requireSignature: false, trustedPublicKeys: [] },
    plugins: [
      {
        manifest: {
          manifestVersion: 1,
          id: TEST_MUSIC_PLUGIN_ID,
          name: "测试音乐",
          version: "1.0.0",
          apiVersion: "1",
          runtime: "quickjs",
          entry: "main.mjs",
          permissions: ["audio.music", "network.http", "storage", "credentials"],
          provides: ["media.home"],
        },
        enabled: true,
        grantedPermissions: ["audio.music", "network.http", "storage", "credentials"],
        signature: { state: "unsigned" },
        source: "local",
        files: { "main.mjs": TEST_MUSIC_SCRIPT_B64 },
      },
    ],
  });
}

test("discover is a real dock tab with tab route and correct top/back state; Me stays a top-bar page state", async () => {
  const app = await open(APP, { platform: "android" });
  await app.waitFor("id:android-dock-home");
  await app.waitFor("id:android-dock-discover");
  expect(app.viewStyle("id:android-dock-radio")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-search")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-me")).toBeNull();
  expect(app.viewStyle("id:android-dock-music")).toBeNull();

  await app.press("id:android-dock-discover");
  await app.waitFor("id:android-discover-scroll");
  expect(app.accessibility("id:android-dock-discover")!.selected).toBe(true);
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(false);
  // As a dock tab, Discover keeps the primary-page top bar (Me entry, no back arrow).
  expect(app.viewStyle("id:android-discover-topbar")).not.toBeNull();
  expect(app.viewStyle("id:android-topbar-me")).not.toBeNull();
  expect(app.viewStyle("id:android-topbar-back")).toBeNull();
  // Standalone compat page still renders inside the Android chrome.
  expect(app.viewStyle("id:android-dock")).not.toBeNull();

  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(false);
  expect(app.accessibility("id:android-dock-discover")!.selected).toBe(false);

  await app.press("id:android-dock-home");
  await app.waitFor("id:android-home-scroll");
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);
});

test("music tab follows the real media.home plugin source, renders with tab top bar and disappears when the plugin is disabled", async () => {
  const app = await open(APP, {
    platform: "android",
    storage: { [PLUGIN_REGISTRY_KEY]: testMusicPluginRegistry() },
  });
  await app.waitFor("id:android-dock-home");
  await app.waitFor("id:android-dock-music");
  expect(app.viewStyle("id:android-dock-music")).not.toBeNull();

  // Dock config sheet exposes the music row only because a usable plugin is enabled.
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  expect(app.viewStyle("id:android-dock-config-row-music")).not.toBeNull();
  expect(app.accessibility("id:android-dock-config-toggle-music")!.checked).toBe("true");
  expect(app.viewStyle("id:android-dock-config-row-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-me")).toBeNull();
  await app.press("id:android-dock-config-close");

  await app.press("id:android-dock-music");
  await app.waitFor("id:android-music-page");
  await app.waitFor("id:android-music-topbar");
  expect(app.accessibility("id:android-dock-music")!.selected).toBe(true);
  // As a dock tab: primary-page top bar (Me entry) instead of the standalone back arrow.
  expect(app.viewStyle("id:android-topbar-me")).not.toBeNull();
  expect(app.viewStyle("id:android-topbar-back")).toBeNull();

  // Disable the media.home plugin in plugin management; returning to the main screen drops the tab.
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-plugins");
  await app.waitFor("id:android-plugin-runtime");
  await app.waitFor(`id:android-plugin-switch-${TEST_MUSIC_PLUGIN_ID}`);
  expect(app.accessibility(`id:android-plugin-switch-${TEST_MUSIC_PLUGIN_ID}`)!.checked).toBe("true");
  await app.press(`id:android-plugin-switch-${TEST_MUSIC_PLUGIN_ID}`);
  await app.waitUntil(() => app.accessibility(`id:android-plugin-switch-${TEST_MUSIC_PLUGIN_ID}`)!.checked === "false");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.waitUntil(() => !app.shows("id:android-dock-music"));
  expect(app.viewStyle("id:android-dock-home")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-radio")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-discover")).not.toBeNull();

  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  expect(app.viewStyle("id:android-dock-config-row-music")).toBeNull();
  await app.press("id:android-dock-config-close");

  await app.press("id:android-dock-home");
  await app.waitFor("id:android-home-scroll");
  expect(app.viewStyle("id:android-dock-music")).toBeNull();
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(true);
});

test("library stays a non-dock page reachable from its own entry, with top-bar Me and no dock selection", async () => {
  const now = Date.now();
  const state = {
    schemaVersion: 2,
    appearance: "light",
    podcastSubscriptions: [
      {
        id: "sub-lib-1",
        title: "资料库测试播客",
        feedUrl: "https://example.com/feed.xml",
        htmlUrl: "https://example.com/",
        imageUrl: "",
        description: "",
        link: "",
        lastFetchedAt: now - 1000,
        items: [
          {
            guid: "lib-ep-1",
            title: "第一集：开场",
            pubDateMillis: now - 1000,
            durationSec: 300,
            audioUrl: "https://example.com/ep1.mp3",
            description: "",
          },
        ],
      },
    ],
  };
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://library",
    storage: { "myt.nsh.state.v2": JSON.stringify(state) },
  });
  await app.waitFor("id:android-library-page");
  await app.waitFor("id:android-library-show-sub-lib-1");
  expect(app.texts().join(" ")).toContain("资料库测试播客");
  expect(app.texts().join(" ")).toContain("第一集：开场");
  expect(app.viewStyle("id:android-dock")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-me")).toBeNull();
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(false);

  await app.press("id:android-library-me");
  await app.waitFor("id:android-me-stats");
  expect(app.accessibility("id:android-dock-home")!.selected).toBe(false);
});

test("discover availability follows the real home Discover module config and shows the blocked sheet row", async () => {
  const layout = defaultHomeLayout();
  const app = await open(APP, {
    platform: "android",
    storage: {
      [HOME_LAYOUT_KEY]: encodeLayout({ ...layout, hidden: [...layout.hidden, "Discover"] }),
    },
  });
  await app.waitFor("id:android-dock-home");
  await app.waitUntil(() => !app.shows("id:android-dock-discover"));
  expect(app.viewStyle("id:android-dock-home")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-radio")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-discover")).toBeNull();

  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  await app.waitFor("id:android-dock-config-blocked-discover");
  expect(app.texts("id:android-dock-config-blocked-discover")[0]).toBe("模块已关闭");
  expect(app.viewStyle("id:android-dock-config-toggle-discover")).toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-discover")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-music")).toBeNull();
  await app.press("id:android-dock-config-close");
});

test("legacy v1 dock config (with library/me) migrates into the v2 four-tab key", async () => {
  const legacy = JSON.stringify({
    order: "me,radio,home,library",
    hidden: ["home", "library", "me"],
    searchVisible: false,
  });
  const app = await open(APP, {
    platform: "android",
    storage: { [LEGACY_DOCK_CONFIG_STORAGE_KEY]: legacy },
  });
  await app.waitFor("id:android-dock-home");
  const migratedJson = JSON.stringify({ order: "radio,home,discover,music", hidden: [], searchVisible: false });
  await app.waitUntil(() => app.storage()[DOCK_CONFIG_STORAGE_KEY] === migratedJson);
  await app.waitUntil(() => app.shows("id:android-dock-radio") && app.shows("id:android-dock-discover"));
  // User home/radio relative order survives migration; old library/me entries are gone.
  expect(app.layout("id:android-dock-radio")!.x).toBeLessThan(app.layout("id:android-dock-home")!.x);
  expect(app.viewStyle("id:android-dock-search")).toBeNull();
  expect(app.viewStyle("id:android-dock-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-me")).toBeNull();
  // The legacy key is left untouched.
  expect(app.storage()[LEGACY_DOCK_CONFIG_STORAGE_KEY]).toBe(legacy);

  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-dock-config");
  await app.waitFor("id:android-dock-config-sheet");
  expect(app.viewStyle("id:android-dock-config-row-radio")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-discover")).not.toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-library")).toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-me")).toBeNull();
  expect(app.viewStyle("id:android-dock-config-row-music")).toBeNull();
  expect(app.accessibility("id:android-dock-config-toggle-radio")!.checked).toBe("true");
  expect(app.accessibility("id:android-dock-config-toggle-discover")!.checked).toBe("true");
  expect(app.viewStyle("id:android-dock-config-reset")).not.toBeNull();
  await app.press("id:android-dock-config-close");

  await app.press("id:android-dock-radio");
  await app.waitFor("id:android-radio-page");
  expect(app.accessibility("id:android-dock-radio")!.selected).toBe(true);
});
