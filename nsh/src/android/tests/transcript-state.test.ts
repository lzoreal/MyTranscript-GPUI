import { expect, test } from "nsh/test";
import { transcriptDoc, transcriptMeta } from "../../ai/state";
import { playback, toast, track } from "../../store";
import type { Doc } from "../../transcript/document";
import {
  activeCueIndex,
  activeWordIndex,
  repeatLoop,
  seekToTranscriptTime,
  tickRepeatLoop,
  transcriptTrackReady,
  type RepeatState,
} from "../transcript/transcriptPlayback";
import {
  INTENSIVE_DONE_HINT,
  INTENSIVE_EMPTY_TOAST,
  INTENSIVE_HINTS,
  INTENSIVE_NAMES,
  TR_TABS,
  dictionaryUrl,
  episodeChapters,
  intensiveRevealTick,
  wordFormHint,
  addLocalNote,
  bookmarks as trBookmarks,
  bookmarksFor,
  closeTrSheet,
  defaultReaderPrefs,
  doneCount,
  fontLabel,
  intensiveHint,
  isBookmarked,
  isIntensiveBlind,
  leadLabel,
  lineSheetIndex,
  lineSheetNoteDraft,
  localNotes,
  markIntensiveStep,
  nextStep,
  normalizeReaderPrefs,
  normalizeSteps,
  notesFor,
  openLineSheet,
  openTrSheet,
  paraLabel,
  readerMetrics,
  readerPrefs,
  removeLocalNote,
  requestTranscriptJump,
  pendingTranscriptJump,
  resetIntensive,
  snapFont,
  snapLead,
  snapPara,
  stepsFor,
  intensiveProgress,
  toggleBookmark,
  trSheet,
  updateLocalNoteBody,
  updateReaderPrefs,
} from "../transcript/transcriptState";
import { applyImportedText, exportExt, exportTranscript, transcriptJsonText, transcriptPlainText } from "../transcript/transcriptTransfer";

function round2(v: number): number {
  return Math.round(v * 100) / 100;
}

test("reader preference snapping clamps values and labels stay rounded", () => {
  expect(snapFont(15)).toBe(16);
  expect(snapFont(30)).toBe(28);
  expect(snapFont(17.3)).toBe(17.5);
  expect(snapFont(Number.NaN)).toBe(17);
  expect(round2(snapLead(1.2))).toBe(1.3);
  expect(round2(snapLead(1.9))).toBe(1.65);
  expect(round2(snapLead(1.52))).toBe(1.5);
  expect(snapLead(Number.NaN)).toBe(1.5);
  expect(snapPara(5)).toBe(6);
  expect(snapPara(40)).toBe(36);
  expect(snapPara(18.4)).toBe(18);
  expect(snapPara(Number.NaN)).toBe(18);

  expect(fontLabel(17)).toBe("17 pt");
  expect(fontLabel(17.5)).toBe("17.5 pt");
  expect(fontLabel(40)).toBe("28 pt");
  expect(fontLabel(Number.NaN)).toBe("17 pt");
  expect(leadLabel(1.52)).toBe("1.50 倍");
  expect(leadLabel(9)).toBe("1.65 倍");
  expect(paraLabel(18.4)).toBe("18 dp");
});

test("normalizeReaderPrefs keeps defaults for missing or invalid fields", () => {
  expect(normalizeReaderPrefs(null)).toEqual(defaultReaderPrefs());
  expect(normalizeReaderPrefs("bad")).toEqual(defaultReaderPrefs());
  expect(normalizeReaderPrefs({})).toEqual(defaultReaderPrefs());
  const cleaned = normalizeReaderPrefs({
    fontSp: 40,
    lead: 9,
    paraDp: 1,
    bilingual: "no",
    trLang: "fr",
    wordMode: 0,
    autoScroll: false,
  });
  expect(cleaned).toEqual({
    fontSp: 28,
    lead: snapLead(9),
    paraDp: 6,
    bilingual: true,
    trLang: "en",
    wordMode: true,
    autoScroll: false,
  });
  expect(normalizeReaderPrefs({ trLang: "zh", bilingual: false }).trLang).toBe("zh");
  expect(normalizeReaderPrefs({ fontSp: Number.NaN }).fontSp).toBe(17);
});

test("updateReaderPrefs snaps and merges, readerMetrics derives from snapped values", () => {
  const original = readerPrefs();
  try {
    updateReaderPrefs(defaultReaderPrefs());
    updateReaderPrefs({ fontSp: 20.3, bilingual: false });
    expect(readerPrefs().fontSp).toBe(20.5);
    expect(readerPrefs().bilingual).toBe(false);
    expect(readerPrefs().lead).toBe(1.5);

    const base = readerMetrics(defaultReaderPrefs());
    expect(base.scale).toBe(1);
    expect(base.leadScale).toBe(1);
    expect(base.paragraphGapDp).toBe(18);
    expect(base.currentEnSp).toBe(23);
    expect(base.normalEnSp).toBe(14.5);
    expect(base.focusEnSp).toBe(28);
    expect(round2(base.currentZhSp)).toBe(16.49);
    expect(round2(base.normalZhSp)).toBe(13.01);
    expect(round2(base.currentEnLineSp)).toBe(round2(23 * 1.26));
    expect(round2(base.normalEnLineSp)).toBe(round2(14.5 * 1.38));
    expect(round2(base.focusEnLineSp)).toBe(round2(28 * 1.214));
    expect(round2(base.currentZhLineSp)).toBe(round2(16.49 * 1.34));
    expect(round2(base.normalZhLineSp)).toBe(round2(13.005 * 1.45));

    const large = readerMetrics({ fontSp: 34, lead: 2, paraDp: 40, bilingual: true, trLang: "en", wordMode: true, autoScroll: true });
    expect(round2(large.scale)).toBe(round2(28 / 17));
    expect(round2(large.leadScale)).toBe(round2(1.65 / 1.5));
    expect(large.paragraphGapDp).toBe(36);
    expect(large.normalEnSp).toBe(25.5);
    expect(large.normalZhSp).toBe(28 * 0.765);
  } finally {
    updateReaderPrefs(original);
  }
});

test("transcript tabs and sheets reset line state on open and close", () => {
  expect(TR_TABS.map((t) => t.id)).toEqual(["text", "notes", "marks", "vocab", "series"]);
  openTrSheet("export");
  expect(trSheet()).toBe("export");
  openLineSheet(3);
  expect(trSheet()).toBe("line");
  expect(lineSheetIndex()).toBe(3);
  expect(lineSheetNoteDraft()).toBe("");
  lineSheetNoteDraft.set("draft");
  openLineSheet(1);
  expect(lineSheetNoteDraft()).toBe("");
  closeTrSheet();
  expect(trSheet()).toBe("none");
  expect(lineSheetIndex()).toBe(-1);

  pendingTranscriptJump.set(null);
  requestTranscriptJump("episode-x", 12.5);
  const jump = pendingTranscriptJump();
  expect(jump?.episodeId).toBe("episode-x");
  expect(jump?.sec).toBe(12.5);
  expect(typeof jump?.at).toBe("number");
  pendingTranscriptJump.set(null);
});

test("reader bookmarks toggle by rounded start time and stay sorted", () => {
  trBookmarks.set([]);
  const input = { episodeId: "ep-1", startSec: 12, quote: "hello", zh: "你好", source: "line" };
  expect(toggleBookmark(input)).toBe(true);
  expect(isBookmarked("ep-1", 12)).toBe(true);
  expect(isBookmarked("ep-1", 12.004)).toBe(true);
  expect(isBookmarked("ep-1", 12.01)).toBe(false);
  expect(isBookmarked("ep-2", 12)).toBe(false);
  expect(trBookmarks()[0].id).toBe("ep-1|12.00");
  expect(trBookmarks()[0].createdAt > 0).toBe(true);

  expect(toggleBookmark({ ...input, startSec: 5 })).toBe(true);
  expect(bookmarksFor("ep-1").map((b) => b.startSec)).toEqual([5, 12]);
  expect(bookmarksFor("ep-2")).toEqual([]);
  expect(toggleBookmark(input)).toBe(false);
  expect(isBookmarked("ep-1", 12)).toBe(false);
  expect(trBookmarks().length).toBe(1);
  trBookmarks.set([]);
});

test("local notes add, sort newest first, update and remove", () => {
  localNotes.set([]);
  const note = addLocalNote({
    episodeId: "ep-1",
    episodeTitle: "One",
    show: "Show",
    kind: "line",
    title: "句子笔记",
    body: "body",
    quote: "quote",
    source: "line",
    startSec: 3,
  });
  expect(note.id.startsWith("note-")).toBe(true);
  expect(note.at > 0).toBe(true);
  expect(notesFor("ep-1").length).toBe(1);
  expect(notesFor("ep-2")).toEqual([]);

  localNotes.set([
    { ...note, id: "n-old", at: 100 },
    { ...note, id: "n-new", at: 200 },
    { ...note, id: "n-other", episodeId: "ep-2", at: 300 },
  ]);
  expect(notesFor("ep-1").map((n) => n.id)).toEqual(["n-new", "n-old"]);
  updateLocalNoteBody("n-old", "changed");
  expect(localNotes().find((n) => n.id === "n-old")?.body).toBe("changed");
  removeLocalNote("n-new");
  expect(notesFor("ep-1").map((n) => n.id)).toEqual(["n-old"]);
  localNotes.set([]);
});

test("intensive four-step progress normalises input and walks the hint sequence", () => {
  expect(INTENSIVE_NAMES).toEqual(["盲听", "看稿", "跟读", "复述"]);
  expect(INTENSIVE_HINTS.length).toBe(4);
  expect(INTENSIVE_EMPTY_TOAST).toContain("文字稿");
  expect(normalizeSteps(null)).toEqual([false, false, false, false]);
  expect(normalizeSteps("x")).toEqual([false, false, false, false]);
  expect(normalizeSteps([true, "yes", 1, true, true])).toEqual([true, false, false, true]);
  expect(doneCount([true, false, true, false])).toBe(2);
  expect(nextStep([true, false, true, false])).toBe(1);
  expect(nextStep([true, true, true, true])).toBeNull();
  expect(intensiveHint([true, false, false, false])).toBe(INTENSIVE_HINTS[1]);
  expect(intensiveHint([true, true, true, true])).toBe(INTENSIVE_DONE_HINT);
  expect(isIntensiveBlind([true, false, false, false])).toBe(true);
  expect(isIntensiveBlind([true, false, true, false])).toBe(true);
  expect(isIntensiveBlind([true, false, false, true])).toBe(false);
  expect(isIntensiveBlind([true, true, false, false])).toBe(false);
  expect(isIntensiveBlind([false, false, false, false])).toBe(false);

  intensiveProgress.set({});
  expect(stepsFor("ep")).toEqual([false, false, false, false]);
  markIntensiveStep("ep", 9);
  expect(intensiveProgress()).toEqual({});
  markIntensiveStep("ep", 0);
  expect(stepsFor("ep")).toEqual([true, false, false, false]);
  expect(isIntensiveBlind(stepsFor("ep"))).toBe(true);
  markIntensiveStep("ep", 1);
  expect(doneCount(stepsFor("ep"))).toBe(2);
  expect(nextStep(stepsFor("ep"))).toBe(2);
  markIntensiveStep("ep", 2);
  markIntensiveStep("ep", 3);
  expect(intensiveHint(stepsFor("ep"))).toBe(INTENSIVE_DONE_HINT);
  resetIntensive("ep");
  expect(stepsFor("ep")).toEqual([false, false, false, false]);
  expect(intensiveProgress()).toEqual({});
});

test("active cue and word lookup tolerate offsets and empty documents", () => {
  const doc = {
    cues: [
      { t: 1, end: 2, en: "a", words: [] },
      { t: 3, end: 4, en: "b", words: [] },
      { t: 5, end: 6, en: "c", words: [] },
    ],
  } as unknown as Doc;
  const empty = { cues: [] } as unknown as Doc;
  expect(activeCueIndex(empty, 1)).toBe(-1);
  expect(activeCueIndex(doc, 0.9)).toBe(-1);
  expect(activeCueIndex(doc, 0.96)).toBe(0);
  expect(activeCueIndex(doc, 1)).toBe(0);
  expect(activeCueIndex(doc, 2.9)).toBe(0);
  expect(activeCueIndex(doc, 3)).toBe(1);
  expect(activeCueIndex(doc, 4.9)).toBe(1);
  expect(activeCueIndex(doc, 5)).toBe(2);
  expect(activeCueIndex(doc, 99)).toBe(2);

  expect(activeWordIndex({ words: [] }, 1)).toBe(-1);
  expect(activeWordIndex({} as any, 1)).toBe(-1);
  const cue = { words: [{ s: 0, e: 0.3 }, { s: 0.5, e: 0.8 }, { s: 1, e: 1.2 }] };
  expect(activeWordIndex(cue, -0.05)).toBe(-1);
  expect(activeWordIndex(cue, 0)).toBe(0);
  expect(activeWordIndex(cue, 0.45)).toBe(0);
  expect(activeWordIndex(cue, 0.46)).toBe(1);
  expect(activeWordIndex(cue, 0.9)).toBe(1);
  expect(activeWordIndex(cue, 0.96)).toBe(2);
  expect(activeWordIndex(cue, 5)).toBe(2);
});

test("repeat loop only advances while playing and is throttled between loops", async () => {
  const originalPlayback = playback();
  const originalTrack = track();
  expect(transcriptTrackReady()).toBe(Boolean(originalTrack && !originalTrack.isLive));
  repeatLoop.set(null);
  try {
    playback.set({ ...originalPlayback, status: "paused" });
    repeatLoop.set({ startSec: 5, endSec: 10, left: 2 });
    tickRepeatLoop(20);
    expect(repeatLoop()?.left).toBe(2);

    playback.set({ ...originalPlayback, status: "playing" });
    tickRepeatLoop(9);
    expect(repeatLoop()?.left).toBe(2);
    tickRepeatLoop(10);
    const afterFirst = repeatLoop() as RepeatState | null;
    expect(afterFirst?.left).toBe(1);
    // A second loop arriving within 300ms is ignored.
    tickRepeatLoop(20);
    expect(repeatLoop()?.left).toBe(1);
    await new Promise((resolve) => setTimeout(resolve, 320));
    tickRepeatLoop(20);
    expect(repeatLoop() === null).toBe(true);
  } finally {
    repeatLoop.set(null);
    playback.set(originalPlayback);
  }
});

test("plain text and JSON exports follow the bilingual toggle", () => {
  const previousDoc = transcriptDoc();
  const previousPrefs = readerPrefs();
  try {
    const doc: Doc = {
      audio_secs: 9,
      speakers: [],
      speaker_inferred: false,
      cues: [
        { t: 0, end: 2, en: "Hello", zh: "你好", words: [] },
        { t: 2, end: 4, en: "Only en", zh: "", words: [] },
        { t: 4, end: 6, en: "", zh: "只有中文", words: [] },
        { t: 6, end: 8, en: "Same", zh: "Same", words: [] },
        { t: 8, end: 9, en: "   ", zh: "  ", words: [] },
      ],
    };
    transcriptDoc.set(doc);
    readerPrefs.set({ ...defaultReaderPrefs(), bilingual: true });
    expect(transcriptPlainText()).toBe("Hello\n你好\n\nOnly en\n\n只有中文\n\nSame");
    const bilingual = JSON.parse(transcriptJsonText());
    expect(bilingual.version).toBe(1);
    expect(bilingual.bilingual).toBe(true);
    expect(bilingual.lines.length).toBe(5);
    expect(bilingual.lines[0]).toEqual({ index: 0, start: 0, end: 2, text: "Hello", translation: "你好" });
    expect(bilingual.lines[1].translation === undefined).toBe(true);
    expect(bilingual.lines[2].translation).toBe("只有中文");
    expect(bilingual.lines[4]).toEqual({ index: 4, start: 8, end: 9, text: "   " });

    readerPrefs.set({ ...defaultReaderPrefs(), bilingual: false });
    expect(transcriptPlainText()).toBe("Hello\n\nOnly en\n\n只有中文\n\nSame");
    const mono = JSON.parse(transcriptJsonText());
    expect(mono.bilingual).toBe(false);
    expect(mono.lines[0].translation === undefined).toBe(true);
    expect(mono.lines[2].translation === undefined).toBe(true);
  } finally {
    transcriptDoc.set(previousDoc);
    readerPrefs.set(previousPrefs);
  }
});

test("import applies SRT and VTT, rejects empty SRT, and maps export extensions", () => {
  const previousDoc = transcriptDoc();
  const previousMeta = transcriptMeta();
  try {
    expect(exportExt("srt")).toBe(".srt");
    expect(exportExt("vtt")).toBe(".vtt");
    expect(exportExt("txt")).toBe(".txt");
    expect(exportExt("json")).toBe(".json");
    expect(exportExt("md")).toBe(".md");
    expect(exportExt("docx")).toBe(".docx");

    const srtText = "1\n00:00:01,000 --> 00:00:03,000\nHello\n你好\n\n2\n00:00:04,000 --> 00:00:06,000\nWorld\n";
    applyImportedText(srtText, "我的节目.srt");
    expect(transcriptDoc().cues.length).toBe(2);
    expect(transcriptDoc().cues[0].en).toBe("Hello");
    expect(transcriptDoc().cues[0].zh).toBe("你好");
    expect(transcriptDoc().cues[1].t).toBe(4);
    expect(transcriptMeta().title).toBe("我的节目");
    expect(transcriptMeta().show).toBe(previousMeta.show);

    let error = "";
    try {
      applyImportedText("1\n00:00:01,000 --> 00:00:03,000\n", "empty.srt");
    } catch (e) {
      error = e instanceof Error ? e.message : String(e);
    }
    expect(error).toBe("SRT 没有可用字幕");

    const vttText = "WEBVTT\n\n00:00:01.000 --> 00:00:02.500\nVtt line\n";
    applyImportedText(vttText, "clip.vtt");
    expect(transcriptDoc().cues.length).toBe(1);
    expect(transcriptDoc().cues[0].en).toBe("Vtt line");
    expect(transcriptMeta().title).toBe("clip");
  } finally {
    transcriptDoc.set(previousDoc);
    transcriptMeta.set(previousMeta);
  }
});

test("exporting an empty transcript reports the state instead of sharing", async () => {
  const previousDoc = transcriptDoc();
  try {
    transcriptDoc.set({ audio_secs: 0, speakers: [], speaker_inferred: false, cues: [] });
    toast.set(null);
    await exportTranscript("txt");
    expect(toast()).toBe("当前没有可导出的文字稿");
  } finally {
    transcriptDoc.set(previousDoc);
  }
});

test("episode chapters come from the current podcast episode RSS chapters only", () => {
  expect(episodeChapters(null, [])).toEqual([]);
  expect(episodeChapters({ podcastId: "", episodeGuid: "g" }, [])).toEqual([]);
  const subs = [
    {
      id: "sub-1",
      items: [
        { guid: "g-0", chapters: [] },
        {
          guid: "g-1",
          chapters: [
            { startSec: 42, title: " 第二部分 " },
            { startSec: -1, title: "坏数据" },
            { startSec: Number.NaN, title: "坏数据" },
            { startSec: 0, title: "" },
          ],
        },
      ],
    },
  ];
  expect(episodeChapters({ podcastId: "sub-1", episodeGuid: "g-0" }, subs)).toEqual([]);
  expect(episodeChapters({ podcastId: "sub-2", episodeGuid: "g-1" }, subs)).toEqual([]);
  expect(episodeChapters({ podcastId: "sub-1", episodeGuid: "g-1" }, subs)).toEqual([
    { startSec: 0, title: "第 1 章" },
    { startSec: 42, title: "第二部分" },
  ]);
});

test("word form hints and dictionary URL mirror the legacy fallback", () => {
  expect(wordFormHint("")).toBe("");
  expect(wordFormHint("running")).toContain("-ing");
  expect(wordFormHint("walked")).toContain("-ed");
  expect(wordFormHint("books")).toContain("复数");
  expect(wordFormHint("class")).toBe("");
  expect(wordFormHint("quickly")).toContain("-ly");
  expect(wordFormHint("book")).toBe("");
  expect(dictionaryUrl("  take off ")).toBe("https://cn.bing.com/dict/search?q=take%20off");
  const prev = intensiveRevealTick();
  intensiveRevealTick.set(prev + 1);
  expect(intensiveRevealTick()).toBe(prev + 1);
  intensiveRevealTick.set(prev);
});

test("seeking from a transcript keeps an existing non-demo track instead of replacing it with demo", () => {
  const originalTrack = track();
  const originalPlayback = playback();
  const real = { id: "real-ep-1", title: "真实单集", kind: "podcast", duration: 120, isLive: false } as any;
  try {
    track.set(real);
    playback.set({ ...originalPlayback, status: "playing" });
    expect(seekToTranscriptTime(7)).toBe(true);
    expect(track()?.id).toBe("real-ep-1");
  } finally {
    track.set(originalTrack);
    playback.set(originalPlayback);
  }
});
