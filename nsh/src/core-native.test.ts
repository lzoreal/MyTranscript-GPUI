import { expect, test } from "nsh/test";
import { Color, Format, Hash, Lyrics, Plugin, Radio, RadioEdit, Text, Theme } from "myt-core";

// Smoke test for the raw nshm surface. Parity with the TS fallback is covered in
// native.test.ts; this file fails loudly if the Rust module is not linked.
test("myt-core nshm answers basic calls", () => {
  expect(Hash.hashKey("abc")).toBe("e71fa2190541574b");
  expect(Hash.safeId("guid-123_abc")).toBe("guid-123_abc");
  expect(Hash.safeId("https://cdn.example/ep?id=1").includes("~")).toBe(true);
  expect(Text.clipUtf8("中文abc", 4)).toBe("中");
  expect(Format.clock(754)).toBe("12:34");
  expect(Format.durationLabel(3723)).toBe("1 小时 02 分");
  expect(Format.shortDate("2026-11-13T08:00:00Z")).toBe("11月13日");
  const lines = Lyrics.parseLrc("[ti:晴天]\n[00:12.20]故事的小黄花\n[00:20.5][01:00.00]从出生那年就飘着\n");
  expect(lines.length).toBe(3);
  expect(lines[0].timeMs).toBe(12200);
  expect(Lyrics.activeLine([12200, 20500, 60000], 25000)).toBe(1);
  expect(Lyrics.activeLine([12200], 5000)).toBe(-1);
});

test("myt-core color, radio, radio-edit, theme and plugin modules", () => {
  expect(Color.normalize("#FFF")).toBe("#ffffff");
  expect(Color.normalize("#1234")).toBe("#11223344");
  expect(Color.normalize("nope")).toBeNull();
  expect(Color.isHex("#abc")).toBe(true);
  expect(Color.isHex("#ab")).toBe(false);
  const rgba = Color.parse("#11223380");
  expect(rgba?.r).toBe(0x11);
  expect(Color.mix("#000000", "#ffffff", 0.5)).toBe("#808080");
  expect(Color.bestOn("#ffffff")).toBe("#000000");
  expect(Color.contrast("#000000", "#ffffff") > 20).toBe(true);
  expect(Color.ensureContrast("#777777", "#ffffff", 4.5)).not.toBe("#777777");
  let threw = false;
  try {
    Color.mix("not-a-color", "#ffffff", 0.5);
  } catch {
    threw = true;
  }
  expect(threw).toBe(true);

  const station = {
    id: "s1",
    name: "爵士夜航",
    tags: "jazz night",
    country: "中国",
    city: "广州",
    codec: "MP3",
    categories: ["music"],
    countryCode: "CN",
  };
  expect(Radio.matches(station, "爵士", "music")).toBe(true);
  expect(Radio.matches(station, "爵士", "news")).toBe(false);
  expect(Radio.filter([station, { ...station, id: "s2", name: "环球新闻", tags: "world news", categories: ["news"] }], "night", "all")).toEqual(["s1"]);

  const now = 100 * 86_400_000;
  const segments = RadioEdit.pick(
    [
      { id: "", show: "s", showName: "Show", ep: "a", title: "Ep a", t: 1, end: 31, text: "new a1", at: now - 1000, clip: "" },
      { id: "", show: "s", showName: "Show", ep: "b", title: "Ep b", t: 5, end: 35, text: "new b1", at: now - 4000, clip: "" },
    ],
    now,
    1,
    8,
  );
  expect(segments.length).toBe(2);
  expect(RadioEdit.totalSecs(segments)).toBe(60);

  const validTheme = {
    schema: 2,
    id: "user-aurora",
    name: "极光测试",
    readonly: false,
    light: { bg: "#f2f7fb", panel: "#ffffff", ink: "#10202c", accent: "#0b6e99" },
    dark: { bg: "#0b1620", panel: "#12242f", ink: "#eaf4fb", accent: "#4cc9f0" },
    player_style: { archetype: "vinyl", cover: "circle", controls: ["prev", "play", "next"], progress: "line" },
    lyric_style: { layout: "scroll", align: "center", highlight: "line", effect: "none" },
  };
  const checked = Theme.validate(JSON.stringify(validTheme));
  expect(checked.ok).toBe(true);
  expect(checked.errors).toEqual([]);
  expect(Theme.validate("{bad").ok).toBe(false);
  expect(Theme.normalize(JSON.stringify(validTheme))).not.toBeNull();

  const manifest = {
    manifestVersion: 1,
    id: "myt.deep-night-radio",
    name: "深夜爵士",
    version: "1.0.0",
    apiVersion: "1",
    runtime: "declarative",
    permissions: ["player.control"],
    declarative: { slot: "home.picks", title: "深夜爵士", categories: ["music"], limit: 4 },
  };
  expect(Plugin.validateManifest(JSON.stringify(manifest)).ok).toBe(true);
  expect(Plugin.validateManifest(JSON.stringify({ ...manifest, version: "1.0" })).errors).toEqual(["version 需为语义化版本"]);
  expect(
    Plugin.pickStationIds(
      { slot: "home.picks", title: "t", categories: ["music"], limit: 1 },
      [
        { id: "1", name: "A", categories: ["music"], subcategories: ["jazz"] },
        { id: "2", name: "B", categories: ["music"], subcategories: ["rock"] },
      ],
    ),
  ).toEqual(["1"]);
});
