import { expect, test } from "nsh/test";
import type { RadioStation } from "../data/radio";
import {
  applyRadioDelta,
  applyRadioOverrides,
  collectRadioFacets,
  filterRadioStations,
  findStationById,
  groupRadioStations,
  migrateStationIds,
  normalizeStation,
  normalizeStations,
  parseRadioUpdateDoc,
  parseRadioVersionDoc,
  planRadioDeltaChain,
  resolveRadioRemoteUrl,
  sortRadioStations,
  syncRadioCatalogRemote,
} from "./radio";

const base: RadioStation[] = [
  {
    id: "a",
    name: "Alpha Jazz",
    url: "https://a.example/jazz.mp3",
    tags: "音乐 · 爵士",
    country: "中国",
    city: "上海",
    favicon: "https://a.example/logo.png",
    codec: "MP3",
    bitrate: 128,
    countryCode: "CN",
    categories: ["music"],
    subcategories: ["jazz"],
    homepage: "https://a.example",
    language: "chinese, english",
    legacyIds: ["old-a"],
  },
  {
    id: "b",
    name: "Beta News",
    url: "http://b.example/news",
    tags: "新闻 · 国际新闻",
    country: "美国",
    city: "",
    favicon: "",
    codec: "AAC",
    bitrate: 64,
    countryCode: "US",
    categories: ["news"],
    subcategories: ["world-news"],
    homepage: "",
    language: "english",
  },
  {
    id: "c",
    name: "Gamma Classical",
    url: "https://c.example/classical.mp3",
    tags: "音乐 · 古典",
    country: "中国",
    city: "北京",
    favicon: "",
    codec: "MP3",
    bitrate: 320,
    countryCode: "CN",
    categories: ["music"],
    subcategories: ["classical"],
    homepage: "",
  },
];

test("normalizes seed snake_case and legacy fields", () => {
  const station = normalizeStation({
    stationuuid: "s-1",
    name: "  Jazz &amp; Soul ",
    url_resolved: "https://x.example/live.mp3#frag",
    tags: "音乐 · 爵士",
    country: "France",
    city: "Paris",
    favicon: "https://x.example/icon.png",
    codec: "mp3",
    bitrate: 9999,
    country_code: "fr",
    categories: ["music"],
    subcategories: ["jazz"],
    homepage: "https://x.example",
    language: "french",
    legacy_ids: ["old-1", "old-1"],
    alt_urls: ["https://x.example/alt.mp3#x"],
    hq: true,
    lyrics_offset_ms: 250,
  });
  expect(station).not.toBeNull();
  expect(station!.id).toBe("s-1");
  expect(station!.name).toBe("Jazz & Soul");
  expect(station!.url).toBe("https://x.example/live.mp3");
  expect(station!.countryCode).toBe("FR");
  expect(station!.bitrate).toBe(1024);
  expect(station!.codec).toBe("MP3");
  expect(station!.legacyIds).toEqual(["old-1"]);
  expect(station!.altUrls).toEqual(["https://x.example/alt.mp3"]);
  expect(station!.hq).toBe(true);
  expect(station!.lyricsOffsetMs).toBe(250);
  expect(normalizeStation({ stationuuid: "x", name: "", url: "https://x" })).toBeNull();
});

test("filters by query, category, country, language, tag and facets", () => {
  expect(filterRadioStations(base, { query: "jazz", category: "all", country: "all", language: "all", tag: "all" }).map((s) => s.id)).toEqual(["a"]);
  expect(filterRadioStations(base, { query: "", category: "news", country: "all", language: "all", tag: "all" }).map((s) => s.id)).toEqual(["b"]);
  expect(filterRadioStations(base, { query: "", category: "sub:classical", country: "all", language: "all", tag: "all" }).map((s) => s.id)).toEqual(["c"]);
  expect(filterRadioStations(base, { query: "", category: "all", country: "CN", language: "all", tag: "all" }).map((s) => s.id)).toEqual(["a", "c"]);
  expect(filterRadioStations(base, { query: "", category: "all", country: "all", language: "english", tag: "all" }).map((s) => s.id)).toEqual(["a", "b"]);
  expect(filterRadioStations(base, { query: "", category: "all", country: "all", language: "all", tag: "新闻" }).map((s) => s.id)).toEqual(["b"]);
  const facets = collectRadioFacets(base);
  expect(facets.countries.map((c) => c.value)).toEqual(["CN", "US"]);
  expect(facets.languages.some((l) => l.value === "english")).toBe(true);
  expect(facets.tags.some((t) => t.label === "爵士")).toBe(true);
});

test("sorts deterministically and groups by country, language and category", () => {
  expect(sortRadioStations(base, "default").map((s) => s.id)).toEqual(["a", "b", "c"]);
  expect(sortRadioStations(base, "name").map((s) => s.id)).toEqual(["a", "b", "c"]);
  expect(sortRadioStations(base, "bitrate").map((s) => s.id)).toEqual(["c", "a", "b"]);
  const byQuality = sortRadioStations(base, "quality");
  expect(byQuality.map((s) => s.id)).toEqual(["a", "c", "b"]);
  expect(groupRadioStations(base, "country").map((g) => g.label)).toEqual(["中国", "美国"]);
  expect(groupRadioStations(base, "language").map((g) => g.label)).toEqual(["chinese", "english", "未标注语言"]);
  expect(groupRadioStations(base, "category").map((g) => g.label)).toEqual(["音乐", "新闻"]);
});

test("migrates legacy station IDs and finds survivors", () => {
  expect(migrateStationIds(["old-a", "b", "missing", "old-a"], base)).toEqual(["a", "b"]);
  expect(findStationById(base, "old-a")?.id).toBe("a");
});

test("parses version doc and plans delta chains", () => {
  expect(parseRadioVersionDoc({ schema: 2, generatedAt: "x" })).toBeNull();
  expect(parseRadioVersionDoc({ schema: 1, generatedAt: "" })).toBeNull();
  const doc = parseRadioVersionDoc({
    schema: 1,
    generatedAt: "v3",
    deltas: [
      { from: "v1", to: "v2", file: "d12.json" },
      { from: "v2", to: "v3", file: "d23.json" },
      { from: "", to: "x", file: "bad.json" },
    ],
  })!;
  expect(doc.deltas.length).toBe(2);
  expect(planRadioDeltaChain(doc, "v3")).toEqual([]);
  expect(planRadioDeltaChain(doc, "v2")?.map((d) => d.file)).toEqual(["d23.json"]);
  expect(planRadioDeltaChain(doc, "v1")?.map((d) => d.file)).toEqual(["d12.json", "d23.json"]);
  expect(planRadioDeltaChain(doc, "unknown")).toBeNull();
});

test("applies radio delta updates, additions and removals with version checks", () => {
  const delta = {
    schema: 1,
    from: "v1",
    to: "v2",
    stations: [
      { stationuuid: "b", name: "Beta News HD", url_resolved: "https://b.example/news", tags: "新闻", country: "美国", categories: ["news"], bitrate: 128 },
      { stationuuid: "d", name: "Delta FM", url_resolved: "https://d.example/fm", tags: "音乐 · 流行", country: "英国", categories: ["music"] },
    ],
    removed: ["c"],
  };
  const next = applyRadioDelta(base, delta, "v1", "v2")!;
  expect(next.map((s) => s.id)).toEqual(["a", "b", "d"]);
  expect(next[1].name).toBe("Beta News HD");
  expect(next[1].bitrate).toBe(128);
  expect(applyRadioDelta(base, delta, "v2", "v2")).toBeNull();
  expect(applyRadioDelta(base, { ...delta, schema: 2 }, "v1", "v2")).toBeNull();
});

test("applies enrichment overrides only to empty fields", () => {
  const update = parseRadioUpdateDoc({
    schema: 1,
    stations: [
      { stationuuid: "a", favicon: "https://override.example/a.png", language: "french" },
      { stationuuid: "b", favicon: "https://override.example/b.png", homepage: "https://b.example", language: "english" },
    ],
  })!;
  const next = applyRadioOverrides(base, update);
  expect(next[0].favicon).toBe("https://a.example/logo.png");
  expect(next[0].language).toBe("chinese, english");
  expect(next[1].favicon).toBe("https://override.example/b.png");
  expect(next[1].homepage).toBe("https://b.example");
  expect(next[1].language).toBe("english");
  expect(normalizeStations([{ id: "a", name: "A", url: "https://a" }, { id: "a", name: "dup", url: "https://a" }]).length).toBe(1);
});

function mockFetch(routes: Record<string, string | Error>) {
  const calls: string[] = [];
  const impl = (async (url: any) => {
    const key = String(url);
    calls.push(key);
    const hit = routes[key];
    if (hit instanceof Error) throw hit;
    if (hit === undefined) return { ok: false, status: 404, text: async () => "" };
    return { ok: true, status: 200, text: async () => hit };
  }) as unknown as typeof fetch;
  return { impl, calls };
}

test("remote sync follows delta chain from local version", async () => {
  const baseUrl = "https://mirror.example/radio/";
  const version = JSON.stringify({
    schema: 1,
    generatedAt: "v3",
    deltas: [
      { from: "v1", to: "v2", file: "d12.json" },
      { from: "v2", to: "v3", file: "d23.json" },
    ],
  });
  const d12 = JSON.stringify({
    schema: 1,
    from: "v1",
    to: "v2",
    stations: [{ stationuuid: "b", name: "Beta 2", url_resolved: "https://b.example", language: "english", categories: ["news"] }],
    removed: [],
  });
  const d23 = JSON.stringify({
    schema: 1,
    from: "v2",
    to: "v3",
    stations: [{ stationuuid: "c", name: "Gamma 3", url_resolved: "https://c.example", categories: ["music"] }],
    removed: ["a"],
  });
  const { impl, calls } = mockFetch({
    [baseUrl + "radio-catalog-full-version.json"]: version,
    [baseUrl + "d12.json"]: d12,
    [baseUrl + "d23.json"]: d23,
  });
  const outcome = await syncRadioCatalogRemote({ stations: base, localVersion: "v1", baseUrl, fetchImpl: impl });
  expect(outcome.kind).toBe("updated");
  expect(outcome.source).toBe("delta");
  expect(outcome.appliedDeltas).toBe(2);
  expect(outcome.version).toBe("v3");
  expect(outcome.stations!.map((s) => s.id)).toEqual(["b", "c"]);
  expect(calls).toEqual([
    "https://mirror.example/radio/radio-catalog-full-version.json",
    "https://mirror.example/radio/d12.json",
    "https://mirror.example/radio/d23.json",
  ]);
  expect(resolveRadioRemoteUrl("https://other.example/x.json", baseUrl)).toBe("https://other.example/x.json");
});

test("remote sync reports up-to-date and falls back to full on broken delta", async () => {
  const baseUrl = "https://mirror.example/radio/";
  const version = JSON.stringify({
    schema: 1,
    generatedAt: "v2",
    deltas: [{ from: "v1", to: "v2", file: "bad.json" }],
  });
  const full = JSON.stringify([
    { stationuuid: "fresh", name: "Fresh FM", url_resolved: "https://fresh.example/live", categories: ["music"] },
  ]);
  const same = mockFetch({ [baseUrl + "radio-catalog-full-version.json"]: version });
  const upToDate = await syncRadioCatalogRemote({ stations: base, localVersion: "v2", baseUrl, fetchImpl: same.impl });
  expect(upToDate.kind).toBe("up-to-date");
  expect(upToDate.stations).toBeNull();
  expect(same.calls.length).toBe(1);

  const fallback = mockFetch({
    [baseUrl + "radio-catalog-full-version.json"]: version,
    [baseUrl + "bad.json"]: "{bad json",
    [baseUrl + "radio-catalog-full.json"]: full,
  });
  const outcome = await syncRadioCatalogRemote({ stations: base, localVersion: "v1", baseUrl, fetchImpl: fallback.impl });
  expect(outcome.source).toBe("full");
  expect(outcome.appliedDeltas).toBe(0);
  expect(outcome.stations!.map((s) => s.id)).toEqual(["fresh"]);
  expect(fallback.calls.length).toBe(3);
});
