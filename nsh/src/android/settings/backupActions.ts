// Backup file I/O: export through the host save sheet (with share/clipboard fallback), import through the picker.

import { signal } from "nsh";
import { pickFiles, saveFile, shareText } from "../../platform/android";
import { base64Decode, utf8Decode } from "../../theme/assets";
import {
  applySnapshot,
  backupFilename,
  exportSnapshot,
} from "./backupRuntime";
import {
  MAX_BACKUP_TEXT_BYTES,
  parseSnapshot,
  restoreSummary,
  utf8ByteLength,
  type RestoreReport,
} from "./backup";

export type BackupBusy = "idle" | "export" | "import";
export type BackupNoticeKind = "success" | "info" | "error";

export interface BackupNotice {
  kind: BackupNoticeKind;
  text: string;
}

export const backupBusy = signal<BackupBusy>("idle");
export const backupNotice = signal<BackupNotice | null>(null);

export function clearBackupNotice(): void {
  backupNotice.set(null);
}

function errorText(err: unknown, fallback: string): string {
  if (err instanceof Error && err.message) return err.message;
  if (typeof err === "string" && err.trim()) return err;
  if (err && typeof err === "object" && "message" in err) {
    const msg = String((err as { message?: unknown }).message ?? "").trim();
    if (msg) return msg;
  }
  return fallback;
}

function sizeLabel(bytes: number): string {
  const mb = bytes / (1024 * 1024);
  return Number.isInteger(mb) ? `${mb} MB` : `${mb.toFixed(1)} MB`;
}

export async function runBackupExport(nowMs: number = Date.now()): Promise<BackupNotice | null> {
  if (backupBusy() !== "idle") return null;
  backupBusy.set("export");
  backupNotice.set(null);
  try {
    let text: string;
    let filename: string;
    try {
      text = exportSnapshot(nowMs);
      filename = backupFilename(nowMs);
    } catch (err) {
      const notice: BackupNotice = { kind: "error", text: `导出失败：${errorText(err, "无法生成备份")}` };
      backupNotice.set(notice);
      return notice;
    }
    let notice: BackupNotice;
    try {
      const res = await saveFile({ name: filename, mime: "application/json", text });
      if (res.saved) {
        notice = { kind: "success", text: `已导出备份：${res.name || filename}` };
      } else if (res.cancelled) {
        notice = { kind: "info", text: "已取消导出" };
      } else if (res.errorCode === "unavailable") {
        const shared = await shareText(text, filename);
        if (shared === "chooser") notice = { kind: "success", text: "已通过系统分享导出备份" };
        else if (shared === "clipboard") notice = { kind: "info", text: "已复制备份内容到剪贴板" };
        else notice = { kind: "error", text: "导出失败：当前环境无法保存或分享文件" };
      } else {
        notice = { kind: "error", text: `导出失败：${res.error || res.errorCode || "未知错误"}` };
      }
    } catch (err) {
      notice = { kind: "error", text: `导出失败：${errorText(err, "保存失败")}` };
    }
    backupNotice.set(notice);
    return notice;
  } finally {
    backupBusy.set("idle");
  }
}

function decodePickedText(file: { text?: string; base64?: string }): string | null {
  if (typeof file.text === "string") return file.text;
  if (typeof file.base64 === "string" && file.base64.length > 0) {
    try {
      return utf8Decode(base64Decode(file.base64));
    } catch {
      return null;
    }
  }
  return null;
}

export async function runBackupImport(): Promise<BackupNotice | null> {
  if (backupBusy() !== "idle") return null;
  backupBusy.set("import");
  backupNotice.set(null);
  try {
    let notice: BackupNotice;
    try {
      const files = await pickFiles({
        multiple: false,
        mimeTypes: ["application/json", "text/*"],
        maxBytes: MAX_BACKUP_TEXT_BYTES,
      });
      if (!files || files.length === 0) {
        notice = { kind: "info", text: "已取消导入" };
        backupNotice.set(notice);
        return notice;
      }
      const file = files[0];
      if (file.tooLarge) {
        notice = { kind: "error", text: `导入失败：文件超过 ${sizeLabel(MAX_BACKUP_TEXT_BYTES)} 上限` };
        backupNotice.set(notice);
        return notice;
      }
      if (file.error) {
        notice = { kind: "error", text: `导入失败：${file.error}` };
        backupNotice.set(notice);
        return notice;
      }
      const text = decodePickedText(file);
      if (text === null) {
        notice = { kind: "error", text: "导入失败：无法读取所选文件内容" };
        backupNotice.set(notice);
        return notice;
      }
      if (text.trim().length === 0) {
        notice = { kind: "error", text: "导入失败：备份文件为空" };
        backupNotice.set(notice);
        return notice;
      }
      if (utf8ByteLength(text) > MAX_BACKUP_TEXT_BYTES) {
        notice = { kind: "error", text: `导入失败：文件超过 ${sizeLabel(MAX_BACKUP_TEXT_BYTES)} 上限` };
        backupNotice.set(notice);
        return notice;
      }
      const parsed = parseSnapshot(text);
      if (!parsed.ok) {
        const first = parsed.errors[0] ?? "备份内容无效";
        const extra = parsed.errors.length > 1 ? `（共 ${parsed.errors.length} 项错误）` : "";
        notice = { kind: "error", text: `导入失败：${first}${extra}` };
        backupNotice.set(notice);
        return notice;
      }
      let report: RestoreReport;
      try {
        report = await applySnapshot(parsed.snapshot);
      } catch (err) {
        notice = { kind: "error", text: `导入失败：${errorText(err, "应用备份失败")}` };
        backupNotice.set(notice);
        return notice;
      }
      notice = { kind: "success", text: restoreSummary(report) };
    } catch (err) {
      notice = { kind: "error", text: `导入失败：${errorText(err, "读取文件失败")}` };
    }
    backupNotice.set(notice);
    return notice;
  } finally {
    backupBusy.set("idle");
  }
}
