// Local video file preview + audio-track playback: host picker with cacheFile path, real metadata
// probing and frame extraction through src/media/video, plus local audio playback via the shared
// player (no video surface in the nsh runtime).

import { signal } from "nsh";
import { playback, showToast, startTrack, togglePlayback, track, type Track } from "../../../store";
import { extractVideoFrame, firstVideoStream, probeMedia } from "../../../media/video";
import type { MediaInput } from "../../../media/types";
import { pickFiles } from "../../../platform/android";
import type { LocalVideoState, VideoSource } from "./types";

export const LOCAL_VIDEO_TRACK_ID = "local-video:preview";
export const LOCAL_VIDEO_MAX_BYTES = 256 * 1024 * 1024;

export const videoSource = signal<VideoSource>("episodes");
export const videoSelKey = signal<string | null>(null);
export const localVideo = signal<LocalVideoState | null>(null);

let frameSeq = 0;
let pickSeq = 0;

/** Cancel an in-flight local picker/probe (called when leaving the video page) and drop its state. */
export function invalidateLocalPick(): void {
  pickSeq++;
  if (localVideo() !== null) localVideo.set(null);
}

export function formatBytes(n: number): string {
  if (!Number.isFinite(n) || n <= 0) return "";
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
  if (n >= 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${n} B`;
}

export function mediaInputForLocal(lv: LocalVideoState): MediaInput | null {
  if (lv.path) return { kind: "file", path: lv.path };
  if (lv.base64) return { kind: "base64", base64: lv.base64, fileName: lv.name };
  return null;
}

export function localPlaybackSource(lv: LocalVideoState | null): string | null {
  if (!lv?.path) return null;
  const p = lv.path;
  return /^[a-zA-Z][a-zA-Z0-9+.-]*:/.test(p) ? p : p.startsWith("/") ? `file://${p}` : `file:${p}`;
}

export async function extractFrameForLocal(state: LocalVideoState, timeSecs?: number): Promise<void> {
  const input = mediaInputForLocal(state);
  if (!input || !state.probe) return;
  const seq = ++frameSeq;
  const dur = Math.max(0, state.probe.durationSecs || 0);
  const target =
    timeSecs !== undefined
      ? Math.max(0, Math.min(dur > 0 ? Math.max(0, dur - 0.05) : 0, timeSecs))
      : Math.min(1, Math.max(0, dur * 0.1));
  localVideo.set({ ...state, frameLoading: true, frameError: undefined });
  let frame;
  try {
    frame = await extractVideoFrame(input, target, { maxWidth: 720 });
  } catch (err) {
    frame = {
      ok: false as const,
      error: { code: "internal", message: err instanceof Error ? err.message : String(err) },
    };
  }
  const cur = localVideo();
  if (seq !== frameSeq || !cur || cur.name !== state.name || cur.phase !== "probed") return;
  if (frame.ok) {
    localVideo.set({
      ...cur,
      frame: { dataUrl: frame.dataUrl, width: frame.width, height: frame.height, timeSecs: frame.timeSecs },
      frameLoading: false,
      frameError: undefined,
    });
  } else {
    localVideo.set({ ...cur, frameLoading: false, frameError: `抽帧失败：${frame.error.message}` });
  }
}

export async function pickLocalVideo(): Promise<void> {
  const seq = ++pickSeq;
  videoSource.set("local");
  localVideo.set({ name: "", phase: "loading" });
  try {
    const files = await pickFiles({
      mimeTypes: ["video/mp4", "video/webm", "video/quicktime", "video/x-matroska"],
      maxBytes: LOCAL_VIDEO_MAX_BYTES,
      cacheFile: true,
    });
    if (seq !== pickSeq) return;
    const file = files[0];
    if (!file) {
      // Cancelled: fall back to the episode stage.
      localVideo.set(null);
      videoSource.set("episodes");
      return;
    }
    if (file.tooLarge) {
      localVideo.set({ name: file.name, phase: "error", error: "文件超过 256 MB，未读取" });
      return;
    }
    if (file.error) {
      localVideo.set({ name: file.name, phase: "error", error: `读取文件失败：${file.error}` });
      return;
    }
    const storedPath = file.path && !file.path.startsWith("content://") ? file.path : undefined;
    if (!storedPath && !file.base64) {
      localVideo.set({
        name: file.name,
        size: file.size,
        phase: "error",
        error: "文件选择器没有返回文件路径或字节，无法探测视频",
      });
      return;
    }
    const input: MediaInput = storedPath
      ? { kind: "file", path: storedPath }
      : { kind: "base64", base64: file.base64 as string, fileName: file.name };
    const probe = await probeMedia(input);
    if (seq !== pickSeq) return;
    if (!probe.ok) {
      localVideo.set({
        name: file.name,
        size: file.size,
        phase: "error",
        error: `媒体探测失败：${probe.error.message}`,
      });
      return;
    }
    const state: LocalVideoState = {
      name: file.name,
      path: storedPath,
      base64: storedPath ? undefined : file.base64,
      size: file.size ?? probe.sizeBytes,
      phase: "probed",
      probe,
    };
    localVideo.set(state);
    if (firstVideoStream(probe)) {
      if (seq === pickSeq) await extractFrameForLocal(state);
    } else {
      localVideo.set({ ...state, frame: null, frameError: undefined });
    }
  } catch (err) {
    if (seq !== pickSeq) return;
    localVideo.set({
      name: "",
      phase: "error",
      error: `读取视频失败：${err instanceof Error ? err.message : String(err)}`,
    });
  }
}

export function retryLocalFrame(): void {
  const cur = localVideo();
  if (!cur || cur.phase !== "probed") return;
  void extractFrameForLocal(cur, cur.frame ? cur.frame.timeSecs : undefined);
}

export function previewLocalFrameAt(fraction: number): void {
  const cur = localVideo();
  if (!cur || cur.phase !== "probed" || !cur.probe) return;
  const dur = cur.probe.durationSecs || 0;
  if (!(dur > 0)) return;
  const f = Math.max(0, Math.min(1, fraction));
  void extractFrameForLocal(cur, f * dur);
}

export function localTrackFor(lv: LocalVideoState): Track | null {
  const source = localPlaybackSource(lv);
  if (!source) return null;
  return {
    id: LOCAL_VIDEO_TRACK_ID,
    kind: "podcast",
    title: lv.name,
    subtitle: "本地文件",
    source,
    artwork: lv.frame?.dataUrl,
    isLive: false,
    durationSec: lv.probe?.durationSecs || undefined,
  };
}

export function playLocalVideoFile(): boolean {
  const lv = localVideo();
  if (!lv || lv.phase !== "probed") {
    showToast("先选择一个本地视频文件");
    return false;
  }
  const t = localTrackFor(lv);
  if (!t) {
    showToast("当前文件缺少本地路径，无法播放音轨");
    return false;
  }
  startTrack(t, { queue: [t], index: 0, openPlayer: false });
  return true;
}

export function toggleLocalPlayback(): void {
  const lv = localVideo();
  if (!lv || lv.phase !== "probed") {
    showToast("先选择一个本地视频文件");
    return;
  }
  if (track()?.id === LOCAL_VIDEO_TRACK_ID) {
    const st = playback().status;
    if (st === "error" || st === "ended" || st === "idle") {
      playLocalVideoFile();
      return;
    }
    togglePlayback();
    return;
  }
  playLocalVideoFile();
}

export function localPlaybackLabel(): string {
  if (track()?.id !== LOCAL_VIDEO_TRACK_ID) return "播放音轨";
  switch (playback().status) {
    case "loading":
    case "playing":
      return "暂停";
    case "paused":
      return "继续";
    case "ended":
      return "重播音轨";
    case "error":
      return "重试音轨";
    default:
      return "播放音轨";
  }
}
