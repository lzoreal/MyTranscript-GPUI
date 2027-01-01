// Round 10 workflow 2: Android Me/settings/theme/plugin/stats/share entry and state audit regressions.
import { expect, open, test } from "nsh/test";
import { PLUGIN_REGISTRY_KEY } from "../../plugins/registry";
import { setGalleryFetcher } from "../../repos/gallery";

const APP = "../../../App.tsx";
// Registers the media.home provider (so the plugin is a usable audio source / music home).
const AUDIO_SCRIPT_B64 =
  "ZXhwb3J0IGRlZmF1bHQgeyBhY3RpdmF0ZShhcGkpIHsgYXBpLnByb3ZpZGVycy5yZWdpc3RlcigibWVkaWEuaG9tZSIsIHt9KTsgfSB9Ow==";
const NOOP_SCRIPT_B64 = "ZXhwb3J0IGRlZmF1bHQgeyBhY3RpdmF0ZSgpIHsgfSB9Ow==";

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

function contentSeed(): Record<string, string> {
  const now = new Date();
  const nowMs = now.getTime();
  const month = `${now.getFullYear()}-${pad2(now.getMonth() + 1)}`;
  const today = `${month}-${pad2(now.getDate())}`;
  const subId = "sub-r10-1";
  const guid = "ep-r10-1";
  const episodeKey = `episode:${subId}:${guid}`;
  const state = {
    schemaVersion: 2,
    appearance: "light",
    podcastSubscriptions: [
      {
        id: subId,
        title: "巡检播客",
        feedUrl: "https://example.com/feed.xml",
        htmlUrl: "https://example.com/",
        imageUrl: "",
        description: "",
        link: "",
        lastFetchedAt: nowMs - 1000,
        items: [
          {
            guid,
            title: "巡检单集",
            pubDateMillis: nowMs - 1000,
            durationSec: 300,
            audioUrl: "https://example.com/ep.mp3",
            description: "",
          },
        ],
      },
    ],
  };
  const listening = {
    entries: [{ episodeId: episodeKey, show: "巡检播客", title: "巡检单集", seconds: 120, month, date: today }],
    finished: [],
  };
  const library = {
    favorites: [
      {
        subId,
        guid,
        title: "巡检单集",
        show: "巡检播客",
        artwork: "",
        durationSec: 300,
        savedAt: nowMs - 1000,
      },
    ],
    bookmarks: [
      {
        id: "bookmark-r10",
        episodeId: episodeKey,
        episodeTitle: "巡检单集",
        show: "巡检播客",
        subId,
        guid,
        startSec: 1,
        endSec: 5,
        text: "书签句子",
        zh: "",
        createdAt: nowMs - 1000,
      },
    ],
    notes: [
      {
        id: "note-r10",
        episodeId: episodeKey,
        subId,
        guid,
        episodeTitle: "巡检单集",
        show: "巡检播客",
        body: "笔记内容",
        createdAt: nowMs - 1000,
      },
    ],
  };
  return {
    "myt.nsh.state.v2": JSON.stringify(state),
    "mt.nsh.listening": JSON.stringify(listening),
    "mt.nsh.android.library.v1": JSON.stringify(library),
  };
}

function plugin(id: string, name: string, opts: { script: string; enabled: boolean; granted: string[]; permissions: string[]; provides?: string[] }) {
  return {
    manifest: {
      manifestVersion: 1,
      id,
      name,
      version: "1.0.0",
      apiVersion: "1",
      runtime: "quickjs",
      entry: "main.mjs",
      permissions: opts.permissions,
      provides: opts.provides ?? [],
    },
    enabled: opts.enabled,
    grantedPermissions: opts.granted,
    signature: { state: "unsigned" },
    source: "local",
    files: { "main.mjs": opts.script },
  };
}

function pluginSeed(): string {
  return JSON.stringify({
    schemaVersion: 1,
    trustPolicy: { requireSignature: false, trustedPublicKeys: [] },
    plugins: [
      plugin("test.audio", "测试音源", {
        script: AUDIO_SCRIPT_B64,
        enabled: true,
        permissions: ["audio.music", "network.http", "storage"],
        granted: ["audio.music", "network.http", "storage"],
        provides: ["media.home"],
      }),
      plugin("test.perm", "缺权限插件", {
        script: NOOP_SCRIPT_B64,
        enabled: true,
        permissions: ["network.http", "storage"],
        granted: ["network.http", "storage"],
      }),
      plugin("test.auth", "待授权插件", {
        script: NOOP_SCRIPT_B64,
        enabled: false,
        permissions: ["network.http", "storage"],
        granted: [],
      }),
    ],
  });
}

async function openMe(app: any): Promise<void> {
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
}

test("Me hub exposes real legacy and routable entries with live readouts", async () => {
  const app = await open(APP, { platform: "android", storage: contentSeed() });
  await openMe(app);

  // Legacy entries restored with real counts from the seeded library/listening state.
  await app.waitFor("id:android-me-inbox");
  expect(app.texts("id:android-me-inbox")[0]).toContain("1 未读");
  expect(app.texts("id:android-me-queue")[0]).toContain("空");
  expect(app.texts("id:android-me-favorites")[0]).toContain("1 个");
  expect(app.texts("id:android-me-downloads")[0]).toContain("0 个");
  await app.waitUntil(() => (app.texts("id:android-me-notes")[0] ?? "").includes("书签 1"));
  expect(app.texts("id:android-me-notes")[0]).toContain("笔记 1");
  // Without a media.home plugin the Music entry is omitted instead of becoming a dead entry.
  expect(app.shows("id:android-me-music")).toBe(false);

  // Inbox / queue / calendar / AI assistant / share card are real routes from Me.
  const routes: Array<[string, string, string]> = [
    ["android-me-inbox", "android-inbox-page", "header-back"],
    ["android-me-queue", "android-queue-page", "android-queue-back"],
    ["android-me-calendar", "android-calendar-scroll", "android-topbar-back"],
    ["android-me-ai", "android-ai-page", "header-back"],
  ];
  for (const [row, page, back] of routes) {
    await app.press(`id:${row}`);
    await app.waitFor(`id:${page}`);
    expect(app.viewStyle(`id:${page}`)).not.toBeNull();
    expect(app.texts().join(" ")).not.toContain("迁移中");
    await app.press(`id:${back}`);
    await app.waitFor("id:android-me-stats");
  }

  // Share card renders from the active transcript, switches card kinds, and returns to Me.
  await app.press("id:android-me-share");
  await app.waitFor("id:android-share-preview");
  expect(app.viewStyle("id:android-share-preview")).not.toBeNull();
  await app.press("id:android-share-kind-quote");
  await app.waitFor("id:android-share-kind-quote");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-share");
  await app.waitFor("id:android-share-preview");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");

  // First-level destinations navigate to real tabs; library returns via its Me pill.
  await app.press("id:android-me-library");
  await app.waitFor("id:android-library-page");
  await app.press("id:android-library-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-radio");
  await app.waitFor("id:android-radio-page");
  await app.press("id:android-player-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-discover");
  await app.waitFor("id:android-discover-scroll");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
});

test("Me exposes Music only with a usable media.home plugin and stats day selection resets after leaving", async () => {
  const app = await open(APP, {
    platform: "android",
    storage: { ...contentSeed(), [PLUGIN_REGISTRY_KEY]: pluginSeed() },
  });
  await openMe(app);
  await app.waitFor("id:android-me-music");
  await app.press("id:android-me-music");
  await app.waitFor("id:android-music-page");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");

  // Stats: selecting a day shows its detail; leaving and re-entering clears the stale selection.
  await app.press("id:android-me-stats");
  await app.waitFor("id:stats-total");
  expect(app.viewStyle("id:stats-day-detail")).toBeNull();
  // Press today's bar (last day in the 7-day week row).
  const now = new Date();
  const today = `${now.getFullYear()}-${pad2(now.getMonth() + 1)}-${pad2(now.getDate())}`;
  await app.press(`id:stats-day-${today}`);
  await app.waitFor("id:stats-day-detail");
  expect(app.texts("id:stats-day-detail").join(" ")).toContain("巡检单集");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-stats");
  await app.waitFor("id:stats-total");
  await app.waitUntil(() => app.viewStyle("id:stats-day-detail") === null);
  expect(app.viewStyle("id:stats-day-detail")).toBeNull();
});

test("year-end sample mode resets after leaving the page", async () => {
  const app = await open(APP, { platform: "android" });
  await openMe(app);
  await app.press("id:android-me-year-end");
  await app.waitFor("id:android-year-end-empty");
  await app.press("id:android-year-end-sample");
  await app.waitFor("id:android-year-end-summary");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-year-end");
  await app.waitFor("id:android-year-end-empty");
  expect(app.viewStyle("id:android-year-end-summary")).toBeNull();
  expect(app.shows("id:android-year-end-exit-sample")).toBe(false);
});

test("plugin management shows missing-permission state, inline audio sources, and resets auth dialog on leave", async () => {
  const app = await open(APP, {
    platform: "android",
    storage: { [PLUGIN_REGISTRY_KEY]: pluginSeed() },
  });
  await openMe(app);
  await app.press("id:android-me-plugins");
  await app.waitFor("id:android-plugin-runtime");
  await app.waitFor("id:android-plugin-row-test.audio");

  // Audio sources are surfaced inside plugin management (no separate source model).
  await app.waitFor("id:android-plugin-audio-summary");
  expect(app.texts("id:android-plugin-audio-summary")[0]).toContain("可用 1 / 2");
  expect(app.viewStyle("id:android-plugin-audio-test.audio")).not.toBeNull();
  expect(app.viewStyle("id:android-plugin-audio-music-home")).not.toBeNull();

  // Revoking a declared permission from an enabled plugin switches its real status to missing permission.
  await app.waitFor("id:android-plugin-status-test.perm");
  expect(app.texts("id:android-plugin-status-test.perm")[0]).toContain("运行中");
  await app.press("id:android-plugin-perm-test.perm-storage");
  await app.waitUntil(() => (app.texts("id:android-plugin-status-test.perm")[0] ?? "").includes("缺少权限"));
  await app.waitFor("id:android-plugin-missing-test.perm");
  expect(app.texts("id:android-plugin-missing-test.perm")[0]).toContain("缺少权限");

  // Auth dialog enforces permission confirmation, cancels cleanly, and does not reappear on re-entry.
  await app.press("id:android-plugin-switch-test.auth");
  await app.waitFor("id:android-plugin-auth-dialog-test.auth");
  await app.press("id:android-plugin-auth-confirm-test.auth");
  await app.waitFor("id:android-plugin-auth-error");
  expect(app.texts("id:android-plugin-auth-error")[0]).toContain("请确认全部权限");
  await app.press("id:android-plugin-auth-cancel-test.auth");
  await app.waitUntil(() => app.viewStyle("id:android-plugin-auth-overlay") === null);
  await app.press("id:android-plugin-switch-test.auth");
  await app.waitFor("id:android-plugin-auth-dialog-test.auth");
  await app.press("id:android-plugin-auth-cancel-test.auth");
  await app.waitUntil(() => app.viewStyle("id:android-plugin-auth-overlay") === null);
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-plugins");
  await app.waitFor("id:android-plugin-runtime");
  await app.waitUntil(() => app.viewStyle("id:android-plugin-auth-overlay") === null);
  expect(app.shows("id:android-plugin-auth-overlay")).toBe(false);
});

test("theme gallery repo removal asks for confirmation and editor draft resets after leaving", async () => {
  // Gallery fetch fails fast offline; repository management stays local and deterministic.
  setGalleryFetcher({ fetch: async () => { throw new Error("offline"); } });
  const app = await open(APP, { platform: "android" });
  await openMe(app);
  await app.press("id:android-me-themes");
  await app.waitFor("id:android-repo-input");
  await app.waitFor("id:android-gallery-repo-0");
  await app.waitUntil(() => app.accessibility("id:android-repo-add")?.disabled === false);
  await app.waitUntil(() => app.accessibility("id:android-gallery-refresh")?.disabled === false);

  // Add a second repo, then remove with confirm/cancel.
  await app.type("id:android-repo-input", "https://github.com/example/themes");
  expect(app.value("id:android-repo-input")).toBe("https://github.com/example/themes");
  await app.press("id:android-repo-add");
  await app.waitFor("id:android-gallery-repo-1");
  await app.press("id:android-gallery-repo-remove-1");
  await app.waitFor("id:android-gallery-repo-remove-dialog");
  await app.press("id:android-gallery-repo-remove-dialog-cancel");
  expect(app.viewStyle("id:android-gallery-repo-1")).not.toBeNull();
  await app.press("id:android-gallery-repo-remove-1");
  await app.waitFor("id:android-gallery-repo-remove-dialog");
  await app.press("id:android-gallery-repo-remove-dialog-confirm");
  await app.waitUntil(() => app.viewStyle("id:android-gallery-repo-1") === null);
  expect(app.shows("id:android-gallery-repo-1")).toBe(false);

  // Opening the editor then leaving discards the transient edit form on re-entry.
  await app.press("id:android-theme-edit-builtin-prototype");
  await app.waitFor("id:theme-editor-form");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-themes");
  await app.waitFor("id:android-repo-input");
  await app.waitUntil(() => app.viewStyle("id:theme-editor-form") === null);
  expect(app.shows("id:theme-editor-form")).toBe(false);
});

test("settings appearance reset confirms and WebDAV notices reset on re-entry", async () => {
  const app = await open(APP, { platform: "android" });
  await openMe(app);
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-font-scale");

  // Appearance reset goes through cancel/confirm dialogs and closes cleanly.
  await app.press("id:android-settings-reset-appearance");
  await app.waitFor("id:android-settings-reset-appearance-dialog");
  await app.press("id:android-settings-reset-appearance-dialog-cancel");
  await app.waitUntil(() => app.viewStyle("id:android-settings-reset-appearance-dialog") === null);
  await app.press("id:android-settings-reset-appearance");
  await app.waitFor("id:android-settings-reset-appearance-dialog");
  await app.press("id:android-settings-reset-appearance-dialog-confirm");
  await app.waitUntil(() => app.viewStyle("id:android-settings-reset-appearance-dialog") === null);

  // WebDAV validation notice is not stale on re-entry.
  await app.type("id:android-settings-webdav-url", "http://dav.example.com/root");
  await app.press("id:android-settings-webdav-save");
  await app.waitFor("id:android-settings-webdav-notice");
  expect(app.texts("id:android-settings-webdav-notice")[0]).toContain("WebDAV 地址无效");
  await app.press("id:header-back");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-settings");
  await app.waitFor("id:android-settings-webdav-section");
  await app.waitUntil(() => app.viewStyle("id:android-settings-webdav-notice") === null);
  expect(app.shows("id:android-settings-webdav-notice")).toBe(false);
});
