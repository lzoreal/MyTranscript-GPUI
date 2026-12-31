import { expect, test } from "nsh/test";
import { Format, Hash, Lyrics, Text } from "myt-core";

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
