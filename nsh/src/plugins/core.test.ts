import { expect, test } from "nsh/test";
import {
  apiCompatibility,
  compareVersions,
  isNewerVersion,
  normalizeVersion,
} from "./version";
import {
  PERMISSIONS,
  highRiskPermissions,
  isHighRiskPermission,
  missingPermissions,
  sanitizeGranted,
  validatePermissionList,
} from "./permissions";
import {
  parseManifestObject,
  parseManifestText,
  validateEntryPath,
  validPluginId,
  validOverlayName,
  validProviderRole,
} from "./manifest";
import {
  detailUrl,
  encodeComponent,
  parseDuration,
  parseTracks,
  parseWorks,
  pickStationsForSlot,
  renderTemplate,
  searchUrl,
} from "./declarative";
import { createBuiltinPlugins, DEEP_NIGHT_RADIO, MUSIC_HOME } from "./builtin";
import type { AudioSourceSpec, AudioWork, PluginManifest } from "./types";

function baseQuickjs(overrides: Record<string, any> = {}): Record<string, any> {
  return {
    manifestVersion: 1,
    id: "com.example.radio",
    name: "示例电台",
    version: "1.0.0",
    apiVersion: "1",
    runtime: "quickjs",
    entry: "main.mjs",
    permissions: ["network.http", "audio.music"],
    ...overrides,
  };
}

const SOURCE: AudioSourceSpec = {
  media: "audiobook",
  search: {
    url: "https://librivox.org/api/feed/audiobooks?format=json&title={query}",
    items: "books",
    map: { id: "id", title: "title", artist: "authors.0.last_name" },
  },
  detail: {
    url: "https://librivox.org/api/feed/audiobooks?id={id}&extended=1",
    items: "books.0.sections",
    map: {
      id: "id",
      title: "title",
      artist: "readers.0.display_name",
      stream: "listen_url",
      durationSeconds: "playtime",
    },
  },
};

test("version normalization, comparison and api window", () => {
  expect(normalizeVersion(" v1.2 ")).toBe("1.2.0");
  expect(normalizeVersion("01.02.003")).toBe("1.2.3");
  expect(normalizeVersion("1.2.3-beta.1+build7")).toBe("1.2.3-beta.1");
  expect(normalizeVersion("abc")).toBeNull();
  expect(normalizeVersion("1.2.3.4")).toBeNull();
  expect(normalizeVersion("1.2.3-")).toBeNull();
  expect(normalizeVersion("123456789012345678901")).toBeNull();

  expect(compareVersions("1.10.0", "1.9.0")).toBeGreaterThan(0);
  expect(compareVersions("1.0.0-beta.2", "1.0.0-beta.11")).toBeLessThan(0);
  expect(compareVersions("1.0.0-beta.1", "1.0.0")).toBeLessThan(0);
  expect(compareVersions("1.0.0", "1.0.0+build")).toBe(0);
  expect(isNewerVersion("2.0.0", "1.9.9")).toBe(true);
  expect(isNewerVersion("1.0.0", "1.0.0")).toBe(false);

  expect(apiCompatibility("1", 1).status).toBe("supported");
  expect(apiCompatibility("1.4", 1).status).toBe("supported");
  const deprecated = apiCompatibility("1", 2);
  expect(deprecated.status).toBe("deprecated");
  expect(apiCompatibility("1", 3).status).toBe("unsupported");
  expect(apiCompatibility("2", 1).status).toBe("unsupported");
  expect(apiCompatibility("0", 1).status).toBe("unsupported");
  expect(apiCompatibility("abc", 1).status).toBe("unsupported");
});

test("permission catalog matches protocol and validates declarations", () => {
  expect(PERMISSIONS.length).toBe(20);
  expect(highRiskPermissions()).toContain("credentials");
  expect(highRiskPermissions()).toContain("library.write");
  expect(highRiskPermissions()).toContain("transcript.write");
  expect(highRiskPermissions()).toContain("player.control");
  expect(highRiskPermissions()).toContain("settings.write");
  expect(highRiskPermissions()).toContain("ui.overlay");
  expect(highRiskPermissions()).toContain("files.userSelected");
  expect(isHighRiskPermission("library.read")).toBe(false);
  expect(isHighRiskPermission("commands")).toBe(false);

  const errors: string[] = [];
  expect(validatePermissionList(["network.http", "storage"], errors)).toEqual(["network.http", "storage"]);
  expect(errors).toEqual([]);
  const bad: string[] = [];
  expect(validatePermissionList(["network.http", "network.http", "filesystem.raw"], bad)).toEqual(["network.http"]);
  expect(bad.some((e) => e.includes("重复"))).toBe(true);
  expect(bad.some((e) => e.includes("未知权限"))).toBe(true);
  const notArray: string[] = [];
  validatePermissionList("storage", notArray);
  expect(notArray[0]).toContain("字符串数组");

  expect(sanitizeGranted(["storage", "commands"], ["commands", "bogus"])).toEqual(["commands"]);
  expect(missingPermissions(["storage", "commands"], ["commands"])).toEqual(["storage"]);
});

test("built-in manifests validate and keep home slot declarations", () => {
  for (const record of createBuiltinPlugins()) {
    const res = parseManifestObject(record.manifest);
    expect(res.ok).toBe(true);
    expect(res.manifest!.id).toBe(record.manifest.id);
  }
  const night = parseManifestObject(DEEP_NIGHT_RADIO);
  expect(night.manifest!.declarative!.slot).toBe("home.picks");
  expect(night.manifest!.provides).toEqual(["home.picks"]);
  const music = parseManifestObject(MUSIC_HOME);
  expect(music.manifest!.provides).toEqual(["media.home"]);
  expect(music.compatibility!.status).toBe("supported");
  expect(validPluginId("myt.deep-night-radio")).toBe(true);
  expect(validPluginId("A")).toBe(false);
  expect(validPluginId("..")).toBe(false);
  expect(validPluginId("x".repeat(41))).toBe(false);
  expect(validProviderRole("media.home")).toBe(true);
  expect(validProviderRole("Media.Home")).toBe(false);
  expect(validProviderRole("media")).toBe(false);
  expect(validOverlayName("now-playing-banner")).toBe(true);
  expect(validOverlayName("Bad Name")).toBe(false);
  expect(validateEntryPath("../escape.mjs")).not.toBeNull();
  expect(validateEntryPath("src/main.js")).toBeNull();
});

test("manifest rejects malformed quirks and protocol violations", () => {
  expect(parseManifestObject(null).ok).toBe(false);
  expect(parseManifestText("{bad json").errors[0]).toContain("不是有效的 JSON");
  expect(parseManifestText("{}").errors.length).toBeGreaterThan(0);
  expect(parseManifestObject(baseQuickjs({ id: "UPPER" })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ name: "   " })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ version: "not-semver" })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ apiVersion: "2" })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ permissions: ["network.http", "audio.music", "raw.fs"] })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ entry: "../escape.mjs" })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ entry: "main.txt" })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ entry: undefined })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ audioSource: SOURCE })).errors.join("|")).toContain("不能同时声明 audioSource");
  expect(parseManifestObject(baseQuickjs({ provides: ["Media.Home"] })).ok).toBe(false);
  expect(parseManifestObject(baseQuickjs({ provides: ["media.home", "media.home"] })).ok).toBe(false);

  const declarativeBase = {
    manifestVersion: 1,
    id: "com.example.audio",
    name: "示例音源",
    version: "1.0.0",
    apiVersion: "1",
    runtime: "declarative",
    permissions: ["network.http", "audio.music"],
    audioSource: {
      media: "music",
      search: { url: "https://example.com/search?q={query}", items: "items", map: { id: "id", title: "title" } },
    },
  };
  expect(parseManifestObject(declarativeBase).ok).toBe(true);
  expect(parseManifestObject({ ...declarativeBase, entry: "main.mjs" }).errors.join("|")).toContain("不能声明 entry");
  expect(parseManifestObject({ ...declarativeBase, permissions: ["network.http"] }).errors.join("|")).toContain("audio.music");
  expect(parseManifestObject({ ...declarativeBase, permissions: ["audio.music"] }).errors.join("|")).toContain("network.http");
  expect(parseManifestObject({ ...declarativeBase, provides: ["media.home"] }).errors.join("|")).toContain("runtime=quickjs");
  expect(
    parseManifestObject({ ...declarativeBase, audioSource: { ...declarativeBase.audioSource, search: { url: "http://x.test/q", items: "items", map: { id: "id", title: "title" } } } }).ok,
  ).toBe(false);
  expect(
    parseManifestObject({ ...declarativeBase, audioSource: { ...declarativeBase.audioSource, search: { url: "https://example.com/q", items: "items..x", map: { id: "id", title: "title" } } } }).ok,
  ).toBe(false);
  expect(
    parseManifestObject({ ...declarativeBase, audioSource: { ...declarativeBase.audioSource, search: { url: "https://example.com/q", items: "items", filter: { path: "format" }, map: { id: "id", title: "title" } } } }).ok,
  ).toBe(false);

  const minHost = parseManifestObject(baseQuickjs({ compatibility: { minHostVersion: "9.0.0" } }));
  expect(minHost.ok).toBe(false);
  expect(minHost.errors.join("|")).toContain("宿主版本");
  expect(parseManifestObject(baseQuickjs({ compatibility: { minHostVersion: "0.1.0" } })).ok).toBe(true);

  expect(parseManifestObject(baseQuickjs({ compatibility: { lx: true, musicfree: true } })).errors.join("|")).toContain("不能同时启用");
  expect(parseManifestObject(baseQuickjs({ compatibility: { lx: true }, permissions: ["audio.music"] })).errors.join("|")).toContain("network.http");
  expect(parseManifestObject(baseQuickjs({ compatibility: { lx: true }, permissions: ["network.http"] })).errors.join("|")).toContain("audio.music");
  expect(parseManifestObject(baseQuickjs({ compatibility: { lx: true } })).ok).toBe(true);
  expect(parseManifestObject(baseQuickjs({ compatibility: { musicfree: true }, entry: "main.js" })).ok).toBe(true);
  expect(
    parseManifestObject({ ...declarativeBase, compatibility: { lx: true } }).errors.join("|"),
  ).toContain("仅支持 runtime=quickjs");
});

test("manifest validates triggers and ui declarations", () => {
  expect(
    parseManifestObject(baseQuickjs({ triggers: [{ id: "boot", type: "startup" }] })).errors.join("|"),
  ).toContain("background");
  expect(
    parseManifestObject(
      baseQuickjs({
        permissions: ["network.http", "audio.music", "background"],
        triggers: [{ id: "boot", type: "startup" }, { id: "tick", type: "interval", intervalSeconds: 60 }],
      }),
    ).ok,
  ).toBe(true);
  expect(
    parseManifestObject(
      baseQuickjs({ permissions: ["network.http", "audio.music", "background"], triggers: [{ id: "fast", type: "interval", intervalSeconds: 5 }] }),
    ).errors.join("|"),
  ).toContain("intervalSeconds");
  expect(
    parseManifestObject(
      baseQuickjs({
        permissions: ["network.http", "audio.music", "background"],
        triggers: [{ id: "dup", type: "startup" }, { id: "dup", type: "event", event: "episode.started" }],
      }),
    ).errors.join("|"),
  ).toContain("重复");
  expect(
    parseManifestObject(baseQuickjs({ permissions: ["network.http", "audio.music", "background"], triggers: [{ id: "e", type: "event" }] })).ok,
  ).toBe(false);

  expect(parseManifestObject(baseQuickjs({ ui: { slots: ["player.footer"] } })).errors.join("|")).toContain("ui.slots 权限");
  expect(parseManifestObject(baseQuickjs({ permissions: ["network.http", "audio.music", "ui.slots"], ui: { slots: ["player.footer"] } })).ok).toBe(true);
  expect(
    parseManifestObject(baseQuickjs({ permissions: ["network.http", "audio.music", "ui.slots"], ui: { slots: ["unknown.slot"] } })).errors.join("|"),
  ).toContain("未知宿主插槽");
  expect(
    parseManifestObject(baseQuickjs({ permissions: ["network.http", "audio.music", "ui.overlay"], ui: { overlays: ["now-playing-banner"] } })).ok,
  ).toBe(true);
  expect(parseManifestObject(baseQuickjs({ ui: { overlays: ["now-playing-banner"] } })).errors.join("|")).toContain("ui.overlay 权限");
  expect(
    parseManifestObject(baseQuickjs({ permissions: ["network.http", "audio.music", "ui.overlay"], ui: { overlays: ["Bad Name"] } })).errors.join("|"),
  ).toContain("浮层标识无效");
});

test("legacy declarative JSON audio plugin migrates to unified manifest", () => {
  const raw = {
    id: "com.example.audio",
    name: "示例音源",
    version: "1.0.0",
    capabilities: ["network.fetch", "audio.music"],
    audioSource: {
      media: "music",
      search: { url: "https://example.com/search?q={query}", items: "items", map: { id: "id", title: "title" } },
    },
  };
  const res = parseManifestObject(raw);
  expect(res.ok).toBe(true);
  expect(res.migrated).toBe(true);
  expect(res.manifest!.runtime).toBe("declarative");
  expect(res.manifest!.permissions).toEqual(["network.http", "audio.music"]);
  expect(res.manifest!.apiVersion).toBe("1");
  expect(res.manifest!.version).toBe("1.0.0");

  const noSource = parseManifestObject({ ...raw, audioSource: undefined });
  expect(noSource.ok).toBe(false);
  expect(noSource.errors.join("|")).toContain("缺少 audioSource");
  const badCap = parseManifestObject({ ...raw, capabilities: ["network.fetch", "raw.fs"] });
  expect(badCap.ok).toBe(false);
  expect(badCap.errors.join("|")).toContain("未知能力");
  const mismatch = parseManifestObject({ ...raw, capabilities: ["network.fetch", "audio.music"], audioSource: { ...raw.audioSource, media: "audiobook" } });
  expect(mismatch.ok).toBe(false);
});

test("declarative source templates and response mapping", () => {
  expect(encodeComponent("a b&c=d")).toBe("a%20b%26c%3Dd");
  expect(searchUrl(SOURCE, "three musketeers")).toBe(
    "https://librivox.org/api/feed/audiobooks?format=json&title=three%20musketeers",
  );
  expect(renderTemplate("https://x.test/{workId}/{name}", [["workId", "a b"], ["name", "x"]], true)).toBe(
    "https://x.test/a%20b/x",
  );
  expect(renderTemplate("keep {unknown}", [], true)).toBe("keep {unknown}");

  const works = parseWorks("librivox", SOURCE, {
    books: [
      { id: "123", title: "Test Book", authors: [{ last_name: "Dumas" }], listen_url: "https://archive.org/x.mp3" },
      { id: "123", title: "Duplicate" },
      { id: "", title: "No id" },
    ],
  });
  expect(works.length).toBe(1);
  expect(works[0].title).toBe("Test Book");
  expect(works[0].artist).toBe("Dumas");
  expect(works[0].stream).toBe("");
  expect(works[0].pluginId).toBe("librivox");
  const work: AudioWork = works[0];
  expect(detailUrl(SOURCE, work)).toBe("https://librivox.org/api/feed/audiobooks?id=123&extended=1");

  const tracks = parseTracks("librivox", SOURCE, work, {
    books: [
      {
        sections: [
          { id: "456", title: "Chapter 1", listen_url: "https://archive.org/x/1.mp3", playtime: "1234", readers: [{ display_name: "Reader A" }] },
          { id: "bad", title: "Insecure", listen_url: "http://archive.org/x/2.mp3" },
        ],
      },
    ],
  });
  expect(tracks.length).toBe(1);
  expect(tracks[0].stream).toBe("https://archive.org/x/1.mp3");
  expect(tracks[0].durationSeconds).toBe(1234);
  expect(tracks[0].artist).toBe("Reader A");
  expect(tracks[0].workId).toBe("123");
  expect(parseDuration("1:02:03")).toBe(3723);
  expect(parseDuration("1234")).toBe(1234);
  expect(parseDuration("abc")).toBeUndefined();

  const archive: AudioSourceSpec = {
    media: "music",
    search: { url: "https://archive.org/adv?q={query}", items: "response.docs", map: { id: "identifier", title: "title" } },
    detail: {
      url: "https://archive.org/metadata/{id}",
      items: "files",
      filter: { path: "format", equals: "VBR MP3" },
      map: { id: "name", title: "title", stream: "https://archive.org/download/{workId}/{name}" },
    },
  };
  const archiveWork = parseWorks("archive", archive, { response: { docs: [{ identifier: "abc", title: "Album" }] } })[0];
  const archiveTracks = parseTracks("archive", archive, archiveWork, {
    files: [
      { name: "cover.jpg", format: "JPEG", title: "Cover" },
      { name: "01 track.mp3", format: "VBR MP3", title: "Track One" },
    ],
  });
  expect(archiveTracks.length).toBe(1);
  expect(archiveTracks[0].stream).toBe("https://archive.org/download/abc/01%20track.mp3");

  expect(() => parseWorks("x", SOURCE, { books: "nope" })).toThrow();
  expect(() => parseTracks("x", archive, archiveWork, {})).toThrow();
});

test("home slot selector filters, falls back and dedupes by name", () => {
  const stations: any[] = [
    { id: "a", name: "Jazz One", categories: ["music"], subcategories: ["jazz"] },
    { id: "b", name: "Jazz One", categories: ["music"], subcategories: ["jazz"] },
    { id: "c", name: "Rock", categories: ["music"], subcategories: ["rock"] },
    { id: "d", name: "News", categories: ["news"], subcategories: ["world-news"] },
  ];
  // 子分类命中数不足 limit 时回退到仅分类匹配，并按名称去重
  const picks = pickStationsForSlot({ slot: "home.picks", title: "深夜", categories: ["music"], subcategories: ["jazz"], limit: 3 }, stations);
  expect(picks.map((s) => s.id)).toEqual(["a", "c"]);
  expect(pickStationsForSlot({ slot: "home.picks", title: "深夜", categories: ["music"], subcategories: ["jazz"], limit: 1 }, stations).map((s) => s.id)).toEqual(["a"]);
  const fallback = pickStationsForSlot({ slot: "home.picks", title: "深夜", categories: ["music"], subcategories: ["ambient"], limit: 2 }, stations);
  expect(fallback.map((s) => s.id)).toEqual(["a", "c"]);
  expect(pickStationsForSlot({ slot: "home.headlines", title: "新闻", categories: ["news"], limit: 4 }, stations).map((s) => s.id)).toEqual(["d"]);
});

test("manifest normalization trims and canonicalizes fields", () => {
  const raw = baseQuickjs({
    name: "  示例  ",
    version: "v1.2",
    permissions: ["network.http", "audio.music"],
    compatibility: { minHostVersion: "0.1.0" },
    ui: { slots: [], overlays: [] },
    author: " test ",
    description: " desc ",
    unknownField: true,
  });
  const res = parseManifestObject(raw);
  expect(res.ok).toBe(true);
  const m: PluginManifest = res.manifest!;
  expect(m.name).toBe("示例");
  expect(m.version).toBe("1.2.0");
  expect(m.author).toBe("test");
  expect(m.description).toBe("desc");
  expect((m as any).unknownField).toBeUndefined();
  expect(m.compatibility.minHostVersion).toBe("0.1.0");
});
