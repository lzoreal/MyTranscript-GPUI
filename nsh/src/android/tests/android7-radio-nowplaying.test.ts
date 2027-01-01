import { expect, test } from "nsh/test";
import type { RadioStation } from "../../data/radio";
import {
  buildNowPlayingRequest,
  configPollIntervalMs,
  parseConfig,
  parseConfiguredResponse,
  parsePrepared,
  prepareTtlMs,
} from "../player/radio/config";
import {
  cleanText,
  fromIcy,
  mergeNowPlaying,
  parseRadioParadise,
  parseSomaFm,
  parseSrRightNow,
  pollIntervalFor,
  providerFor,
  radioParadiseChannel,
  sameTrack,
  somafmChannelId,
  srChannelId,
  withAnchor,
  type RadioNowPlaying,
} from "../player/radio/nowplaying";
import { fetchNowPlaying, nowPlayingPlan } from "../player/radio/fetchNowPlaying";

function station(partial: Partial<RadioStation> & { id: string; name: string; url: string }): RadioStation {
  return {
    tags: "",
    country: "",
    city: "",
    favicon: "",
    codec: "",
    bitrate: 0,
    countryCode: "",
    categories: [],
    subcategories: [],
    homepage: "",
    ...partial,
  };
}

function np(partial: Partial<RadioNowPlaying> = {}): RadioNowPlaying {
  return {
    stationId: "s",
    title: "Title",
    artist: "Artist",
    album: "",
    coverUrl: "",
    source: "test",
    raw: "",
    fetchedAt: 1000,
    ...partial,
  };
}

function response(body: unknown, status = 200): any {
  const text = async () => (typeof body === "string" ? body : JSON.stringify(body));
  return { ok: status >= 200 && status < 300, status, text };
}

function fakeFetch(handler: (url: string, init: any) => any): any {
  const calls: Array<{ url: string; init: any }> = [];
  const impl: any = async (url: string, init: any) => {
    calls.push({ url: String(url), init });
    return handler(String(url), init);
  };
  impl.calls = calls;
  return impl;
}

test("providerFor / channel ids align with Android RadioNowPlayingRules", () => {
  expect(providerFor(station({ id: "builtin:somafm:groovesalad", name: "SomaFM Groove Salad", url: "https://ice1.somafm.com/groovesalad-128-mp3" }))).toBe("SOMAFM");
  expect(somafmChannelId(station({ id: "builtin:somafm:sf1033", name: "x", url: "https://somafm.com/sf1033.pls" }))).toBe("sf1033");
  expect(somafmChannelId(station({ id: "x", name: "x", url: "https://ice1.somafm.com/sf1033-128-mp3" }))).toBe("sf1033");
  expect(somafmChannelId(station({ id: "x", name: "x", url: "https://somafm.com/groovesalad2256.pls" }))).toBe("groovesalad2");
  expect(somafmChannelId(station({ id: "x", name: "SomaFM Indie Pop Rocks", url: "https://somafm.com/" }))).toBe("indiepoprocks");
  expect(providerFor(station({ id: "rp", name: "Radio Paradise Mellow Mix", url: "https://radioparadise.com" }))).toBe("RADIO_PARADISE");
  expect(radioParadiseChannel(station({ id: "rp", name: "Radio Paradise", url: "https://x" }))).toBe(0);
  expect(radioParadiseChannel(station({ id: "rp", name: "Radio Paradise Mellow", url: "https://x" }))).toBe(1);
  expect(radioParadiseChannel(station({ id: "rp", name: "Radio Paradise Rock", url: "https://x" }))).toBe(2);
  expect(radioParadiseChannel(station({ id: "rp", name: "Radio Paradise Global", url: "https://x" }))).toBe(3);
  expect(providerFor(station({ id: "sr", name: "Sveriges Radio P1", url: "https://sverigesradio.se/kanaler/p1" }))).toBe("SR");
  expect(srChannelId(station({ id: "sr", name: "Sveriges Radio P1", url: "https://x" }))).toBe(132);
  expect(srChannelId(station({ id: "sr", name: "SR P2", url: "https://x" }))).toBe(163);
  expect(srChannelId(station({ id: "sr", name: "SR P3", url: "https://x" }))).toBe(164);
  expect(srChannelId(station({ id: "sr", name: "SR P4 Stockholm", url: "https://x" }))).toBe(701);
  expect(srChannelId(station({ id: "sr", name: "x", url: "https://api.sr.se/srapi/999" }))).toBe(999);
  expect(providerFor(station({ id: "plain", name: "Some FM", url: "https://plain.test/stream" }))).toBe("NONE");
});

test("ICY StreamTitle cleanup and parsing", () => {
  expect(cleanText('  "Artist – Title"  ')).toBe("Artist – Title");
  expect(cleanText("  A\u0007 B\n C  ")).toBe("A B C");
  const s = station({ id: "npo", name: "NPO Radio 2", url: "https://x" });
  const prefixed = fromIcy(s, "NPO Radio 2 - Dua Lipa - Houdini", 1234);
  expect(prefixed?.title).toBe("Dua Lipa - Houdini");
  expect(prefixed?.artist).toBe("");
  expect(prefixed?.fetchedAt).toBe(1234);
  expect(prefixed?.source).toBe("ICY 流内元数据");
  const normal = fromIcy(s, "Dua Lipa - Houdini", 10);
  expect(normal?.title).toBe("Houdini");
  expect(normal?.artist).toBe("Dua Lipa");
  const von = fromIcy(s, "99 Luftballons von Nena", 10);
  expect(von?.title).toBe("99 Luftballons");
  expect(von?.artist).toBe("Nena");
  expect(fromIcy(s, "NPO Radio 2", 10)).toBeNull();
  expect(fromIcy(s, "  ", 10)).toBeNull();
  expect(fromIcy(s, null, 10)).toBeNull();
});

test("sameTrack / withAnchor / mergeNowPlaying", () => {
  const a = np({ title: "Blinding Lights!", artist: "The Weeknd", fetchedAt: 1000 });
  const b = np({ title: "blinding lights", artist: "The Weeknd", fetchedAt: 5000 });
  const c = np({ title: "Blinding Lights", artist: "Other", fetchedAt: 5000 });
  const noArtist = np({ title: "Blinding Lights", artist: "", fetchedAt: 2000 });
  expect(sameTrack(a, b)).toBe(true);
  expect(sameTrack(a, c)).toBe(false);
  expect(sameTrack(a, noArtist)).toBe(true);
  expect(withAnchor(a, b)?.fetchedAt).toBe(1000);
  expect(withAnchor(a, c)?.fetchedAt).toBe(5000);
  expect(withAnchor(a, b)!.stationId).toBe("s");
  expect(withAnchor(a, np({ ...b, stationId: "other", fetchedAt: 5000 }))?.fetchedAt).toBe(5000);
  expect(withAnchor(null, b)?.fetchedAt).toBe(5000);
  expect(withAnchor(a, null)).toBeNull();
  const icy = np({ title: "Blinding Lights", artist: "The Weeknd", fetchedAt: 900, source: "ICY 流内元数据", raw: "icy" });
  const api = np({ title: "Blinding Lights", artist: "", album: "After Hours", fetchedAt: 1500, source: "Radio Paradise", raw: "api" });
  const merged = mergeNowPlaying(api, icy);
  expect(merged?.artist).toBe("The Weeknd");
  expect(merged?.album).toBe("After Hours");
  expect(merged?.source).toBe("Radio Paradise");
  expect(merged?.fetchedAt).toBe(900);
  expect(mergeNowPlaying(null, icy)?.source).toBe("ICY 流内元数据");
  expect(mergeNowPlaying(api, null)?.source).toBe("Radio Paradise");
  const differentIcy = np({ title: "Other Song", artist: "X", fetchedAt: 100, raw: "icy" });
  // Old merge copies a blank API artist from ICY regardless; anchor still follows the API observation.
  expect(mergeNowPlaying(api, differentIcy)?.artist).toBe("X");
  expect(mergeNowPlaying(api, differentIcy)?.fetchedAt).toBe(1500);
});

test("built-in API parsers", () => {
  const somaRaw = JSON.stringify({
    channels: [
      { id: "other", lastPlaying: "A - B", largeimage: "https://img.test/o.jpg" },
      { id: "GrooveSalad", lastPlaying: "Air - La Femme d'Argent", largeimage: "http://insecure.test/a.jpg", image: "https://img.test/g.jpg" },
    ],
  });
  const soma = parseSomaFm(somaRaw, "groovesalad", "s1", 77);
  expect(soma?.title).toBe("La Femme d'Argent");
  expect(soma?.artist).toBe("Air");
  expect(soma?.coverUrl).toBe("https://img.test/g.jpg");
  expect(soma?.source).toBe("SomaFM");
  expect(soma?.fetchedAt).toBe(77);
  expect(parseSomaFm(somaRaw, "missing", "s1", 77)).toBeNull();
  expect(parseSomaFm(JSON.stringify({ channels: [{ id: "x", lastPlaying: "" }] }), "x", "s1")).toBeNull();
  expect(parseSomaFm("not json", "x", "s1")).toBeNull();

  const rp = parseRadioParadise(
    JSON.stringify({ title: "  Sunset  ", artist: "Artist", album: "Album", cover: "http://bad.test/a.jpg", cover_med: "https://img.test/m.jpg" }),
    "rp",
    55,
  );
  expect(rp?.title).toBe("Sunset");
  expect(rp?.artist).toBe("Artist");
  expect(rp?.album).toBe("Album");
  expect(rp?.coverUrl).toBe("https://img.test/m.jpg");
  expect(rp?.source).toBe("Radio Paradise");
  expect(rp?.raw).toBe("Artist - Sunset");
  expect(parseRadioParadise(JSON.stringify({ title: null, artist: "A" }), "rp")).toBeNull();

  const sr = parseSrRightNow(
    JSON.stringify({
      playlist: {
        previoussong: { title: "Old", artist: "Old Artist" },
        song: { title: "New Song", artist: "New Artist", albumname: "New Album", description: "  New Artist - New Song  " },
      },
    }),
    "sr",
    88,
  );
  expect(sr?.title).toBe("New Song");
  expect(sr?.artist).toBe("New Artist");
  expect(sr?.album).toBe("New Album");
  expect(sr?.raw).toBe("New Artist - New Song");
  expect(sr?.source).toBe("Sveriges Radio");
  const srComposer = parseSrRightNow(JSON.stringify({ playlist: { song: { title: "T", artist: "", composer: "Composer" } } }), "sr");
  expect(srComposer?.artist).toBe("Composer");
  expect(parseSrRightNow(JSON.stringify({ playlist: { previoussong: { title: "Old", artist: "A" } } }), "sr")).toBeNull();
});

test("config parsing, poll interval clamp and request templates", () => {
  expect(parseConfig("")).toBeNull();
  expect(parseConfig("not json")).toBeNull();
  expect(parseConfig("[]")).toBeNull();
  expect(parseConfig('{"artist":"a"}')).toBeNull();
  expect(parseConfig('{"url":"https://x"}')).not.toBeNull();
  expect(parseConfig('{"prepare":{"url":"https://x"}}')).not.toBeNull();
  expect(configPollIntervalMs('{"url":"https://x","interval":5}')).toBe(15_000);
  expect(configPollIntervalMs('{"url":"https://x","interval":90}')).toBe(60_000);
  expect(configPollIntervalMs('{"url":"https://x","interval":"20"}')).toBe(20_000);
  expect(configPollIntervalMs('{"url":"https://x","interval":0}')).toBeNull();
  expect(configPollIntervalMs('{"url":"https://x"}')).toBeNull();
  expect(pollIntervalFor(station({ id: "a", name: "A", url: "https://a", nowPlayingConfig: '{"url":"https://x"}' }))).toBe(30_000);
  expect(prepareTtlMs({ ttl: 10 })).toBe(30_000);
  expect(prepareTtlMs({ ttl: 120 })).toBe(120_000);
  expect(prepareTtlMs({})).toBe(300_000);

  const now = Date.UTC(2026, 11, 23, 20, 0, 0);
  const req = buildNowPlayingRequest(
    {
      url: "https://api.test/now?ts={ts}&d={date}&k={date_kst}&c={country}&raw={raw}",
      method: "POST",
      time_zone: "Europe/Stockholm",
      headers: { "X-Test": "1", Empty: " ", Skip: null },
      body: '{"country":"{country}","ts":{ts},"raw":"{raw}"}',
    },
    { country: "se", raw: "a b" },
    now,
  );
  expect(req.method).toBe("POST");
  expect(req.url).toContain(`ts=${now}`);
  expect(req.url).toContain("d=2026-12-23"); // Stockholm 21:00 on Dec 23
  expect(req.url).toContain("k=20261224"); // Seoul is already Dec 24
  expect(req.url).toContain("c=se");
  expect(req.url).toContain("raw=a%20b");
  expect(req.headers).toEqual({ "X-Test": "1" });
  expect(req.body).toBe(`{"country":"se","ts":${now},"raw":"a b"}`);

  const badZone = buildNowPlayingRequest({ url: "https://x/{ts}", time_zone: "Not/AZone" }, {}, now);
  expect(badZone.url).toBe(`https://x/${now}`);
  const getWithBody = buildNowPlayingRequest({ url: "https://x", method: "GET", body: "x={ts}" }, {}, now);
  expect(getWithBody.method).toBe("GET");
  expect(getWithBody.body).toBe(`x=${now}`);
  const kstAfter = buildNowPlayingRequest({ url: "https://x/{date}/{date_kst}", time_zone: "Asia/Seoul" }, {}, Date.UTC(2026, 11, 23, 16, 0, 0));
  expect(kstAfter.url).toBe("https://x/2026-12-24/20261224");
});

test("prepare: pick/list/find_key/extract/expire_at", () => {
  const prep = {
    url: "https://prep.test/token?ts={ts}",
    ttl: 120,
    pick: { path: "id", equals: 1 },
    extract: { phid: "phid", start: "startTime" },
    expire_at: "expireTime",
  };
  const parsed = parsePrepared(
    prep,
    JSON.stringify([
      { id: 0, phid: "bad", startTime: "1" },
      { id: 1, phid: 97863331, startTime: "1798030800", expireTime: "2026-12-23T12:00:00Z" },
    ]),
    0,
  );
  expect(parsed.vars).toEqual({ phid: "97863331", start: "1798030800" });
  expect(parsed.expiresAtMs).toBe(Date.parse("2026-12-23T12:00:00Z"));

  const listPrep = {
    url: "https://prep.test",
    list: "data.channels",
    pick: { path: "active", equals: true },
    extract: { token: "token", missing: "nothing" },
  };
  const parsedList = parsePrepared(
    listPrep,
    JSON.stringify({ data: { channels: [{ active: false, token: "a" }, { active: true, token: "b" }] } }),
    0,
  );
  expect(parsedList.vars).toEqual({ token: "b" });
  expect(parsedList.expiresAtMs).toBeNull();

  const findPrep = { extract: { token: "token" }, find_key: "token" };
  const parsedFind = parsePrepared(findPrep, JSON.stringify({ a: { b: { token: "deep" } } }), 0);
  expect(parsedFind.vars).toEqual({ token: "deep" });
  expect(parsePrepared(prep, "not json", 0).vars).toEqual({});
  expect(parsePrepared(prep, JSON.stringify([{ id: 2, phid: "x" }]), 0).vars).toEqual({});
  // expire_at in config zone (no offset)
  const zoned = parsePrepared(
    { time_zone: "UTC", extract: { token: "tok" }, expire_at: "exp" },
    JSON.stringify([{ tok: "t", exp: "2026-12-23T12:00:00" }]),
    0,
  );
  expect(zoned.expiresAtMs).toBe(Date.parse("2026-12-23T12:00:00Z"));
});

test("configured response: list/pick/when/start_offset/artwork", () => {
  const now = Date.parse("2026-12-23T12:00:45Z");
  const cfg = {
    url: "https://main.test/now?phid={phid}",
    list: "items",
    pick: { path: "status", equals: "live" },
    start_offset: "offset",
    base_time_var: "start",
    started_at: "started",
    duration: "duration",
    title: "name",
    artist: "artist",
    artwork: {
      path: "cover",
      regex_replace: { pattern: "_\\d+x\\d+", replacement: "_500x500" },
      ignore: ["placeholder"],
    },
  };
  const body = JSON.stringify({
    items: [
      { status: "live", offset: "30", name: "Current", artist: "A1", cover: "https://img.test/cur_300x300.jpg", started: "2026-12-23T12:00:30Z", duration: 200 },
      { status: "live", offset: "0", name: "Old", artist: "A0", cover: "https://img.test/old_1000x1000.jpg" },
      { status: "dead", offset: "40", name: "Nope", artist: "A2" },
    ],
  });
  const vars = { phid: "97863331", start: String(Date.parse("2026-12-23T12:00:00Z")) };
  const parsed = parseConfiguredResponse(cfg, body, "s1", now, "阿基米德", vars, "https://main.test/now?phid=97863331");
  expect(parsed?.title).toBe("Current");
  expect(parsed?.artist).toBe("A1");
  expect(parsed?.coverUrl).toBe("https://img.test/cur_500x500.jpg");
  expect(parsed?.source).toBe("阿基米德");
  expect(parsed?.raw).toBe("A1 - Current");
  expect(parsed?.fetchedAt).toBe(now);

  const ignored = parseConfiguredResponse(
    { url: "https://x", title: "title", artist: "artist", artwork: { path: "cover", ignore: ["placeholder"] } },
    JSON.stringify({ title: "T", artist: "A", cover: "https://img.test/placeholder.jpg" }),
    "s1",
    now,
    "",
    {},
    "https://x",
  );
  expect(ignored?.coverUrl).toBe("");
  expect(ignored?.source).toBe("电台实时元数据");

  const rootWhenCfg = {
    url: "https://x",
    when: { path: "live", equals: true },
    title: "song.title",
    artist: "song.artist",
  };
  const a = JSON.stringify({ live: false, song: { title: "T", artist: "A" } });
  const b = JSON.stringify({ live: true, song: { title: "T", artist: "A" } });
  expect(parseConfiguredResponse(rootWhenCfg, a, "s", now, "", {}, "https://x")).toBeNull();
  expect(parseConfiguredResponse(rootWhenCfg, b, "s", now, "", {}, "https://x")?.title).toBe("T");

  const itemWhenCfg = { url: "https://x", list: "items", when: { path: "active", equals: true }, title: "title", artist: "artist" };
  const c = JSON.stringify({ items: [{ active: false, title: "No", artist: "A" }, { active: true, title: "Yes", artist: "B" }] });
  expect(parseConfiguredResponse(itemWhenCfg, c, "s", now, "", {}, "https://x")?.title).toBe("Yes");
  expect(parseConfiguredResponse({ url: "https://x", title: "title" }, JSON.stringify({ title: "  " }), "s", now, "", {}, "https://x")).toBeNull();
});

test("configured response: pick_window, time zones, expire_after_end, sort_desc, find_key", () => {
  const baseCfg = {
    url: "https://x",
    time_zone: "Europe/Stockholm",
    list: "schedule",
    pick_window: true,
    started_at: "start",
    ends_at: "end",
    expire_after_end: 30,
    title: "title",
    artist: "artist",
  };
  // 2026-12-23 12:00–12:30 Stockholm (UTC+1) = 11:00–11:30Z; B 13:30–14:00 = 12:30–13:00Z.
  const gapBody = JSON.stringify({
    schedule: [
      { start: "2026-12-23T12:00:00", end: "2026-12-23T12:30:00", title: "Show A", artist: "A" },
      { start: "2026-12-23T13:30:00", end: "2026-12-23T14:00:00", title: "Show B", artist: "B" },
    ],
  });
  expect(parseConfiguredResponse(baseCfg, gapBody, "s", Date.parse("2026-12-23T11:15:00Z"), "", {}, "https://x")?.title).toBe("Show A");
  // 20s after A ends still within expire_after_end=30
  expect(parseConfiguredResponse(baseCfg, gapBody, "s", Date.parse("2026-12-23T11:30:20Z"), "", {}, "https://x")?.title).toBe("Show A");
  // 40s after end -> expired (pick_window would pick A, then expire_after_end rejects it)
  expect(parseConfiguredResponse(baseCfg, gapBody, "s", Date.parse("2026-12-23T11:30:40Z"), "", {}, "https://x")).toBeNull();
  // During B (local 13:45 = 12:45Z)
  expect(parseConfiguredResponse(baseCfg, gapBody, "s", Date.parse("2026-12-23T12:45:00Z"), "", {}, "https://x")?.title).toBe("Show B");
  // Before the first item has started -> no selection
  expect(parseConfiguredResponse(baseCfg, gapBody, "s", Date.parse("2026-12-23T10:59:00Z"), "", {}, "https://x")).toBeNull();

  const kbsCfg = {
    url: "https://x",
    list: "data.schedule",
    find_key: "song",
    pick_window: true,
    sort_desc: "started",
    started_at: "started",
    title: "song.title",
    artist: "song.artist",
    artwork: { path: "thumb", regex_replace: { pattern: "^https?://img\\.test/(\\d+)/(\\w+)\\.jpg$", replacement: "https://cdn.test/$1500$2.jpg" } },
  };
  const kbsBody = JSON.stringify({
    data: {
      schedule: [
        { started: 1798030800, song: { title: "Older", artist: "A" }, thumb: "http://img.test/77/abc.jpg" },
        { started: 1798030000, song: { title: "Earlier", artist: "B" }, thumb: "http://img.test/11/def.jpg" },
      ],
    },
  });
  const chosen = parseConfiguredResponse(kbsCfg, kbsBody, "s", 1798031000000, "", {}, "https://x");
  expect(chosen?.title).toBe("Older");
  expect(chosen?.coverUrl).toBe("https://cdn.test/77500abc.jpg");

  const xmlCfg = { url: "https://x", format: "xml", title: "cue_title", artist: "track_artist_name", artwork: "cue_artwork" };
  const xml =
    "<nowplaying-info><cue_title>Song &amp; Title &#8211; Mix</cue_title><track_artist_name>Artist</track_artist_name><cue_artwork>//img.test/c.jpg</cue_artwork></nowplaying-info>";
  const xmlNp = parseConfiguredResponse(xmlCfg, xml, "s", 123, "Triton", {}, "https://x/api");
  expect(xmlNp?.title).toBe("Song & Title – Mix");
  expect(xmlNp?.artist).toBe("Artist");
  expect(xmlNp?.coverUrl).toBe("https://img.test/c.jpg");
  const rootRel = parseConfiguredResponse(
    { url: "https://x/api/now", title: "title", artwork: { path: "cover", upgrade_https: true, iheart_size: 800 } },
    JSON.stringify({ title: "T", cover: "http://img.test/a.jpg?width=300&w=120" }),
    "s",
    1,
    "",
    {},
    "https://x/api/now",
  );
  expect(rootRel?.coverUrl).toBe("https://img.test/a.jpg?width=800&w=120");
  const iheartAppend = parseConfiguredResponse(
    { url: "https://x", title: "title", artwork: { path: "cover", iheart_size: 600 } },
    JSON.stringify({ title: "T", cover: "https://img.test/a.jpg?foo=1" }),
    "s",
    1,
    "",
    {},
    "https://x",
  );
  expect(iheartAppend?.coverUrl).toBe("https://img.test/a.jpg?foo=1&width=600");
  const iheartNoQuery = parseConfiguredResponse(
    { url: "https://x", title: "title", artwork: { path: "cover", iheart_size: 600 } },
    JSON.stringify({ title: "T", cover: "https://img.test/a.jpg" }),
    "s",
    1,
    "",
    {},
    "https://x",
  );
  expect(iheartNoQuery?.coverUrl).toBe("https://img.test/a.jpg?width=600");
  const relPath = parseConfiguredResponse(
    { url: "https://api.test/now", title: "title", artwork: { path: "cover" } },
    JSON.stringify({ title: "T", cover: "/img/cover 1.jpg" }),
    "s",
    1,
    "",
    {},
    "https://api.test/now",
  );
  expect(relPath?.coverUrl).toBe("https://api.test/img/cover%201.jpg");
  const replaced = parseConfiguredResponse(
    { url: "https://x", title: "title", artwork: { path: "cover", replace: { "{w}": "600", "/small/": "/large/" } } },
    JSON.stringify({ title: "T", cover: "https://img.test/small/{w}.jpg" }),
    "s",
    1,
    "",
    {},
    "https://x",
  );
  expect(replaced?.coverUrl).toBe("https://img.test/large/600.jpg");
});

test("fetchNowPlaying: unsupported/invalid config never call fetch, built-in fallbacks and outcomes", async () => {
  const plain = station({ id: "plain", name: "Plain FM", url: "https://plain.test/stream" });
  const fetcher = fakeFetch(() => response({}));
  const unsupportedRes = await fetchNowPlaying(plain, { fetchImpl: fetcher, nowMs: 100 });
  expect(unsupportedRes.status).toBe("unsupported");
  expect(fetcher.calls.length).toBe(0);
  expect(nowPlayingPlan(plain).kind).toBe("unsupported");

  const invalid = station({ id: "bad", name: "Bad Config FM", url: "https://bad.test/stream", nowPlayingConfig: "{not json" });
  const invalidRes = await fetchNowPlaying(invalid, { fetchImpl: fetcher, nowMs: 100 });
  expect(invalidRes.status).toBe("invalid-config");
  expect(fetcher.calls.length).toBe(0);
  expect(nowPlayingPlan(invalid).kind).toBe("invalid-config");

  // Invalid config on a built-in provider station falls back to its built-in API.
  const bbcLikeSomafm = station({
    id: "builtin:somafm:groovesalad",
    name: "SomaFM Groove Salad",
    url: "https://ice1.somafm.com/groovesalad-128-mp3",
    nowPlayingConfig: "{broken",
  });
  const somaFetch = fakeFetch((url) => {
    expect(url).toBe("https://api.somafm.com/channels.json");
    return response({ channels: [{ id: "groovesalad", lastPlaying: "Artist - Song", largeimage: "https://img.test/g.jpg" }] });
  });
  const somaRes = await fetchNowPlaying(bbcLikeSomafm, { fetchImpl: somaFetch, nowMs: 500 });
  expect(somaRes.status).toBe("ok");
  if (somaRes.status === "ok") {
    expect(somaRes.nowPlaying.title).toBe("Song");
    expect(somaRes.nowPlaying.fetchedAt).toBe(500);
  }

  const rpStation = station({ id: "radio-paradise-mellow", name: "Radio Paradise Mellow Mix", url: "https://stream.radioparadise.com/mellow" });
  const rpFetch = fakeFetch((url) => {
    expect(url).toBe("https://api.radioparadise.com/api/now_playing?chan=1");
    return response({ title: "Track", artist: "Artist", album: "Album", cover: "https://img.test/c.jpg" });
  });
  const rpRes = await fetchNowPlaying(rpStation, { fetchImpl: rpFetch, nowMs: 1 });
  expect(rpRes.status).toBe("ok");

  const srStation = station({ id: "builtin:sr_p1", name: "Sveriges Radio P1", url: "https://sverigesradio.se/kanaler/p1" });
  const srFetch = fakeFetch((url) => {
    expect(url).toBe("https://api.sr.se/api/v2/playlists/rightnow?channelid=132&format=json");
    return response({ playlist: { song: { title: "SR Song", artist: "SR Artist" } } });
  });
  expect((await fetchNowPlaying(srStation, { fetchImpl: srFetch, nowMs: 1 })).status).toBe("ok");

  // Configured HTTP errors / empty outcomes
  const cfgStation = station({ id: "cfg", name: "Cfg", url: "https://cfg.test", nowPlayingConfig: '{"url":"https://api.cfg/now","title":"title","artist":"artist"}' });
  const emptyRes = await fetchNowPlaying(cfgStation, { fetchImpl: fakeFetch(() => response({})), nowMs: 10 });
  expect(emptyRes.status).toBe("empty");
  const httpRes = await fetchNowPlaying(cfgStation, { fetchImpl: fakeFetch(() => response("err", 500)), nowMs: 10 });
  expect(httpRes.status).toBe("error");
  if (httpRes.status === "error") {
    expect(httpRes.kind).toBe("http");
    expect(httpRes.message).toBe("HTTP 500");
  }
  const netRes = await fetchNowPlaying(cfgStation, {
    fetchImpl: fakeFetch(() => {
      throw new Error("socket closed");
    }),
    nowMs: 10,
  });
  expect(netRes.status).toBe("error");
  if (netRes.status === "error") {
    expect(netRes.kind).toBe("network");
    expect(netRes.message).toBe("socket closed");
  }
  // Parent abort before / during request
  const abortedCtrl = new AbortController();
  abortedCtrl.abort();
  expect((await fetchNowPlaying(cfgStation, { fetchImpl: fakeFetch(() => response({ title: "T" })), signal: abortedCtrl.signal, nowMs: 10 })).status).toBe("aborted");
  const abortDuring = new AbortController();
  const pending = fakeFetch(
    (_url, init) =>
      new Promise((_resolve, reject) => {
        init.signal.addEventListener("abort", () => reject(new Error("aborted")));
      }),
  );
  const pendingPromise = fetchNowPlaying(cfgStation, { fetchImpl: pending, signal: abortDuring.signal, nowMs: 10 });
  abortDuring.abort();
  expect((await pendingPromise).status).toBe("aborted");
  // Timeout (real timer, short timeout)
  const hanging = fakeFetch(
    (_url, init) =>
      new Promise((_resolve, reject) => {
        init.signal.addEventListener("abort", () => reject(new Error("aborted")));
      }),
  );
  const timeoutRes = await fetchNowPlaying(cfgStation, { fetchImpl: hanging, timeoutMs: 15, nowMs: 10 });
  expect(timeoutRes.status).toBe("error");
  if (timeoutRes.status === "error") {
    expect(timeoutRes.kind).toBe("timeout");
    expect(timeoutRes.message).toBe("请求超时");
  }
});

test("fetchNowPlaying: prepare cache ttl/expiry and empty prepare skip main request", async () => {
  const prepareCfg = {
    url: "https://cfg.test/now?token={token}",
    prepare: {
      url: "https://cfg.test/token",
      ttl: 60,
      extract: { token: "token" },
      expire_at: "exp",
    },
    title: "title",
    artist: "artist",
  };
  const st = station({ id: "cache", name: "Cache", url: "https://cache.test", nowPlayingConfig: JSON.stringify(prepareCfg) });
  const fetcher = fakeFetch((url) => {
    if (url === "https://cfg.test/token") {
      return response([{ token: "abc", exp: "2026-12-23T13:00:00Z" }]);
    }
    return response({ title: "Song", artist: "Artist" });
  });
  const t0 = Date.parse("2026-12-23T12:00:00Z");
  expect((await fetchNowPlaying(st, { fetchImpl: fetcher, nowMs: t0 })).status).toBe("ok");
  expect(fetcher.calls.map((c: any) => c.url)).toEqual(["https://cfg.test/token", "https://cfg.test/now?token=abc"]);
  // within TTL: prepare cache reused
  expect((await fetchNowPlaying(st, { fetchImpl: fetcher, nowMs: t0 + 5000 })).status).toBe("ok");
  expect(fetcher.calls.map((c: any) => c.url)).toEqual([
    "https://cfg.test/token",
    "https://cfg.test/now?token=abc",
    "https://cfg.test/now?token=abc",
  ]);
  // after TTL: prepare re-fetched
  expect((await fetchNowPlaying(st, { fetchImpl: fetcher, nowMs: t0 + 61_000 })).status).toBe("ok");
  expect(fetcher.calls.filter((c: any) => c.url === "https://cfg.test/token").length).toBe(2);
  // after expire_at: prepare re-fetched even within TTL
  const tExpired = Date.parse("2026-12-23T13:00:01Z");
  const fetcher2 = fakeFetch((url) => {
    if (url === "https://cfg.test/token") return response([{ token: "new", exp: "2026-12-23T13:10:00Z" }]);
    return response({ title: "Song", artist: "Artist" });
  });
  expect((await fetchNowPlaying(st, { fetchImpl: fetcher2, nowMs: tExpired })).status).toBe("ok");
  expect(fetcher2.calls.map((c: any) => c.url)).toEqual(["https://cfg.test/token", "https://cfg.test/now?token=new"]);

  // prepare with extract present but empty vars -> empty, main never requested
  const emptyPrepCfg = {
    url: "https://cfg.test/now?token={token}",
    prepare: { url: "https://cfg.test/token", extract: { token: "token" } },
    title: "title",
  };
  const stEmpty = station({ id: "cache-empty", name: "CacheEmpty", url: "https://x", nowPlayingConfig: JSON.stringify(emptyPrepCfg) });
  const emptyFetch = fakeFetch(() => response([{ nothing: true }]));
  expect((await fetchNowPlaying(stEmpty, { fetchImpl: emptyFetch, nowMs: t0 })).status).toBe("empty");
  expect(emptyFetch.calls.map((c: any) => c.url)).toEqual(["https://cfg.test/token"]);

  // Configured failure on a station with builtin provider falls back to builtin; builtin failure surfaces error.
  const hybrid = station({
    id: "builtin:somafm:groovesalad",
    name: "SomaFM Groove Salad",
    url: "https://ice1.somafm.com/groovesalad-128-mp3",
    nowPlayingConfig: '{"url":"https://cfg.test/fail","title":"title"}',
  });
  const fallbackFetch = fakeFetch((url) => {
    if (url === "https://cfg.test/fail") return response("bad", 500);
    return response({ channels: [{ id: "groovesalad", lastPlaying: "A - B" }] });
  });
  expect((await fetchNowPlaying(hybrid, { fetchImpl: fallbackFetch, nowMs: t0 })).status).toBe("ok");
  expect(fallbackFetch.calls.map((c: any) => c.url)).toEqual(["https://cfg.test/fail", "https://api.somafm.com/channels.json"]);
});
