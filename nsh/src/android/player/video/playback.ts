// Video episode playback helpers: reuse store playback, but route the video enclosure as the
// playing source (the nsh runtime has no video surface, so the video stream's audio track plays).

import {
  episodeToTrack,
  openScreen,
  playback,
  podcastSubscriptions,
  resumePlayback,
  seekTo,
  showToast,
  startTrack,
  togglePlayback,
  track,
  type Track,
} from "../../../store";
import type { PodcastSubscription, RssItem } from "../../../content/podcast";
import type { VideoEpisode } from "./types";

export function videoEpisodeKey(sub: PodcastSubscription, item: RssItem): string {
  return `${sub.id}:${item.guid}`;
}

export function videoTrackId(sub: PodcastSubscription, item: RssItem): string {
  return `episode:${sub.id}:${item.guid}`;
}

export function collectVideoEpisodes(): VideoEpisode[] {
  const out: VideoEpisode[] = [];
  for (const sub of podcastSubscriptions()) {
    for (const item of sub.items) {
      if (item.videoUrl) out.push({ key: videoEpisodeKey(sub, item), sub, item });
    }
  }
  return out;
}

/** Build the track for an item, preferring the video enclosure when present (matches old VideoController). */
export function videoTrackFor(sub: PodcastSubscription, item: RssItem): Track | null {
  const base = episodeToTrack(sub, item);
  if (!base) return null;
  const source = item.videoUrl || item.audioUrl || base.source;
  if (!source) return null;
  return { ...base, source };
}

function queueFor(ep: VideoEpisode): Track[] {
  return ep.sub.items
    .map((it) => videoTrackFor(ep.sub, it))
    .filter((t): t is Track => Boolean(t));
}

/**
 * Start (or restart) the video stream's audio in the shared player. Old `playVideo` always used
 * `videoUrl`; `fromBeginning` moves an already-active stream back to 0 without replacing it.
 */
export function playVideoEpisode(
  ep: VideoEpisode,
  opts: { openPlayer?: boolean; fromBeginning?: boolean } = {},
): boolean {
  if (!ep.item.videoUrl) {
    showToast("该单集 RSS 未提供视频流");
    return false;
  }
  const chosen = videoTrackFor(ep.sub, ep.item);
  if (!chosen) {
    showToast("该单集 RSS 未提供视频流");
    return false;
  }
  const cur = track();
  const status = playback().status;
  const same = cur?.id === chosen.id;
  if (opts.fromBeginning && same && (status === "playing" || status === "loading" || status === "paused")) {
    seekTo(0);
    if (status === "paused") resumePlayback();
    if (opts.openPlayer) openScreen("player");
    return true;
  }
  const tracks = queueFor(ep);
  const index = Math.max(0, tracks.findIndex((t) => t.id === chosen.id));
  startTrack(chosen, { queue: tracks, index, openPlayer: opts.openPlayer ?? false });
  return true;
}

/** Stage play overlay / retry: toggle an active stream, otherwise start (or restart after end/error). */
export function toggleVideoEpisode(ep: VideoEpisode): void {
  const cur = track();
  const id = videoTrackId(ep.sub, ep.item);
  if (cur?.id === id) {
    const st = playback().status;
    if (st === "error" || st === "ended" || st === "idle") {
      playVideoEpisode(ep, { openPlayer: false, fromBeginning: true });
      return;
    }
    togglePlayback();
    return;
  }
  playVideoEpisode(ep, { openPlayer: false });
}

export function retryVideoEpisode(ep: VideoEpisode): void {
  playVideoEpisode(ep, { openPlayer: false, fromBeginning: true });
}

/** Old behavior: if this episode is already current, just open the player; otherwise play and open. */
export function openPlayerForVideo(ep: VideoEpisode): void {
  const id = videoTrackId(ep.sub, ep.item);
  if (track()?.id === id && playback().status !== "error") {
    openScreen("player");
    return;
  }
  playVideoEpisode(ep, { openPlayer: true });
}

/** Seek that survives stream resolution: keeps retrying briefly while the player is still loading. */
function seekWhenReady(id: string, sec: number, tries = 0): void {
  if (track()?.id !== id) return;
  const st = playback().status;
  if (st === "error" || st === "ended" || st === "idle") return;
  seekTo(sec);
  // seekTo leaves `current` untouched when no active player exists yet; retry until it lands.
  if (Math.abs(playback().current - sec) > 0.25 && tries < 40) {
    setTimeout(() => seekWhenReady(id, sec, tries + 1), 100);
  }
}

/** Tap a subtitle cue: seek when active, otherwise start the episode then seek once mounted. */
export function jumpToVideoTime(ep: VideoEpisode, timeSecs: number): void {
  const sec = Math.max(0, timeSecs);
  const id = videoTrackId(ep.sub, ep.item);
  const cur = track();
  const st = playback().status;
  if (cur?.id === id && st !== "error" && st !== "ended" && st !== "idle") {
    if (st === "loading") {
      seekWhenReady(id, sec);
      return;
    }
    seekTo(sec);
    if (st === "paused") resumePlayback();
    return;
  }
  if (playVideoEpisode(ep, { openPlayer: false, fromBeginning: true })) {
    setTimeout(() => seekWhenReady(id, sec), 120);
  }
}
