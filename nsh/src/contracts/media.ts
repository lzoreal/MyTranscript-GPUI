// Cross-stream media provider contract. The host music page, playback bridge
// and plugin adapter only communicate through this interface; concrete
// third-party sources live behind adapter implementations registered here.

import { signal } from "nsh";

export interface MediaAccount {
  provider: string;
  label: string;
  loggedIn: boolean;
  uid: string;
  nickname: string;
  avatarUrl: string;
}

export interface MediaPlaylist {
  id: string;
  provider: string;
  name: string;
  coverUrl: string;
  trackCount: number;
  creator: string;
}

export interface MediaArtist {
  id: string;
  provider: string;
  name: string;
  coverUrl?: string;
  alias?: string;
  trackCount?: number;
  albumCount?: number;
}

export interface MediaAlbum {
  id: string;
  provider: string;
  name: string;
  coverUrl?: string;
  artist?: string;
  artistId?: string;
  trackCount?: number;
  publishYear?: number;
}

export interface MediaTrack {
  id: string;
  provider: string;
  source: string;
  title: string;
  artist: string;
  album: string;
  coverUrl: string;
  duration: number;
  info?: Record<string, unknown>;
}

export interface MediaSearchAll {
  tracks: MediaTrack[];
  artists: MediaArtist[];
  albums: MediaAlbum[];
}

export interface MediaQr {
  provider: string;
  imageUrl: string;
  imageData: string;
  tip: string;
  key?: string;
}

export interface MediaPoll {
  state: string;
  message: string;
}

/**
 * Host-facing media provider contract (mirrors Android MediaProvider.kt).
 * Methods are async so a plugin/CLI adapter can answer without blocking UI.
 */
export interface MediaProvider {
  readonly id: string;
  readonly revision: number;
  available(): boolean;
  refresh(): Promise<void>;
  accounts(): Promise<MediaAccount[]>;
  loginQr(provider: string): Promise<MediaQr>;
  loginPoll(provider: string, key?: string): Promise<MediaPoll>;
  logout(provider: string): Promise<void>;
  playlists(provider: string): Promise<MediaPlaylist[]>;
  recommended(provider: string): Promise<MediaPlaylist[]>;
  playlistTracks(provider: string, id: string): Promise<MediaTrack[]>;
  search(provider: string, query: string): Promise<MediaTrack[]>;
  searchAll(query: string): Promise<MediaSearchAll>;
  artistTracks(provider: string, id: string): Promise<MediaTrack[]>;
  albumTracks(provider: string, id: string): Promise<MediaTrack[]>;
  lyrics(track: MediaTrack): Promise<string>;
  resolveStream(track: MediaTrack): Promise<string>;
}

export const unavailableMediaProvider: MediaProvider = {
  id: "none",
  revision: 0,
  available: () => false,
  async refresh() {},
  async accounts() {
    return [];
  },
  async loginQr() {
    throw new Error("音源不可用");
  },
  async loginPoll() {
    return { state: "error", message: "音源不可用" };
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
    return { tracks: [], artists: [], albums: [] };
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
    throw new Error("音源不可用");
  },
};

/** Reactive provider slot: composition root installs the active adapter. */
export const activeMediaProvider = signal<MediaProvider | null>(null);

export function installMediaProvider(provider: MediaProvider): void {
  activeMediaProvider.set(provider);
}

export function uninstallMediaProvider(id?: string): void {
  const current = activeMediaProvider();
  if (!current) return;
  if (id && current.id !== id) return;
  activeMediaProvider.set(null);
}

export function hasInstalledMediaProvider(): boolean {
  return activeMediaProvider() !== null;
}

export function currentMediaProvider(): MediaProvider {
  return activeMediaProvider() ?? unavailableMediaProvider;
}

export function mediaTrackKey(track: MediaTrack): string {
  return `${track.provider}:${track.id}`;
}

export function mediaArtistKey(artist: MediaArtist): string {
  return `${artist.provider}:${artist.id}`;
}

export function mediaAlbumKey(album: MediaAlbum): string {
  return `${album.provider}:${album.id}`;
}
