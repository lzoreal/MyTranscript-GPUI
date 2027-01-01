import { expect, test } from "nsh/test";
import { abortError, isAbortError, fakeTransport } from "./http";
import {
  PROVIDERS,
  chatBody,
  chatUrl,
  createHttpChatClient,
  extractJson,
  modelsUrl,
  parseChat,
  parseModels,
  provider,
  resolveModel,
  validateEndpoint,
} from "./llm";
import { ASK_EMPTY_HITS, AskSearchDebounce, askEpisode, askHitsPreview, askLibrary, parseClock, planEpisodeAsk, queryTerms, requestEpisodeAnswer, searchCues, searchLibrary, splitCitations, splitLibraryCitations } from "./ask";
import { analyzeAds, applyAdEdits, mergeAdRanges, parseAiAds, promoHit, skipAllowed } from "./adscan";
import { EpisodeAcc, parseAnswer, parseChapters, parseCurrent, parseEpisode, parseQuotes, splitChunks, studyAskContext, askSuggestions } from "./study_ai";
import { buildMindMap, mindmapMarkdown, mindmapSvg } from "./mindmap";
import { extractMentions, parseOverview, sampleLines } from "./overview";
import { applyRule, cycleDays, cycleLen, cycleLimit, defaultRuleEntries, moveRuleAt, nextSort, nextStatus, nextInSameShow, parseRuleEntries, patchRuleAt, presetRule, removeRuleAt, ruleMatches, ruleSummary, toggleRuleAt, addRuleEntry } from "./rules";
import { archiveEpisode, hitSourceLine, isSampleEpisode, libraryCorpus, parseArchivedList, uniqueLibraryHits } from "./library";
import { adCuesFromLines, adLevelLabel, adRangeAt, adRangesForTrack, adTagLabel, clearAdRangeCache, defaultAdPlayerSettings, nextAdLevel, nextAdSkipTarget, parseAdPlayerSettings } from "./adplayer";
import { docFromLines } from "../transcript/document";

test("llm: endpoint policy, urls, headers and bodies per protocol", () => {
  expect(() => validateEndpoint("https://api.openai.com/v1")).not.toThrow();
  expect(() => validateEndpoint("http://127.0.0.1:8080/v1")).not.toThrow();
  expect(() => validateEndpoint("http://example.com/v1")).toThrow();
  expect(() => validateEndpoint("ftp://x")).toThrow();
  expect(PROVIDERS.map((p) => p.id)).toContain("claude");
  expect(provider("gemini")!.proto).toBe("gemini");
  const openai = provider("openai")!;
  expect(chatUrl(openai, "https://api.openai.com/v1", "gpt-4o-mini")).toBe("https://api.openai.com/v1/chat/completions");
  expect(modelsUrl(openai, "https://api.openai.com/v1")).toBe("https://api.openai.com/v1/models");
  expect(resolveModel(openai, { provider: "openai", endpoint: "", key: "", model: "" })).toBeTruthy();
  const claude = provider("claude")!;
  expect(chatUrl(claude, "https://api.anthropic.com", "claude-sonnet-4-5")).toContain("/v1/messages");
  const gemini = provider("gemini")!;
  expect(chatUrl(gemini, "https://generativelanguage.googleapis.com", "gemini-2.5-flash")).toContain(":generateContent");
  const b = chatBody(openai, "m", "sys", "user");
  expect(b.messages[0].role).toBe("system");
  expect(chatBody(claude, "m", "s", "u").system).toBe("s");
  expect(chatBody(gemini, "m", "s", "u").systemInstruction).toBeTruthy();
});

test("llm: response parsing and fake http client error paths", async () => {
  const openai = provider("openai")!;
  const claude = provider("claude")!;
  const gemini = provider("gemini")!;
  expect(parseChat(openai, JSON.stringify({ choices: [{ message: { content: " hi " } }] }))).toBe(" hi ");
  expect(parseChat(claude, JSON.stringify({ content: [{ type: "text", text: "hello" }] }))).toBe("hello");
  expect(parseChat(gemini, JSON.stringify({ candidates: [{ content: { parts: [{ text: "yo" }] } }] }))).toBe("yo");
  let chatErr = false;
  try { parseChat(openai, JSON.stringify({ error: { message: "bad key" } })); } catch { chatErr = true; }
  expect(chatErr).toBe(true);
  expect(parseModels(openai, JSON.stringify({ data: [{ id: "m1" }, { id: "m2" }] })).length).toBe(2);
  expect(parseModels(claude, JSON.stringify({ data: [{ id: "c1", display_name: "Claude" }] }))[0][0]).toBe("c1");
  expect(parseModels(gemini, JSON.stringify({ models: [{ name: "models/gemini-x" }] }))[0][0]).toBe("gemini-x");
  expect(extractJson('prefix ```json\n{"a":1}\n```')).toBe('{"a":1}');
  expect(extractJson("no json")).toBeNull();

  let captured: any = null;
  const okTransport = fakeTransport(async (req) => {
    captured = req;
    if (req.url.endsWith("/models")) return { status: 200, body: JSON.stringify({ data: [{ id: "model-a" }] }) };
    return { status: 200, body: JSON.stringify({ choices: [{ message: { content: "回答" } }] }) };
  });
  const client = createHttpChatClient({ provider: "openai", endpoint: "http://127.0.0.1:1234/v1", key: "sk-test", model: "model-a" }, okTransport);
  expect(await client.chat("sys", "q")).toBe("回答");
  expect(captured.url).toBe("http://127.0.0.1:1234/v1/chat/completions");
  expect(captured.headers.authorization).toBe("Bearer sk-test");
  expect(JSON.parse(captured.body).model).toBe("model-a");
  const bad = createHttpChatClient({ provider: "openai", endpoint: "http://127.0.0.1:1234/v1", key: "", model: "m" }, fakeTransport(() => ({ status: 401, body: JSON.stringify({ error: { message: "unauthorized" } }) })));
  let err = "";
  try { await bad.chat("s", "u"); } catch (e: any) { err = e.message; }
  expect(err.length).toBeGreaterThan(0);
  const badUrl = createHttpChatClient({ provider: "openai", endpoint: "http://remote.example.com/v1", key: "k", model: "m" }, okTransport);
  let threw = false;
  try { await badUrl.chat("s", "u"); } catch { threw = true; }
  expect(threw).toBe(true);
});

test("ask: terms, hits, citations and library search", () => {
  const cues: Array<[number, number, string, string]> = [
    [10, 14, "Night flights shape the sound of the city.", "夜航塑造城市的声音。"],
    [20, 24, "We talk about late-night radio and memory.", "我们聊深夜电台与记忆。"],
    [30, 36, "The host shares a story about rain.", "主持人分享雨天故事。"],
  ];
  expect(queryTerms("night flight").terms).toContain("night");
  const hits = searchCues(cues, "night");
  expect(hits.length).toBeGreaterThan(0);
  expect(hits[0].start).toBeGreaterThanOrEqual(10);
  const ask = askEpisode(cues, "为什么夜航重要？");
  expect(ask.user).toContain("问题：为什么夜航重要？");
  const parts = splitCitations("Answer [0:20] more [1:05].");
  expect(parts.map((p) => p[1]).filter((x) => x !== null)).toEqual([20, 65]);
  expect(splitCitations("plain")).toEqual([["plain", null]]);
  expect(parseClock("1:05")).toBe(65);
  expect(parseClock("2:00:00")).toBe(7200);

  const eps = [
    { id: "e1", show: "节目", title: "夜航", cues },
    { id: "e2", show: "节目", title: "雨", cues: [[0, 3, "Rain and memory", "雨与记忆"]] as any },
  ];
  const lib = searchLibrary(eps, "memory", 5);
  expect(lib.length).toBeGreaterThan(0);
  const askLib = askLibrary(eps, "记忆");
  expect(askLib.hits.length).toBeGreaterThan(0);
  const sp = splitLibraryCitations("结论 [Show·夜航 0:20].");
  const cite = sp.find((p) => p[1] !== null)![1]!;
  expect(cite[0]).toContain("夜航");
  expect(cite[1]).toBe(20);
});

test("adscan: heuristics merge edits and AI span parsing", () => {
  expect(promoHit("感谢收听，欢迎关注我们")).toBe(true);
  expect(skipAllowed("ads", "ad")).toBe(true);
  expect(skipAllowed("ads", "promo")).toBe(false);
  expect(skipAllowed("off", "ad")).toBe(false);
  const ranges = analyzeAds([
    [0, 10, "Welcome to the show."],
    [10, 20, "本期节目由某某品牌独家赞助播出，使用优惠码可享受折扣。"],
    [20, 80, "Main content about systems."],
    [80, 110, "感谢收听，欢迎关注我们的公众号。下期再见。"],
  ]);
  expect(ranges.length).toBeGreaterThan(0);
  expect(ranges.every((r) => r.end > r.start)).toBe(true);
  const merged = mergeAdRanges(ranges, [{ start: 40, end: 50, tag: "ad", why: "ai", strong: false, ai: true }]);
  expect(merged.length).toBeGreaterThan(0);
  const edited = applyAdEdits(ranges, [[ranges[0].start, ranges[0].end]], []);
  expect(edited.some((r) => r.start === ranges[0].start)).toBe(false);
  const ai = parseAiAds('{"ads":[{"start":"0:10","end":"0:20","label":"赞助"}]}', 120);
  expect(ai.length).toBe(1);
  expect(ai[0].tag).toBe("ad");
  let adsErr = "";
  try { parseAiAds("not json", 120); } catch (e: any) { adsErr = e.message; }
  expect(adsErr.length).toBeGreaterThan(0);
});

test("study_ai: tolerant parsers, accumulator and chunking", () => {
  expect(splitChunks(["a", "b", "c", "d"], 2)).toEqual(["a\nb", "c\nd"]);
  const cur = parseCurrent('{"translation":"译文","vocabulary":[{"word":"flight","phonetic":"/flaɪt/","meaning":"航班","example":"Night flight","example_zh":"夜航"}]}');
  expect(cur.translation).toBe("译文");
  expect(cur.vocabulary.length).toBeGreaterThan(0);
  const ep = parseEpisode('{"topics":[{"title":"开场","start":"0:10","end":"1:00","summary":"介绍"}],"ads":[{"start":"2:00","end":"2:30","label":"广告"}],"hard":[],"phrases":[],"grammar":[]}');
  expect(ep.topics[0].start).toBe(10);
  expect(ep.ads[0].end).toBe(150);
  const ans = parseAnswer('{"answer":"因为[[3]]和[[10]]","cites":[3,10]}');
  expect(ans.cites).toEqual([3, 10]);
  const acc = new EpisodeAcc();
  acc.push(parseEpisode('{"topics":[{"title":"开场","start":"0:00","end":"0:30","summary":"s"}],"ads":[{"start":"1:00","end":"1:30","label":"赞助"}],"hard":[],"phrases":[],"grammar":[]}'));
  expect(acc.topics.length).toBe(1);
  expect(acc.ads.length).toBe(1);
  expect(acc.finish().topics[0].title).toBe("开场");
  const ch = parseChapters('{"chapters":[{"cue":1,"title":"Start","summary":"s"}]}', 0, 5, 6);
  expect(ch[0].ci).toBe(1);
  const q = parseQuotes('{"quotes":[{"cue":2,"reason":"好"}]}', 0, 5, 6);
  expect(q[0].ci).toBe(2);
  const ctx = studyAskContext([{ t: 0, text: "hello world" }, { t: 5, text: "second line" }], "world");
  expect(ctx.text).toContain("hello world");
  expect(askSuggestions("flight").length).toBeGreaterThan(0);
});

test("overview + mindmap + rules pure logic", () => {
  const sampled = sampleLines([[0, "a"], [10, "b"], [20, "c"]], 2);
  expect(sampled.length).toBe(2);
  const overview = parseOverview('{"one_line":"一句话总结","points":[{"at":"1:05","text":"重点"}],"mentions":[{"kind":"书","name":"《夜航》"}]}');
  expect(overview.one_line).toBe("一句话总结");
  expect(overview.points[0].at).toBe(65);
  expect(overview.mentions[0].name).toContain("夜航");
  expect(extractMentions("推荐《夜航》和播客「声动早咖啡」").length).toBeGreaterThan(0);

  const map = buildMindMap("夜航", [[0, "开篇"], [60, "夜航"], [120, "尾声"]], [[0, "开篇介绍"], [65, "城市声音"], [125, "总结"]].map(([t, text]) => [t as number, text as string]));
  expect(map.branches.length).toBeGreaterThan(0);
  expect(mindmapMarkdown(map)).toContain("# 夜航");
  expect(mindmapSvg(map)).toContain("<svg");
  expect(mindmapSvg(map)).toContain("</svg>");

  const rule = presetRule(1, "默认");
  expect(ruleSummary(rule).length).toBeGreaterThan(0);
  const oldDays = rule.days;
  cycleDays(rule);
  expect(rule.days).not.toBe(oldDays);
  cycleLen(rule);
  expect(rule.max_min).toBeGreaterThan(0);
  const matchRule = presetRule(2, "匹配");
  const ctx = { today: [2026, 1, 1] as [number, number, number], progress: { e1: 0.5 }, favorites: new Set<string>(), downloaded: new Set<string>(), indexed: new Set<string>(), subscribed_shows: new Set<string>() };
  const ep = { id: "e1", slug: "show", title: "夜航", desc: "城市", seconds: 1800, stamp: [2025, 12, 30] as [number, number, number], audio_url: "https://example.com/a.mp3" };
  expect(ruleMatches(matchRule, ep, ctx)).toBe(true);
  expect(applyRule(matchRule, [ep, { ...ep, id: "e2" }], ctx).length).toBe(2);
  expect(nextInSameShow([{ ...ep, id: "e1" }, { ...ep, id: "e2" }], "e1")!.id).toBe("e2");
});

test("library: corpus excludes sample, archives replaced transcripts and dedupes hits", () => {
  const sampleMeta = { title: "夜航", show: "MyTranscript Studio", date: "" };
  const demo = docFromLines([{ time: 0, speaker: "A", text: "欢迎收听夜航节目" }], 10);
  expect(isSampleEpisode(sampleMeta)).toBe(true);
  expect(libraryCorpus(sampleMeta, demo, []).length).toBe(0);

  const metaA = { title: "第一集", show: "硬地骇客", date: "2026-01-02" };
  const docA = docFromLines([{ time: 0, speaker: "A", text: "今天我们聊 Rust 和 GPUI" }, { time: 5, speaker: "B", text: "编辑器性能很重要" }], 20);
  const metaB = { title: "第二集", show: "Byte Talk", date: "2026-01-03" };
  const docB = docFromLines([{ time: 0, speaker: "A", text: "AI 产品的一年" }], 12);
  expect(libraryCorpus(metaA, docA, []).length).toBe(1);

  let archived = archiveEpisode([], metaA, docA, 1);
  expect(archived.length).toBe(1);
  expect(archiveEpisode(archived, metaA, docA, 2).length).toBe(1);
  expect(archiveEpisode(archived, sampleMeta, demo, 3).length).toBe(1);
  archived = archiveEpisode(archived, metaB, docB, 4);
  expect(archived.length).toBe(2);
  expect(parseArchivedList(JSON.parse(JSON.stringify(archived))).length).toBe(2);
  expect(parseArchivedList([{ meta: metaA, doc: { cues: [] } }]).length).toBe(0);

  const metaC = { title: "第三集", show: "半拿铁", date: "2026-01-04" };
  const docC = docFromLines([{ time: 0, speaker: "A", text: "商业史里的 Rust" }], 15);
  const corpus = libraryCorpus(metaC, docC, archived);
  expect(corpus.length).toBe(3);
  expect(corpus[0].id).toBe("半拿铁|第三集|2026-01-04");
  const libAsk = askLibrary(corpus, "Rust");
  expect(libAsk.hits.length).toBeGreaterThanOrEqual(2);
  expect(libAsk.user).toContain("硬地骇客 0:00");
  const uniq = uniqueLibraryHits([...libAsk.hits, libAsk.hits[0]]);
  expect(uniq.length).toBe(libAsk.hits.length);
  expect(hitSourceLine(libAsk.hits[0])).toContain("· 0:00");
  const cite = splitLibraryCitations("讲了 Rust [硬地骇客 0:00]");
  expect(cite[cite.length - 1][1]![0]).toBe("硬地骇客");
});

test("rules: default entries, enable/priority/edit and persistence codec", () => {
  const defs = defaultRuleEntries();
  expect(defs.length).toBe(2);
  expect(defs[0].rule.name).toBe("最近未听");
  expect(defs[0].rule.days).toBe(30);
  expect(defs[1].rule.sort).toBe("shortest");

  let list = addRuleEntry(defs);
  expect(list.length).toBe(3);
  expect(list[2].rule.id).toBe(3);
  expect(list[2].rule.name).toBe("规则 3");

  list = moveRuleAt(list, 2, -1);
  expect(list[1].rule.id).toBe(3);
  expect(moveRuleAt(list, 0, -1)).toBe(list);

  list = toggleRuleAt(list, 1);
  expect(list[1].enabled).toBe(false);
  expect(list[0].enabled).toBe(true);

  list = patchRuleAt(list, 0, (r) => { r.status = nextStatus(r.status); cycleDays(r); cycleLen(r); cycleLimit(r); });
  expect(list[0].rule.status).toBe("in_progress");
  expect(list[0].rule.days).toBe(90);
  expect(list[0].rule.max_min).toBe(20);
  expect(list[0].rule.limit).toBe(10);
  expect(ruleSummary(list[0].rule)).toContain("近 90 天");

  list = removeRuleAt(list, 1);
  expect(list.length).toBe(2);

  const raw = JSON.parse(JSON.stringify(list));
  const parsed = parseRuleEntries(raw)!;
  expect(parsed.length).toBe(2);
  expect(parsed[0].rule.status).toBe("in_progress");
  expect(parsed[0].rule.limit).toBe(10);
  expect(parsed[1].rule.name).toBe("短集优先");
  expect(parseRuleEntries("nope")).toBeNull();
  const sanitized = parseRuleEntries([{ rule: { id: -1, name: "", status: "bogus", sort: "bogus", days: 99999, shows: ["a", 3] }, enabled: false }, null, 42])!;
  expect(sanitized[0].rule.status).toBe("unplayed");
  expect(sanitized[0].rule.days).toBe(3650);
  expect(sanitized[0].rule.shows).toEqual(["a"]);
  expect(sanitized[0].enabled).toBe(false);
  expect(sanitized.length).toBe(1);
});

test("adplayer: conservative skip gate, tags, levels and settings parsing", () => {
  const def = defaultAdPlayerSettings();
  expect(def).toEqual({ autoSkip: false, level: "ads", strongOnly: true, mark: true });
  expect(parseAdPlayerSettings(null)).toEqual(def);
  expect(parseAdPlayerSettings({ autoSkip: true, level: "all", strongOnly: false, mark: false })).toEqual({ autoSkip: true, level: "all", strongOnly: false, mark: false });
  expect(parseAdPlayerSettings({ autoSkip: "yes", level: "bogus" })).toEqual(def);
  expect(nextAdLevel("ads")).toBe("ads_promo");
  expect(nextAdLevel("ads_promo")).toBe("all");
  expect(nextAdLevel("all")).toBe("off");
  expect(nextAdLevel("off")).toBe("ads");
  expect(adLevelLabel("ads")).toBe("仅广告");
  expect(adTagLabel("promo")).toBe("推广");

  const clean = adCuesFromLines([{ time: 0, text: "欢迎收听夜航" }, { time: 25, text: "感谢收听，晚安。" }], 30);
  expect(clean.length).toBe(2);
  expect(clean[1][1]).toBe(30);
  clearAdRangeCache();
  expect(adRangesForTrack({ id: "demo", transcript: [{ time: 0, text: "欢迎收听夜航" }, { time: 25, text: "感谢收听，晚安。" }], durationSec: 30 }).length).toBe(0);
  expect(adRangesForTrack(null).length).toBe(0);

  const track = {
    id: "ad-test",
    durationSec: 60,
    transcript: [
      { time: 0, text: "Welcome to the show" },
      { time: 10, text: "This episode is sponsored by Acme" },
      { time: 20, text: "Back to the topic" },
      { time: 40, text: "欢迎回来" },
    ],
  };
  const ranges = adRangesForTrack(track);
  const adRange = ranges.find((r) => r.tag === "ad")!;
  expect(adRange).toBeTruthy();
  expect(adRange.strong).toBe(true);
  expect(adRange.start).toBe(9);
  expect(adRange.end).toBe(21);
  expect(adRangeAt(ranges, 12)).not.toBeNull();
  expect(adRangeAt(ranges, 35)).toBeNull();

  // Default settings never skip.
  expect(nextAdSkipTarget(ranges, def, 8.8, 9.2, 60)).toBeNull();
  // Turned on: continuous playback crossing the start skips to the end; a seek/jump or starting inside does not.
  const on = { ...def, autoSkip: true };
  const target = nextAdSkipTarget(ranges, on, 8.8, 9.2, 60)!;
  expect(target.end).toBe(21);
  expect(nextAdSkipTarget(ranges, on, 9.5, 9.8, 60)).toBeNull();
  expect(nextAdSkipTarget(ranges, on, 2, 12, 60)).toBeNull();
  expect(nextAdSkipTarget(ranges, on, 9.2, 9.2, 60)).toBeNull();
  // Level filters and strong-only gate.
  const promo = [{ start: 5, end: 12, why: "x", strong: false, ai: false, tag: "promo" }];
  expect(nextAdSkipTarget(promo, { ...on, level: "ads_promo" }, 4.8, 5.2, 60)).toBeNull();
  expect(nextAdSkipTarget(promo, { ...on, level: "ads_promo", strongOnly: false }, 4.8, 5.2, 60)!.end).toBe(12);
  expect(nextAdSkipTarget(promo, { ...on, level: "ads", strongOnly: false }, 4.8, 5.2, 60)).toBeNull();
  expect(nextAdSkipTarget(promo, { ...on, level: "off", strongOnly: false }, 4.8, 5.2, 60)).toBeNull();
  const aiRange = [{ start: 5, end: 12, why: "ai", strong: false, ai: true, tag: "ad" }];
  expect(nextAdSkipTarget(aiRange, on, 4.8, 5.2, 60)!.end).toBe(12);
  clearAdRangeCache();
});

test("r10 ai: empty retrieval refuses the model prompt and abort cancels the HTTP request", async () => {
  const cues: Array<[number, number, string, string]> = [
    [0, 5, "Alpha first line about vision", ""],
    [10, 15, "Alpha second line about habits", ""],
  ];
  // Empty retrieval -> local notice only, no `<片段>` prompt / user message is produced.
  const empty = planEpisodeAsk(cues, "zzzz");
  expect(empty.ok).toBe(false);
  if (!empty.ok) {
    expect(empty.message).toBe(ASK_EMPTY_HITS);
    expect(empty.hits.length).toBe(0);
    expect("user" in empty).toBe(false);
  }
  expect(askHitsPreview(cues, "zzzz")).toEqual([]);
  expect(askHitsPreview(cues, "Alpha").length).toBe(2);
  const ready = planEpisodeAsk(cues, "Alpha");
  expect(ready.ok).toBe(true);
  if (!ready.ok) throw new Error("expected ready plan");
  expect(ready.user).toContain("Alpha first line about vision");
  expect(ready.user).not.toContain("（无）");

  const cfg = { provider: "openai" as const, endpoint: "http://127.0.0.1:1234/v1", key: "sk-test", model: "m" };

  // Abort reaches the transport signal and rejects the pending chat with an AbortError.
  let started = 0;
  let seen: AbortSignal | undefined;
  const hanging = fakeTransport((req) => {
    started += 1;
    seen = req.signal;
    return new Promise<{ status: number; body: string }>((_resolve, reject) => {
      req.signal?.addEventListener("abort", () => reject(abortError(req.signal)));
    });
  });
  const ctrl = new AbortController();
  const pending = createHttpChatClient(cfg, hanging).chat("sys", "q", { signal: ctrl.signal });
  expect(started).toBe(1);
  expect(seen === ctrl.signal).toBe(true);
  expect(ctrl.signal.aborted).toBe(false);
  ctrl.abort();
  expect(ctrl.signal.aborted).toBe(true);
  let abortErr: any = null;
  try {
    await pending;
  } catch (e) {
    abortErr = e;
  }
  expect(isAbortError(abortErr)).toBe(true);

  // Already aborted: the transport is never called.
  let calls = 0;
  const counting = fakeTransport(() => {
    calls += 1;
    return { status: 200, body: "{}" };
  });
  const pre = new AbortController();
  pre.abort();
  let preErr: any = null;
  try {
    await createHttpChatClient(cfg, counting).chat("s", "u", { signal: pre.signal });
  } catch (e) {
    preErr = e;
  }
  expect(isAbortError(preErr)).toBe(true);
  expect(calls).toBe(0);

  // A transport that ignores the signal still settles on abort (no leaked busy state).
  let ignoringCalls = 0;
  const ignoring = fakeTransport(() => {
    ignoringCalls += 1;
    return new Promise(() => {});
  });
  const ctrl2 = new AbortController();
  const pending2 = createHttpChatClient(cfg, ignoring).chat("s", "u", { signal: ctrl2.signal });
  ctrl2.abort();
  let err2: any = null;
  try {
    await pending2;
  } catch (e) {
    err2 = e;
  }
  expect(isAbortError(err2)).toBe(true);
  expect(ignoringCalls).toBe(1);

  // requestEpisodeAnswer (ask.ts) carries the signal to the ChatClient and honors a pre-aborted one.
  let chatCalls = 0;
  let chatSignal: AbortSignal | undefined;
  const fakeClient = {
    chat: async (_s: string, _u: string, options?: { signal?: AbortSignal }) => {
      chatCalls += 1;
      chatSignal = options?.signal;
      return "  ok  ";
    },
  };
  const ctrl3 = new AbortController();
  expect(await requestEpisodeAnswer(fakeClient, ready, ctrl3.signal)).toBe("ok");
  expect(chatSignal === ctrl3.signal).toBe(true);
  expect(chatCalls).toBe(1);
  const aborted = new AbortController();
  aborted.abort();
  let askErr: any = null;
  try {
    await requestEpisodeAnswer(fakeClient, ready, aborted.signal);
  } catch (e) {
    askErr = e;
  }
  expect(isAbortError(askErr)).toBe(true);
  expect(chatCalls).toBe(1);
});

test("r10 ai: ask debounce coalesces typing and cancel/now drop pending timers", () => {
  let nextId = 1;
  const timers = new Map<number, () => void>();
  const api = {
    setTimer: (fn: () => void, _ms: number) => {
      const id = nextId++;
      timers.set(id, fn);
      return id;
    },
    clearTimer: (id: any) => {
      timers.delete(id);
    },
  };
  const d = new AskSearchDebounce(350, api);
  const ran: string[] = [];
  const fireAll = () => {
    for (const [id, fn] of [...timers]) {
      timers.delete(id);
      fn();
    }
  };

  d.schedule("a", (q) => ran.push(q));
  expect(d.pending).toBe(true);
  d.schedule("ab", (q) => ran.push(q));
  expect(timers.size).toBe(1);
  d.schedule("abc", (q) => ran.push(q));
  expect(timers.size).toBe(1);
  fireAll();
  expect(ran).toEqual(["abc"]);
  expect(d.pending).toBe(false);

  // Blank query drops the pending timer and never runs.
  d.schedule("x", (q) => ran.push(q));
  d.schedule("   ", (q) => ran.push(q));
  expect(d.pending).toBe(false);
  expect(timers.size).toBe(0);
  fireAll();
  expect(ran).toEqual(["abc"]);

  // Episode switch / leaving cancels pending work.
  d.schedule("y", (q) => ran.push(q));
  d.cancel();
  expect(d.pending).toBe(false);
  expect(timers.size).toBe(0);
  fireAll();
  expect(ran).toEqual(["abc"]);

  // Immediate search ("检索原话") drops a pending timer and runs trimmed text at once.
  d.schedule("z", (q) => ran.push(q));
  d.now("  now  ", (q) => ran.push(q));
  expect(ran).toEqual(["abc", "now"]);
  expect(d.pending).toBe(false);
  expect(timers.size).toBe(0);
  fireAll();
  expect(ran).toEqual(["abc", "now"]);
});
