// Cross-platform file export: desktop uses FileDialog + fs, Android uses the native host
// document creator (ACTION_CREATE_DOCUMENT), Web triggers a browser download, and iOS returns
// false so the caller can fall back to the clipboard/share sheet.

import { FileDialog } from "nsh/desktop";
import { writeFile } from "fs/promises";
import { currentOs } from "../platform/adaptation";
import { saveFile as saveAndroidFile } from "../platform/android";
import { bytesToBase64, utf8Encode } from "../plugins/base64";

function filterFor(name: string): Array<{ name: string; extensions: string[] }> | null {
  if (name.endsWith(".docx")) return [{ name: "Word 文档", extensions: ["docx"] }];
  if (name.endsWith(".md")) return [{ name: "Markdown", extensions: ["md"] }];
  if (name.endsWith(".srt")) return [{ name: "SRT 字幕", extensions: ["srt"] }];
  if (name.endsWith(".vtt")) return [{ name: "WebVTT", extensions: ["vtt"] }];
  if (name.endsWith(".svg")) return [{ name: "SVG 图片", extensions: ["svg"] }];
  if (name.endsWith(".png")) return [{ name: "PNG 图片", extensions: ["png"] }];
  if (name.endsWith(".csv")) return [{ name: "CSV", extensions: ["csv"] }];
  if (name.endsWith(".zip")) return [{ name: "ZIP 压缩包", extensions: ["zip"] }];
  if (name.endsWith(".txt")) return [{ name: "文本", extensions: ["txt"] }];
  return null;
}

function mimeFor(name: string): string {
  const lower = name.toLowerCase();
  if (lower.endsWith(".docx")) return "application/vnd.openxmlformats-officedocument.wordprocessingml.document";
  if (lower.endsWith(".md")) return "text/markdown";
  if (lower.endsWith(".srt") || lower.endsWith(".vtt")) return "text/vtt";
  if (lower.endsWith(".svg")) return "image/svg+xml";
  if (lower.endsWith(".png")) return "image/png";
  if (lower.endsWith(".csv")) return "text/csv";
  if (lower.endsWith(".zip")) return "application/zip";
  if (lower.endsWith(".json")) return "application/json";
  return "text/plain";
}

async function saveOnWeb(name: string, data: Uint8Array | string): Promise<boolean> {
  try {
    if (typeof document === "undefined" || typeof URL === "undefined" || typeof Blob === "undefined") {
      return false;
    }
    const bytes = typeof data === "string" ? utf8Encode(data) : data;
    const blob = new Blob([bytes.buffer as ArrayBuffer], { type: mimeFor(name) });
    const url = URL.createObjectURL(blob);
    const anchor = document.createElement("a");
    anchor.href = url;
    anchor.download = name;
    anchor.rel = "noopener";
    anchor.style.display = "none";
    document.body.appendChild(anchor);
    anchor.click();
    anchor.remove();
    setTimeout(() => {
      try {
        URL.revokeObjectURL(url);
      } catch {
        /* browser already released the object URL */
      }
    }, 1000);
    return true;
  } catch {
    return false;
  }
}

export async function saveBytesFile(name: string, data: Uint8Array | string): Promise<boolean> {
  const os = currentOs();
  if (os === "android") {
    try {
      const bytes = typeof data === "string" ? null : data;
      const res = await saveAndroidFile({
        name,
        mime: mimeFor(name),
        ...(typeof data === "string" ? { text: data } : { base64: bytesToBase64(bytes!) }),
      });
      return res.saved === true;
    } catch {
      return false;
    }
  }
  if (os === "web") {
    return saveOnWeb(name, data);
  }
  try {
    const path = await FileDialog.saveFile({
      fileName: name,
      title: "导出",
      buttonLabel: "导出",
      filters: filterFor(name),
    });
    if (!path) return false;
    await writeFile(path, data);
    return true;
  } catch {
    return false;
  }
}
