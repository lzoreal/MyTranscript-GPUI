// Pure subtitle/caption helpers shared by the floating caption window and the
// desktop mark/excerpt shortcuts. Structural input types keep this module free
// of store and native imports so it can be unit-tested directly.

export interface TimedTranscriptLine {
  time: number;
  text: string;
  speaker?: string | null;
}

export interface TimedLyricLine {
  time: number;
  text: string;
}

export interface CaptionSource {
  transcript?: ReadonlyArray<TimedTranscriptLine> | null;
  lyrics?: ReadonlyArray<TimedLyricLine> | null;
}

export interface CaptionLine {
  kind: "transcript" | "lyrics";
  index: number;
  speaker: string | null;
  text: string;
  time: number;
}

/** The same 50ms lead the player uses when picking the active line. */
const LINE_LEAD_SEC = 0.05;
const LINE_END_FALLBACK_SEC = 4;

/**
 * Last line that has started at `time`; 0 before the first line starts (so a
 * caption window previews the opening line); -1 when there are no lines.
 */
export function lineIndexAt(lines: ReadonlyArray<{ time: number }>, time: number): number {
  if (!lines || lines.length === 0) return -1;
  let idx = 0;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].time <= time + LINE_LEAD_SEC) idx = i;
    else break;
  }
  return idx;
}

/** Index into excerpt cues ({ t }) for the sentence playing at `time`. */
export function cueIndexAtTime(cues: ReadonlyArray<{ t: number }>, time: number): number {
  if (!cues || cues.length === 0) return -1;
  let idx = 0;
  for (let i = 0; i < cues.length; i++) {
    if (cues[i].t <= time + LINE_LEAD_SEC) idx = i;
    else break;
  }
  return idx;
}

/** Active caption line for a track at `time`: transcript first, then lyrics. */
export function captionAt(source: CaptionSource | null | undefined, time: number): CaptionLine | null {
  if (!source) return null;
  const transcript = source.transcript ?? [];
  if (transcript.length > 0) {
    const index = lineIndexAt(transcript, time);
    const line = transcript[index];
    if (!line) return null;
    const speaker = typeof line.speaker === "string" ? line.speaker.trim() : "";
    return { kind: "transcript", index, speaker: speaker || null, text: line.text, time: line.time };
  }
  const lyrics = source.lyrics ?? [];
  if (lyrics.length > 0) {
    const index = lineIndexAt(lyrics, time);
    const line = lyrics[index];
    if (!line) return null;
    return { kind: "lyrics", index, speaker: null, text: line.text, time: line.time };
  }
  return null;
}

export interface SentenceCue {
  t: number;
  end: number;
  en: string;
}

export interface SentenceSourceMeta {
  episodeId: string;
  episodeTitle: string;
  show: string;
}

export interface SentenceSource {
  kind: "transcript" | "lyrics";
  cues: SentenceCue[];
  meta: SentenceSourceMeta;
}

function withEnds(lines: ReadonlyArray<{ time: number; text: string }>): SentenceCue[] {
  return lines.map((line, i) => {
    const next = lines[i + 1];
    const end = next && next.time > line.time ? next.time : line.time + LINE_END_FALLBACK_SEC;
    return { t: line.time, end, en: line.text };
  });
}

/**
 * Excerpt cues for the current track: transcript lines first, then lyric
 * lines. Null when the track has neither (a call to degrade, not to fake).
 */
export function sentenceCuesFor(source: CaptionSource | null | undefined, meta: SentenceSourceMeta): SentenceSource | null {
  if (!source) return null;
  const transcript = source.transcript ?? [];
  if (transcript.length > 0) return { kind: "transcript", cues: withEnds(transcript), meta };
  const lyrics = source.lyrics ?? [];
  if (lyrics.length > 0) return { kind: "lyrics", cues: withEnds(lyrics), meta };
  return null;
}
