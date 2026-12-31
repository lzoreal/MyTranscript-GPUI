import { expect, open, test } from "nsh/test";
import { RADIO_STATIONS } from "./src/data/radio";

const FULL_VERSION_URL = "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-full-version.json";
const FULL_URL = "https://lzoreal.github.io/MyTranscript-GPUI/data/radio-catalog-full.json";

const remoteStations = [
  {
    stationuuid: "s-1",
    name: "晨间新闻",
    url_resolved: "https://s1.example/news.mp3",
    tags: "新闻 · 国际新闻",
    country: "中国",
    country_code: "CN",
    city: "北京",
    favicon: "",
    codec: "MP3",
    bitrate: 128,
    categories: ["news"],
    subcategories: ["world-news"],
    homepage: "",
    language: "chinese",
  },
  {
    stationuuid: "s-2",
    name: "Nordic Jazz",
    url_resolved: "https://s2.example/jazz.mp3",
    tags: "音乐 · 爵士",
    country: "挪威",
    country_code: "NO",
    city: "Oslo",
    favicon: "https://s2.example/icon.png",
    codec: "MP3",
    bitrate: 192,
    categories: ["music"],
    subcategories: ["jazz"],
    homepage: "https://s2.example",
    language: "norwegian",
    hq: true,
  },
  {
    stationuuid: "s-3",
    name: "US Talk",
    url_resolved: "https://s3.example/talk.mp3",
    tags: "谈话",
    country: "美国",
    country_code: "US",
    city: "New York",
    favicon: "",
    codec: "AAC",
    bitrate: 64,
    categories: ["talk"],
    subcategories: ["talk"],
    homepage: "",
    language: "english",
  },
];

test("radio remote full sync, facets, favorites scope and grouping", async () => {
  const app = await open("./App.tsx", {
    network: {
      [`GET ${FULL_VERSION_URL}`]: { body: { schema: 1, generatedAt: "2027-01-01T10:00:00Z", deltas: [] } },
      [`GET ${FULL_URL}`]: { body: remoteStations },
    },
  });
  await app.press("id:nav-radio");
  expect(app.texts()).toContain(`${RADIO_STATIONS.length} / ${RADIO_STATIONS.length} 个`);
  await app.press("id:radio-sync");
  await app.waitFor("id:radio-sync-status");
  expect(app.texts()).toContain("已更新 · 完整目录");
  expect(app.texts()).toContain("3 / 3 个");

  await app.type("id:radio-search", "Nordic");
  expect(app.texts()).toContain("1 / 3 个");
  expect(app.texts()).toContain("Nordic Jazz");
  await app.clear("id:radio-search");
  expect(app.texts()).toContain("3 / 3 个");

  await app.press("id:radio-filter-toggle");
  await app.waitFor("id:radio-filter-panel");
  await app.press("id:radio-country-NO");
  expect(app.texts()).toContain("1 / 3 个");
  await app.press("id:radio-language-norwegian");
  expect(app.texts()).toContain("1 / 3 个");
  await app.press(`id:radio-tag-${encodeURIComponent("爵士")}`);
  expect(app.texts()).toContain("1 / 3 个");
  expect(app.texts()).toContain("Nordic Jazz");
  await app.press("id:radio-reset-filters");
  expect(app.texts()).toContain("3 / 3 个");

  await app.press("id:station-favorite-s-2");
  await app.press("id:radio-scope-favorites");
  expect(app.texts()).toContain("1 / 3 个");
  expect(app.texts()).toContain("Nordic Jazz");
  await app.press("id:radio-scope-all");
  await app.press("id:radio-group-country");
  await app.waitFor("id:radio-group-header-g:country:CN");
  await app.press("id:radio-group-none");
  await app.press("id:radio-sort-name");
  await app.press("id:radio-filter-toggle");
  const sorted = app.texts();
  expect(sorted.indexOf("Nordic Jazz")).toBeLessThan(sorted.indexOf("US Talk"));
  expect(sorted.indexOf("US Talk")).toBeLessThan(sorted.indexOf("晨间新闻"));
});

test("radio remote delta sync applies version chain and persists v2 cache", async () => {
  const v1Stations = remoteStations.slice(0, 2);
  const v2Stations = [
    { ...remoteStations[1], name: "Nordic Jazz HD" },
    remoteStations[2],
  ];
  const legacyState = JSON.stringify({
    schemaVersion: 2,
    appearance: "system",
    a11y: { highContrast: false, eink: false, reduceMotion: false, fontScale: 1 },
    activeThemeId: "builtin-paper",
    playerStyleSlot: null,
    lyricStyleSlot: null,
    customThemes: [],
    followed: [],
    favorites: ["s-2"],
    history: [],
    plugins: [],
    radioSort: "default",
    radioGroup: "none",
    radioCatalogVersion: "v1",
    radioCatalogCache: v1Stations,
  });
  const app = await open("./App.tsx", {
    storage: { "myt.nsh.state.v2": legacyState },
    network: {
      [`GET ${FULL_VERSION_URL}`]: {
        body: {
          schema: 1,
          generatedAt: "v2",
          deltas: [{ from: "v1", to: "v2", file: "radio-delta-v1-v2.json" }],
        },
      },
      "GET https://lzoreal.github.io/MyTranscript-GPUI/data/radio-delta-v1-v2.json": {
        body: { schema: 1, from: "v1", to: "v2", stations: v2Stations, removed: ["s-1"] },
      },
    },
  });
  await app.press("id:nav-radio");
  expect(app.texts()).toContain("2 / 2 个");
  await app.press("id:radio-sync");
  await app.waitFor("id:radio-sync-status");
  await app.waitUntil(() => app.texts().includes("已更新 · 增量 1"));
  expect(app.texts()).toContain("2 / 2 个");
  expect(app.texts()).toContain("Nordic Jazz HD");
  expect(app.requests().some((r: any) => r.url === FULL_URL)).toBe(false);
  await app.waitUntil(() => {
    const raw = app.storage()["myt.nsh.state.v2"];
    if (!raw) return false;
    const data = JSON.parse(raw);
    return data.radioCatalogVersion === "v2" && data.radioCatalogCache?.length === 2;
  });
  const saved = JSON.parse(app.storage()["myt.nsh.state.v2"]);
  expect(saved.favorites).toEqual(["s-2"]);
  expect(saved.radioCatalogCache.map((s: any) => s.id)).toEqual(["s-2", "s-3"]);
});

test("v1 persisted state migrates to v2 without losing user data", async () => {
  const followedId = RADIO_STATIONS[0].id;
  const favoriteId = RADIO_STATIONS[1].id;
  const historyId = RADIO_STATIONS[2].id;
  const v1 = JSON.stringify({
    appearance: "dark",
    a11y: { highContrast: true, eink: false, reduceMotion: false, fontScale: 1.1 },
    activeThemeId: "builtin-paper",
    playerStyleSlot: null,
    lyricStyleSlot: null,
    customThemes: [],
    followed: [followedId],
    favorites: [favoriteId],
    history: [historyId],
    plugins: [],
  });
  const app = await open("./App.tsx", { storage: { "myt.nsh.state.v1": v1 } });
  await app.press("id:nav-library");
  await app.waitFor("text:" + RADIO_STATIONS[0].name);
  expect(app.texts()).toContain("订阅 1");
  await app.waitUntil(() => Boolean(app.storage()["myt.nsh.state.v2"]));
  const migrated = JSON.parse(app.storage()["myt.nsh.state.v2"]);
  expect(migrated.schemaVersion).toBe(2);
  expect(migrated.appearance).toBe("dark");
  expect(migrated.a11y.highContrast).toBe(true);
  expect(migrated.followed).toEqual([followedId]);
  expect(migrated.favorites).toEqual([favoriteId]);
  expect(migrated.history).toEqual([historyId]);
  expect(app.storage()["myt.nsh.state.v1"]).toBe(v1);
});
