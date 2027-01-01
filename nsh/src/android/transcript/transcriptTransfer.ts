// Android transcript import/export/translate actions wired to the real host (share sheet / picker / clipboard).

import { Clipboard, Storage, signal } from "nsh";
import { showToast } from "../../store";
import { pickFiles, shareFile, shareText } from "../../platform/android";
import { base64ToBytes, bytesToBase64, utf8Decode } from "../../plugins/base64";
import { commitTranscript, currentEpisodeId, excerptStore, importTranscriptText, settings, transcriptDoc, transcriptMeta } from "../../ai/state";
import { looksSrt, parseSrt } from "../../media/subtitles";
import { docText, markdownExport, safeFilename, srt, transcriptDocx, vtt } from "../../transcript/export";
import { loadTranscriptPack } from "../../transcript/persist";
import { TranslateCache, translateBatch } from "../../transcript/translate";
import { readerPrefs } from "./transcriptState";

const translateCache = new TranslateCache();

export const transferBusy = signal<string | null>(null);
export const transferError = signal<string | null>(null);
/** Transcript page load/retry state (legacy ExpressiveTranscript loading skeleton + retry notice). */
export const trLoading = signal(false);
export const trLoadError = signal<string | null>(null);

function bilingual(): boolean {
  return readerPrefs().bilingual;
}

export function transcriptPlainText(): string {
  const doc = transcriptDoc();
  const zh = bilingual();
  return doc.cues
    .map((c) => {
      const en = c.en.trim();
      const z = (c.zh ?? "").trim();
      if (zh && z) return en && en !== z ? `${en}\n${z}` : z || en;
      return en || z;
    })
    .filter(Boolean)
    .join("\n\n");
}

export function transcriptJsonText(): string {
  const doc = transcriptDoc();
  const zh = bilingual();
  const lines = doc.cues.map((c, i) => {
    const o: any = { index: i, start: c.t, end: c.end, text: c.en };
    if (zh && (c.zh ?? "").trim()) o.translation = c.zh;
    return o;
  });
  return JSON.stringify({ version: 1, bilingual: zh, lines }, null, 2);
}

export function applyImportedText(raw: string, fileName: string): void {
  if (looksSrt(raw)) {
    const next = parseSrt(raw);
    if (next.cues.length === 0) throw new Error("SRT 没有可用字幕");
    const stem = fileName.replace(/\.[^.]+$/, "").trim();
    const prevMeta = transcriptMeta();
    const nextMeta = stem && stem.toLowerCase() !== "clipboard" ? { ...prevMeta, title: stem } : prevMeta;
    commitTranscript(next, nextMeta);
  } else {
    importTranscriptText(raw, fileName);
  }
}

export async function pickAndImportSubtitle(): Promise<boolean> {
  transferError.set(null);
  try {
    const files = await pickFiles({
      multiple: false,
      mimeTypes: ["text/*", "application/json", "text/vtt", "application/x-subrip"],
      maxBytes: 8 * 1024 * 1024,
    });
    const picked = files[0];
    if (!picked) return false;
    let raw = picked.text;
    if (typeof raw !== "string") {
      if (picked.tooLarge) {
        transferError.set("文件过大，无法导入");
        return false;
      }
      raw = picked.base64 ? utf8Decode(base64ToBytes(picked.base64)) : "";
    }
    if (!raw.trim()) {
      transferError.set("文件为空，无法导入");
      return false;
    }
    applyImportedText(raw, picked.name || "import.vtt");
    showToast("已导入字幕");
    return true;
  } catch (e: any) {
    transferError.set(e?.message ?? String(e));
    return false;
  }
}

export async function importSubtitleFromClipboard(): Promise<boolean> {
  transferError.set(null);
  try {
    const raw = await Clipboard.readText();
    if (!raw || !raw.trim()) {
      showToast("剪贴板为空");
      return false;
    }
    applyImportedText(raw, "clipboard.vtt");
    showToast("已导入字幕");
    return true;
  } catch (e: any) {
    transferError.set(e?.message ?? String(e));
    return false;
  }
}

export async function reloadSavedTranscript(opts: { silent?: boolean } = {}): Promise<boolean> {
  if (trLoading()) return false;
  trLoading.set(true);
  trLoadError.set(null);
  transferError.set(null);
  try {
    const kv = {
      getItem: (k: string) => Storage.getItem(k),
      setItem: (k: string, v: string) => Storage.setItem(k, v),
      removeItem: (k: string) => Storage.removeItem(k),
    };
    const pack = await loadTranscriptPack(kv);
    if (!pack) {
      if (!opts.silent) showToast("还没有保存的文字稿");
      return false;
    }
    commitTranscript(pack.doc, pack.meta);
    if (!opts.silent) showToast("已重新加载文字稿");
    return true;
  } catch (e: any) {
    const message = e?.message ?? String(e);
    trLoadError.set(message);
    transferError.set(message);
    return false;
  } finally {
    trLoading.set(false);
  }
}

export async function translateAllCues(): Promise<void> {
  if (translateBusy()) return;
  transferError.set(null);
  translateBusy.set(true);
  try {
    const doc = transcriptDoc();
    if (doc.cues.length === 0) {
      showToast("当前没有可翻译的文字稿");
      return;
    }
    const cfg = settings().translate;
    const texts = doc.cues.map((c) => c.en || c.zh || "");
    const { results } = await translateBatch(cfg, texts, translateCache);
    const next = { ...doc, cues: doc.cues.map((c, i) => ({ ...c, zh: results[i] || c.zh })) };
    commitTranscript(next);
    showToast("已完成翻译");
  } catch (e: any) {
    transferError.set(e?.message ?? String(e));
  } finally {
    translateBusy.set(false);
  }
}

export const translateBusy = signal(false);

export type ExportFormat = "srt" | "vtt" | "txt" | "json" | "md" | "docx";

const FORMAT_EXT: Record<ExportFormat, string> = {
  srt: ".srt",
  vtt: ".vtt",
  txt: ".txt",
  json: ".json",
  md: ".md",
  docx: ".docx",
};

export function exportExt(format: ExportFormat): string {
  return FORMAT_EXT[format];
}

function currentExcerpts() {
  const epId = currentEpisodeId();
  return excerptStore().items.filter((x) => x.episodeId === epId);
}

export async function exportTranscript(format: ExportFormat): Promise<void> {
  if (transferBusy()) return;
  transferError.set(null);
  const doc = transcriptDoc();
  const meta = transcriptMeta();
  if (doc.cues.length === 0) {
    showToast("当前没有可导出的文字稿");
    return;
  }
  const stem = safeFilename(meta.title, "transcript");
  const name = `${stem}${FORMAT_EXT[format]}`;
  transferBusy.set(format);
  try {
    if (format === "docx") {
      const bytes = transcriptDocx(meta, doc, currentExcerpts());
      const ok = await shareFile({ name, base64: bytesToBase64(bytes) });
      if (ok) showToast(`已导出 ${name}`);
      else transferError.set("当前环境无法分享文件，Word 导出失败");
      return;
    }
    const content =
      format === "srt"
        ? srt(doc, bilingual())
        : format === "vtt"
          ? vtt(doc, bilingual())
          : format === "txt"
            ? docText(doc, { timestamps: true, bilingual: bilingual() })
            : format === "json"
              ? transcriptJsonText()
              : markdownExport(meta, doc, currentExcerpts());
    const ok = await shareFile({ name, text: content });
    if (ok) {
      showToast(`已导出 ${name}`);
      return;
    }
    const copied = await Clipboard.writeText(content);
    if (copied !== "failed") showToast("系统分享不可用，已复制到剪贴板");
    else transferError.set("导出失败");
  } catch (e: any) {
    transferError.set(e?.message ?? String(e));
  } finally {
    transferBusy.set(null);
  }
}

/** 分享一段文字（逐句引用 / 全文 / 分享卡片文案）：走系统分享，不可用时落剪贴板。 */
export async function shareTranscriptText(text: string, title: string, label = ""): Promise<void> {
  const body = text.trim();
  const suffix = label || "内容";
  if (!body) {
    showToast(`当前没有可分享的${suffix}`);
    return;
  }
  try {
    const res = await shareText(body, title || "MyTranscript");
    if (res === "chooser") showToast("已打开系统分享");
    else if (res === "clipboard") showToast("系统分享不可用，已复制到剪贴板");
    else showToast("分享失败");
  } catch {
    showToast("分享失败");
  }
}

export async function copyTranscriptText(label: string, text: string): Promise<void> {
  if (!text.trim()) {
    showToast("当前没有可复制的文字稿");
    return;
  }
  try {
    const res = await Clipboard.writeText(text);
    showToast(res === "failed" ? `复制${label}失败` : `已复制${label}`);
  } catch {
    showToast(`复制${label}失败`);
  }
}
