import { expect, open, test } from "nsh/test";
import { lyricTuning, resetLyricTuning, setLyricTuning, updateLyricTuning } from "../player/lyric/state";
import { lyricDimAlpha, lyricLineProgress, lyricTokens, lyricWordSpans } from "../player/lyric/render";
import {
  CURRENT_MAX,
  OTHER_MIN,
  effectiveLyricTuning,
  isDefaultLyricTuning,
  lyricTuningCaps,
  lyricTuningSummary,
  normalizeLyricTuning,
  parseLyricTuning,
  serializeLyricTuning,
  snapTuning,
} from "../player/lyric/tuning";

const BASE = {
  layout: "scroll" as const,
  align: "center" as const,
  highlight: "line" as const,
  effect: "none" as const,
  effect_intensity: 0.5,
  sizes: { current: 1.15, other: 1.0 },
};

test("effective tuning follows the theme when the override is empty", () => {
  const eff = effectiveLyricTuning(BASE, {});
  expect(eff).toEqual({
    layout: "scroll",
    align: "center",
    highlight: "line",
    effect: "none",
    effectIntensity: 0.5,
    currentScale: 1.15,
    otherScale: 1.0,
    lineGapScale: 1.0,
  });
  expect(effectiveLyricTuning(null, null)).toEqual({
    layout: "scroll",
    align: "center",
    highlight: "line",
    effect: "none",
    effectIntensity: 0.5,
    currentScale: 1.15,
    otherScale: 1.0,
    lineGapScale: 1.0,
  });
});

test("override fields win while absent fields keep the theme value", () => {
  const theme = { ...BASE, layout: "paper" as const, align: "left" as const, highlight: "gradient" as const, effect: "glow" as const, effect_intensity: 0.7, sizes: { current: 1.2, other: 0.95 } };
  const eff = effectiveLyricTuning(theme, { layout: "focus", currentScale: 1.4, lineGapScale: 1.3 });
  expect(eff).toEqual({
    layout: "focus",
    align: "left",
    highlight: "gradient",
    effect: "glow",
    effectIntensity: 0.7,
    currentScale: 1.4,
    otherScale: 0.95,
    lineGapScale: 1.3,
  });

  const full = effectiveLyricTuning(BASE, {
    layout: "split",
    align: "left",
    highlight: "word_sweep",
    effect: "snow",
    effectIntensity: 0.8,
    currentScale: 1.3,
    otherScale: 0.9,
    lineGapScale: 1.25,
  });
  expect(full.layout).toBe("split");
  expect(full.align).toBe("left");
  expect(full.highlight).toBe("word_sweep");
  expect(full.effect).toBe("snow");
  expect(full.effectIntensity).toBe(0.8);
  expect(full.currentScale).toBe(1.3);
  expect(full.otherScale).toBe(0.9);
  expect(full.lineGapScale).toBe(1.25);
  expect(lyricTuningSummary(full)).toBe("分栏 · 左对齐 · 行距 1.25×");
  expect(lyricTuningSummary(effectiveLyricTuning(BASE, {}))).toBe("滚动 · 居中 · 行距 1.00×");
});

test("normalize drops unknown keys and invalid values, clamps numeric ranges", () => {
  expect(normalizeLyricTuning(null)).toEqual({});
  expect(normalizeLyricTuning("bad")).toEqual({});
  expect(normalizeLyricTuning({ layout: "unknown", align: 7, effect: "nope", junk: 1 })).toEqual({});
  const cleaned = normalizeLyricTuning({
    layout: "focus",
    align: "Start",
    highlight: "WordSweep",
    effect: "Snow",
    effectIntensity: 9,
    currentScale: 5,
    otherScale: 0.01,
    lineGapScale: Number.NaN,
    extra: "ignored",
  });
  expect(cleaned).toEqual({
    layout: "focus",
    align: "left",
    highlight: "word_sweep",
    effect: "snow",
    effectIntensity: 1,
    currentScale: CURRENT_MAX,
    otherScale: OTHER_MIN,
  });
  expect(normalizeLyricTuning({ currentScale: 1.234 })).toEqual({ currentScale: 1.234 });
});

test("accessibility caps disable effects and rich highlights", () => {
  const caps = lyricTuningCaps({ highContrast: true, eink: false, reduceMotion: false });
  expect(caps).toEqual({ effects: false, richHighlight: false });
  const eff = effectiveLyricTuning(BASE, { highlight: "gradient", effect: "snow" }, caps);
  expect(eff.highlight).toBe("line");
  expect(eff.effect).toBe("none");
  expect(effectiveLyricTuning(BASE, { highlight: "word" }, caps).highlight).toBe("word");
  expect(lyricTuningCaps({ highContrast: false, eink: false, reduceMotion: true })).toEqual({ effects: false, richHighlight: true });
  expect(lyricTuningCaps({ highContrast: false, eink: false, reduceMotion: false })).toEqual({ effects: true, richHighlight: true });
});

test("persistence encoding round-trips and degrades corrupt or legacy data", () => {
  expect(serializeLyricTuning({})).toBeNull();
  expect(serializeLyricTuning({ junk: "x" } as any)).toBeNull();
  const tuning = { layout: "paper" as const, align: "left" as const, highlight: "word_sweep" as const, effect: "ripple" as const, effectIntensity: 0.65, currentScale: 1.35, otherScale: 0.85, lineGapScale: 1.2 };
  const encoded = serializeLyricTuning(tuning);
  expect(typeof encoded).toBe("string");
  expect(parseLyricTuning(encoded)).toEqual(tuning);

  expect(parseLyricTuning(null)).toEqual({});
  expect(parseLyricTuning("")).toEqual({});
  expect(parseLyricTuning("{not json")).toEqual({});
  expect(parseLyricTuning('{"layout":"bogus","currentScale":99}')).toEqual({ currentScale: CURRENT_MAX });

  // Old Android SharedPreferences string ("layout=Focus;align=Start;gap=1.20").
  expect(
    parseLyricTuning("layout=Focus;align=Start;highlight=WordSweep;effect=Sand;intensity=0.6;current=1.30;other=0.90;gap=1.20"),
  ).toEqual({
    layout: "focus",
    align: "left",
    highlight: "word_sweep",
    effect: "sand",
    effectIntensity: 0.6,
    currentScale: 1.3,
    otherScale: 0.9,
    lineGapScale: 1.2,
  });
  expect(parseLyricTuning("layout=Unknown;gap=abc")).toEqual({});
});

test("snapTuning snaps to the 0.05 grid anchored at the range origin", () => {
  expect(snapTuning(1.23, 0.8)).toBe(1.2);
  expect(snapTuning(0.83, 0.8)).toBe(0.8);
  expect(snapTuning(Number.NaN, 0.8)).toBe(0.8);
  expect(snapTuning(1.0, 0)).toBe(1);
});

test("tuning state patches, resets and reports default", () => {
  const original = lyricTuning();
  try {
    resetLyricTuning();
    expect(lyricTuning()).toEqual({});
    expect(isDefaultLyricTuning(lyricTuning())).toBe(true);

    updateLyricTuning({ layout: "focus", currentScale: 1.5 });
    expect(lyricTuning()).toEqual({ layout: "focus", currentScale: 1.5 });
    updateLyricTuning({ layout: null, highlight: "gradient" });
    expect(lyricTuning()).toEqual({ currentScale: 1.5, highlight: "gradient" });
    setLyricTuning({ effect: "glow", currentScale: 99 });
    expect(lyricTuning()).toEqual({ effect: "glow", currentScale: CURRENT_MAX });
    expect(isDefaultLyricTuning(lyricTuning())).toBe(false);

    resetLyricTuning();
    expect(lyricTuning()).toEqual({});
    expect(isDefaultLyricTuning(lyricTuning())).toBe(true);
  } finally {
    setLyricTuning(original);
  }
});

test("word tokens preserve text and sweep spans follow progress", () => {
  const text = "你听 风从江面吹过来";
  const tokens = lyricTokens(text);
  expect(tokens.join("")).toBe(text);
  expect(tokens).toContain(" ");
  expect(lyricWordSpans("", "word", 0.5)).toEqual([]);

  const spans = lyricWordSpans(text, "word_sweep", 0.5);
  expect(spans.map((s) => s.text).join("")).toBe(text);
  const timed = spans.filter((s) => s.text.trim() !== "");
  expect(timed.filter((s) => s.current).length).toBe(1);
  const currentIndex = timed.findIndex((s) => s.current);
  expect(currentIndex).toBeGreaterThan(0);
  expect(timed[currentIndex].opacity).toBe(1);
  expect(timed.slice(0, currentIndex).every((s) => s.opacity === 0.72)).toBe(true);
  expect(timed.slice(currentIndex + 1).every((s) => s.opacity === 0.42)).toBe(true);

  const word = lyricWordSpans("hello world", "word", 0.99).filter((s) => s.text.trim() !== "");
  expect(word[word.length - 1].current).toBe(true);
  expect(word[0].opacity).toBe(0.86);
  expect(lyricLineProgress(5, 0, 10)).toBe(0.5);
  expect(lyricLineProgress(2, 4, 10)).toBe(0);
  expect(lyricLineProgress(20, 4, 8)).toBe(1);
  expect(lyricLineProgress(30, 4, Number.NaN)).toBe(1);
});

test("dimming mirrors old highlight/effect/layout rules", () => {
  const base = effectiveLyricTuning(BASE, {});
  expect(lyricDimAlpha(base)).toBe(0.42);
  expect(lyricDimAlpha({ ...base, effect: "glow" })).toBe(0.28);
  expect(lyricDimAlpha({ ...base, currentScale: 1.4 })).toBe(0.28);
  expect(lyricDimAlpha({ ...base, highlight: "gradient" })).toBe(0.34);
  expect(lyricDimAlpha({ ...base, layout: "paper" })).toBe(0.44);
});

const APP = "../../../App.tsx";
const STORAGE_KEY = "mt.android.lyric.tuning";

async function openDemoPlayer(app: Awaited<ReturnType<typeof open>>) {
  await app.waitFor("id:android-player-page");
  await app.press("id:android-player-empty-demo");
  await app.waitFor("id:android-player-title");
  await app.waitFor("id:android-lyric-tuning-entry");
}

const ACTIVE_LINE = "夜色缓缓合上城市的窗";

function storedTuning(app: Awaited<ReturnType<typeof open>>): any {
  const raw = app.storage()[STORAGE_KEY];
  if (!raw) return null;
  try {
    return JSON.parse(raw);
  } catch {
    return null;
  }
}

test("Android lyric tuning entry opens the sheet, renders changes live, persists and resets", async () => {
  const app = await open(APP, { platform: "android", urlScheme: "myt://player" });
  await openDemoPlayer(app);
  // The default builtin theme uses the paper layout with line highlight.
  expect(app.texts("id:android-lyric-tuning-summary")[0]).toBe("纸张 · 居中 · 行距 1.00×");
  expect(app.viewStyle("id:android-lyric-tuning-surface")?.backgroundColor).toBeTruthy();
  const baseSize = app.spanStyle(`text:${ACTIVE_LINE}`).fontSize;
  expect(baseSize).toBeGreaterThan(18);
  expect(app.spanStyle(`text:${ACTIVE_LINE}`).fontWeight).toBe(700);

  await app.press("id:android-lyric-tuning-entry");
  await app.waitFor("id:android-lyric-tuning-sheet-summary");
  expect(app.texts("id:android-lyric-tuning-sheet-summary")[0]).toBe("纸张 · 居中 · 行距 1.00×");
  // Intensity is only offered when an effect is actually active.
  expect(app.shows("id:android-lyric-tuning-intensity")).toBe(false);
  expect(app.shows("id:android-lyric-tuning-current")).toBe(true);
  expect(app.shows("id:android-lyric-tuning-other")).toBe(true);
  expect(app.shows("id:android-lyric-tuning-gap")).toBe(true);

  await app.press("id:android-lyric-tuning-layout-scroll");
  expect(app.texts("id:android-lyric-tuning-summary")[0].startsWith("滚动 · 居中 · 行距 ")).toBe(true);
  expect(app.viewStyle("id:android-lyric-tuning-surface")?.backgroundColor).toBeFalsy();
  await app.waitUntil(() => storedTuning(app)?.layout === "scroll");

  await app.press("id:android-lyric-tuning-layout-paper");
  expect(app.texts("id:android-lyric-tuning-summary")[0].startsWith("纸张 · 居中 · 行距 ")).toBe(true);
  expect(app.viewStyle("id:android-lyric-tuning-surface")?.backgroundColor).toBeTruthy();
  await app.waitUntil(() => storedTuning(app)?.layout === "paper");

  await app.press("id:android-lyric-tuning-align-left");
  expect(app.texts("id:android-lyric-tuning-summary")[0].startsWith("纸张 · 左对齐 · 行距 ")).toBe(true);

  await app.press("id:android-lyric-tuning-highlight-word_sweep");
  await app.press("id:android-lyric-tuning-effect-snow");
  await app.waitFor("id:android-lyric-tuning-intensity");
  await app.waitFor("id:android-lyric-effect");
  expect(app.layout("id:android-lyric-effect")).not.toBeNull();
  expect(app.texts("id:android-player-lyric-0")[0].replace(/\s+/g, "")).toBe(ACTIVE_LINE);
  expect(storedTuning(app).effect).toBe("snow");

  await app.press("id:android-lyric-tuning-highlight-gradient");
  await app.press("id:android-lyric-tuning-layout-focus");
  expect(app.texts("id:android-lyric-tuning-sheet-summary")[0].startsWith("专注 · 左对齐 · 行距 ")).toBe(true);

  // Reset default returns to the theme look and clears persisted override.
  await app.press("id:android-lyric-tuning-sheet-reset");
  expect(app.texts("id:android-lyric-tuning-sheet-summary")[0]).toBe("纸张 · 居中 · 行距 1.00×");
  expect(app.shows("id:android-lyric-tuning-intensity")).toBe(false);
  await app.waitUntil(() => !(STORAGE_KEY in app.storage()));
  expect(app.count("id:android-lyric-effect")).toBe(0);
  expect(app.spanStyle(`text:${ACTIVE_LINE}`).fontSize).toBe(baseSize);

  // Close sheet, then transcript fallback hides the tuning entry.
  await app.press("id:android-sheet-close");
  await app.waitUntil(() => !app.shows("id:android-lyric-tuning-sheet-summary"));
  await app.press("id:android-player-tab-transcript");
  await app.waitUntil(() => !app.shows("id:android-lyric-tuning-entry"));
  await app.press("id:android-player-tab-lyrics");
  await app.waitFor("id:android-lyric-tuning-entry");
});

test("Android lyric tuning restores persisted override on launch", async () => {
  const saved = JSON.stringify({ layout: "focus", align: "left", effect: "glow", currentScale: 1.35, lineGapScale: 1.2 });
  const app = await open(APP, { platform: "android", urlScheme: "myt://player", storage: { [STORAGE_KEY]: saved } });
  await openDemoPlayer(app);
  await app.waitUntil(() => app.texts("id:android-lyric-tuning-summary")[0] === "专注 · 左对齐 · 行距 1.20×");
  expect(app.shows("id:android-lyric-tuning-reset")).toBe(true);
  await app.waitFor("id:android-lyric-effect");
  expect(app.spanStyle(`text:${ACTIVE_LINE}`).fontSize).toBeGreaterThan(20);
});
