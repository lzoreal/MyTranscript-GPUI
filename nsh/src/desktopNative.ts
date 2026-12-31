// Contract and adapter for Windows desktop integrations that nsh 0.12 does not
// expose itself: mounting a surface behind desktop icons (WorkerW) and the
// SMTC extras nsh's MediaSession lacks (timeline, artwork, seek/next/previous).
//
// nsh 0.12 ships none of these APIs, so without an installed native bridge
// every call here is an explicit no-op that reports `supported: false` and a
// reason. A future nsh native module (or the Rust host) can call
// `installDesktopNativeBridge` with a real bridge; nothing here pretends the
// feature already works.

export const DESKTOP_WALLPAPER_GAP_REASON =
  "nsh 0.12 未提供桌面 WorkerW 挂载接口：无法取得 nsh 窗口的原生 HWND，也不能把画面挂到桌面图标层之后";

export interface DesktopWallpaperRequest {
  /** The nsh window whose content should sit behind desktop icons. */
  windowId: string;
  /** Let the wallpaper receive pointer input (off = click-through, like desktop icons). */
  interactive?: boolean;
}

export interface DesktopWallpaperResult {
  ok: boolean;
  supported: boolean;
  reason?: string;
}

/** What the optional native bridge receives for SMTC beyond nsh MediaSession's title/artist/album/play-pause. */
export interface DesktopSmtcState {
  title: string;
  artist: string | null;
  album: string | null;
  artworkUrl: string | null;
  durationSec: number | null;
  positionSec: number | null;
  playing: boolean;
}

export interface DesktopNativeBridge {
  name: string;
  /** Embed a window/surface under the Windows desktop WorkerW layer. */
  attachWallpaper?(
    request: DesktopWallpaperRequest,
  ): Promise<{ ok: boolean; reason?: string }> | { ok: boolean; reason?: string };
  /** Remove the wallpaper surface (restores the previous desktop background). */
  detachWallpaper?(): Promise<void> | void;
  /** Publish timeline/artwork to Windows SMTC; called with null when playback stops. */
  syncSmtc?(state: DesktopSmtcState | null): void;
}

export interface DesktopNativeCapabilities {
  bridge: string | null;
  wallpaper: boolean;
  smtcExtras: boolean;
}

export interface MediaMetadataPlain {
  title: string;
  artist?: string;
  album?: string;
}

export interface SmtcTrackInfo {
  title: string;
  subtitle?: string | null;
  isLive?: boolean;
}

export interface SmtcPlaybackInfo {
  status: string;
  current: number;
  duration: number;
}

let bridge: DesktopNativeBridge | null = null;
let lastSmtcKey: string | null = null;

export function installDesktopNativeBridge(next: DesktopNativeBridge | null): void {
  bridge = next;
  lastSmtcKey = null;
}

export function currentDesktopNativeBridge(): DesktopNativeBridge | null {
  return bridge;
}

export function desktopNativeCapabilities(): DesktopNativeCapabilities {
  return {
    bridge: bridge ? bridge.name : null,
    wallpaper: Boolean(bridge && bridge.attachWallpaper),
    smtcExtras: Boolean(bridge && bridge.syncSmtc),
  };
}

function errorMessage(err: unknown): string {
  if (err && typeof err === "object" && "message" in err && typeof (err as { message?: unknown }).message === "string") {
    const msg = (err as { message: string }).message.trim();
    if (msg) return msg;
  }
  const text = String(err ?? "").trim();
  return text || "未知错误";
}

/** Mount a window behind the desktop icons. No bridge → `supported: false` with the gap reason. */
export async function attachDesktopWallpaper(request: DesktopWallpaperRequest): Promise<DesktopWallpaperResult> {
  const owner = bridge;
  const fn = owner?.attachWallpaper;
  if (!owner || !fn) return { ok: false, supported: false, reason: DESKTOP_WALLPAPER_GAP_REASON };
  try {
    const result = await fn.call(owner, request);
    if (result && result.ok) return { ok: true, supported: true };
    return { ok: false, supported: true, reason: (result && result.reason) || "桌面壁纸挂载失败" };
  } catch (err) {
    return { ok: false, supported: true, reason: errorMessage(err) };
  }
}

export async function detachDesktopWallpaper(): Promise<boolean> {
  const owner = bridge;
  const fn = owner?.detachWallpaper;
  if (!owner || !fn) return false;
  try {
    await fn.call(owner);
    return true;
  } catch {
    return false;
  }
}

/**
 * Forward timeline/artwork to a native bridge when one exists. Position is
 * deduplicated to whole seconds so a 250ms playback tick does not spam IPC.
 */
export function syncDesktopSmtc(state: DesktopSmtcState | null): boolean {
  const owner = bridge;
  const fn = owner?.syncSmtc;
  if (!owner || !fn) {
    lastSmtcKey = null;
    return false;
  }
  const key = state
    ? JSON.stringify([
        state.title,
        state.artist,
        state.album,
        state.artworkUrl,
        state.durationSec,
        state.positionSec === null ? null : Math.round(state.positionSec),
        state.playing,
      ])
    : "none";
  if (key === lastSmtcKey) return true;
  lastSmtcKey = key;
  try {
    fn.call(owner, state);
    return true;
  } catch {
    return false;
  }
}

/** MediaMetadata for nsh MediaSession (real Windows SMTC title/artist). Album is omitted: Track has no album field. */
export function mediaMetadataForTrack(track: SmtcTrackInfo | null | undefined): MediaMetadataPlain | null {
  if (!track) return null;
  const title = (track.title || "").trim();
  if (!title) return null;
  const subtitle = (track.subtitle || "").trim();
  return subtitle ? { title, artist: subtitle } : { title };
}

/** Timeline/artwork state for the optional SMTC extras bridge; null when nothing is loaded. */
export function desktopSmtcStateFor(
  track: SmtcTrackInfo | null | undefined,
  playback: SmtcPlaybackInfo,
): DesktopSmtcState | null {
  if (!track) return null;
  const title = (track.title || "").trim();
  if (!title) return null;
  const subtitle = (track.subtitle || "").trim();
  const live = Boolean(track.isLive) || !Number.isFinite(playback.duration) || playback.duration <= 0;
  return {
    title,
    artist: subtitle || null,
    album: null,
    artworkUrl: null,
    durationSec: live ? null : playback.duration,
    positionSec: live ? null : Math.max(0, playback.current),
    playing: playback.status === "playing" || playback.status === "loading",
  };
}
