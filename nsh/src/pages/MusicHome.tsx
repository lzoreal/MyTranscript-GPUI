import { Scroll, View, computed, effect, signal } from "nsh";
import { Input } from "nsh/base";
import {
  activeMediaProvider,
  unavailableMediaProvider,
  type MediaAccount,
  type MediaAlbum,
  type MediaArtist,
  type MediaPlaylist,
  type MediaProvider,
  type MediaTrack,
} from "../contracts/media";
import { playMediaTracks, resolvedTheme, screen } from "../store";
import { Chip, Cover, Icon, ScreenHeader, Txt } from "../ui";

type MusicView = "home" | "playlist" | "search" | "collection";

function coverTone(seed: string): string {
  let h = 0;
  for (let i = 0; i < seed.length; i++) h = (h * 29 + seed.charCodeAt(i)) % 360;
  return `hsl(${h}, 36%, 38%)`;
}

function formatDuration(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return "";
  const total = Math.round(seconds);
  const m = Math.floor(total / 60);
  const s = total % 60;
  return `${m}:${String(s).padStart(2, "0")}`;
}

function MusicTrackList(props: { list: () => MediaTrack[]; onPlay: (list: MediaTrack[], index: number) => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const list = props.list();
    if (list.length === 0) {
      return (
        <View style={{ paddingVertical: 28, alignItems: "center" }}>
          <Txt size={14} tone="dim">没有曲目</Txt>
        </View>
      );
    }
    return (
      <View style={{ gap: 2 }}>
        {list.map((mt, index) => (
          <View
            role="button"
            accessibilityLabel={`播放 ${mt.title}`}
            testID={`music-track-${mt.provider}-${mt.id}`}
            onPress={() => props.onPlay(list, index)}
            style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 7 }}
          >
            <Cover
              title={mt.title}
              artwork={mt.coverUrl || undefined}
              size={46}
              shape="square"
              radius={12}
              glyphSize={17}
              tone={coverTone(`${mt.provider}:${mt.id}`)}
            />
            <View style={{ flex: 1, gap: 2 }}>
              <Txt size={15} weight={600} numberOfLines={1}>{mt.title}</Txt>
              <Txt size={12.5} tone="muted" numberOfLines={1}>
                {[mt.artist, mt.album].filter(Boolean).join(" · ")}
              </Txt>
            </View>
            <Txt size={12} tone="dim">{formatDuration(mt.duration)}</Txt>
            <View style={{ width: 34, height: 34, borderRadius: 17, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
              <Icon name="play" size={15} color={p.accent} />
            </View>
          </View>
        ))}
      </View>
    );
  };
}

export function MusicHomePage() {
  // Derived, not written from an effect: follows the composition root's installed provider.
  const providerSlot = computed<MediaProvider>(() => activeMediaProvider() ?? unavailableMediaProvider);
  const loading = signal(false);
  const error = signal<string | null>(null);
  const accounts = signal<MediaAccount[]>([]);
  const providerKey = signal("");
  const recommended = signal<MediaPlaylist[]>([]);
  const playlists = signal<MediaPlaylist[]>([]);
  const view = signal<MusicView>("home");
  const viewTitle = signal("");
  const tracks = signal<MediaTrack[]>([]);
  const artists = signal<MediaArtist[]>([]);
  const albums = signal<MediaAlbum[]>([]);
  const searchQuery = signal("");
  let requestSeq = 0;

  async function loadHome(provider: MediaProvider) {
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    view.set("home");
    viewTitle.set("");
    tracks.set([]);
    artists.set([]);
    albums.set([]);
    try {
      if (!provider.available()) {
        accounts.set([]);
        recommended.set([]);
        playlists.set([]);
        error.set("音源不可用");
        return;
      }
      const accountList = await provider.accounts();
      if (seq !== requestSeq) return;
      accounts.set(accountList);
      let key = providerKey();
      if (!accountList.some((a) => a.provider === key)) {
        key = accountList[0]?.provider ?? accountList.find((a) => a.loggedIn)?.provider ?? "";
      }
      providerKey.set(key);
      if (!key) {
        recommended.set([]);
        playlists.set([]);
        return;
      }
      const [rec, lists] = await Promise.all([provider.recommended(key), provider.playlists(key)]);
      if (seq !== requestSeq) return;
      recommended.set(rec);
      playlists.set(lists);
    } catch (err) {
      if (seq !== requestSeq) return;
      error.set(err instanceof Error ? err.message : "音源加载失败");
    } finally {
      if (seq === requestSeq) loading.set(false);
    }
  }

  async function selectAccount(provider: MediaProvider, account: MediaAccount) {
    const seq = ++requestSeq;
    providerKey.set(account.provider);
    loading.set(true);
    error.set(null);
    view.set("home");
    try {
      const [rec, lists] = await Promise.all([provider.recommended(account.provider), provider.playlists(account.provider)]);
      if (seq !== requestSeq) return;
      recommended.set(rec);
      playlists.set(lists);
    } catch (err) {
      if (seq !== requestSeq) return;
      error.set(err instanceof Error ? err.message : "音源加载失败");
    } finally {
      if (seq === requestSeq) loading.set(false);
    }
  }

  async function openPlaylist(provider: MediaProvider, playlist: MediaPlaylist, mode: MusicView = "playlist") {
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    try {
      const list = await provider.playlistTracks(playlist.provider, playlist.id);
      if (seq !== requestSeq) return;
      viewTitle.set(playlist.name);
      tracks.set(list);
      artists.set([]);
      albums.set([]);
      view.set(mode);
    } catch (err) {
      if (seq !== requestSeq) return;
      error.set(err instanceof Error ? err.message : "歌单加载失败");
    } finally {
      if (seq === requestSeq) loading.set(false);
    }
  }

  async function runSearch(provider: MediaProvider) {
    const query = searchQuery().trim();
    if (!query) return;
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    try {
      const result = await provider.searchAll(query);
      if (seq !== requestSeq) return;
      tracks.set(result.tracks);
      artists.set(result.artists);
      albums.set(result.albums);
      viewTitle.set(`搜索 ${query}`);
      view.set("search");
    } catch (err) {
      if (seq !== requestSeq) return;
      error.set(err instanceof Error ? err.message : "搜索失败");
    } finally {
      if (seq === requestSeq) loading.set(false);
    }
  }

  async function openArtist(provider: MediaProvider, artist: MediaArtist) {
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    try {
      const list = await provider.artistTracks(artist.provider, artist.id);
      if (seq !== requestSeq) return;
      viewTitle.set(artist.name);
      tracks.set(list);
      artists.set([]);
      albums.set([]);
      view.set("collection");
    } catch (err) {
      if (seq !== requestSeq) return;
      error.set(err instanceof Error ? err.message : "歌手曲目加载失败");
    } finally {
      if (seq === requestSeq) loading.set(false);
    }
  }

  async function openAlbum(provider: MediaProvider, album: MediaAlbum) {
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    try {
      const list = await provider.albumTracks(album.provider, album.id);
      if (seq !== requestSeq) return;
      viewTitle.set(album.name);
      tracks.set(list);
      artists.set([]);
      albums.set([]);
      view.set("collection");
    } catch (err) {
      if (seq !== requestSeq) return;
      error.set(err instanceof Error ? err.message : "专辑曲目加载失败");
    } finally {
      if (seq === requestSeq) loading.set(false);
    }
  }

  effect(() => {
    const provider = providerSlot();
    let cancelled = false;
    // loadHome resets the page signals synchronously; schedule it outside the effect run so
    // the reactive graph is not written from inside a run (nsh debug warning).
    queueMicrotask(() => {
      if (!cancelled) void loadHome(provider);
    });
    return () => {
      cancelled = true;
      requestSeq++;
    };
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const mode = view();
    const busy = loading();
    const accts = accounts();
    const currentKey = providerKey();

    return (
      <View testID="music-page" style={{ flex: 1 }}>
        <View style={{ width: "100%", maxWidth: 920, alignSelf: "center" }}>
          <ScreenHeader title="音乐" onBack={() => screen.set("main")} testID="music-title" />
        </View>
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 920, alignSelf: "center", paddingHorizontal: 20, paddingBottom: 170, gap: 20 }}>
            <View style={{ flexDirection: "row", gap: 8, alignItems: "center" }}>
              <View style={{ flex: 1 }}>
                <Input
                  testID="music-search"
                  value={searchQuery()}
                  placeholder="搜索曲目、歌手、专辑"
                  onChange={(e: { value: string }) => searchQuery.set(e.value)}
                  onSubmit={() => void runSearch(providerSlot())}
                  style={{
                    height: 42,
                    paddingHorizontal: 15,
                    borderRadius: 999,
                    backgroundColor: p.panel2,
                    color: p.ink,
                    placeholderColor: p.dim,
                    caretColor: p.accent,
                    fontSize: 14,
                    fontFamily: r.typography.ui,
                  }}
                />
              </View>
              <Chip label="搜索" testID="music-search-submit" onPress={() => void runSearch(providerSlot())} />
            </View>

            {accts.length > 0 ? (
              <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
                {accts.map((account) => (
                  <Chip
                    label={account.loggedIn ? `${account.nickname}` : `${account.label} 未登录`}
                    selected={account.provider === currentKey}
                    testID={`music-account-${account.provider}`}
                    onPress={() => void selectAccount(providerSlot(), account)}
                  />
                ))}
              </View>
            ) : null}

            {busy ? (
              <Txt size={13} tone="muted" testID="music-status">加载中</Txt>
            ) : error() ? (
              <Txt size={13} tone="danger" testID="music-error">{error()}</Txt>
            ) : null}

            {mode === "home" && !busy && !error() ? (
              <>
                {recommended().length > 0 ? (
                  <View style={{ gap: 12 }}>
                    <Txt font="title" size={19} weight={700}>推荐歌单</Txt>
                    <Scroll horizontal style={{ width: "100%" }} contentStyle={{ flexDirection: "row", gap: 14 } as any}>
                      {recommended().map((pl) => (
                        <View
                          role="button"
                          accessibilityLabel={`打开歌单 ${pl.name}`}
                          testID={`music-playlist-${pl.id}`}
                          onPress={() => void openPlaylist(providerSlot(), pl)}
                          style={{ width: 132, gap: 7 }}
                        >
                          <Cover
                            title={pl.name}
                            artwork={pl.coverUrl || undefined}
                            size={132}
                            shape="square"
                            radius={16}
                            glyphSize={32}
                            tone={coverTone(`${pl.provider}:${pl.id}`)}
                          />
                          <Txt size={14} weight={600} numberOfLines={1}>{pl.name}</Txt>
                          <Txt size={12} tone="dim" numberOfLines={1}>{pl.trackCount} 首{pl.creator ? ` · ${pl.creator}` : ""}</Txt>
                        </View>
                      ))}
                    </Scroll>
                  </View>
                ) : null}
                {playlists().length > 0 ? (
                  <View style={{ gap: 8 }}>
                    <Txt font="title" size={19} weight={700}>歌单</Txt>
                    {playlists().map((pl) => (
                      <View
                        role="button"
                        accessibilityLabel={`打开歌单 ${pl.name}`}
                        testID={`music-playlist-row-${pl.id}`}
                        onPress={() => void openPlaylist(providerSlot(), pl)}
                        style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 6 }}
                      >
                        <Cover
                          title={pl.name}
                          artwork={pl.coverUrl || undefined}
                          size={48}
                          shape="square"
                          radius={12}
                          glyphSize={18}
                          tone={coverTone(`${pl.provider}:${pl.id}`)}
                        />
                        <View style={{ flex: 1, gap: 2 }}>
                          <Txt size={15} weight={600} numberOfLines={1}>{pl.name}</Txt>
                          <Txt size={12.5} tone="muted" numberOfLines={1}>{pl.trackCount} 首</Txt>
                        </View>
                        <Icon name="chevron-right" size={16} color={p.dim} />
                      </View>
                    ))}
                  </View>
                ) : null}
              </>
            ) : null}

            {mode === "playlist" || mode === "collection" ? (
              <View style={{ gap: 12 }}>
                <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 10 }}>
                  <Txt font="title" size={20} weight={700} numberOfLines={1} style={{ flex: 1 }} testID="music-view-title">
                    {viewTitle()}
                  </Txt>
                  <Chip
                    label="返回"
                    testID="music-collection-back"
                    onPress={() => {
                      view.set("home");
                      viewTitle.set("");
                      tracks.set([]);
                    }}
                  />
                </View>
                <MusicTrackList
                  list={tracks}
                  onPlay={(list, index) => playMediaTracks(providerSlot(), list, index, { openPlayer: true })}
                />
              </View>
            ) : null}

            {mode === "search" ? (
              <View style={{ gap: 18 }}>
                <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 10 }}>
                  <Txt font="title" size={18} weight={700} style={{ flex: 1 }} numberOfLines={1} testID="music-view-title">
                    {viewTitle()}
                  </Txt>
                  <Chip
                    label="返回"
                    testID="music-collection-back"
                    onPress={() => {
                      view.set("home");
                      viewTitle.set("");
                    }}
                  />
                </View>
                {tracks().length === 0 && artists().length === 0 && albums().length === 0 ? (
                  <Txt size={14} tone="dim" testID="music-empty">没有搜索结果</Txt>
                ) : null}
                {tracks().length > 0 ? (
                  <View style={{ gap: 6 }}>
                    <Txt size={14} weight={700} tone="soft">曲目</Txt>
                    <MusicTrackList
                      list={tracks}
                      onPlay={(list, index) => playMediaTracks(providerSlot(), list, index, { openPlayer: true })}
                    />
                  </View>
                ) : null}
                {artists().length > 0 ? (
                  <View style={{ gap: 8 }}>
                    <Txt size={14} weight={700} tone="soft">歌手</Txt>
                    <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                      {artists().map((artist) => (
                        <View
                          role="button"
                          accessibilityLabel={`打开歌手 ${artist.name}`}
                          testID={`music-artist-${encodeURIComponent(artist.id)}`}
                          onPress={() => void openArtist(providerSlot(), artist)}
                          style={{ height: 36, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
                        >
                          <Txt size={13.5} weight={600} tone="soft">{artist.name}</Txt>
                        </View>
                      ))}
                    </View>
                  </View>
                ) : null}
                {albums().length > 0 ? (
                  <View style={{ gap: 8 }}>
                    <Txt size={14} weight={700} tone="soft">专辑</Txt>
                    <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                      {albums().map((album) => (
                        <View
                          role="button"
                          accessibilityLabel={`打开专辑 ${album.name}`}
                          testID={`music-album-${encodeURIComponent(album.id)}`}
                          onPress={() => void openAlbum(providerSlot(), album)}
                          style={{ height: 36, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
                        >
                          <Txt size={13.5} weight={600} tone="soft">{album.name}</Txt>
                        </View>
                      ))}
                    </View>
                  </View>
                ) : null}
              </View>
            ) : null}
          </View>
        </Scroll>
      </View>
    );
  };
}
