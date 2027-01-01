import { expect, open, test } from "nsh/test";
import { RADIO_STATIONS } from "./src/data/radio";
import { stableHash } from "./src/content/podcast";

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
    platform: "windows",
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
    platform: "windows",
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
  const app = await open("./App.tsx", { platform: "windows", storage: { "myt.nsh.state.v1": v1 } });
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

const PODCAST_RSS = `<?xml version="1.0" encoding="UTF-8"?>
<rss version="2.0" xmlns:itunes="http://www.itunes.com/dtds/podcast-1.0.dtd">
  <channel>
    <title>深夜漫谈 &amp; 科学</title>
    <description><![CDATA[<p>夜谈节目</p>]]></description>
    <link>https://show.example/</link>
    <itunes:image href="https://show.example/cover.jpg" />
    <item>
      <title>第 1 期：睡眠</title>
      <guid isPermaLink="false">ep-001</guid>
      <pubDate>Wed, 31 Dec 2026 22:00:00 GMT</pubDate>
      <itunes:duration>1:02:03</itunes:duration>
      <description><![CDATA[<p>聊聊睡眠</p>]]></description>
      <enclosure url="https://cdn.example/ep1.mp3" length="123456" type="audio/mpeg" />
    </item>
    <item>
      <title>第 2 期：梦</title>
      <guid>ep-002</guid>
      <itunes:duration>45:10</itunes:duration>
      <enclosure url="https://cdn.example/ep2.mp3" type="audio/mpeg" />
    </item>
  </channel>
</rss>`;

const SECOND_RSS = `<?xml version="1.0"?>
<rss version="2.0"><channel>
  <title>第二档</title>
  <item><title>第二档第一期</title><guid>other-1</guid><enclosure url="https://cdn.example/other.mp3" type="audio/mpeg" /></item>
</channel></rss>`;

const OPML = `<?xml version="1.0"?>
<opml version="2.0"><body>
  <outline text="深夜漫谈" xmlUrl="https://show.example/feed" />
  <outline text="第二档" xmlUrl="https://show.example/feed2" />
  <outline text="坏源" xmlUrl="https://show.example/404" />
</body></opml>`;

test("podcast RSS add, episode playback, OPML URL import, export and persistence", async () => {
  const app = await open("./App.tsx", {
    platform: "windows",
    network: {
      "GET https://show.example/feed": { body: PODCAST_RSS, headers: { "content-type": "application/rss+xml" } },
      "GET https://show.example/feed2": { body: SECOND_RSS },
      "GET https://show.example/404": { status: 404 },
      "GET https://show.example/subs.opml": { body: OPML },
    },
  });
  await app.press("id:nav-library");
  await app.press("id:library-tab-podcasts");
  await app.waitFor("text:还没有播客订阅");

  await app.type("id:podcast-feed-url", "https://show.example/feed");
  await app.press("id:podcast-add-feed");
  await app.waitFor("text:深夜漫谈 & 科学");
  await app.waitFor("text:第 1 期：睡眠");
  expect(app.texts()).toContain("已添加订阅");
  expect(app.texts()).toContain("播客 1");

  const subId = stableHash("feed:https://show.example/feed", 12);
  await app.press(`id:podcast-episode-${subId}-${encodeURIComponent("ep-001")}`);
  await app.waitFor("id:player-toggle");
  expect(app.texts()).toContain("第 1 期：睡眠");
  expect(app.audio().some((entry: any) => entry.src === "https://cdn.example/ep1.mp3")).toBe(true);
  await app.press("id:header-back");
  await app.waitFor("id:library-tab-podcasts");
  expect(app.texts()).toContain("深夜漫谈 & 科学");

  await app.type("id:podcast-feed-url", "https://show.example/subs.opml");
  await app.press("id:podcast-add-feed");
  await app.waitFor("text:第二档");
  await app.waitFor("text:已导入 2 · 失败 1");
  expect(app.texts()).toContain("播客 2");

  await app.press("id:podcast-export-opml");
  await app.waitFor("text:已复制 OPML");
  expect(app.clipboard()).toContain('xmlUrl="https://show.example/feed"');
  expect(app.clipboard()).toContain('xmlUrl="https://show.example/feed2"');

  await app.waitUntil(() => {
    const raw = app.storage()["myt.nsh.state.v2"];
    if (!raw) return false;
    return JSON.parse(raw).podcastSubscriptions?.length === 2;
  });
  const saved = JSON.parse(app.storage()["myt.nsh.state.v2"]);
  expect(saved.schemaVersion).toBe(2);
  expect(saved.podcastSubscriptions.map((s: any) => s.title).sort()).toEqual(["深夜漫谈 & 科学", "第二档"]);

  const app2 = await open("./App.tsx", {
    platform: "windows",
    storage: { "myt.nsh.state.v2": app.storage()["myt.nsh.state.v2"] },
  });
  await app2.press("id:nav-library");
  await app2.press("id:library-tab-podcasts");
  await app2.waitFor("text:深夜漫谈 & 科学");
  expect(app2.texts()).toContain("第 1 期：睡眠");
  await app2.press(`id:podcast-remove-${subId}`);
  await app2.waitUntil(() => !app2.texts().includes("深夜漫谈 & 科学"));
  expect(app2.texts()).toContain("第二档");
});

test("podcast rejects invalid URLs and shows network errors", async () => {
  const app = await open("./App.tsx", {
    platform: "windows",
    network: {
      "GET https://show.example/bad": { status: 500 },
    },
  });
  await app.press("id:nav-library");
  await app.press("id:library-tab-podcasts");
  await app.press("id:podcast-add-feed");
  await app.waitFor("text:请输入有效的 RSS 地址");
  await app.type("id:podcast-feed-url", "https://show.example/bad");
  await app.press("id:podcast-add-feed");
  await app.waitFor("text:HTTP 500");
});

test("music host page uses provider contract for playlists, lazy queue stream and lyrics", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:home-music-entry");
  await app.waitFor("id:music-account-demo");
  expect(app.texts()).toContain("本地试听");
  expect(app.texts()).toContain("夜航精选");
  expect(app.texts()).toContain("专注时段");

  await app.press("id:music-playlist-pl-night");
  await app.waitFor("id:music-track-demo-night-flight");
  expect(app.texts()).toContain("雨窗");
  expect(app.texts()).toContain("纸月亮");
  await app.press("id:music-track-demo-night-flight");
  await app.waitFor("id:player-title");
  expect(app.texts("id:player-title")[0]).toBe("夜航");
  expect(app.texts("id:player-subtitle")[0]).toContain("MyTranscript Studio");
  await app.waitUntil(() => app.audio().some((c: any) => c.command === "open" && String(c.src).includes("night-flight")));
  await app.waitFor("id:lyric-active");
  expect(app.texts("id:lyric-active")[0]).toBe("夜色缓缓合上城市的窗");

  await app.press("id:player-control-next");
  await app.waitUntil(() => app.texts("id:player-title")[0] === "雨窗");
  await app.waitUntil(() => app.audio().filter((c: any) => c.command === "open").length >= 2);
  expect(app.audio().filter((c: any) => c.command === "open").every((c: any) => String(c.src).includes("night-flight"))).toBe(true);
});

test("player rate, sleep timer, repeat modes and queue management", async () => {
  const app = await open("./App.tsx", { platform: "windows", clock: {} });
  await app.press("id:home-music-entry");
  await app.waitFor("id:music-playlist-pl-night");
  await app.press("id:music-playlist-pl-night");
  await app.waitFor("id:music-track-demo-night-flight");
  await app.press("id:music-track-demo-night-flight");
  await app.waitFor("id:player-title");
  await app.waitUntil(() => app.audio().some((c: any) => c.command === "open" && String(c.src).includes("night-flight")));

  expect(app.texts("id:player-rate")[0]).toBe("1×");
  await app.press("id:player-rate");
  expect(app.texts("id:player-rate")[0]).toBe("1.25×");

  expect(app.texts("id:player-extra-repeat")[0]).toBe("循环");
  await app.press("id:player-extra-repeat");
  expect(app.texts("id:player-extra-repeat")[0]).toBe("列表循环");
  await app.press("id:player-extra-repeat");
  expect(app.texts("id:player-extra-repeat")[0]).toBe("单曲循环");
  await app.press("id:player-extra-repeat");
  expect(app.texts("id:player-extra-repeat")[0]).toBe("循环");

  await app.press("id:player-sleep");
  await app.waitFor("id:sleep-panel");
  await app.press("id:sleep-15");
  expect(app.texts("id:player-sleep")[0]).toContain("定时 15:00");
  await app.clock?.fastForward(15 * 60 * 1000 + 1000);
  await app.waitUntil(() => app.audio().some((c: any) => c.command === "pause"));
  expect(app.texts("id:player-sleep")[0]).toBe("定时关闭");

  await app.press("id:player-extra-queue");
  await app.waitFor("id:queue-item-0");
  expect(app.texts("id:queue-count")[0]).toBe("3 项");
  await app.press("id:queue-remove-2");
  expect(app.texts("id:queue-count")[0]).toBe("2 项");
  await app.press("id:queue-clear");
  expect(app.texts("id:queue-count")[0]).toBe("1 项");
  expect(app.texts("id:player-title")[0]).toBe("夜航");

  await app.waitUntil(() => {
    const raw = app.storage()["myt.nsh.state.v2"];
    return raw ? JSON.parse(raw).playbackRate === 1.25 : false;
  });
});

test("single-track queue keeps boundary on next and end-of-track sleep timer", async () => {
  const app = await open("./App.tsx", { platform: "windows", clock: {} });
  await app.press("id:hero-play");
  await app.waitFor("id:player-title");
  await app.waitUntil(() => app.audio().some((c: any) => c.command === "open"));
  const opensBefore = app.audio().filter((c: any) => c.command === "open").length;

  await app.press("id:player-extra-queue");
  await app.waitFor("id:queue-item-0");
  expect(app.texts("id:queue-count")[0]).toBe("1 项");

  await app.press("id:player-sleep");
  await app.waitFor("id:sleep-panel");
  await app.press("id:sleep-end");
  expect(app.texts("id:player-sleep")[0]).toBe("本曲结束后关闭");

  await app.press("id:player-control-next");
  await app.waitUntil(() => app.audio().filter((c: any) => c.command === "open").length > opensBefore);
  expect(app.texts("id:player-title")[0]).toBe("夜航");

  await app.press("id:player-sleep");
  await app.waitFor("id:sleep-panel");
  await app.press("id:sleep-off");
  expect(app.texts("id:player-sleep")[0]).toBe("定时关闭");
});

test("music host page searches tracks, artists and albums through provider interface", async () => {
  const app = await open("./App.tsx", { platform: "windows" });
  await app.press("id:home-music-entry");
  await app.waitFor("id:music-search");
  await app.type("id:music-search", "雨");
  await app.press("id:music-search-submit");
  await app.waitFor("id:music-track-demo-rain-window");
  expect(app.texts()).toContain("雨窗");

  await app.clear("id:music-search");
  await app.type("id:music-search", "远岸");
  await app.press("id:music-search-submit");
  await app.waitFor(`id:music-artist-${encodeURIComponent("远岸")}`);
  await app.press(`id:music-artist-${encodeURIComponent("远岸")}`);
  await app.waitFor("id:music-track-demo-paper-moon");
  expect(app.texts("id:music-view-title")[0]).toBe("远岸");

  await app.press("id:music-collection-back");
  await app.waitFor("id:music-playlist-pl-night");
  await app.clear("id:music-search");
  await app.type("id:music-search", "内置示例");
  await app.press("id:music-search-submit");
  await app.waitFor(`id:music-album-${encodeURIComponent("内置示例")}`);
  await app.press(`id:music-album-${encodeURIComponent("内置示例")}`);
  await app.waitFor("id:music-track-demo-night-flight");
  await app.press("id:music-collection-back");
  await app.press("id:header-back");
  await app.waitFor("id:home-music-entry");
});
