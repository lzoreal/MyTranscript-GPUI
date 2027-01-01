import { expect, test } from "nsh/test";
import type { PodcastSubscription, RssItem } from "../../content/podcast";
import { navigateTab, podcastSubscriptions, screen, toast } from "../../store";
import { emptyLog } from "../../study/listening";
import { listeningLog } from "../../study/listening_store";
import {
  addEpisodeNote,
  allEpisodeRefs,
  bookmarks,
  clearDownloads,
  deleteDownload,
  dismissedHistory,
  downloadFor,
  downloadPrefs,
  downloads,
  episodeFavorites,
  episodeKey,
  episodeNotes,
  findEpisodeByKey,
  findEpisodeRef,
  formatBytes,
  formatDate,
  formatDateTime,
  formatDuration,
  historyTimeline,
  importLocalFromLink,
  inboxItems,
  inboxState,
  localKind,
  markEpisodeStarted,
  markInboxMany,
  markInboxRead,
  notesForEpisode,
  parseEpisodeKey,
  pauseDownload,
  plainDescription,
  playEpisodeRef,
  playLocalFile,
  progressFor,
  removeBookmark,
  removeEpisodeFavorite,
  removeEpisodeNote,
  removeHistoryEntry,
  removeInboxItem,
  restoreInboxRemoved,
  retryDownload,
  setInboxAuto,
  showTone,
  startDownload,
  toggleBookmark,
  toggleEpisodeFavorite,
  updateDownloadPrefs,
  updateEpisodeNote,
  type DownloadRecord,
  type EpisodeRef as LibraryEpisodeRef,
  type LocalFileRecord,
} from "../library/state";
import { openTranscriptExcerpt } from "../library/state";

function item(overrides: Partial<RssItem> & { guid: string; title: string }): RssItem {
  return {
    pubDateMillis: null,
    durationSec: 0,
    audioUrl: "https://cdn.example.com/a.mp3",
    videoUrl: null,
    videoMime: null,
    description: "",
    link: "",
    transcriptUrl: null,
    chapters: [],
    chaptersUrl: null,
    imageUrl: "",
    persons: [],
    alternates: [],
    ...overrides,
  };
}

function sub(id: string, title: string, items: RssItem[]): PodcastSubscription {
  return {
    id,
    title,
    feedUrl: `https://example.com/${id}.xml`,
    htmlUrl: "",
    imageUrl: "",
    description: "",
    link: "",
    lastFetchedAt: 0,
    items,
  };
}

function refOf(s: PodcastSubscription, it: RssItem): LibraryEpisodeRef {
  return { key: episodeKey(s.id, it.guid), sub: s, item: it };
}

function downloadRecord(overrides: Partial<DownloadRecord> & { key: string }): DownloadRecord {
  return {
    subId: "sub",
    guid: "g",
    title: "Episode",
    show: "Show",
    artwork: "",
    audioUrl: "https://cdn.example.com/a.mp3",
    durationSec: 60,
    status: "done",
    received: 100,
    total: 100,
    bytes: 100,
    path: "",
    error: "",
    includeTranscript: false,
    transcriptSaved: false,
    createdAt: 1,
    updatedAt: 1,
    ...overrides,
  };
}

test("library formatters and description cleanup degrade safely", () => {
  expect(formatDuration(0)).toBe("");
  expect(formatDuration(-3)).toBe("");
  expect(formatDuration(Number.NaN)).toBe("");
  expect(formatDuration(59.6)).toBe("1:00");
  expect(formatDuration(3599)).toBe("59:59");
  expect(formatDuration(3600)).toBe("1:00:00");
  expect(formatDuration(3661)).toBe("1:01:01");

  expect(formatBytes(-1)).toBe("0 B");
  expect(formatBytes(Number.NaN)).toBe("0 B");
  expect(formatBytes(1023)).toBe("1023 B");
  expect(formatBytes(1024)).toBe("1.0 KB");
  expect(formatBytes(1024 * 1024)).toBe("1.0 MB");
  expect(formatBytes(1024 * 1024 * 1024)).toBe("1.00 GB");

  expect(formatDate(null)).toBe("");
  expect(formatDate(0)).toBe("");
  expect(formatDate(Number.NaN)).toBe("");
  const stamp = new Date(2026, 0, 5, 9, 7).getTime();
  expect(formatDate(stamp)).toBe("2026-01-05");
  expect(formatDateTime(stamp)).toBe("1月5日 09:07");
  expect(formatDateTime(null)).toBe("");

  expect(plainDescription("")).toBe("");
  expect(plainDescription("<p>Hello <b>world</b></p>\n\n  next   line ")).toBe("Hello world next line");
  expect(showTone("abc")).toMatch(/^hsl\(\d+, 38%, 38%\)$/);
  expect(showTone("abc")).toBe(showTone("abc"));
});

test("episode keys and reference lookups handle odd ids", () => {
  expect(episodeKey("sub", "guid")).toBe("sub|guid");
  expect(parseEpisodeKey("sub|guid")).toEqual({ subId: "sub", guid: "guid" });
  expect(parseEpisodeKey("sub|g|1")).toEqual({ subId: "sub", guid: "g|1" });
  expect(parseEpisodeKey("")).toBeNull();
  expect(parseEpisodeKey("nosep")).toBeNull();
  expect(parseEpisodeKey("|guid")).toBeNull();
  expect(parseEpisodeKey("sub|")).toBeNull();

  const s = sub("s1", "Show", [item({ guid: "g|1", title: "One" }), item({ guid: "g2", title: "Two" })]);
  const refs = allEpisodeRefs([s]);
  expect(refs.map((r) => r.key)).toEqual(["s1|g|1", "s1|g2"]);
  expect(findEpisodeRef("s1", "g2", [s])?.item.title).toBe("Two");
  expect(findEpisodeRef("missing", "g2", [s])).toBeNull();
  expect(findEpisodeRef("s1", "missing", [s])).toBeNull();
  expect(findEpisodeByKey("s1|g2", [s])?.item.title).toBe("Two");
  expect(findEpisodeByKey("s1|g|1", [s])?.item.guid).toBe("g|1");
  expect(findEpisodeByKey("invalid", [s])).toBeNull();
});

test("episode favorites toggle with feedback and remove cleanly", () => {
  episodeFavorites.set([]);
  const s = sub("s-fav", "Show", [item({ guid: "g-fav", title: "One", durationSec: 30, imageUrl: "https://img/1.png" })]);
  const ref = refOf(s, s.items[0]);
  toast.set(null);

  toggleEpisodeFavorite(ref);
  expect(toast()).toBe("已收藏");
  expect(episodeFavorites().length).toBe(1);
  expect(episodeFavorites()[0].subId).toBe("s-fav");
  expect(episodeFavorites()[0].guid).toBe("g-fav");
  expect(episodeFavorites()[0].artwork).toBe("https://img/1.png");
  expect(episodeFavorites()[0].show).toBe("Show");
  expect(episodeFavorites()[0].durationSec).toBe(30);

  toggleEpisodeFavorite(ref);
  expect(toast()).toBe("已取消收藏");
  expect(episodeFavorites()).toEqual([]);

  toggleEpisodeFavorite(ref);
  removeEpisodeFavorite("s-fav", "g-fav");
  expect(episodeFavorites()).toEqual([]);
});

test("bookmarks match within a 50ms tolerance and toggle off", () => {
  bookmarks.set([]);
  const input = {
    episodeId: "ep-1",
    episodeTitle: "One",
    show: "Show",
    subId: "s1",
    guid: "g1",
    startSec: 12,
    endSec: 18,
    text: "hello",
    zh: "你好",
  };
  expect(toggleBookmark(input)).toBe(true);
  expect(bookmarks().length).toBe(1);
  expect(isBookmarkedFlag(input.episodeId, 12.02, input.text)).toBe(true);
  expect(isBookmarkedFlag(input.episodeId, 12.06, input.text)).toBe(false);
  expect(isBookmarkedFlag(input.episodeId, 12, "other")).toBe(false);

  expect(toggleBookmark({ ...input, startSec: 12.02 })).toBe(false);
  expect(bookmarks()).toEqual([]);

  toggleBookmark(input);
  const id = bookmarks()[0].id;
  removeBookmark(id);
  expect(bookmarks()).toEqual([]);
});

function isBookmarkedFlag(episodeId: string, startSec: number, text: string): boolean {
  // Local mirror of the UI check via toggle round-trip would mutate state, so read the signal.
  return bookmarks().some((b) => b.episodeId === episodeId && Math.abs(b.startSec - startSec) < 0.05 && b.text === text);
}

test("episode notes reject blank bodies, update and filter by episode", () => {
  episodeNotes.set([]);
  const base = { episodeId: "ep-1", subId: "s1", guid: "g1", episodeTitle: "One", show: "Show" };
  expect(addEpisodeNote({ ...base, body: "   " })).toBeNull();
  expect(episodeNotes()).toEqual([]);

  const note = addEpisodeNote({ ...base, body: "  first thought  " });
  expect(note !== null).toBe(true);
  expect(note?.body).toBe("first thought");
  addEpisodeNote({ ...base, episodeId: "ep-2", guid: "g2", body: "other" });
  expect(notesForEpisode("ep-1").length).toBe(1);
  expect(notesForEpisode("ep-2").length).toBe(1);

  updateEpisodeNote(note!.id, "updated");
  expect(notesForEpisode("ep-1")[0].body).toBe("updated");
  removeEpisodeNote(note!.id);
  expect(notesForEpisode("ep-1")).toEqual([]);
  episodeNotes.set([]);
});

test("inbox picks the first playable item per show and respects auto/read/removed state", () => {
  const sA = sub("a", "A", [item({ guid: "a1", title: "A1", audioUrl: null, videoUrl: null }), item({ guid: "a2", title: "A2" })]);
  const sB = sub("b", "B", []);
  const sC = sub("c", "C", [item({ guid: "c1", title: "C1" })]);
  podcastSubscriptions.set([sA, sB, sC]);
  inboxState.set({ auto: true, read: {}, removed: {} });
  try {
    let items = inboxItems();
    expect(items.map((it) => it.ref.key)).toEqual(["a|a2", "c|c1"]);
    expect(items.every((it) => it.unread)).toBe(true);

    markInboxRead("a|a2", true);
    expect(inboxItems().find((it) => it.ref.key === "a|a2")?.unread).toBe(false);
    markInboxMany(["a|a2", "c|c1"], false);
    expect(inboxItems().every((it) => it.unread)).toBe(true);

    removeInboxItem("c|c1");
    expect(inboxItems().map((it) => it.ref.key)).toEqual(["a|a2"]);
    restoreInboxRemoved();
    expect(inboxItems().length).toBe(2);

    setInboxAuto(false);
    expect(inboxItems()).toEqual([]);
    setInboxAuto(true);
    expect(inboxItems().length).toBe(2);

    markInboxRead("c|c1", true);
    setInboxAuto(false);
    setInboxAuto(true);
    expect(inboxItems().find((it) => it.ref.key === "c|c1")?.unread).toBe(false);
  } finally {
    inboxState.set({ auto: true, read: {}, removed: {} });
    podcastSubscriptions.set([]);
  }
});

test("history timeline mixes local records with the listening log and dedupes", () => {
  const s = sub("s-hist", "Show", [item({ guid: "g-hist", title: "One" })]);
  const ref = refOf(s, s.items[0]);
  dismissedHistory.set({});
  listeningLog.set({
    entries: [
      {
        episodeId: "episode:s-log:g-log",
        show: "Log Show",
        title: "Log One",
        seconds: 42,
        month: "2026-01",
        date: "2026-01-05",
      },
      {
        episodeId: "episode:s-hist:g-hist",
        show: "Show",
        title: "One",
        seconds: 10,
        month: "2026-01",
        date: "2026-01-04",
      },
      { episodeId: "not-an-episode", show: "X", title: "X", seconds: 5, month: "2026-01", date: "2026-01-03" },
    ],
    finished: [
      { episodeId: "episode:s-log:g-log", show: "Log Show", title: "Log One", seconds: 61, month: "2026-01", date: "2026-01-06" },
    ],
  });
  try {
    markEpisodeStarted(ref);
    expect(progressFor("s-hist", "g-hist")?.title).toBe("One");
    let timeline = historyTimeline();
    const localCount = timeline.filter((e) => e.key === "s-hist|g-hist").length;
    expect(localCount).toBe(1);
    expect(timeline.find((e) => e.key === "s-log|g-log")?.finished).toBe(true);
    expect(timeline.find((e) => e.key === "s-log|g-log")?.listenedSeconds).toBe(42);
    expect(timeline.some((e) => e.title === "X")).toBe(false);

    const logEntry = timeline.find((e) => e.key === "s-log|g-log")!;
    removeHistoryEntry(logEntry);
    timeline = historyTimeline();
    expect(timeline.some((e) => e.key === "s-log|g-log")).toBe(false);

    const localEntry = timeline.find((e) => e.key === "s-hist|g-hist")!;
    removeHistoryEntry(localEntry);
    expect(historyTimeline().some((e) => e.key === "s-hist|g-hist")).toBe(false);
    expect(progressFor("s-hist", "g-hist")).toBeNull();
  } finally {
    listeningLog.set(emptyLog());
    dismissedHistory.set({});
  }
});

test("download prefs and degradation paths surface clear errors", () => {
  downloads.set([]);
  downloadPrefs.set({ includeTranscript: false, wifiOnly: false });
  updateDownloadPrefs({ includeTranscript: true });
  expect(downloadPrefs()).toEqual({ includeTranscript: true, wifiOnly: false });
  updateDownloadPrefs({ wifiOnly: true });

  const s = sub("s-dl", "Show", [
    item({ guid: "no-url", title: "No URL", audioUrl: null, videoUrl: null }),
    item({ guid: "with-url", title: "With URL" }),
  ]);
  const noUrl = refOf(s, s.items[0]);
  const withUrl = refOf(s, s.items[1]);

  toast.set(null);
  startDownload(noUrl);
  expect(toast()).toBe("该集没有可下载的音频或视频地址");
  expect(downloads()).toEqual([]);

  // In the test runtime navigator.connection is absent → network type is unknown.
  toast.set(null);
  startDownload(withUrl);
  expect(toast()).toBe("无法确认当前为 Wi-Fi，已取消下载");
  const rec = downloadFor("s-dl", "with-url");
  expect(rec?.status).toBe("error");
  expect(rec?.error).toBe("无法确认当前为 Wi-Fi");
  expect(rec?.received).toBe(0);

  // retryDownload honours the same Wi-Fi guard without starting a fetch.
  toast.set(null);
  retryDownload(rec!.key);
  expect(downloadFor("s-dl", "with-url")?.status).toBe("error");

  downloadPrefs.set({ includeTranscript: false, wifiOnly: false });
  downloads.set([
    downloadRecord({ key: "s-dl|with-url", subId: "s-dl", guid: "with-url", status: "downloading", received: 50 }),
    downloadRecord({ key: "k-done", status: "done", bytes: 256 }),
  ]);
  toast.set(null);
  startDownload(withUrl);
  expect(toast()).toBe("正在下载这一集");
  expect(downloads().length).toBe(2);

  // Manual fetch aborts which are not tracked are harmless.
  pauseDownload("missing");
  expect(downloads().map((d) => d.key)).toEqual(["s-dl|with-url", "k-done"]);
  deleteDownload("s-dl|with-url");
  expect(downloads().map((d) => d.key)).toEqual(["k-done"]);
  clearDownloads();
  expect(downloads()).toEqual([]);
  downloadPrefs.set({ includeTranscript: false, wifiOnly: false });
});

test("local files classify by extension or MIME and reject bad input", async () => {
  expect(localKind("a.mp3")).toBe("audio");
  expect(localKind("a.WAV")).toBe("audio");
  expect(localKind("blob", "audio/mpeg")).toBe("audio");
  expect(localKind("clip.mp4")).toBe("video");
  expect(localKind("blob", "video/webm")).toBe("video");
  expect(localKind("sub.SRT")).toBe("text");
  expect(localKind("data", "application/json")).toBe("text");
  expect(localKind("notes", "text/plain")).toBe("text");
  expect(localKind("archive.zip")).toBe("other");
  expect(localKind("noext")).toBe("other");

  let linkError = "";
  try {
    await importLocalFromLink("ftp://example.com/a.mp3");
  } catch (e) {
    linkError = e instanceof Error ? e.message : String(e);
  }
  expect(linkError).toBe("请输入 http(s) 链接");

  toast.set(null);
  const missing: LocalFileRecord = {
    id: "lf-1",
    name: "a.mp3",
    size: 0,
    mime: "audio/mpeg",
    kind: "audio",
    path: "",
    addedAt: 1,
    transcribed: false,
  };
  expect(playLocalFile(missing)).toBe(false);
  expect(toast()).toBe("本地文件路径不可用");
});

test("unplayable episodes are rejected before touching playback", () => {
  const s = sub("s-play", "Show", [item({ guid: "silent", title: "Silent", audioUrl: null, videoUrl: null })]);
  const ref = refOf(s, s.items[0]);
  toast.set(null);
  expect(playEpisodeRef(ref)).toBe(false);
  expect(toast()).toBe("该单集没有可播放的音频");
});

test("transcript excerpt navigation only follows the active document", () => {
  navigateTab("home");
  expect(openTranscriptExcerpt("some-other-episode", 0)).toBe(false);
  expect(screen()).toBe("main");
  expect(openTranscriptExcerpt("demo:night-flight", 0)).toBe(true);
  expect(screen()).toBe("transcript");
  navigateTab("home");
});
