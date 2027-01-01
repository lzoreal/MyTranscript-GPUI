import { expect, test } from "nsh/test";
import {
  AGAIN_MS,
  DAY_MS,
  STATUS_KNOWN,
  Study,
  cleanWord,
  dueLabel,
  gradeItem,
  newVocabItem,
  ymd,
  type VocabItem,
} from "./srs";
import { checkCloze, cloze, dictationPct, normText, targetWord } from "./practice";
import { addVocab, AiCache, KEYS, defaultSettings, memoryKV, parseSettings, saveJSON, loadJSON, studyFromRaw, vocabCsv } from "./store";
import { buildYearReview, sampleListening, yearReviewText } from "./yearreview";
import { captureExcerpt } from "./excerpts";
import { buildKbInputFromLocal, kbMarkdownBundle, kbZip } from "../ai/kbexport";
import {
  addSeconds,
  emptyLog,
  hasRealListening,
  listenMetaOf,
  listeningYears,
  localDate,
  newTracker,
  parseListeningLog,
  totalListeningSeconds,
  trackerFinished,
  trackerTick,
} from "./listening";

const NOW = Date.UTC(2026, 0, 15, 8, 0, 0);

test("srs: cleanWord, grading ladder and due queue", () => {
  expect(cleanWord("  Hello!  ")).toBe("hello");
  expect(cleanWord("")).toBeNull();
  expect(cleanWord("don't")).toBeTruthy();
  const s = new Study();
  const item = newVocabItem("flight", NOW);
  item.meaning = "航班";
  expect(s.add(item)).toBe(true);
  const dup = newVocabItem("Flight", NOW);
  expect(s.add(dup)).toBe(false);
  expect(item.status).toBe("learning");
  expect(item.due).toBe(NOW);
  expect(s.dueItems(NOW).length).toBe(1);
  gradeItem(item, 1, NOW);
  expect(item.reps).toBe(1);
  expect(item.due - NOW).toBeGreaterThan(AGAIN_MS);
  gradeItem(item, 3, NOW + 1000);
  expect(item.due - NOW).toBeGreaterThan(DAY_MS);
  gradeItem(item, 3, NOW + 2000);
  const due = s.dueItems(NOW);
  expect(Array.isArray(due)).toBe(true);
  const st = s.stats(NOW);
  expect(st.total).toBe(1);
  const item2 = newVocabItem("resilient", NOW);
  gradeItem(item2, 3, NOW);
  gradeItem(item2, 3, NOW + 1);
  gradeItem(item2, 3, NOW + 2);
  gradeItem(item2, 3, NOW + 3);
  expect(dueLabel(NOW - 1000, NOW)).toContain("现在");
  expect(ymd(NOW)).toEqual([2026, 1, 15]);
});

test("practice: normalize, target word selection, cloze and dictation score", () => {
  expect(normText("Hello,  World!")).toBe("hello world");
  expect(targetWord(["night", "flight"], "A night flight.")).toBe("flight");
  expect(targetWord(["missing"], "no match")).toBe("missing");
  expect(cloze("A night flight.", "flight")).toContain("____");
  expect(checkCloze(" flight ", "flight")).toBe(true);
  expect(checkCloze("flite", "flight")).toBe(false);
  expect(dictationPct("a night flight", "A night flight.")).toBe(100);
  expect(dictationPct("", "A night flight.")).toBe(0);
  expect(dictationPct("A night", "A night flight.")).toBeGreaterThan(0);
  expect(dictationPct("A night", "A night flight.")).toBeLessThan(100);
});

test("store: settings parsing, kv persistence and cache", async () => {
  const d = defaultSettings();
  expect(d.llm.provider).toBe("openai");
  const parsed = parseSettings(JSON.stringify({ llm: { provider: "claude", endpoint: "https://api.anthropic.com", key: "k", model: "m" }, translate: { engine: "google", target: "日本語" } }));
  expect(parsed.llm.provider).toBe("claude");
  expect(parsed.translate.engine).toBe("google");
  expect(parseSettings("garbage").llm.provider).toBe("openai");
  const kv = memoryKV();
  await saveJSON(kv, KEYS.config, parsed);
  expect((await loadJSON(kv, KEYS.config, d)).llm.key).toBe("k");
  const cache = new AiCache(2);
  cache.set("a", "1");
  cache.set("b", "2");
  expect(cache.get("a")).toBe("1");
  cache.set("c", "3");
  expect(cache.size).toBeLessThanOrEqual(2);
  expect(cache.get("a")).toBeUndefined();
});

test("store: vocab csv and study hydration", () => {
  const s = new Study();
  const item = newVocabItem("flight", NOW);
  item.meaning = "航班";
  item.example = "Night flight.";
  item.example_zh = "夜航";
  item.episode_id = "ep1";
  item.episode_title = "T";
  item.show_slug = "show";
  item.start = 12;
  s.add(item);
  const raw = JSON.parse(JSON.stringify(s));
  const restored = studyFromRaw(raw);
  expect(restored.vocab.length).toBe(1);
  const csv = vocabCsv(restored, NOW);
  expect(csv.charCodeAt(0)).toBe(0xfeff);
  expect(csv).toContain("flight");
  expect(vocabCsv(new Study(), NOW)).toContain("word");
});

test("yearreview: aggregates listening entries and sample data is deterministic", () => {
  const sample = sampleListening(2026);
  expect(sample.listening.length).toBeGreaterThan(0);
  const r = buildYearReview({ year: 2026, listening: sample.listening, finished: sample.finished, excerpts: [], study: new Study() });
  expect(r.year).toBe(2026);
  expect(r.episodes).toBe(sample.listening.length);
  expect(r.minutes).toBeGreaterThan(0);
  expect(r.months.length).toBe(12);
  expect(r.topShows.length).toBeGreaterThan(0);
  expect(r.summary).toContain("2026");
  const text = yearReviewText(r);
  expect(text).toContain("2026");
  const empty = buildYearReview({ year: 2026, listening: [], finished: [], excerpts: [], study: new Study() });
  expect(empty.minutes).toBe(0);
});

test("listening: tracker counts only real forward playback and marks finished once", () => {
  const T = new Date(2026, 0, 15, 10, 0, 0).getTime();
  expect(localDate(T)).toEqual({ year: 2026, month: "2026-01", date: "2026-01-15" });
  const meta = { episodeId: "ep1", show: "硬地骇客", title: "第一集" };
  let tr = newTracker();
  let log = emptyLog();
  expect(hasRealListening(log)).toBe(false);
  const step = (sec: number, playing: boolean, dur = 100) => {
    const res = trackerTick(tr, log, meta, sec, dur, playing, T + sec * 1000);
    tr = res.tracker;
    log = res.log;
  };
  step(0, true);
  step(0.5, true);
  step(1, true);
  expect(totalListeningSeconds(log)).toBe(1);
  step(1, false); // pause: baseline only
  step(20, true); // seek jump (>3s) ignored
  step(20.5, true);
  expect(totalListeningSeconds(log)).toBe(1.5);
  expect(log.entries.length).toBe(1);
  expect(log.finished.length).toBe(0);
  step(95, true); // finishes
  expect(log.finished.length).toBe(1);
  expect(hasRealListening(log)).toBe(true);
  expect(listeningYears(log)).toEqual([2026]);
  // Same episode on another day merges by date; another episode adds a show.
  const nextDay = new Date(2026, 1, 2, 9, 0, 0).getTime();
  let l2 = addSeconds(log, meta, 120, nextDay);
  l2 = addSeconds(l2, { episodeId: "ep2", show: "Byte Talk", title: "第二集" }, 60, nextDay);
  expect(l2.entries.length).toBe(3);
  expect(listeningYears(l2)).toEqual([2026]);
  const fin = trackerFinished(tr, l2, meta, 100, T + 95000);
  expect(fin.log.finished.length).toBe(1);
  const parsed = parseListeningLog(JSON.parse(JSON.stringify(l2)));
  expect(parsed.entries.length).toBe(3);
  expect(parseListeningLog({ entries: [{ episodeId: "x", month: "bad", seconds: 5 }] }).entries.length).toBe(0);
  expect(listenMetaOf({ id: "demo:night-flight", title: "夜航", subtitle: "MyTranscript Studio · 内置试听", kind: "demo" })).toEqual({ episodeId: "demo:night-flight", show: "MyTranscript Studio", title: "夜航" });
  expect(listenMetaOf({ id: "music:1", title: "歌", subtitle: "歌手 · 专辑", kind: "music" }).show).toBe("歌手 · 专辑");
});

test("kb export: builds a markdown vault from transcript meta, excerpts and vocab", () => {
  const cues = [{ t: 0, end: 4, en: "Hello from the night flight." }];
  const ex = captureExcerpt({ episodeId: "demo:night-flight", episodeTitle: "夜航", show: "MyTranscript Studio" }, cues, 0, 100)!;
  ex.note = "";
  const v = { ...newVocabItem("resilient", 100), meaning: "有韧性的", episode_id: "demo:night-flight", episode_title: "夜航", start: 0 };
  const input = buildKbInputFromLocal({ title: "夜航", show: "MyTranscript Studio", date: "" }, "demo:night-flight", [ex], [v]);
  const bundle = kbMarkdownBundle(input);
  expect(bundle).toContain("index.md");
  expect(bundle).toContain("夜航");
  expect(bundle).toContain("resilient");
  const zip = kbZip(input);
  expect(zip[0]).toBe(0x50);
  expect(zip[1]).toBe(0x4b);
  expect(zip.length).toBeGreaterThan(200);
  const nonEmptyVocab = { ...v, meaning: "有韧性的", episode_id: "other-ep", episode_title: "另一集" };
  const bundle2 = kbMarkdownBundle(buildKbInputFromLocal({ title: "夜航", show: "MyTranscript Studio", date: "2026-01-02" }, "demo:night-flight", [], [nonEmptyVocab]));
  expect(bundle2).toContain("另一集");
});
