// File saving through the desktop dialog + fs. Page falls back to clipboard on failure.

import { FileDialog } from "nsh/desktop";
import { writeFile } from "fs/promises";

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

export async function saveBytesFile(name: string, data: Uint8Array | string): Promise<boolean> {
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
