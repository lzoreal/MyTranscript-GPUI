import { Scroll, View, computed, effect, signal } from "nsh";
import { Input } from "nsh/base";
import {
  activeMediaProvider,
  mediaTrackKey,
  unavailableMediaProvider,
  type MediaAccount,
  type MediaAlbum,
  type MediaArtist,
  type MediaPlaylist,
  type MediaProvider,
  type MediaTrack,
} from "../../contracts/media";
import {
  cycleRepeat,
  goBack,
  openScreen,
  playMediaTracks,
  repeat,
  resolvedTheme,
  screen,
  shuffle,
  tab,
  togglePlayback,
  toggleShuffle,
  track,
} from "../../store";
import { Chip, Cover, Txt } from "../../ui";
import { musicAvailability } from "./adapters";
import {
  CircleButton,
  EmptyState,
  HorizontalRail,
  PillButton,
  PlaylistRow,
  PlaylistTile,
  SectionHeader,
  StatusLine,
  TopBar,
  TrackRow,
} from "./components";

type MusicView = "home" | "playlist" | "search" | "collection";

export function AndroidMusicHomePage() {
  const providerSlot = computed<MediaProvider>(() => activeMediaProvider() ?? unavailableMediaProvider);
  const loading = signal(false);
  const error = signal<string | null>(null);
  const accounts = signal<MediaAccount[]>([]);
  const providerKey = signal("");
  const recommended = signal<MediaPlaylist[]>([]);
  const playlists = signal<MediaPlaylist[]>([]);
  const view = signal<MusicView>("home");
  const viewTitle = signal("");
  const viewCover = signal("");
  const viewCreator = signal("");
  const tracks = signal<MediaTrack[]>([]);
  const artists = signal<MediaArtist[]>([]);
  const albums = signal<MediaAlbum[]>([]);
  const query = signal("");
  let requestSeq = 0;

  async function loadHome(provider: MediaProvider) {
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    view.set("home");
    viewTitle.set("");
    viewCover.set("");
    viewCreator.set("");
    tracks.set([]);
    artists.set([]);
    albums.set([]);
    try {
      if (!musicAvailability().available || !provider.available()) {
        accounts.set([]);
        recommended.set([]);
        playlists.set([]);
        if (musicAvailability().available) error.set("音源不可用");
        return;
      }
      const accountList = await provider.accounts();
      if (seq !== requestSeq) return;
      accounts.set(accountList);
      let key = providerKey();
      if (!accountList.some((a) => a.provider === key)) {
        key = accountList.find((a) => a.loggedIn)?.provider ?? accountList[0]?.provider ?? "";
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
    viewTitle.set("");
    viewCover.set("");
    viewCreator.set("");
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

  async function openPlaylist(provider: MediaProvider, playlist: MediaPlaylist) {
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    try {
      const list = await provider.playlistTracks(playlist.provider, playlist.id);
      if (seq !== requestSeq) return;
      viewTitle.set(playlist.name);
      viewCover.set(playlist.coverUrl || "");
      viewCreator.set([playlist.creator, `${playlist.trackCount} 首`].filter(Boolean).join(" · "));
      tracks.set(list);
      artists.set([]);
      albums.set([]);
      view.set("playlist");
    } catch (err) {
      if (seq !== requestSeq) return;
      error.set(err instanceof Error ? err.message : "歌单加载失败");
    } finally {
      if (seq === requestSeq) loading.set(false);
    }
  }

  async function runSearch(provider: MediaProvider) {
    const q = query().trim();
    if (!q) return;
    const seq = ++requestSeq;
    loading.set(true);
    error.set(null);
    try {
      const result = await provider.searchAll(q);
      if (seq !== requestSeq) return;
      tracks.set(result.tracks);
      artists.set(result.artists);
      albums.set(result.albums);
      viewTitle.set(`搜索 ${q}`);
      viewCover.set("");
      viewCreator.set("");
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
      viewCover.set(artist.coverUrl || "");
      viewCreator.set("歌手");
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
      viewCover.set(album.coverUrl || "");
      viewCreator.set([album.artist, album.publishYear ? String(album.publishYear) : ""].filter(Boolean).join(" · ") || "专辑");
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

  function backToHome() {
    view.set("home");
    viewTitle.set("");
    viewCover.set("");
    viewCreator.set("");
    tracks.set([]);
    artists.set([]);
    albums.set([]);
  }

  effect(() => {
    const provider = providerSlot();
    const availability = musicAvailability();
    let cancelled = false;
    queueMicrotask(() => {
      if (cancelled) return;
      if (!availability.available) {
        requestSeq++;
        loading.set(false);
        error.set(null);
        accounts.set([]);
        recommended.set([]);
        playlists.set([]);
        tracks.set([]);
        view.set("home");
        return;
      }
      void loadHome(provider);
    });
    return () => {
      cancelled = true;
      requestSeq++;
    };
  });

  function activeTrackId(provider: MediaProvider, mt: MediaTrack): string {
    return `music:${provider.id}:${mediaTrackKey(mt)}`;
  }

  function TrackList(props: { list: MediaTrack[]; provider: MediaProvider }) {
    return () => {
      const current = track();
      if (props.list.length === 0) {
        return <StatusLine text="没有曲目" testID="music-tracks-empty" />;
      }
      return (
        <View style={{ gap: 2 }}>
          {props.list.map((mt, index) => {
            const active = current?.id === activeTrackId(props.provider, mt);
            return (
              <TrackRow
                track={mt}
                active={active}
                testID={`music-track-${mt.provider}-${mt.id}`}
                onPress={() => {
                  if (active) togglePlayback();
                  else playMediaTracks(props.provider, props.list, index, { openPlayer: true });
                }}
              />
            );
          })}
        </View>
      );
    };
  }

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const availability = musicAvailability();
    // As a bottom-dock destination the music page is a first-level tab (top-bar "我的", no back arrow);
    // opened from a home entry (`openScreen("music")`) it keeps the standalone back top bar.
    const asTab = screen() === "main" && tab() === "music";
    if (!availability.available) {
      const noPlugin = availability.reason === "no-plugin";
      return (
        <View testID="android-music-page" style={{ flex: 1 }}>
          <View style={{ paddingHorizontal: 16, paddingTop: 6 }}>
            <TopBar
              mode={asTab ? "me" : "back"}
              title="音乐"
              onBack={asTab ? undefined : goBack}
              testID="android-music-topbar"
            />
          </View>
          <EmptyState
            title={noPlugin ? "未启用音乐插件" : "音乐音源不可用"}
            actionLabel="插件管理"
            onAction={() => openScreen("android-plugin-management")}
            testID="android-music-unavailable"
          />
        </View>
      );
    }
    const provider = providerSlot();
    const mode = view();
    const busy = loading();
    const currentKey = providerKey();
    const currentTrack = track();
    const accts = accounts();
    const trackList = tracks();
    const canPlayAll = trackList.length > 0;
    const repeatLabel = repeat() === "off" ? "顺序播放" : repeat() === "all" ? "列表循环" : "单曲循环";

    return (
      <View testID="android-music-page" style={{ flex: 1 }}>
        <View style={{ paddingHorizontal: 16, paddingTop: 6 }}>
          <TopBar
            mode={asTab ? "me" : "back"}
            title="音乐"
            onBack={asTab ? undefined : goBack}
            testID="android-music-topbar"
            right={<CircleButton icon="settings" label="设置" testID="android-music-settings" onPress={() => openScreen("android-settings")} />}
          />
        </View>
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", paddingHorizontal: 16, paddingTop: 6, paddingBottom: 170, gap: 16 }}>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <View style={{ flex: 1 }}>
                <Input
                  testID="music-search"
                  value={query()}
                  placeholder="搜索曲目、歌手、专辑"
                  onChange={(e: { value: string }) => query.set(e.value)}
                  onSubmit={() => void runSearch(provider)}
                  style={{
                    height: 44,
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
              <View
                role="button"
                accessibilityLabel="搜索"
                testID="music-search-submit"
                onPress={() => void runSearch(provider)}
                style={{ height: 44, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}
              >
                <Txt size={13.5} weight={600} color={p.on_accent}>
                  搜索
                </Txt>
              </View>
            </View>

            {accts.length > 0 ? (
              <Scroll horizontal style={{ width: "100%", flexGrow: 0, flexShrink: 0 }} contentStyle={{ flexDirection: "row", gap: 8, alignItems: "center" } as any}>
                {accts.map((account) => (
                  <Chip
                    label={account.loggedIn ? account.nickname : `${account.label} 未登录`}
                    selected={account.provider === currentKey}
                    testID={`music-account-${account.provider}`}
                    onPress={() => void selectAccount(provider, account)}
                  />
                ))}
              </Scroll>
            ) : null}

            {busy ? (
              <StatusLine text="加载中" testID="music-status" />
            ) : error() ? (
              <StatusLine text={error() || "加载失败"} tone="danger" testID="music-error" />
            ) : null}

            {mode === "home" && !busy && !error() ? (
              <>
                {recommended().length === 0 && playlists().length === 0 ? (
                  <EmptyState title="暂无歌单" testID="android-music-empty-home" />
                ) : null}
                {recommended().length > 0 ? (
                  <View style={{ gap: 8 }}>
                    <SectionHeader title="推荐歌单" />
                    <HorizontalRail testID="music-recommended-rail">
                      {recommended().map((pl) => (
                        <PlaylistTile
                          playlist={pl}
                          testID={`music-playlist-${pl.id}`}
                          onPress={() => void openPlaylist(provider, pl)}
                        />
                      ))}
                    </HorizontalRail>
                  </View>
                ) : null}
                {playlists().length > 0 ? (
                  <View style={{ gap: 2 }}>
                    <SectionHeader title="歌单" />
                    {playlists().map((pl) => (
                      <PlaylistRow
                        playlist={pl}
                        testID={`music-playlist-row-${pl.id}`}
                        onPress={() => void openPlaylist(provider, pl)}
                      />
                    ))}
                  </View>
                ) : null}
              </>
            ) : null}

            {mode === "playlist" || mode === "collection" ? (
              <View style={{ gap: 14 }}>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
                  <PillButton label="返回" testID="music-collection-back" onPress={backToHome} />
                  <Txt size={13} tone="muted" style={{ flex: 1 }} numberOfLines={1} testID="music-view-title">
                    {viewTitle()}
                  </Txt>
                </View>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 14 }}>
                  <Cover
                    title={viewTitle()}
                    artwork={viewCover() || undefined}
                    size={96}
                    shape="square"
                    radius={18}
                    glyphSize={30}
                    tone={p.panel2}
                  />
                  <View style={{ flex: 1, gap: 4 }}>
                    <Txt font="title" size={20} weight={700} numberOfLines={2} leading={26}>
                      {viewTitle()}
                    </Txt>
                    {viewCreator() ? (
                      <Txt size={12.5} tone="muted" numberOfLines={1}>
                        {viewCreator()}
                      </Txt>
                    ) : null}
                  </View>
                </View>
                <View style={{ flexDirection: "row", alignItems: "center", flexWrap: "wrap", gap: 8 }}>
                  <PillButton
                    label="播放全部"
                    variant="primary"
                    testID="music-play-all"
                    disabled={!canPlayAll}
                    onPress={() => {
                      if (canPlayAll) playMediaTracks(provider, trackList, 0, { openPlayer: true });
                    }}
                  />
                  <PillButton
                    label={shuffle() ? "随机开启" : "随机播放"}
                    variant={shuffle() ? "primary" : "soft"}
                    testID="music-shuffle"
                    onPress={toggleShuffle}
                  />
                  <PillButton label={repeatLabel} testID="music-repeat" onPress={cycleRepeat} />
                </View>
                {trackList.length > 0 && currentTrack?.providerId === provider.id ? (
                  <Txt size={12.5} tone="muted" numberOfLines={1}>
                    正在播放 · {currentTrack.title}
                  </Txt>
                ) : null}
                <TrackList list={trackList} provider={provider} />
              </View>
            ) : null}

            {mode === "search" ? (
              <View style={{ gap: 14 }}>
                <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
                  <PillButton label="返回" testID="music-collection-back" onPress={backToHome} />
                  <Txt font="title" size={18} weight={700} numberOfLines={1} style={{ flex: 1 }} testID="music-view-title">
                    {viewTitle()}
                  </Txt>
                </View>
                {trackList.length === 0 && artists().length === 0 && albums().length === 0 ? (
                  <EmptyState title="没有搜索结果" testID="music-empty" />
                ) : null}
                {trackList.length > 0 ? (
                  <View style={{ gap: 4 }}>
                    <SectionHeader title={`曲目 ${trackList.length}`} />
                    <TrackList list={trackList} provider={provider} />
                  </View>
                ) : null}
                {artists().length > 0 ? (
                  <View style={{ gap: 8 }}>
                    <Txt size={14} weight={700} tone="soft">
                      歌手
                    </Txt>
                    <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                      {artists().map((artist) => (
                        <View
                          role="button"
                          accessibilityLabel={`打开歌手 ${artist.name}`}
                          testID={`music-artist-${encodeURIComponent(artist.id)}`}
                          onPress={() => void openArtist(provider, artist)}
                          style={{ height: 34, paddingHorizontal: 13, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
                        >
                          <Txt size={13} weight={600} tone="soft">
                            {artist.name}
                          </Txt>
                        </View>
                      ))}
                    </View>
                  </View>
                ) : null}
                {albums().length > 0 ? (
                  <View style={{ gap: 8 }}>
                    <Txt size={14} weight={700} tone="soft">
                      专辑
                    </Txt>
                    <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                      {albums().map((album) => (
                        <View
                          role="button"
                          accessibilityLabel={`打开专辑 ${album.name}`}
                          testID={`music-album-${encodeURIComponent(album.id)}`}
                          onPress={() => void openAlbum(provider, album)}
                          style={{ height: 34, paddingHorizontal: 13, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
                        >
                          <Txt size={13} weight={600} tone="soft">
                            {album.name}
                          </Txt>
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
