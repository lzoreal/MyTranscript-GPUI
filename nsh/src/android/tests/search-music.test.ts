// Android global search: music plugin search helpers, provider gate, debounce,
// stale-request cancellation, scope shaping, collection detail and playback.
import { expect, test } from "nsh/test";
import {
  installMediaProvider,
  uninstallMediaProvider,
  type MediaAlbum,
  type MediaArtist,
  type MediaProvider,
  type MediaSearchAll,
  type MediaTrack,
} from "../../contracts/media";
import {
  MUSIC_ALL_ALBUM_LIMIT,
  MUSIC_ALL_ARTIST_LIMIT,
  MUSIC_ALL_TRACK_LIMIT,
  activateMusicTrack,
  closeMusicCollectionDetail,
  effectiveSearchScope,
  hasPendingMusicSearchTimer,
  idleMusicSearchState,
  loadMusicCollectionTracks,
  musicAlbumSubtitle,
  musicArtistSubtitle,
  musicCollectionDetail,
  musicProviderLabel,
  musicSearchState,
  musicSectionsForScope,
  musicTrackPlaybackId,
  normalizeSearchMusicError,
  normalizeSearchMusicResult,
  openMusicCollectionDetail,
  resetMusicSearch,
  runMusicSearch,
  scheduleMusicSearch,
  searchMusicFeedback,
  searchPlaceholder,
  selectSearchMusicProvider,
  visibleSearchScopes,
} from "../home/searchMusic";

function track(id: string, title = `曲目 ${id}`, extra: Partial<MediaTrack> = {}): MediaTrack {
  return {
    id,
    provider: "netease",
    source: "netease",
    title,
    artist: "歌手甲",
    album: "专辑甲",
    coverUrl: "",
    duration: 180,
    ...extra,
  };
}

function artist(id: string, name = `歌手 ${id}`, extra: Partial<MediaArtist> = {}): MediaArtist {
  return { id, provider: "netease", name, coverUrl: "", ...extra };
}

function album(id: string, name = `专辑 ${id}`, extra: Partial<MediaAlbum> = {}): MediaAlbum {
  return { id, provider: "netease", name, coverUrl: "", ...extra };
}

function emptyResult(): MediaSearchAll {
  return { tracks: [], artists: [], albums: [] };
}

function fakeProvider(id: string, overrides: Partial<MediaProvider> = {}): MediaProvider {
  const base: MediaProvider = {
    id,
    revision: 1,
    available: () => true,
    async refresh() {},
    async accounts() {
      return [];
    },
    async loginQr() {
      return { provider: id, imageUrl: "", imageData: "", tip: "" };
    },
    async loginPoll() {
      return { state: "error", message: "" };
    },
    async logout() {},
    async playlists() {
      return [];
    },
    async recommended() {
      return [];
    },
    async playlistTracks() {
      return [];
    },
    async search() {
      return [];
    },
    async searchAll() {
      return emptyResult();
    },
    async artistTracks() {
      return [];
    },
    async albumTracks() {
      return [];
    },
    async lyrics() {
      return "";
    },
    async resolveStream() {
      return "";
    },
  };
  return { ...base, ...overrides };
}

function delay(ms: number): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

function flushMicrotasks(): Promise<void> {
  return new Promise((resolve) => setTimeout(resolve, 0));
}

function withProvider<T>(provider: MediaProvider, run: () => Promise<T> | T): Promise<T> {
  resetMusicSearch();
  installMediaProvider(provider);
  return Promise.resolve()
    .then(run)
    .finally(() => {
      uninstallMediaProvider();
      resetMusicSearch();
    });
}

test("music scopes appear only when music is available, in old Expressive order", () => {
  expect(visibleSearchScopes(false).map((s) => s.id)).toEqual(["all", "show", "episode", "radio", "online"]);
  expect(visibleSearchScopes(false).map((s) => s.label)).toEqual(["全部", "节目", "单集", "电台", "在线"]);
  expect(visibleSearchScopes(true).map((s) => s.id)).toEqual([
    "all",
    "music",
    "artists",
    "albums",
    "show",
    "episode",
    "radio",
    "online",
  ]);
  expect(visibleSearchScopes(true).map((s) => s.label)).toEqual([
    "全部",
    "音乐",
    "歌手",
    "专辑",
    "节目",
    "单集",
    "电台",
    "在线",
  ]);

  expect(effectiveSearchScope("music", true)).toBe("music");
  expect(effectiveSearchScope("artists", true)).toBe("artists");
  expect(effectiveSearchScope("albums", false)).toBe("all");
  expect(effectiveSearchScope("show", false)).toBe("show");

  expect(searchPlaceholder(false)).toBe("搜索节目、单集、电台");
  expect(searchPlaceholder(true)).toBe("搜索音乐、歌手、专辑、节目");
});

test("unavailable music (no plugin, mock or unavailable provider) never requests search", async () => {
  resetMusicSearch();
  expect(selectSearchMusicProvider()).toEqual({ available: false, provider: null });

  let calls = 0;
  let lastQuery = "";

  // Bundled mock provider never counts as a music plugin (same gate as musicAvailability).
  await withProvider(
    fakeProvider("mock", {
      searchAll: async (q) => {
        calls++;
        lastQuery = q;
        return emptyResult();
      },
    }),
    async () => {
      expect(selectSearchMusicProvider()).toEqual({ available: false, provider: null });
      scheduleMusicSearch("周杰伦");
      expect(hasPendingMusicSearchTimer()).toBe(false);
      expect(musicSearchState()).toEqual(idleMusicSearchState());
      const result = await runMusicSearch("周杰伦");
      expect(result).toBeNull();
      expect(calls).toBe(0);
    },
  );

  // A real provider that reports available() === false is also skipped without a request.
  await withProvider(
    fakeProvider("netease", {
      available: () => false,
      searchAll: async (q) => {
        calls++;
        lastQuery = q;
        return emptyResult();
      },
    }),
    async () => {
      expect(selectSearchMusicProvider()).toEqual({ available: false, provider: null });
      scheduleMusicSearch("林俊杰", { immediate: true });
      await delay(460);
      expect(calls).toBe(0);
      expect(lastQuery).toBe("");
      expect(musicSearchState()).toEqual(idleMusicSearchState());
    },
  );
});

test("available provider searchAll result is normalized and shaped for 全部 and dedicated scopes", async () => {
  const received: string[] = [];
  const raw: MediaSearchAll = {
    tracks: Array.from({ length: 7 }, (_, i) => track(`t${i + 1}`, `歌曲 ${i + 1}`)),
    artists: Array.from({ length: 5 }, (_, i) => artist(`a${i + 1}`)),
    albums: Array.from({ length: 6 }, (_, i) => album(`al${i + 1}`)),
  };
  const provider = fakeProvider("netease", {
    searchAll: async (q) => {
      received.push(q);
      return raw;
    },
  });

  await withProvider(provider, async () => {
    const selection = selectSearchMusicProvider();
    expect(selection.available).toBe(true);
    expect(selection.provider).toBe(provider);

    scheduleMusicSearch("  周杰伦  ", { immediate: true });
    await flushMicrotasks();
    expect(received).toEqual(["周杰伦"]);
    const state = musicSearchState();
    expect(state.query).toBe("周杰伦");
    expect(state.status).toBe("success");
    expect(state.error).toBeNull();
    expect(state.tracks.map((t) => t.id)).toEqual(["t1", "t2", "t3", "t4", "t5", "t6", "t7"]);
    expect(state.artists.length).toBe(5);
    expect(state.albums.length).toBe(6);

    // 全部: capped previews with totals for the "全部 N …" links.
    const all = musicSectionsForScope(state, "all");
    expect(all.tracks.length).toBe(MUSIC_ALL_TRACK_LIMIT);
    expect(all.artists.length).toBe(MUSIC_ALL_ARTIST_LIMIT);
    expect(all.albums.length).toBe(MUSIC_ALL_ALBUM_LIMIT);
    expect(all.tracks.map((t) => t.id)).toEqual(["t1", "t2", "t3", "t4", "t5"]);
    expect([all.totalTracks, all.totalArtists, all.totalAlbums]).toEqual([7, 5, 6]);

    // 音乐: full track list only.
    const music = musicSectionsForScope(state, "music");
    expect(music.tracks.length).toBe(7);
    expect(music.artists).toEqual([]);
    expect(music.albums).toEqual([]);

    // 歌手 / 专辑: full dedicated lists only.
    const artists = musicSectionsForScope(state, "artists");
    expect(artists.artists.length).toBe(5);
    expect(artists.tracks).toEqual([]);
    expect(artists.albums).toEqual([]);
    const albums = musicSectionsForScope(state, "albums");
    expect(albums.albums.length).toBe(6);
    expect(albums.tracks).toEqual([]);
    expect(albums.artists).toEqual([]);

    // Non-music scopes never carry music results.
    for (const scope of ["show", "episode", "radio", "online"] as const) {
      const sections = musicSectionsForScope(state, scope);
      expect(sections.tracks).toEqual([]);
      expect(sections.artists).toEqual([]);
      expect(sections.albums).toEqual([]);
    }
  });
});

test("result normalization drops malformed rows and keeps provider fields intact", () => {
  const validTrack = track("ok", "有效曲目");
  const validArtist = artist("ar1", "有效歌手");
  const validAlbum = album("al1", "有效专辑");
  const normalized = normalizeSearchMusicResult("  周杰伦 ", {
    tracks: [validTrack, null as unknown as MediaTrack, { id: "" } as MediaTrack, { title: "无 id" } as MediaTrack],
    artists: [validArtist, { name: "无 id" } as MediaArtist],
    albums: [validAlbum, undefined as unknown as MediaAlbum],
  });
  expect(normalized.query).toBe("周杰伦");
  expect(normalized.status).toBe("success");
  expect(normalized.tracks).toEqual([validTrack]);
  expect(normalized.artists).toEqual([validArtist]);
  expect(normalized.albums).toEqual([validAlbum]);

  const invalid = normalizeSearchMusicResult("q", { tracks: "nope" as unknown as MediaTrack[], artists: null as unknown as MediaArtist[], albums: undefined as unknown as MediaAlbum[] });
  expect(invalid.tracks).toEqual([]);
  expect(invalid.artists).toEqual([]);
  expect(invalid.albums).toEqual([]);
});

test("provider errors surface real messages, blank errors fall back, and empty results settle truthfully", async () => {
  const failing = fakeProvider("qq", {
    searchAll: async () => {
      throw new Error("音乐接口超时\n    at provider.searchAll (plugin.js:12)");
    },
  });
  await withProvider(failing, async () => {
    const selection = selectSearchMusicProvider();
    const result = await runMusicSearch("周杰伦", selection);
    expect(result?.status).toBe("error");
    expect(result?.error).toBe("音乐接口超时");
    expect(musicSearchState().status).toBe("error");
    expect(musicSearchState().error).toBe("音乐接口超时");
    expect(musicSearchState().tracks).toEqual([]);
    expect(musicSearchState().artists).toEqual([]);
    expect(musicSearchState().albums).toEqual([]);
    const feedback = searchMusicFeedback(musicSearchState(), "周杰伦", true);
    expect(feedback).toEqual({ waiting: false, error: "音乐接口超时" });
    // An error for a different query is not shown as the current query's error.
    expect(searchMusicFeedback(musicSearchState(), "林俊杰", true)).toEqual({ waiting: true, error: null });
  });

  expect(normalizeSearchMusicError(new Error("   "))).toBe("音乐检索失败，请稍后重试");
  expect(normalizeSearchMusicError("")).toBe("音乐检索失败，请稍后重试");
  expect(normalizeSearchMusicError(new Error("异常\n第二行"))).toBe("异常");
  expect(normalizeSearchMusicError(new Error("专辑不存在"), "加载失败，请稍后重试")).toBe("专辑不存在");
  expect(normalizeSearchMusicError(new Error(" "), "加载失败，请稍后重试")).toBe("加载失败，请稍后重试");

  const empty = fakeProvider("netease", { searchAll: async () => emptyResult() });
  await withProvider(empty, async () => {
    const selection = selectSearchMusicProvider();
    const result = await runMusicSearch("没有这首歌", selection);
    expect(result?.status).toBe("success");
    expect(result?.error).toBeNull();
    const sections = musicSectionsForScope(result!, "all");
    expect(sections.tracks).toEqual([]);
    expect(sections.artists).toEqual([]);
    expect(sections.albums).toEqual([]);
    expect(searchMusicFeedback(result!, "没有这首歌", true)).toEqual({ waiting: false, error: null });
  });

  // Feedback while waiting and when music is unavailable.
  expect(searchMusicFeedback(idleMusicSearchState(), "周杰伦", true)).toEqual({ waiting: true, error: null });
  expect(searchMusicFeedback(idleMusicSearchState(), "周杰伦", false)).toEqual({ waiting: false, error: null });
  expect(searchMusicFeedback(idleMusicSearchState(), "   ", true)).toEqual({ waiting: false, error: null });
});

test("debounce coalesces rapid query edits and reset cancels the pending timer", async () => {
  const calls: string[] = [];
  const provider = fakeProvider("netease", {
    searchAll: async (q) => {
      calls.push(q);
      return { tracks: [track(q, `结果 ${q}`)], artists: [], albums: [] };
    },
  });
  await withProvider(provider, async () => {
    scheduleMusicSearch("a");
    expect(hasPendingMusicSearchTimer()).toBe(true);
    expect(musicSearchState().query).toBe("a");
    expect(musicSearchState().status).toBe("loading");
    scheduleMusicSearch("ab");
    scheduleMusicSearch("abc");
    expect(calls).toEqual([]);
    expect(musicSearchState().query).toBe("abc");
    expect(musicSearchState().status).toBe("loading");
    await delay(520);
    expect(calls).toEqual(["abc"]);
    expect(musicSearchState().query).toBe("abc");
    expect(musicSearchState().status).toBe("success");
    expect(musicSearchState().tracks[0]?.title).toBe("结果 abc");
    expect(hasPendingMusicSearchTimer()).toBe(false);
  });

  const cancelledCalls: string[] = [];
  const slow = fakeProvider("netease", {
    searchAll: async (q) => {
      cancelledCalls.push(q);
      return emptyResult();
    },
  });
  await withProvider(slow, async () => {
    scheduleMusicSearch("待取消");
    expect(hasPendingMusicSearchTimer()).toBe(true);
    resetMusicSearch();
    expect(hasPendingMusicSearchTimer()).toBe(false);
    expect(musicSearchState()).toEqual(idleMusicSearchState());
    await delay(480);
    expect(cancelledCalls).toEqual([]);
  });
});

test("changing the query invalidates in-flight results and errors from older requests", async () => {
  const resolvers = new Map<string, { resolve: (value: MediaSearchAll) => void; reject: (err: Error) => void }>();
  const provider = fakeProvider("netease", {
    searchAll: (q) =>
      new Promise<MediaSearchAll>((resolve, reject) => {
        resolvers.set(q, { resolve, reject });
      }),
  });

  await withProvider(provider, async () => {
    scheduleMusicSearch("first", { immediate: true });
    expect(musicSearchState().query).toBe("first");
    expect(musicSearchState().status).toBe("loading");

    // Fast query change while "first" is still in flight.
    scheduleMusicSearch("second", { immediate: true });
    expect(musicSearchState().query).toBe("second");
    expect(musicSearchState().status).toBe("loading");

    resolvers.get("second")!.resolve({ tracks: [track("s2", "新结果")], artists: [artist("a2")], albums: [] });
    await flushMicrotasks();
    expect(musicSearchState().query).toBe("second");
    expect(musicSearchState().status).toBe("success");
    expect(musicSearchState().tracks.map((t) => t.title)).toEqual(["新结果"]);

    // The stale first request resolves later and must not overwrite the newer query.
    resolvers.get("first")!.resolve({ tracks: [track("s1", "旧结果")], artists: [], albums: [album("old")] });
    await flushMicrotasks();
    expect(musicSearchState().query).toBe("second");
    expect(musicSearchState().status).toBe("success");
    expect(musicSearchState().tracks.map((t) => t.title)).toEqual(["新结果"]);
    expect(musicSearchState().albums).toEqual([]);

    // Stale failure is ignored as well.
    scheduleMusicSearch("third", { immediate: true });
    scheduleMusicSearch("fourth", { immediate: true });
    resolvers.get("fourth")!.resolve({ tracks: [track("s4", "第四结果")], artists: [], albums: [] });
    await flushMicrotasks();
    expect(musicSearchState().query).toBe("fourth");
    resolvers.get("third")!.reject(new Error("旧查询失败"));
    await flushMicrotasks();
    expect(musicSearchState().query).toBe("fourth");
    expect(musicSearchState().status).toBe("success");
    expect(musicSearchState().error).toBeNull();
    expect(musicSearchState().tracks.map((t) => t.title)).toEqual(["第四结果"]);
  });
});

test("track activation plays the full result list into the player or toggles the active track", () => {
  const provider = fakeProvider("netease");
  const list = [track("t1", "第一首"), track("t2", "第二首")];
  const played: Array<{ provider: MediaProvider; list: readonly MediaTrack[]; index: number; opts?: { openPlayer?: boolean } }> = [];
  let toggles = 0;
  const actions = {
    play: (p: MediaProvider, l: readonly MediaTrack[], index: number, opts?: { openPlayer?: boolean }) => {
      played.push({ provider: p, list: l, index, opts });
    },
    toggle: () => {
      toggles++;
    },
    currentTrackId: null as string | null,
  };

  expect(activateMusicTrack(provider, list, 1, actions)).toBe("played");
  expect(played.length).toBe(1);
  expect(played[0]!.provider).toBe(provider);
  expect(played[0]!.list).toBe(list);
  expect(played[0]!.index).toBe(1);
  expect(played[0]!.opts).toEqual({ openPlayer: true });
  expect(toggles).toBe(0);

  const activeId = musicTrackPlaybackId("netease", list[0]!);
  expect(activeId).toBe("music:netease:netease:t1");
  expect(activateMusicTrack(provider, list, 0, { ...actions, currentTrackId: activeId })).toBe("toggled");
  expect(toggles).toBe(1);
  expect(played.length).toBe(1);

  expect(activateMusicTrack(provider, list, 5, actions)).toBe("none");
  expect(activateMusicTrack(provider, list, -1, actions)).toBe("none");
  expect(activateMusicTrack(provider, [], 0, actions)).toBe("none");
});

test("artist/album detail loads real tracks, surfaces errors/empty and ignores stale responses", async () => {
  const ar = artist("ar-1", "周杰伦", { alias: "Jay", trackCount: 3, albumCount: 2 });
  const al = album("al-1", "范特西", { artist: "周杰伦", publishYear: 2001, trackCount: 4 });
  expect(musicProviderLabel("netease")).toBe("网易云");
  expect(musicProviderLabel("qq")).toBe("QQ 音乐");
  expect(musicProviderLabel("archive")).toBe("免费音频");
  expect(musicProviderLabel("other")).toBe("音乐");
  expect(musicArtistSubtitle(ar)).toBe("歌手 · Jay · 3 首 · 2 张专辑");
  expect(musicArtistSubtitle(artist("plain", "无名"))).toBe("歌手");
  expect(musicAlbumSubtitle(al)).toBe("周杰伦 · 2001 · 4 首 · 专辑");
  expect(musicAlbumSubtitle(album("plain", "专辑名"))).toBe("专辑");

  const calls: Array<[string, string, string]> = [];
  const tracks = [track("t1", "爱在西元前"), track("t2", "简单爱")];
  const provider = fakeProvider("netease", {
    artistTracks: async (itemProvider, id) => {
      calls.push(["artist", itemProvider, id]);
      return tracks;
    },
    albumTracks: async (itemProvider, id) => {
      calls.push(["album", itemProvider, id]);
      return [{ ...track("t3", "双截棍"), album: "范特西" }];
    },
  });

  await withProvider(provider, async () => {
    const selection = selectSearchMusicProvider();
    expect(await loadMusicCollectionTracks(provider, "artist", ar)).toEqual(tracks);

    const loading = openMusicCollectionDetail("artist", ar, selection);
    expect(musicCollectionDetail()?.loading).toBe(true);
    expect(musicCollectionDetail()?.kind).toBe("artist");
    expect(musicCollectionDetail()?.name).toBe("周杰伦");
    expect(musicCollectionDetail()?.subtitle).toBe("歌手 · Jay · 3 首 · 2 张专辑");
    const opened = await loading;
    expect(opened?.loading).toBe(false);
    expect(opened?.error).toBeNull();
    expect(opened?.tracks).toEqual(tracks);
    expect(opened?.providerId).toBe("netease");
    expect(musicCollectionDetail()?.tracks.length).toBe(2);

    const albumDetail = await openMusicCollectionDetail("album", al, selection);
    expect(albumDetail?.kind).toBe("album");
    expect(albumDetail?.tracks.map((t) => t.title)).toEqual(["双截棍"]);
    expect(albumDetail?.subtitle).toBe("周杰伦 · 2001 · 4 首 · 专辑");
    expect(calls).toEqual([
      ["artist", "netease", "ar-1"],
      ["artist", "netease", "ar-1"],
      ["album", "netease", "al-1"],
    ]);

    // Closing while a request is in flight discards its late result.
    let releaseArtist: ((value: MediaTrack[]) => void) | undefined;
    const deferred = fakeProvider("netease", {
      artistTracks: () =>
        new Promise<MediaTrack[]>((resolve) => {
          releaseArtist = resolve;
        }),
    });
    resetMusicSearch();
    installMediaProvider(deferred);
    try {
      const pending = openMusicCollectionDetail("artist", ar, selectSearchMusicProvider());
      expect(musicCollectionDetail()?.loading).toBe(true);
      closeMusicCollectionDetail();
      expect(musicCollectionDetail()).toBeNull();
      releaseArtist!(tracks);
      expect(await pending).toBeNull();
      expect(musicCollectionDetail()).toBeNull();
    } finally {
      uninstallMediaProvider();
      resetMusicSearch();
    }
  });

  const emptyProvider = fakeProvider("netease", { artistTracks: async () => [] });
  await withProvider(emptyProvider, async () => {
    const detail = await openMusicCollectionDetail("artist", ar, selectSearchMusicProvider());
    expect(detail?.loading).toBe(false);
    expect(detail?.error).toBeNull();
    expect(detail?.tracks).toEqual([]);
  });

  const failingProvider = fakeProvider("netease", {
    albumTracks: async () => {
      throw new Error("专辑曲目加载失败\nstack");
    },
  });
  await withProvider(failingProvider, async () => {
    const detail = await openMusicCollectionDetail("album", al, selectSearchMusicProvider());
    expect(detail?.loading).toBe(false);
    expect(detail?.error).toBe("专辑曲目加载失败");
    expect(detail?.tracks).toEqual([]);
    expect(musicCollectionDetail()?.error).toBe("专辑曲目加载失败");
  });

  const blankErrorProvider = fakeProvider("netease", {
    albumTracks: async () => {
      throw new Error("  ");
    },
  });
  await withProvider(blankErrorProvider, async () => {
    const detail = await openMusicCollectionDetail("album", al, selectSearchMusicProvider());
    expect(detail?.error).toBe("加载失败，请稍后重试");
  });

  // Unavailable provider never opens a detail.
  await withProvider(fakeProvider("mock"), async () => {
    const unavailableSelection = selectSearchMusicProvider();
    expect(unavailableSelection.available).toBe(false);
    expect(await openMusicCollectionDetail("artist", ar, unavailableSelection)).toBeNull();
    expect(musicCollectionDetail()).toBeNull();
  });
});
