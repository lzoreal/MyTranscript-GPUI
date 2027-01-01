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

function seededState(rows: any[]): string {
  return JSON.stringify({ schemaVersion: 2, radioCatalogCache: rows, radioCatalogVersion: "test" });
}

function nowPlayingConfig(url: string, intervalSec = 20): string {
  return JSON.stringify({ url, list: "song", title: "title", artist: "artist", interval: intervalSec });
}

async function openRadioWithStation(rows: any[], network: any, stationId: string) {
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://radio",
    clock: { time: T0 },
    storage: { "myt.nsh.state.v2": seededState(rows) },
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

test("radio page: polls now-playing, anchors synced lyrics, switches versions, pauses/resumes and clears old station on switch", async () => {
  const rowA = stationRow("np-a", "NP Station A", "https://stream.test/a.mp3", nowPlayingConfig("https://np.test/a", 20));
  const rowB = stationRow("np-b", "NP Station B", "https://stream.test/b.mp3", nowPlayingConfig("https://np.test/b", 20));
  let trackA = { title: "First Song", artist: "First Artist" };
  let requestsB = 0;
  const lyricsA = [
    {
      id: 101,
      trackName: "First Song",
      artistName: "First Artist",
      albumName: "Album A",
      duration: 200,
      syncedLyrics: "[00:01.00]Opening line\n[00:06.00]Second line\n[00:12.00]Third line",
      plainLyrics: "",
    },
    {
      id: 102,
      trackName: "First Song",
      artistName: "First Artist",
      albumName: "Alt Version",
      duration: 200,
      syncedLyrics: "",
      plainLyrics: "Plain first\nPlain second",
    },
  ];
  const lyricsSecond = [
    {
      id: 201,
      trackName: "Second Song",
      artistName: "Second Artist",
      albumName: "Album B",
      duration: 180,
      syncedLyrics: "[00:01.00]New song line",
      plainLyrics: "",
    },
  ];
  const lyricsB = [
    {
      id: 301,
      trackName: "B Song",
      artistName: "B Artist",
      albumName: "Album B",
      duration: 160,
      syncedLyrics: "[00:01.00]B lyric line",
      plainLyrics: "",
    },
  ];
  const network = {
    "GET https://np.test/*": (req: any) => {
      if (req.url === "https://np.test/a") {
        return { body: { song: { ...trackA } } };
      }
      if (req.url === "https://np.test/b") {
        requestsB++;
        return { delay: 500, body: { song: { title: "B Song", artist: "B Artist" } } };
      }
      return { status: 404, body: "" };
    },
    "GET https://lrclib.net/api/search?*": (req: any) => {
      const url = decodeURIComponent(req.url);
      if (url.includes("track_name=First Song") && url.includes("artist_name=First Artist")) return { body: lyricsA };
      if (url.includes("track_name=Second Song") && url.includes("artist_name=Second Artist")) return { body: lyricsSecond };
      if (url.includes("track_name=B Song") && url.includes("artist_name=B Artist")) return { body: lyricsB };
      return { body: [] };
    },
  };

  const app = await openRadioWithStation([rowA, rowB], network, "np-a");
  await app.waitFor("id:android-radio-np-title");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("First Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("First Artist");
  expect(app.texts("id:android-radio-np-source")[0]).toBe("电台实时元数据");
  await app.waitFor("id:android-radio-lyric-version");
  expect(app.texts("id:android-radio-lyric-version")[0]).toBe("First Song · First Artist · Album A");
  expect(app.texts("id:android-radio-lyric-version-index")[0]).toBe("1/2");
  expect(app.texts("id:android-radio-lyric-upcoming")[0]).toBe("Opening line");
  expect(app.requests().filter((r) => r.url === "https://np.test/a").length).toBe(1);
  expect(app.requests().filter((r) => r.url.startsWith("https://lrclib.net/api/search?")).length).toBe(1);

  // Anchored synced lyrics advance with the manual clock without refetching now-playing.
  await app.clock!.runFor(6500);
  await app.waitFor("id:android-radio-lyric-active");
  expect(app.texts("id:android-radio-lyric-active")[0]).toBe("Second line");
  expect(app.texts("id:android-radio-lyric-prev")[0]).toBe("Opening line");
  expect(app.texts("id:android-radio-lyric-next-line")[0]).toBe("Third line");

  // Multiple versions: click cycles to the plain version and back.
  await app.press("id:android-radio-lyric-next");
  await app.waitFor("id:android-radio-lyric-plain-0");
  expect(app.texts("id:android-radio-lyric-version-index")[0]).toBe("2/2");
  expect(app.texts("id:android-radio-lyric-kind")[0]).toBe("纯文本");
  expect(app.texts("id:android-radio-lyric-plain-0")[0]).toBe("Plain first");
  expect(app.texts("id:android-radio-lyric-plain-1")[0]).toBe("Plain second");
  expect(app.shows("id:android-radio-lyric-active")).toBe(false);
  await app.press("id:android-radio-lyric-next");
  await app.waitFor("id:android-radio-lyric-active");
  expect(app.texts("id:android-radio-lyric-version-index")[0]).toBe("1/2");
  expect(app.texts("id:android-radio-lyric-active")[0]).toBe("Second line");

  // Polling continues; same track keeps the earliest anchor; new track updates title and lyrics.
  const reqA = () => app.requests().filter((r) => r.url === "https://np.test/a").length;
  const beforePoll = reqA();
  await app.clock!.fastForward(20_000);
  await app.waitUntil(() => reqA() > beforePoll);
  await app.waitFor("id:android-radio-np-title");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("First Song");
  expect(app.requests().filter((r) => r.url.startsWith("https://lrclib.net/api/search?")).length).toBe(1);

  trackA = { title: "Second Song", artist: "Second Artist" };
  await app.clock!.fastForward(20_000);
  await app.waitFor("id:android-radio-np-title");
  await app.waitUntil(() => app.texts("id:android-radio-np-title")[0] === "Second Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("Second Artist");
  await app.waitUntil(() => app.texts("id:android-radio-lyric-version")[0] === "Second Song · Second Artist · Album B");
  expect(app.texts().join(" ")).not.toContain("First Song");

  // Pause stops polling and cancels the timer; resume polls immediately.
  await app.press("id:android-radio-onair-toggle");
  await app.waitUntil(() => app.texts("id:android-radio-onair").join(" ").includes("已暂停"));
  const pausedNp = app.requests().length;
  await app.clock!.fastForward(60_000);
  expect(app.requests().length).toBe(pausedNp);
  await app.press("id:android-radio-onair-toggle");
  await app.waitUntil(() => app.requests().length > pausedNp);
  await app.waitFor("id:android-radio-np-title");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("Second Song");
  expect(app.texts("id:android-radio-lyric-version")[0]).toBe("Second Song · Second Artist · Album B");

  // Switch station: old station's now-playing/lyrics disappear immediately while the new request is still pending.
  await app.press("id:station-play-np-b");
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-back");
  await app.waitFor("id:android-radio-page");
  await app.waitFor("id:android-radio-onair");
  await app.waitFor("id:android-radio-np-status");
  const loadingTexts = app.texts().join(" ");
  expect(loadingTexts).toContain("正在获取在播信息…");
  expect(loadingTexts).not.toContain("Second Song");
  expect(loadingTexts).not.toContain("Second Artist");
  expect(loadingTexts).not.toContain("New song line");
  expect(app.shows("id:android-radio-lyrics")).toBe(false);
  await app.clock!.runFor(600);
  await app.waitFor("id:android-radio-np-title");
  expect(app.texts("id:android-radio-np-title")[0]).toBe("B Song");
  expect(app.texts("id:android-radio-np-secondary")[0]).toBe("B Artist");
  await app.waitFor("id:android-radio-lyric-version");
  expect(app.texts("id:android-radio-lyric-version")[0]).toBe("B Song · B Artist · Album B");
  expect(requestsB).toBe(1);
});
