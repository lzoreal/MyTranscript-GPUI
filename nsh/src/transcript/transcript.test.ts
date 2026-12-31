import { expect, test } from "nsh/test";
import {
  buildTimedWords,
  clockLabel,
  docFromLines,
  docStats,
  estimateLineEnd,
  importExperiment,
  parseTranscript,
  parseVtt,
  toPlainText,
  toSrt,
  toVtt,
} from "./document";
import { displayName, jsonSpeaker, overrideKey, resolveSpeakers, vttVoiceName } from "./speaker";
import { TranslateCache, targetCode, translateBatch, translateOne } from "./translate";
import { aiLookup, meaningOf, parseAiWord, parseDictionary, smartLookup, splitWordTokens, wordSystem, wordUser } from "./word";
import { drawShareCard, shareCardPngFilename, shareCardSvg, shareCardText, wrapText } from "./sharecard";
import { buildKb, crc32, docText, kbEpisodeStem, kbFileStem, markdownExport, srt, transcriptDocx, vocabCsvLines, vtt, zipStore } from "./export";
import { fakeTransport } from "../ai/http";
import { newVocabItem } from "../study/srs";
import { excerptMarkdown, captureExcerpt, cueIndexAt, excerptWindow, excerptId } from "../study/excerpts";
import { loadTranscriptPack, parseStoredTranscript, saveTranscriptPack, serializeTranscript } from "./persist";
import { KEYS, memoryKV } from "../study/store";

const SAMPLE_JSON = JSON.stringify({
  audio_seconds: 44,
  segments: [
    { start: 0, end: 4000, text: "Hello, world.\n你好，世界。", speaker: "Host", words: [["Hello,", 0, 500], ["world.", 500, 1000]] },
    { start: 4000, end: 9000, text: "Second line." },
  ],
});

test("transcript: parse JSON with zh, speakers and word timing", () => {
  const doc = parseTranscript(SAMPLE_JSON);
  expect(doc).not.toBeNull();
  expect(doc!.cues.length).toBe(2);
  expect(doc!.cues[0].en).toBe("Hello, world.");
  expect(doc!.cues[0].zh).toBe("你好，世界。");
  expect(doc!.cues[0].words.length).toBeGreaterThanOrEqual(2);
  expect(doc!.cues[1].words.length).toBe(2);
  expect(doc!.speakers.length).toBeGreaterThanOrEqual(1);
  expect(docStats(doc!).cues).toBe(2);
  expect(parseTranscript("not json")).toBeNull();
});

test("transcript: timed words cover text and end within bounds", () => {
  const words = buildTimedWords("夜航的人不问终点", 10, 16);
  expect(words.length).toBeGreaterThan(5);
  expect(words[0].s).toBe(10);
  expect(words[words.length - 1].e).toBeLessThanOrEqual(16.0001);
  expect(estimateLineEnd("hello", 0, 10)).toBeLessThanOrEqual(10);
});

test("transcript: VTT parse keeps voice names and bilingual lines", () => {
  const vttText = `WEBVTT\n\n00:00:01.000 --> 00:00:03.500\n<v Alice>Hello there.\n你好。\n\n00:00:04.000 --> 00:00:06.000\nBob: <v Bob>Second cue.\n`;
  const doc = parseVtt(vttText);
  expect(doc.cues.length).toBe(2);
  expect(doc.cues[0].en).toBe("Hello there.");
  expect(doc.cues[0].zh).toBe("你好。");
  expect(doc.speakers.map((s) => s.name)).toContain("Alice");
  expect(vttVoiceName("<v.loud Bob>hi")).toBe("Bob");
  expect(jsonSpeaker({ speaker_label: "Guest" })).toBe("Guest");
  expect(jsonSpeaker({ speaker: 1 })).toBe("说话人 2");
});

test("transcript: importExperiment accepts VTT and sidecar JSON, rejects garbage", () => {
  const base = docFromLines([{ time: 0, speaker: "A", text: "Hello." }, { time: 2, speaker: "A", text: "Bye." }], 5);
  const zhVtt = `WEBVTT\n\n00:00:00.000 --> 00:00:02.000\n你好。\n\n00:00:02.000 --> 00:00:04.000\n再见。\n`;
  const merged = importExperiment(zhVtt, "zh.vtt", base);
  expect(merged.cues[0].zh).toBe("你好。");
  expect(merged.cues[0].en).toBe("Hello.");
  const pack = importExperiment(JSON.stringify({ vtt: "WEBVTT\n\n00:00:00.000 --> 00:00:02.000\nHi.\n", zh: zhVtt }), "pack.json", null);
  expect(pack.cues.length).toBe(1);
  expect(pack.cues[0].zh).toBe("你好。");
  let threw = false;
  try { importExperiment("{}", "bad.json", null); } catch { threw = true; }
  expect(threw).toBe(true);
});

test("transcript: exporters produce valid SRT/VTT/plain text", () => {
  const doc = parseTranscript(SAMPLE_JSON)!;
  const s = toSrt(doc, { bilingual: true });
  expect(s).toContain("00:00:00,000 --> 00:00:04,000");
  expect(s).toContain("Hello, world.\n你好，世界。");
  const v = toVtt(doc);
  expect(v.startsWith("WEBVTT")).toBe(true);
  expect(v).toContain("00:00:00.000 --> 00:00:04.000");
  expect(toPlainText(doc, { timestamps: true })).toContain("[0:00] Hello, world.");
  expect(clockLabel(3725)).toBe("1:02:05");
  expect(srt(doc)).toContain("-->");
  expect(docText(doc, { bilingual: true })).toContain("你好，世界。");
  expect(vtt(doc)).toContain("WEBVTT");
});

test("transcript: speaker heuristics and custom override names", () => {
  const m = resolveSpeakers([null, null, null, null], [[0, 1], [1.2, 2], [5, 6], [6.2, 7]], ["Hello", "world", "Are you there?", "Yes"]);
  expect(m.inferred).toBe(true);
  expect(m.speakers.length).toBe(2);
  expect(m.ids[2]).not.toBe(m.ids[1]);
  const named = resolveSpeakers(["Alice", null, null], [[0, 1], [0.5, 1.2], [3, 4]], ["One", "Two", "Three"]);
  expect(named.inferred).toBe(false);
  expect(displayName({ [overrideKey("ep", 0)]: "小王" }, "ep", named.speakers[0])).toBe("小王");
});

test("translate: engine payloads, parsing and cache hits via fake transport", async () => {
  const calls: any[] = [];
  const tr = fakeTransport(async (req) => {
    calls.push(req);
    if (req.url.includes("googleapis")) return { status: 200, body: JSON.stringify([[["你好", "hello", null, null, 10]], null, "en"]) };
    if (req.url.includes("mymemory")) return { status: 200, body: JSON.stringify({ responseData: { translatedText: "你好" } }) };
    if (req.url.includes("microsoft")) return { status: 200, body: JSON.stringify([{ translations: [{ text: "你好" }] }]) };
    return { status: 200, body: JSON.stringify({ choices: [{ message: { content: "你好" } }] }) };
  });
  const cfg = { engine: "google", target: "简体中文", endpoint: "", key: "", region: "", model: "" };
  expect(await translateOne(cfg, "hello", tr)).toBe("你好");
  expect(targetCode("繁體中文")).toBe("zh-TW");
  const cache = new TranslateCache();
  const first = await translateBatch(cfg, ["hello", "hello", ""], cache, tr);
  expect(first.requests).toBe(1);
  expect(first.results).toEqual(["你好", "你好", ""]);
  const second = await translateBatch(cfg, ["hello"], cache, tr);
  expect(second.requests).toBe(0);
  expect(await translateOne({ ...cfg, engine: "mymemory", target: "简体中文" }, "hello", tr)).toBe("你好");
  expect(await translateOne({ ...cfg, engine: "microsoft", key: "k", region: "eastasia" }, "hello", tr)).toBe("你好");
  expect(await translateOne({ ...cfg, engine: "openai", key: "k", endpoint: "http://127.0.0.1:8080/v1" }, "hello", tr)).toBe("你好");
  const msCall = calls.find((c) => c.url.includes("microsoft"));
  expect(msCall.headers["Ocp-Apim-Subscription-Key"]).toBe("k");
  let bad = false;
  try { await translateOne({ ...cfg, engine: "microsoft", key: "k", endpoint: "http://evil.example.com" }, "hi", tr); } catch { bad = true; }
  expect(bad).toBe(true);
});

test("word: dictionary parse, AI parse with fences, fallback order", async () => {
  const body = JSON.stringify([{ phonetic: "/həˈləʊ/", meanings: [
    { partOfSpeech: "noun", definitions: [{ definition: "a" }, { definition: "b" }, { definition: "c" }] },
    { partOfSpeech: "verb", definitions: [{ definition: "d" }] },
    { partOfSpeech: "adj", definitions: [{ definition: "e" }] },
    { partOfSpeech: "int", definitions: [{ definition: "f" }] },
    { partOfSpeech: "adv", definitions: [{ definition: "g" }] },
  ] }]);
  const e = parseDictionary("hello", body);
  expect(e.senses.length).toBe(4);
  expect(e.senses[0].defs.length).toBe(2);
  expect(meaningOf(e)).toBe("a");
  expect(parseAiWord('```json\n{"phonetic":"/ˈhæŋ/","meanings":[{"partOfSpeech":"verb.","definitions":[{"definition":"to suspend"},{"definition":"to hang out"}]}],"example":"Hang on.","exampleZh":"稍等。"}\n```')!.senses[0].pos).toBe("verb");
  expect(parseAiWord("{}")).toBeNull();
  const fakeClient = { chat: async () => '{"phonetic":"ˈtest","senses":[{"pos":"noun","defs":["测试"]}],"example":"A test.","example_zh":"一次测试。"}' };
  const ai = await aiLookup("test", "A test.", fakeClient, "简体中文");
  expect(ai.ai).toBe(true);
  expect(ai.phonetic).toBe("/ˈtest/");
  expect(wordUser("test", " ")).toBe("Word: test");
  expect(wordSystem("简体中文")).toContain("Return ONLY a JSON object");
  const failClient = { chat: async () => "not json" };
  const dictTr = fakeTransport(() => ({ status: 200, body }));
  const fallback = await smartLookup("hello", "", failClient, "简体中文", dictTr);
  expect(fallback.ai).toBe(false);
  expect(fallback.senses.length).toBe(4);
  const noNet = fakeTransport(() => ({ status: 404, body: "{}" }));
  let failed = false;
  try { await smartLookup("hello", "", failClient, "简体中文", noNet); } catch (err: any) { failed = String(err.message).includes("词典"); }
  expect(failed).toBe(true);
});

test("sharecard: wrap, svg escape, text fallback", () => {
  const lines = wrapText("A & B <标题> a very long sentence that should wrap across multiple lines in the card layout", 52, 300, 3);
  expect(lines.length).toBeGreaterThan(1);
  expect(lines.length).toBeLessThanOrEqual(3);
  const share = shareCardSvg({ kind: "share", show: "Show & Co", title: "T", en: "A & B <x>", zh: "中文", time: "1:05" });
  expect(share.startsWith("<svg")).toBe(true);
  expect(share).toContain("A &amp; B &lt;x&gt;");
  expect(share).toContain("Show &amp; Co");
  const quote = shareCardSvg({ kind: "quote", show: "S", title: "Title", en: "Quote", zh: "金句", time: "2:00" });
  expect(quote).toContain('height="1350"');
  expect(shareCardText({ kind: "share", show: "S", title: "", en: "Hello", zh: "你好", time: "0:01" })).toContain("你好");
});

test("export: docx stores valid OOXML zip and csv escapes fields", () => {
  const doc = parseTranscript(SAMPLE_JSON)!;
  const bytes = transcriptDocx({ title: "夜航 & <测试>", show: "Studio" }, doc);
  expect(bytes[0]).toBe(0x50);
  expect(bytes[1]).toBe(0x4b);
  const zip = zipStore([{ path: "a.txt", data: new TextEncoder().encode("hello") }]);
  expect(crc32(new TextEncoder().encode("hello"))).toBe(0x3610a686);
  expect(zip.length).toBeGreaterThan(30);
  const csv = vocabCsvLines([{ ...newVocabItem('say "hi"', 0), meaning: "你好" }]);
  expect(csv.charCodeAt(0)).toBe(0xfeff);
  expect(csv).toContain('"say ""hi"""');
  expect(kbFileStem('a/b:c*?"<>|', 30)).toBe("a-b-c");
  expect(markdownExport({ title: "T", show: "S" }, doc)).toContain("## 文字稿");
});

test("export: knowledge base build creates index, episode and vocab files", () => {
  const ep = { id: "ep1", slug: "show", show: "硬地骇客", show_slug: "show", title: "第一集", date: "2026-01-02", audio_url: "https://example.com/a.mp3" };
  const files = buildKb({
    root: "MyTranscript",
    episodes: [ep],
    excerpts: [{ ep: "ep1", show: "show", show_name: "硬地骇客", title: "第一集", t: 65, end: 70, text: "Key quote here." }],
    vocab: [{ ...newVocabItem("Resilient", 0), meaning: "有韧性的", episode_id: "ep1", start: 65 }],
    notes: [{ title: "想法", body: "记录" }],
  });
  const paths = files.map(([p]) => p);
  expect(paths).toContain("MyTranscript/index.md");
  expect(paths).toContain("MyTranscript/生词本.md");
  expect(paths).toContain("MyTranscript/笔记.md");
  const epPath = `MyTranscript/${kbEpisodeStem(ep)}.md`;
  expect(paths).toContain(epPath);
  const epMd = files.find(([p]) => p === epPath)![1];
  expect(epMd).toContain("[01:05](https://example.com/a.mp3#t=65)");
  expect(epMd).toContain("> Key quote here.");
  const vocabMd = files.find(([p]) => p === "MyTranscript/生词本.md")![1];
  expect(vocabMd).toContain("Resilient");
  expect(vocabMd).toContain("[[单集/");
});

test("transcript: persistence codec validates documents and round-trips via KV", async () => {
  const doc = parseTranscript(SAMPLE_JSON)!;
  const meta = { title: "夜航", show: "MyTranscript Studio", date: "2026-01-02" };
  const raw = serializeTranscript(meta, doc, 1234)!;
  const pack = parseStoredTranscript(raw)!;
  expect(pack.version).toBe(1);
  expect(pack.meta.title).toBe("夜航");
  expect(pack.savedAt).toBe(1234);
  expect(pack.doc.cues.length).toBe(2);
  expect(pack.doc.cues[0].zh).toBe("你好，世界。");
  expect(pack.doc.cues[0].words.length).toBeGreaterThanOrEqual(2);
  expect(parseStoredTranscript("garbage")).toBeNull();
  expect(parseStoredTranscript(JSON.stringify({ version: 2, meta, doc }))).toBeNull();
  expect(parseStoredTranscript(JSON.stringify({ version: 1, meta, doc: { cues: [{ t: "x" }] } }))).toBeNull();
  expect(parseStoredTranscript(null)).toBeNull();

  const kv = memoryKV();
  expect(await saveTranscriptPack(kv, meta, doc, 99)).toBe(true);
  const stored = await loadTranscriptPack(kv);
  expect(stored!.meta.date).toBe("2026-01-02");
  expect(stored!.doc.cues.length).toBe(2);
  expect((await kv.getItem(KEYS.transcript))!.startsWith("{")).toBe(true);

  const huge = { ...doc, cues: [{ ...doc.cues[0], en: "a".repeat(1_600_000) }] };
  expect(serializeTranscript(meta, huge)).toBeNull();
  expect(await saveTranscriptPack(kv, meta, huge, 1)).toBe(false);
  expect((await loadTranscriptPack(memoryKV({ [KEYS.transcript]: "not-json" })))).toBeNull();
});

test("excerpts: cue index, window, dedupe and markdown grouping", () => {
  const cues = [
    { t: 0, end: 2, en: "one" },
    { t: 2.1, end: 4, en: "two" },
    { t: 4.1, end: 6, en: "three" },
    { t: 6.1, end: 8, en: "four" },
  ];
  expect(cueIndexAt(cues, 2.14, null)).toBe(1);
  expect(cueIndexAt(cues, 0, 2)).toBe(2);
  const w = excerptWindow(cues, 1)!;
  expect(w.text).toBe("one two three");
  expect(w.start).toBe(0);
  expect(w.end).toBe(6);
  expect(excerptWindow(cues, 9)).toBeNull();
  const ex = captureExcerpt({ episodeId: "ep", episodeTitle: "T", show: "S" }, cues, 1, 100)!;
  expect(ex.id).toBe(excerptId("ep", 0, "one two three"));
  expect(excerptMarkdown([ex])).toContain("## S · T");
  expect(excerptMarkdown([ex])).toContain("- [0:00] one two three");
});

test("word: splitWordTokens marks English words clickable and keeps punctuation plain", () => {
  const toks = splitWordTokens("Hello, resilient world!");
  expect(toks.map((t) => t.text).join("")).toBe("Hello, resilient world!");
  expect(toks.filter((t) => t.word !== null).map((t) => t.word)).toEqual(["hello", "resilient", "world"]);
  const zh = splitWordTokens("欢迎收听夜航");
  expect(zh.length).toBe(1);
  expect(zh[0].word).toBeNull();
  const mixed = splitWordTokens("用 GPUI 做 podcast 播放器");
  expect(mixed.filter((t) => t.word !== null).map((t) => t.text)).toEqual(["GPUI", "podcast"]);
});

test("sharecard: canvas draw mirrors SVG layout for PNG export", () => {
  const calls: string[] = [];
  const stops: Array<[number, string]> = [];
  const ctx: any = {
    fillStyle: "",
    font: "",
    textBaseline: "",
    fillRect(x: number, y: number, w: number, h: number) { calls.push(`rect:${x},${y},${w},${h}`); },
    fillText(text: string, x: number, y: number) { calls.push(`text:${text}@${x},${y}`); },
    createLinearGradient() { return { addColorStop: (o: number, c: string) => stops.push([o, c]) }; },
    createRadialGradient() { return { addColorStop: (o: number, c: string) => stops.push([o, c]) }; },
  };
  const share = { kind: "share" as const, show: "MyTranscript Studio", title: "夜航", en: "Good night.", zh: "晚安。", time: "0:02", stem: "share-1" };
  drawShareCard(ctx, share);
  expect(ctx.textBaseline).toBe("alphabetic");
  expect(calls).toContain("rect:0,0,1080,1080");
  expect(calls.some((c) => c.startsWith("text:晚安。@"))).toBe(true);
  expect(calls.some((c) => c.includes("0:02 · MyTranscript Studio@80,930"))).toBe(true);
  expect(shareCardPngFilename(share)).toBe("share-1.png");
  calls.length = 0;
  stops.length = 0;
  const quote = { ...share, kind: "quote" as const };
  drawShareCard(ctx, quote);
  expect(calls).toContain("rect:0,0,1080,1350");
  expect(stops.length).toBe(5);
  expect(shareCardPngFilename(quote)).toBe("share-1.png");
});
