// Shared types for the Android video / live caption pages.

import type { PodcastSubscription, RssItem } from "../../../content/podcast";
import type { MediaProbeSuccess } from "../../../media/video";

export type VideoSource = "episodes" | "local";

export interface VideoEpisode {
  key: string;
  sub: PodcastSubscription;
  item: RssItem;
}

export interface SubtitleLine {
  time: number;
  speaker: string;
  text: string;
  zh?: string;
}

export type SubtitlePhase = "idle" | "loading" | "ready" | "error";

export interface SubtitleState {
  phase: SubtitlePhase;
  lines: SubtitleLine[];
  error?: string;
  source?: "rss" | "track" | "none";
}

export interface LocalFrame {
  dataUrl: string;
  width: number;
  height: number;
  timeSecs: number;
}

export interface LocalVideoState {
  name: string;
  /** Host-picked cache copy path (Android `cacheFile: true`) so large files avoid the base64 bridge. */
  path?: string;
  base64?: string;
  size?: number;
  phase: "loading" | "probed" | "error";
  probe?: MediaProbeSuccess;
  error?: string;
  frame?: LocalFrame | null;
  frameLoading?: boolean;
  frameError?: string;
}
