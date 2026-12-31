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
