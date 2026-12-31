// Playback-driven desktop actions shared by global shortcuts, menu items and
// the player's transcript chips: mark the current moment and capture the
// current sentence into the existing study excerpt book.
//
// Excerpts come from the playing track's transcript (podcasts/demo), else its
// lyrics; `摘录当前句` falls back to the existing AI/转写稿 excerpt path when
// nothing is playing.

import { playback, showToast, track, type Track } from "./store";
import { captureExcerpt, type Excerpt } from "./study/excerpts";
import {
  captureLineExcerpt,
  commitExcerpts,
  excerptStore,
  findCurrentLineIndex,
  transcriptDoc,
} from "./ai/state";
import { clockLabel } from "./transcript/document";
import { cueIndexAtTime, sentenceCuesFor, type SentenceSource } from "./desktop/captions";

function sourceForTrack(t: Track): SentenceSource | null {
  return sentenceCuesFor(t, {
    episodeId: t.id,
    episodeTitle: t.title,
    show: t.subtitle || "MyTranscript",
  });
}

function commitCapture(source: SentenceSource, idx: number): { excerpt: Excerpt | null; added: boolean } {
  const ex = captureExcerpt(source.meta, source.cues, idx, Date.now());
  if (!ex) return { excerpt: null, added: false };
  const store = excerptStore();
  if (!store.add(ex)) return { excerpt: ex, added: false };
  commitExcerpts(store);
  return { excerpt: ex, added: true };
}

function noCaptionMessage(t: Track): string {
  return t.isLive || t.kind === "radio" ? "直播电台暂无转写字幕" : "当前内容没有转写字幕";
}

/** Excerpt a specific transcript line of a track (the player's per-line 摘录 chip). */
export function captureTrackLineExcerpt(t: Track, lineIdx: number): Excerpt | null {
  const source = sourceForTrack(t);
  if (!source) {
    showToast("当前内容没有转写字幕");
    return null;
  }
  const result = commitCapture(source, lineIdx);
  showToast(result.added ? "已加入摘录" : "已在摘录中");
  return result.added ? result.excerpt : null;
}

/** Ctrl+Alt+M / 播放菜单「标记此刻」: mark the sentence playing now. */
export function markMoment(): void {
  const t = track();
  if (!t) {
    showToast("先播放一集或一首歌");
    return;
  }
  const source = sourceForTrack(t);
  if (!source) {
    showToast(noCaptionMessage(t));
    return;
  }
  const idx = cueIndexAtTime(source.cues, playback().current);
  const result = commitCapture(source, idx);
  if (!result.added) {
    showToast("已在摘录中");
    return;
  }
  const cue = source.cues[idx];
  showToast(`已标记此刻 · ${clockLabel(cue ? cue.t : playback().current)}`);
}

/** Ctrl+Alt+E / 播放菜单「摘录当前句」: capture the current transcript sentence. */
export function excerptNow(): void {
  const t = track();
  const time = playback().current;
  if (t) {
    const source = sourceForTrack(t);
    if (!source) {
      showToast(noCaptionMessage(t));
      return;
    }
    const idx = cueIndexAtTime(source.cues, time);
    const result = commitCapture(source, idx);
    showToast(result.added ? "已加入摘录" : "已在摘录中");
    return;
  }
  // No track: reuse the existing AI/转写稿 excerpt store path at the current time.
  if (transcriptDoc().cues.length === 0) {
    showToast("当前没有可摘录的转写");
    return;
  }
  captureLineExcerpt(findCurrentLineIndex(time));
}
