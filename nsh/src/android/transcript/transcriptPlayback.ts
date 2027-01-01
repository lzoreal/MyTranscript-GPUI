// Android transcript playback helpers: real seek / sentence repeat wired to the shared player.

import { signal } from "nsh";
import { pausePlayback, playDemo, playback, resumePlayback, seekTo, showToast, track } from "../../store";
import type { Doc } from "../../transcript/document";
import { clockLabel } from "../../transcript/document";

export interface RepeatState {
  startSec: number;
  endSec: number;
  left: number;
}

export const repeatLoop = signal<RepeatState | null>(null);
let lastLoopAt = 0;

export function transcriptTrackReady(): boolean {
  const t = track();
  return !!t && !t.isLive;
}

/** Seek the shared player to a transcript timestamp; starts demo playback when nothing is loaded. */
export function seekToTranscriptTime(sec: number): boolean {
  const t = track();
  if (t && t.isLive) {
    showToast("直播中无法跳转");
    return false;
  }
  // 只有完全没有播放对象时才回落到演示音频；已有真实单集（即使没有 transcript 字段）
  // 必须直接 seek，不能把正在播的节目替换成演示轨。
  if (!t) {
    playDemo({ openPlayer: false });
  }
  const now = track();
  if (!now || now.isLive) return false;
  seekTo(sec);
  const st = playback().status;
  if (st !== "playing" && st !== "loading") resumePlayback();
  return true;
}

/** Legacy AppViewModel.askJump: seek to 0.4s before the hit and toast `跳到 <clockLabel>`. */
export function askJump(at: number): boolean {
  const start = Math.max(0, at - 0.4);
  if (!seekToTranscriptTime(start)) return false;
  showToast(`跳到 ${clockLabel(at)}`);
  return true;
}

export function startRepeatLine(startSec: number, endSec: number, passes = 3): void {
  if (!seekToTranscriptTime(startSec)) return;
  repeatLoop.set({ startSec, endSec: Math.max(endSec, startSec + 0.8), left: passes });
  lastLoopAt = Date.now();
  showToast(`复读当前句 ${passes} 遍`);
}

export function stopRepeat(): void {
  if (!repeatLoop()) return;
  repeatLoop.set(null);
  showToast("已停止复读");
}

export function toggleRepeatAt(sec: number, endSec: number): void {
  if (repeatLoop()) stopRepeat();
  else startRepeatLine(sec, endSec, 3);
}

/** Called from a reactive effect whenever playback position updates. */
export function tickRepeatLoop(curSec: number): void {
  const r = repeatLoop();
  if (!r) return;
  const st = playback().status;
  if (st === "playing" || st === "loading") {
    if (curSec >= r.endSec - 0.06) {
      if (Date.now() - lastLoopAt < 300) return;
      if (r.left > 1) {
        lastLoopAt = Date.now();
        repeatLoop.set({ ...r, left: r.left - 1 });
        seekTo(r.startSec);
        if (playback().status !== "playing" && playback().status !== "loading") resumePlayback();
      } else {
        // 最后一遍播完停在该句句尾（对齐旧 PlaybackRules.repeatTick 的 pause）。
        repeatLoop.set(null);
        if (playback().status === "playing" || playback().status === "loading") pausePlayback();
      }
    }
  }
}

/** Index of the cue containing `sec`, or -1 when before the first cue. */
export function activeCueIndex(doc: Doc, sec: number): number {
  const cues = doc.cues;
  if (cues.length === 0) return -1;
  if (sec + 0.05 < cues[0].t) return -1;
  let idx = 0;
  for (let i = 0; i < cues.length; i++) {
    if (cues[i].t <= sec + 0.05) idx = i;
    else break;
  }
  return idx;
}

/** Word index inside the active cue at `sec`; -1 when the cue has no timed words. */
export function activeWordIndex(cue: { words: Array<{ s: number; e: number }> }, sec: number): number {
  const words = cue.words;
  if (!words || words.length === 0) return -1;
  let idx = -1;
  for (let i = 0; i < words.length; i++) {
    if (words[i].s <= sec + 0.04) idx = i;
    else break;
  }
  return idx;
}

export function pauseOrResume(): void {
  const st = playback().status;
  if (st === "playing" || st === "loading") pausePlayback();
  else resumePlayback();
}
