// 字幕（SRT）解析：补足只支持 VTT/JSON 的实验稿导入，把 SRT 转成统一的 `Doc`。
// 支持 BOM、CRLF、多行文本、基础标签清洗与“英文 + 中文”双语行。

import {
  buildTimedWords,
  docFromLines,
  type Doc,
} from "../transcript/document";

export interface SrtEntry {
  index: number | null;
  start: number;
  end: number;
  en: string;
  zh: string | null;
}

const TIME_LINE =
  /^\s*(\d+):(\d{1,2}):(\d{1,2})[.,](\d{1,3})\s*-->\s*(\d+):(\d{1,2}):(\d{1,2})[.,](\d{1,3})/;

function toSeconds(h: string, m: string, s: string, ms: string): number {
  return (
    Number(h) * 3600 +
    Number(m) * 60 +
    Number(s) +
    Number(ms.padEnd(3, "0")) / 1000
  );
}

function hasCjk(text: string): boolean {
  return /[\u3400-\u9fff\uf900-\ufaff]/.test(text);
}

function cleanLine(line: string): string {
  return line
    .replace(/<[^>]+>/g, "")
    .replace(/\{\\[^}]*\}/g, "")
    .replace(/\s+/g, " ")
    .trim();
}

/** 判断一段文本是否更像 SRT（非 WEBVTT 头且存在带逗号/小数的时间行）。 */
export function looksSrt(text: string): boolean {
  const head = text.replace(/^\ufeff/, "").trimStart();
  if (/^WEBVTT\b/i.test(head)) return false;
  return /^\s*\d{1,2}:\d{2}:\d{2}[.,]\d{1,3}\s*-->\s*\d{1,2}:\d{2}:\d{2}[.,]\d{1,3}/m.test(
    head,
  );
}

/** 解析 SRT 为逐条字幕；无法识别的块会被忽略，不抛异常。 */
export function parseSrtEntries(raw: string): SrtEntry[] {
  const normalized = raw
    .replace(/^\ufeff/, "")
    .replace(/\r\n?/g, "\n");
  const blocks = normalized.split(/\n{2,}/);
  const out: SrtEntry[] = [];
  for (const block of blocks) {
    const lines = block.split("\n").map((l) => l.replace(/\s+$/g, ""));
    let timeAt = -1;
    for (let i = 0; i < Math.min(lines.length, 3); i++) {
      if (TIME_LINE.test(lines[i])) {
        timeAt = i;
        break;
      }
    }
    if (timeAt < 0) continue;
    const m = TIME_LINE.exec(lines[timeAt]);
    if (!m) continue;
    const start = toSeconds(m[1], m[2], m[3], m[4]);
    const end = toSeconds(m[5], m[6], m[7], m[8]);
    if (!(end > start)) continue;
    let index: number | null = null;
    if (timeAt > 0) {
      const idx = lines[timeAt - 1].trim();
      if (/^\d+$/.test(idx)) index = Number(idx);
    }
    const textLines = lines
      .slice(timeAt + 1)
      .map(cleanLine)
      .filter((l) => l.length > 0);
    if (textLines.length === 0) continue;
    let en: string;
    let zh: string | null = null;
    if (textLines.length >= 2) {
      const first = textLines[0];
      const rest = textLines.slice(1).join(" ");
      if (!hasCjk(first) && hasCjk(rest)) {
        en = first;
        zh = rest;
      } else if (hasCjk(first) && !hasCjk(rest)) {
        en = rest;
        zh = first;
      } else {
        en = textLines.join(" ");
      }
    } else {
      en = textLines[0];
    }
    out.push({ index, start, end, en, zh });
  }
  return out;
}

/** 把 SRT 文本转成 `Doc`（无有效字幕时返回 0 个 cue 的文档，调用方自行判断）。 */
export function parseSrt(raw: string): Doc {
  const entries = parseSrtEntries(raw);
  const lines = entries.map((e) => ({ time: e.start, text: e.en }));
  const lastEnd = entries.reduce((m, e) => Math.max(m, e.end), 0);
  const base = docFromLines(lines, lastEnd);
  const cues = base.cues.map((cue, i) => {
    const e = entries[i];
    return {
      ...cue,
      t: e.start,
      end: e.end,
      en: e.en,
      zh: e.zh,
      words: buildTimedWords(e.en, e.start, e.end),
    };
  });
  return { ...base, cues, audio_secs: lastEnd };
}
