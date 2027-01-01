import { expect, open, test } from "nsh/test";

const APP = "../../../App.tsx";
const T0 = 1_798_035_000_000;

function stationRow(id: string, name: string, url: string, nowPlayingConfig?: string): any {
  const row: any = {
    id,
    name,
    url,
    tags: "",
    country: "中国",
    city: "",
    favicon: "",
    codec: "MP3",
    bitrate: 128,
    country_code: "CN",
    categories: [],
    subcategories: [],
    homepage: "",
  };
  if (nowPlayingConfig) row.now_playing_config = nowPlayingConfig;
  return row;
}

function nowPlayingConfig(url: string, intervalSec = 15): string {
  return JSON.stringify({ url, list: "song", title: "title", artist: "artist", interval: intervalSec });
}

async function openRadioWithStation(rows: any[], network: any, stationId: string) {
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://radio",
    clock: { time: T0 },
    storage: {
      "myt.nsh.state.v2": JSON.stringify({ schemaVersion: 2, radioCatalogCache: rows, radioCatalogVersion: "test" }),
    },
    network,
  });
  await app.waitFor("id:android-radio-page");
  await app.waitFor(`id:station-play-${stationId}`);
  await app.press(`id:station-play-${stationId}`);
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-radio-onair");
  return app;
}

test("radio page: unsupported, invalid config and empty now-playing render honest states without lyrics searches", async () => {
  const cases = [
    {
      row: stationRow("np-none", "Plain Station", "https://stream.test/none.mp3"),
      status: "该电台未提供在播信息",
      allowNpRequest: false,
    },
    {
      row: stationRow("np-bad", "Bad Config", "https://stream.test/bad.mp3", "{broken json"),
      status: "在播配置无效",
      allowNpRequest: false,
    },
    {
      row: stationRow("np-empty", "Empty Station", "https://stream.test/empty.mp3", nowPlayingConfig("https://np.test/empty")),
      status: "暂无在播信息",
      allowNpRequest: true,
    },
  ];
  for (const c of cases) {
    const network: any = {
      "GET https://np.test/empty": { body: { song: {} } },
      "*": { status: 404, body: "" },
    };
    const app = await openRadioWithStation([c.row], network, c.row.id);
    await app.waitFor("id:android-radio-np-status");
    await app.waitUntil(() => app.texts("id:android-radio-np-status")[0] === c.status);
    expect(app.texts("id:android-radio-np-status")[0]).toBe(c.status);
    const reqs = app.requests();
    expect(reqs.filter((r) => r.url.includes("lrclib.net")).length).toBe(0);
    if (!c.allowNpRequest) expect(reqs.filter((r) => r.url.includes("np.test")).length).toBe(0);
    expect(app.shows("id:android-radio-nowplaying")).toBe(true);
    app.dispose();
  }
});

test("radio page: hanging now-playing request times out honestly and schedules the next poll", async () => {
  const row = stationRow("np-slow", "Slow Station", "https://stream.test/slow.mp3", nowPlayingConfig("https://np.test/slow"));
  let slowHits = 0;
  const network: any = {
    "GET https://np.test/slow": () => {
      slowHits++;
      return { body: "", open: true };
    },
    "*": { status: 404, body: "" },
  };
  const app = await openRadioWithStation([row], network, "np-slow");
  await app.waitFor("id:android-radio-np-status");
  expect(app.texts("id:android-radio-np-status")[0]).toBe("正在获取在播信息…");
  expect(slowHits).toBe(1);
  await app.clock!.runFor(12_500);
  await app.waitFor("id:android-radio-np-status");
  await app.waitUntil(() => app.texts("id:android-radio-np-status")[0] === "在播信息获取失败");
  expect(app.texts("id:android-radio-np-error")[0]).toBe("请求超时");
  expect(app.requests().filter((r) => r.url.includes("lrclib.net")).length).toBe(0);

  // The next poll still runs after the failure (15s interval).
  await app.clock!.fastForward(15_000);
  await app.waitUntil(() => slowHits > 1);
  expect(slowHits).toBe(2);
  app.dispose();
});

test("radio page: HTTP failure surfaces error, keeps last good on-air data, and recovers on the next poll", async () => {
  const row = stationRow("np-retain", "Retain Station", "https://stream.test/retain.mp3", nowPlayingConfig("https://np.test/retain"));
  let mode: "ok" | "fail" = "ok";
  let song = { title: "Kept Song", artist: "Kept Artist" };
  let hits = 0;
  const network: any = {
    "GET https://np.test/retain": () => {
      hits++;
      if (mode === "fail") return { status: 502, body: "" };
      return { body: { song: { ...song } } };
    },
    "GET https://lrclib.net/api/search?*": { body: [] },
    "*": { status: 404, body: "" },
  };
  const app = await openRadioWithStation([row], network, "np-retain");
  await app.waitFor("id:android-radio-np-title");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("Kept Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("Kept Artist");
  await app.waitFor("id:android-radio-lyrics-status");
  expect(app.texts("id:android-radio-lyrics-status")[0]).toBe("未匹配到歌词");

  mode = "fail";
  await app.clock!.fastForward(15_000);
  await app.waitUntil(() => hits >= 2);
  await app.waitFor("id:android-radio-np-error");
  expect(app.texts("id:android-radio-np-error")[0]).toBe("更新失败");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("Kept Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("Kept Artist");
  expect(app.shows("id:android-radio-lyrics-status")).toBe(true);

  mode = "ok";
  song = { title: "Recovered Song", artist: "Recovered Artist" };
  await app.clock!.fastForward(15_000);
  await app.waitUntil(() => app.texts("id:android-radio-np-title")[0] === "Recovered Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("Recovered Artist");
  expect(app.shows("id:android-radio-np-error")).toBe(false);
  app.dispose();
});

test("radio page: built-in Radio Paradise shows album/cover and unmatched lyrics as an honest empty state", async () => {
  const row = stationRow("builtin:rp", "Radio Paradise", "https://stream.radioparadise.com/mp3-128");
  row.homepage = "https://radioparadise.com";
  const network: any = {
    "GET https://api.radioparadise.com/api/now_playing?chan=0": {
      body: { title: "No Lyrics Song", artist: "No Lyrics Artist", album: "Some Album", cover: "https://img.test/rp.jpg" },
    },
    "GET https://lrclib.net/api/search?*": { body: [] },
    "*": { status: 404, body: "" },
  };
  const app = await openRadioWithStation([row], network, "builtin:rp");
  await app.waitFor("id:android-radio-np-title");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("No Lyrics Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("No Lyrics Artist · Some Album");
  expect(app.shows("id:android-radio-np-cover")).toBe(true);
  await app.waitFor("id:android-radio-lyrics-status");
  await app.waitUntil(() => app.texts("id:android-radio-lyrics-status")[0] === "未匹配到歌词");
  expect(app.shows("id:android-radio-lyric-version")).toBe(false);
  const lyricReqs = app.requests().filter((r) => r.url.includes("lrclib.net"));
  expect(lyricReqs.length).toBe(1);
  expect(decodeURIComponent(lyricReqs[0]!.url)).toContain("track_name=No Lyrics Song");
  expect(decodeURIComponent(lyricReqs[0]!.url)).toContain("artist_name=No Lyrics Artist");
  app.dispose();
});

test("radio page: a late response from the previous station cannot overwrite the new station", async () => {
  const rowA = stationRow("np-late-a", "Late A", "https://stream.test/late-a.mp3", nowPlayingConfig("https://np.test/late-a", 60));
  const rowB = stationRow("np-fast-b", "Fast B", "https://stream.test/fast-b.mp3", nowPlayingConfig("https://np.test/fast-b", 60));
  const network: any = {
    "GET https://np.test/late-a": { delay: 3000, body: { song: { title: "Late A Song", artist: "Late Artist" } } },
    "GET https://np.test/fast-b": { body: { song: { title: "Fast B Song", artist: "Fast Artist" } } },
    "GET https://lrclib.net/api/search?*": { body: [] },
    "*": { status: 404, body: "" },
  };
  const app = await openRadioWithStation([rowA, rowB], network, "np-late-a");
  await app.waitFor("id:android-radio-np-status");
  expect(app.texts("id:android-radio-np-status")[0]).toBe("正在获取在播信息…");

  await app.press("id:station-play-np-fast-b");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-radio-onair");
  await app.waitUntil(() => app.texts("id:android-radio-np-title")[0] === "Fast B Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("Fast Artist");

  // Let the old station's delayed response come due after the switch.
  await app.clock!.runFor(3500);
  expect(app.texts("id:android-radio-np-title")[0]).toBe("Fast B Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("Fast Artist");
  const allText = app.texts().join(" ");
  expect(allText).not.toContain("Late A Song");
  expect(allText).not.toContain("Late Artist");
  expect(app.requests().filter((r) => r.url === "https://np.test/late-a").length).toBe(1);
  expect(app.requests().filter((r) => r.url === "https://np.test/fast-b").length).toBe(1);
  app.dispose();
});

test("radio page: lyric failure shows error, does not auto retry on polls, and manual retry loads versions", async () => {
  const row = stationRow("np-lyrerr", "Lyric Error Station", "https://stream.test/lyrerr.mp3", nowPlayingConfig("https://np.test/lyrerr", 60));
  let failLyrics = true;
  let lrclibHits = 0;
  const network: any = {
    "GET https://np.test/lyrerr": { body: { song: { title: "Retry Song", artist: "Retry Artist" } } },
    "GET https://lrclib.net/api/search?*": () => {
      lrclibHits++;
      if (failLyrics) return { status: 503, body: "unavailable" };
      return {
        body: [
          {
            id: 401,
            trackName: "Retry Song",
            artistName: "Retry Artist",
            albumName: "Album R",
            duration: 200,
            syncedLyrics: "[00:01.00]Retry line one\n[00:05.00]Retry line two",
            plainLyrics: "",
          },
        ],
      };
    },
    "*": { status: 404, body: "" },
  };
  const app = await openRadioWithStation([row], network, "np-lyrerr");
  await app.waitFor("id:android-radio-np-title");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("Retry Song");
  await app.waitFor("id:android-radio-lyric-error");
  expect(app.texts("id:android-radio-lyrics-status")[0]).toBe("歌词匹配失败");
  expect(app.texts("id:android-radio-lyric-error")[0]).toBe("HTTP 503");
  expect(app.shows("id:android-radio-lyric-retry")).toBe(true);
  expect(lrclibHits).toBe(1);

  // Later now-playing polls (same track) do not silently retry the failed lyrics request.
  await app.clock!.fastForward(60_000);
  await app.waitUntil(() => app.requests().filter((r) => r.url === "https://np.test/lyrerr").length >= 2);
  expect(lrclibHits).toBe(1);

  failLyrics = false;
  await app.press("id:android-radio-lyric-retry");
  await app.waitFor("id:android-radio-lyric-version");
  await app.waitUntil(() => app.texts("id:android-radio-lyric-version")[0] === "Retry Song · Retry Artist · Album R");
  expect(lrclibHits).toBe(2);
  expect(app.shows("id:android-radio-lyrics-status")).toBe(false);
  app.dispose();
});
