// Local mock media provider for the host music page. It intentionally serves
// only built-in demo audio and fictional metadata: no third-party source is
// hardcoded here. Real adapters replace it via installMediaProvider().

import demoAudioUrl from "../../assets/night-flight.mp3";
import { DEMO_LYRICS } from "../data/content";
import type {
  MediaAccount,
  MediaAlbum,
  MediaArtist,
  MediaPlaylist,
  MediaProvider,
  MediaQr,
  MediaSearchAll,
  MediaTrack,
} from "../contracts/media";

const PROVIDER = "demo";

const TRACKS: MediaTrack[] = [
  {
    id: "night-flight",
    provider: PROVIDER,
    source: "mock",
    title: "夜航",
    artist: "MyTranscript Studio",
    album: "内置示例",
    coverUrl: "",
    duration: 28,
  },
  {
    id: "rain-window",
    provider: PROVIDER,
    source: "mock",
    title: "雨窗",
    artist: "白噪计划",
    album: "深夜白噪",
    coverUrl: "",
    duration: 180,
  },
  {
    id: "paper-moon",
    provider: PROVIDER,
    source: "mock",
    title: "纸月亮",
    artist: "远岸",
    album: "慢歌集",
    coverUrl: "",
    duration: 210,
  },
  {
    id: "focus-pulse",
    provider: PROVIDER,
    source: "mock",
    title: "专注脉冲",
    artist: "节拍实验室",
    album: "工作流",
    coverUrl: "",
    duration: 150,
  },
];

const PLAYLISTS: MediaPlaylist[] = [
  {
    id: "pl-night",
    provider: PROVIDER,
    name: "夜航精选",
    coverUrl: "",
    trackCount: 3,
    creator: "示例歌单",
  },
  {
    id: "pl-focus",
    provider: PROVIDER,
    name: "专注时段",
    coverUrl: "",
    trackCount: 2,
    creator: "示例歌单",
  },
];

const PLAYLIST_TRACKS: Record<string, string[]> = {
  "pl-night": ["night-flight", "rain-window", "paper-moon"],
  "pl-focus": ["focus-pulse", "rain-window"],
};

function artistName(name: string): string {
  return name;
}

function albumsFromTracks(tracks: MediaTrack[]): MediaAlbum[] {
  const map = new Map<string, MediaAlbum>();
  for (const track of tracks) {
    if (!track.album) continue;
    const existing = map.get(track.album);
    if (existing) {
      existing.trackCount = (existing.trackCount ?? 0) + 1;
    } else {
      map.set(track.album, {
        id: track.album,
        provider: PROVIDER,
        name: track.album,
        coverUrl: track.coverUrl,
        artist: track.artist,
        artistId: artistName(track.artist),
        trackCount: 1,
      });
    }
  }
  return Array.from(map.values());
}

function artistsFromTracks(tracks: MediaTrack[]): MediaArtist[] {
  const map = new Map<string, MediaArtist>();
  for (const track of tracks) {
    if (!track.artist) continue;
    const existing = map.get(track.artist);
    if (existing) existing.trackCount = (existing.trackCount ?? 0) + 1;
    else {
      map.set(track.artist, {
        id: artistName(track.artist),
        provider: PROVIDER,
        name: track.artist,
        coverUrl: "",
        trackCount: 1,
        albumCount: 0,
      });
    }
  }
  for (const artist of map.values()) {
    artist.albumCount = albumsFromTracks(tracks.filter((t) => t.artist === artist.name)).length;
  }
  return Array.from(map.values());
}

function lrcForTrack(track: MediaTrack): string {
  if (track.id !== "night-flight") return "";
  return DEMO_LYRICS.map((line) => {
    const minutes = Math.floor(line.time / 60);
    const seconds = Math.floor(line.time % 60);
    const frac = Math.round((line.time - Math.floor(line.time)) * 100);
    return `[${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}.${String(frac).padStart(2, "0")}]${line.text}`;
  }).join("\n");
}

export class MockMediaProvider implements MediaProvider {
  readonly id = "mock";
  readonly revision = 1;
  private loggedIn = true;

  available(): boolean {
    return true;
  }

  async refresh(): Promise<void> {
    /* local demo data is always current */
  }

  async accounts(): Promise<MediaAccount[]> {
    return [
      {
        provider: PROVIDER,
        label: "示例音源",
        loggedIn: this.loggedIn,
        uid: "demo-user",
        nickname: this.loggedIn ? "本地试听" : "未登录",
        avatarUrl: "",
      },
    ];
  }

  async loginQr(provider: string): Promise<MediaQr> {
    return {
      provider: provider || PROVIDER,
      imageUrl: "",
      imageData: "",
      tip: "示例音源无需扫码",
      key: "demo-login",
    };
  }

  async loginPoll(provider: string, key?: string): Promise<{ state: string; message: string }> {
    if (key !== "demo-login") return { state: "error", message: "登录已失效" };
    this.loggedIn = true;
    return { state: "confirmed", message: "已登录" };
  }

  async logout(_provider: string): Promise<void> {
    this.loggedIn = false;
  }

  async playlists(provider: string): Promise<MediaPlaylist[]> {
    if (provider && provider !== PROVIDER) return [];
    return PLAYLISTS.slice();
  }

  async recommended(provider: string): Promise<MediaPlaylist[]> {
    return this.playlists(provider);
  }

  async playlistTracks(provider: string, id: string): Promise<MediaTrack[]> {
    if (provider && provider !== PROVIDER) return [];
    const ids = PLAYLIST_TRACKS[id] ?? [];
    return ids
      .map((trackId) => TRACKS.find((t) => t.id === trackId))
      .filter((t): t is MediaTrack => Boolean(t));
  }

  async search(provider: string, query: string): Promise<MediaTrack[]> {
    if (provider && provider !== PROVIDER) return [];
    const q = query.trim().toLowerCase();
    if (!q) return [];
    return TRACKS.filter((track) =>
      [track.title, track.artist, track.album].some((field) => field.toLowerCase().includes(q)),
    );
  }

  async searchAll(query: string): Promise<MediaSearchAll> {
    const q = query.trim().toLowerCase();
    const tracks = q
      ? TRACKS.filter((track) => [track.title, track.artist, track.album].some((f) => f.toLowerCase().includes(q)))
      : TRACKS.slice();
    const artists = artistsFromTracks(TRACKS).filter((a) => !q || a.name.toLowerCase().includes(q));
    const albums = albumsFromTracks(TRACKS).filter((a) => !q || a.name.toLowerCase().includes(q) || (a.artist ?? "").toLowerCase().includes(q));
    return { tracks, artists, albums };
  }

  async artistTracks(provider: string, id: string): Promise<MediaTrack[]> {
    if (provider && provider !== PROVIDER) return [];
    return TRACKS.filter((track) => track.artist === id);
  }

  async albumTracks(provider: string, id: string): Promise<MediaTrack[]> {
    if (provider && provider !== PROVIDER) return [];
    return TRACKS.filter((track) => track.album === id);
  }

  async lyrics(track: MediaTrack): Promise<string> {
    return lrcForTrack(track);
  }

  async resolveStream(track: MediaTrack): Promise<string> {
    if (track.provider !== PROVIDER || !TRACKS.some((t) => t.id === track.id)) {
      throw new Error("未找到可播放的音源");
    }
    return demoAudioUrl;
  }
}

export const mockMediaProvider = new MockMediaProvider();
