// Round 9 workflow 2 (notes-store): unified notes/bookmarks model, legacy migration, delete sync and backup roundtrip.
import { expect, open, test } from "nsh/test";
import {
  addEpisodeNote,
  bookmarks as libBookmarks,
  episodeNotes,
  isBookmarked as isLibraryBookmarked,
  notesForEpisode,
  removeBookmark,
  removeEpisodeNote,
  toggleBookmark as toggleLibraryBookmark,
  updateEpisodeNote,
  type BookmarkRecord,
} from "../library/state";
import {
  addLocalNote,
  allBookmarks,
  allNotes,
  bookmarks as trBookmarks,
  bookmarksFor,
  isBookmarked,
  localNotes,
  notesFor,
  removeLocalNote,
  removeTranscriptBookmark,
  toggleBookmark,
  updateLocalNoteBody,
  type LocalBookmark,
} from "../transcript/transcriptState";
import {
  createSnapshot,
  emptyBackupData,
  normalizeBackupData,
  parseSnapshot,
  restoreReportFor,
  restoreSummary,
  serializeSnapshot,
} from "../settings/backup";

const APP = "../../../App.tsx";
const FIXED = Date.UTC(2027, 0, 1, 1, 5, 0);

function minimalState() {
  return JSON.stringify({
    schemaVersion: 2,
    appearance: "light",
    followed: [],
    favorites: [],
    history: [],
    plugins: [],
    podcastSubscriptions: [],
  });
}

function clearStores(): void {
  libBookmarks.set([]);
  episodeNotes.set([]);
  trBookmarks.set([]);
  localNotes.set([]);
}

test("unified notes/bookmarks single source syncs episode, transcript, edit and delete without double count", () => {
  clearStores();

  const epNote = addEpisodeNote({
    episodeId: "ep-1",
    subId: "sub-1",
    guid: "ep-1",
    episodeTitle: "第一集",
    show: "节目一",
    body: "  单集笔记  ",
  });
  expect(epNote).not.toBeNull();
  expect(allNotes().length).toBe(1);
  expect(allNotes()[0].origin).toBe("library");
  expect(allNotes()[0].body).toBe("单集笔记");
  // Episode notes are readable from the transcript side through the unified model.
  expect(notesFor("ep-1").length).toBe(1);
  expect(notesFor("ep-1")[0].body).toBe("单集笔记");

  const lineNote = addLocalNote({
    episodeId: "ep-1",
    episodeTitle: "第一集",
    show: "节目一",
    kind: "line",
    title: "句子笔记",
    body: "句子笔记内容",
    quote: "hello",
    source: "节目一 · 0:03",
    startSec: 3,
  });
  expect(allNotes().length).toBe(2);
  // Compatibility views stay partitioned: 1 episode-origin + 1 transcript-origin, no overlap.
  expect(episodeNotes().length).toBe(1);
  expect(localNotes().length).toBe(1);
  expect(notesForEpisode("ep-1").length).toBe(2);
  expect(notesForEpisode("ep-1").map((n) => n.id).sort()).toEqual([epNote!.id, lineNote.id].sort());

  // Editing a transcript note through the episode/notes-center path updates the canonical record.
  updateEpisodeNote(lineNote.id, "改自笔记中心");
  expect(allNotes().find((n) => n.id === lineNote.id)?.body).toBe("改自笔记中心");
  expect(localNotes().find((n) => n.id === lineNote.id)?.body).toBe("改自笔记中心");
  updateLocalNoteBody(epNote!.id, "改自转写");
  expect(allNotes().find((n) => n.id === epNote!.id)?.body).toBe("改自转写");
  expect(episodeNotes().find((n) => n.id === epNote!.id)?.body).toBe("改自转写");

  // Deleting through either source removes the record everywhere; partitions never count it twice.
  removeLocalNote(lineNote.id);
  removeEpisodeNote(epNote!.id);
  expect(allNotes()).toEqual([]);
  expect(episodeNotes()).toEqual([]);
  expect(localNotes()).toEqual([]);
  expect(notesForEpisode("ep-1")).toEqual([]);

  // Bookmarks: legacy library and transcript APIs share one canonical collection with natural-key dedupe.
  const bmInput: Omit<LocalBookmark, "id" | "createdAt"> = {
    episodeId: "ep-2",
    startSec: 12,
    quote: "same sentence",
    zh: "同一句",
    source: "节目一",
  };
  expect(toggleBookmark(bmInput)).toBe(true);
  expect(allBookmarks().length).toBe(1);
  expect(allBookmarks()[0].origin).toBe("transcript");
  expect(isBookmarked("ep-2", 12)).toBe(true);
  expect(bookmarksFor("ep-2").length).toBe(1);
  // Library-side toggle with the same episode/time/text finds the canonical bookmark and removes it (no duplicate).
  const libInput: Omit<BookmarkRecord, "id" | "createdAt"> = {
    episodeId: "ep-2",
    episodeTitle: "第二集",
    show: "节目一",
    subId: "sub-1",
    guid: "ep-2",
    startSec: 12.01,
    endSec: 14,
    text: "same sentence",
    zh: "",
  };
  expect(toggleLibraryBookmark(libInput)).toBe(false);
  expect(allBookmarks()).toEqual([]);
  expect(trBookmarks()).toEqual([]);
  expect(libBookmarks()).toEqual([]);

  // Adding from the library side is visible to the transcript API and removable from the unified record.
  expect(toggleLibraryBookmark(libInput)).toBe(true);
  expect(allBookmarks().length).toBe(1);
  expect(allBookmarks()[0].origin).toBe("library");
  expect(isBookmarked("ep-2", 12.01)).toBe(true);
  expect(isLibraryBookmarked("ep-2", 12, "same sentence")).toBe(true);
  const libId = allBookmarks()[0].id;
  removeTranscriptBookmark(libId);
  expect(allBookmarks()).toEqual([]);
  expect(toggleBookmark(bmInput)).toBe(true);
  const trId = allBookmarks()[0].id;
  removeBookmark(trId);
  expect(allBookmarks()).toEqual([]);
  expect(trBookmarks()).toEqual([]);

  clearStores();
});

test("backup snapshot includes canonical notes, round-trips, and reads old snapshots without double counting", () => {
  const data = emptyBackupData();
  data.library.bookmarks = [
    {
      id: "bm-1",
      episodeId: "ep-1",
      episodeTitle: "第一集",
      show: "节目一",
      subId: "sub-1",
      guid: "ep-1",
      startSec: 1,
      endSec: 2,
      text: "hello",
      zh: "你好",
      createdAt: 1000,
    },
  ];
  data.library.notes = [
    {
      id: "note-1",
      episodeId: "ep-1",
      subId: "sub-1",
      guid: "ep-1",
      episodeTitle: "第一集",
      show: "节目一",
      body: "一条笔记",
      createdAt: 1000,
    },
  ];
  data.reading.bookmarks = [
    { id: "rb-1", episodeId: "ep-2", startSec: 3, quote: "quote", zh: "", source: "line", createdAt: 1000 },
  ];
  data.reading.notes = [
    {
      id: "rn-1",
      episodeId: "ep-2",
      episodeTitle: "第二集",
      show: "节目一",
      kind: "line",
      title: "句子笔记",
      body: "转写笔记",
      quote: "quote",
      source: "节目一 · 0:03",
      startSec: 3,
      at: 1000,
    },
  ];

  const snapshot = createSnapshot(data, FIXED);
  expect(snapshot.data.notes?.bookmarks.length).toBe(2);
  expect(snapshot.data.notes?.notes.length).toBe(2);
  expect(snapshot.data.notes?.bookmarks.map((b) => b.origin).sort()).toEqual(["library", "transcript"]);
  expect(snapshot.data.notes?.notes.map((n) => n.origin).sort()).toEqual(["library", "transcript"]);
  // Legacy sections remain populated for old restores / old app versions.
  expect(snapshot.data.library.bookmarks.map((b) => b.id)).toEqual(["bm-1"]);
  expect(snapshot.data.library.notes.map((n) => n.id)).toEqual(["note-1"]);
  expect(snapshot.data.reading.bookmarks.map((b) => b.id)).toEqual(["rb-1"]);
  expect(snapshot.data.reading.notes.map((n) => n.id)).toEqual(["rn-1"]);

  const text = serializeSnapshot(snapshot);
  const parsed = parseSnapshot(text);
  expect(parsed.ok).toBe(true);
  if (!parsed.ok) return;
  expect(parsed.snapshot).toEqual(snapshot);
  expect(serializeSnapshot(parsed.snapshot)).toBe(text);
  const report = restoreReportFor(parsed.snapshot.data);
  expect(report.bookmarks).toBe(2);
  expect(report.notes).toBe(2);
  expect(report.total).toBe(4);
  const summary = restoreSummary(report);
  expect(summary).toContain("书签 2");
  expect(summary).toContain("笔记 2");

  // Old snapshot (no canonical `notes` section): both legacy sections still normalize into the unified model.
  const root = JSON.parse(text);
  delete root.data.notes;
  const oldParsed = parseSnapshot(JSON.stringify(root));
  expect(oldParsed.ok).toBe(true);
  if (!oldParsed.ok) return;
  expect(oldParsed.snapshot.data.notes?.bookmarks.length).toBe(2);
  expect(oldParsed.snapshot.data.notes?.notes.length).toBe(2);
  expect(oldParsed.snapshot.data.library.bookmarks.map((b) => b.id)).toEqual(["bm-1"]);
  expect(oldParsed.snapshot.data.reading.notes.map((n) => n.id)).toEqual(["rn-1"]);
  const oldReport = restoreReportFor(oldParsed.snapshot.data);
  expect(oldReport.bookmarks).toBe(2);
  expect(oldReport.notes).toBe(2);
  expect(oldReport.total).toBe(4);

  // Normalization is idempotent: re-normalizing an already normalized snapshot changes nothing.
  const once = normalizeBackupData(data);
  const twice = normalizeBackupData(once);
  expect(twice).toEqual(once);
  expect(twice.notes?.bookmarks.length).toBe(2);
  expect(twice.notes?.notes.length).toBe(2);
});

test("backup normalization dedupes duplicate legacy ids and cross-section copies without losing fields", () => {
  const data = emptyBackupData();
  data.library.bookmarks = [
    {
      id: "bm-same",
      episodeId: "ep-9",
      episodeTitle: "第九集",
      show: "节目九",
      subId: "sub-9",
      guid: "ep-9",
      startSec: 5,
      endSec: 0,
      text: "同一句",
      zh: "",
      createdAt: 2000,
    },
  ];
  data.reading.bookmarks = [
    { id: "rb-same", episodeId: "ep-9", startSec: 5, quote: "同一句", zh: "翻译", source: "line", createdAt: 1000 },
    { id: "rb-dup", episodeId: "ep-9", startSec: 8, quote: "重复条目", zh: "", source: "line", createdAt: 1000 },
    { id: "rb-dup", episodeId: "ep-9", startSec: 8, quote: "重复条目", zh: "", source: "line", createdAt: 1000 },
  ];
  data.library.notes = [
    {
      id: "note-same",
      episodeId: "ep-9",
      subId: "sub-9",
      guid: "ep-9",
      episodeTitle: "第九集",
      show: "节目九",
      body: "同一段笔记",
      createdAt: 1000,
    },
  ];
  data.reading.notes = [
    {
      id: "note-same",
      episodeId: "ep-9",
      episodeTitle: "第九集",
      show: "节目九",
      kind: "line",
      title: "句子笔记",
      body: "同一段笔记",
      quote: "",
      source: "节目九",
      startSec: 0,
      at: 1000,
    },
    {
      id: "rn-dup",
      episodeId: "ep-9",
      episodeTitle: "第九集",
      show: "节目九",
      kind: "line",
      title: "句子笔记",
      body: "重复笔记",
      quote: "",
      source: "节目九",
      startSec: 0,
      at: 500,
    },
    {
      id: "rn-dup",
      episodeId: "ep-9",
      episodeTitle: "第九集",
      show: "节目九",
      kind: "line",
      title: "句子笔记",
      body: "重复笔记",
      quote: "",
      source: "节目九",
      startSec: 0,
      at: 500,
    },
  ];
  const normalized = normalizeBackupData(data);
  expect(normalized.notes?.bookmarks.length).toBe(2);
  expect(normalized.notes?.notes.length).toBe(2);
  // Cross-section duplicate merges into one canonical bookmark, keeping secondary non-empty fields.
  const same = normalized.notes!.bookmarks.find((b) => b.episodeId === "ep-9" && b.startSec === 5)!;
  expect(same.quote).toBe("同一句");
  expect(same.zh).toBe("翻译");
  expect(same.origin).toBe("library");
  // Same id across library + transcript notes keeps a single canonical copy.
  expect(normalized.notes!.notes.filter((n) => n.id === "note-same").length).toBe(1);
  expect(normalized.notes!.notes.filter((n) => n.id === "rn-dup").length).toBe(1);
  const report = restoreReportFor(data);
  expect(report.bookmarks).toBe(2);
  expect(report.notes).toBe(2);
  expect(report.total).toBe(4);
});

test("round9 legacy notes migration dedupes, edits/deletes persist to unified key and does not resurrect on reopen", async () => {
  const legacyLibrary = {
    bookmarks: [
      {
        id: "bm-1",
        episodeId: "ep-1",
        episodeTitle: "第一集",
        show: "节目一",
        subId: "sub-1",
        guid: "ep-1",
        startSec: 12,
        endSec: 18,
        text: "旧书签句子",
        zh: "",
        createdAt: 2000,
      },
    ],
    notes: [
      {
        id: "en-1",
        episodeId: "ep-1",
        subId: "sub-1",
        guid: "ep-1",
        episodeTitle: "第一集",
        show: "节目一",
        body: "旧单集笔记",
        createdAt: 2000,
      },
    ],
  };
  const legacyTrBookmarks = [
    // Same episode/time/quote as the legacy library bookmark: migration must merge them into one, not double count.
    { id: "ep-1|12.00", episodeId: "ep-1", startSec: 12, quote: "旧书签句子", zh: "翻译", source: "转写", createdAt: 1000 },
    { id: "ep-2|3.00", episodeId: "ep-2", startSec: 3, quote: "另一句", zh: "", source: "转写", createdAt: 1500 },
  ];
  const legacyTrNotes = [
    {
      id: "trn-1",
      episodeId: "ep-1",
      episodeTitle: "第一集",
      show: "节目一",
      kind: "line",
      title: "句子笔记",
      body: "旧转写笔记",
      quote: "旧句子",
      source: "节目一 · 0:12",
      startSec: 12,
      at: 1500,
    },
  ];
  const seed: Record<string, string> = {
    "myt.nsh.state.v2": minimalState(),
    "mt.nsh.android.library.v1": JSON.stringify(legacyLibrary),
    "mt.android.transcript.bookmarks": JSON.stringify(legacyTrBookmarks),
    "mt.android.transcript.notes": JSON.stringify(legacyTrNotes),
  };
  const app = await open(APP, {
    platform: "android",
    urlScheme: "myt://library",
    storage: seed,
  });
  await app.waitFor("id:android-library-page");
  await app.waitFor("id:lib-shortcut-notes");
  // 3 unique records: 2 bookmarks (merged duplicate) + 2 notes? library shortcut sums bookmarks+notes = 2 + 2 = 4.
  await app.waitUntil(() => app.texts("id:lib-shortcut-notes").join(" ").includes("4"));

  await app.press("id:lib-shortcut-notes");
  await app.waitFor("id:android-notes-page");
  expect(app.texts("id:notes-tab-bookmarks").join(" ")).toContain("书签 2");
  await app.waitFor("id:note-bookmark-bm-1");
  await app.waitFor("id:note-transcript-bookmark-ep-2%7C3.00");
  expect(app.viewStyle("id:note-transcript-bookmark-ep-1%7C12.00")).toBeNull();

  // The merged bookmark kept the secondary translation/source from the transcript copy.
  await app.waitUntil(() => {
    const raw = app.storage()["mt.android.notes.v2"];
    if (!raw) return false;
    const vault = JSON.parse(raw);
    const merged = vault.bookmarks?.find((b: any) => b.id === "bm-1");
    return Boolean(merged && merged.zh === "翻译" && merged.source === "转写");
  });
  const beforeDelete = JSON.parse(app.storage()["mt.android.notes.v2"]);
  expect(beforeDelete.bookmarks.length).toBe(2);
  expect(beforeDelete.notes.length).toBe(2);
  const mergedBookmark = beforeDelete.bookmarks.find((b: any) => b.id === "bm-1");
  expect(mergedBookmark.quote).toBe("旧书签句子");
  expect(mergedBookmark.zh).toBe("翻译");
  expect(mergedBookmark.source).toBe("转写");
  await app.press("id:notes-tab-notes");
  await app.waitFor("id:note-episode-en-1");
  await app.waitFor("id:note-local-trn-1");
  expect(app.texts("id:notes-tab-notes").join(" ")).toContain("笔记 2");
  expect(app.value("id:note-episode-input-en-1")).toBe("旧单集笔记");
  expect(app.value("id:note-local-input-trn-1")).toBe("旧转写笔记");

  // Delete the legacy library note and one bookmark through the notes hub.
  await app.press("id:note-episode-remove-en-1");
  await app.waitUntil(() => app.viewStyle("id:note-episode-en-1") === null);
  expect(app.texts("id:notes-tab-notes").join(" ")).toContain("笔记 1");
  await app.press("id:notes-tab-bookmarks");
  await app.waitFor("id:note-bookmark-remove-bm-1");
  await app.press("id:note-bookmark-remove-bm-1");
  await app.waitUntil(() => app.viewStyle("id:note-bookmark-bm-1") === null);
  expect(app.texts("id:notes-tab-bookmarks").join(" ")).toContain("书签 1");

  // Canonical store persisted and legacy keys were mirrored; migration marker set.
  await app.waitUntil(() => {
    const raw = app.storage()["mt.android.notes.v2"];
    if (!raw) return false;
    const vault = JSON.parse(raw);
    return vault.legacyImported === true && vault.bookmarks.length === 1 && vault.notes.length === 1;
  });
  const vault = JSON.parse(app.storage()["mt.android.notes.v2"]);
  expect(vault.version).toBe(2);
  expect(vault.bookmarks.map((b: any) => b.id)).toEqual(["ep-2|3.00"]);
  expect(vault.notes.map((n: any) => n.id)).toEqual(["trn-1"]);
  expect(vault.bookmarks[0].source).toBe("转写");
  // Legacy mirrors no longer contain deleted records (so a downgrade/sync would not bring them back).
  await app.waitUntil(() => {
    const raw = app.storage()["mt.nsh.android.library.v1"];
    if (!raw) return false;
    const lib = JSON.parse(raw);
    return Array.isArray(lib.bookmarks) && lib.bookmarks.length === 0 && Array.isArray(lib.notes) && lib.notes.length === 0;
  });
  const trNotesMirror = JSON.parse(app.storage()["mt.android.transcript.notes"] || "[]");
  expect(trNotesMirror.map((n: any) => n.id)).toEqual(["trn-1"]);
  const trBookmarksMirror = JSON.parse(app.storage()["mt.android.transcript.bookmarks"] || "[]");
  expect(trBookmarksMirror.map((b: any) => b.id)).toEqual(["ep-2|3.00"]);

  // Reopen with the exact stored snapshot (including untouched legacy keys): deleted records must not resurrect
  // and surviving counts stay identical (idempotent migration marker).
  const carried = app.storage();
  const app2 = await open(APP, {
    platform: "android",
    urlScheme: "myt://library",
    storage: carried,
  });
  await app2.waitFor("id:android-library-page");
  await app2.waitFor("id:lib-shortcut-notes");
  await app2.waitUntil(() => app2.texts("id:lib-shortcut-notes").join(" ").includes("2"));
  await app2.press("id:lib-shortcut-notes");
  await app2.waitFor("id:android-notes-page");
  expect(app2.texts("id:notes-tab-bookmarks").join(" ")).toContain("书签 1");
  await app2.press("id:notes-tab-notes");
  await app2.waitFor("id:note-local-trn-1");
  expect(app2.texts("id:notes-tab-notes").join(" ")).toContain("笔记 1");
  expect(app2.viewStyle("id:note-episode-en-1")).toBeNull();
});
