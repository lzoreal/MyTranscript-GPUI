// WebDAV remote sync actions: persisted address/username, in-memory password, upload and merge-on-download.
// The password is deliberately never written to nsh Storage, exported backups or logs: nsh has no
// Keystore/Keychain API yet, so keeping it in memory for this run avoids persisting a reusable secret in plaintext.

import { Storage, signal } from "nsh";
import type { BackupNotice } from "./backupActions";
import { parseSnapshot, restoreSummary, MAX_BACKUP_TEXT_BYTES, utf8ByteLength } from "./backup";
import { applySnapshot, exportSnapshot } from "./backupRuntime";
import { createWebDavClient, normalizeWebDavBase, webDavHostLabel } from "./webdav";

export const WEBDAV_CONFIG_KEY = "mt.nsh.webdav.config.v1";

export type WebDavBusy = "idle" | "save" | "upload" | "download";

export interface WebDavSavedState {
  url: string;
  user: string;
  hasPassword: boolean;
}

export const webDavBusy = signal<WebDavBusy>("idle");
export const webDavNotice = signal<BackupNotice | null>(null);
export const webDavUrl = signal("");
export const webDavUser = signal("");
export const webDavPassword = signal("");
export const webDavSaved = signal<WebDavSavedState>({ url: "", user: "", hasPassword: false });

let webDavSecret: { endpoint: string; password: string } | null = null;
let webDavLoaded = false;

function targetKey(url: string, user: string): string {
  return `${url}\n${user}`;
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

function setNotice(kind: BackupNotice["kind"], text: string): BackupNotice {
  const notice: BackupNotice = { kind, text };
  webDavNotice.set(notice);
  return notice;
}

export function clearWebDavNotice(): void {
  webDavNotice.set(null);
}

export function resetWebDavStateForTest(): void {
  webDavBusy.set("idle");
  webDavNotice.set(null);
  webDavUrl.set("");
  webDavUser.set("");
  webDavPassword.set("");
  webDavSaved.set({ url: "", user: "", hasPassword: false });
  webDavSecret = null;
  webDavLoaded = false;
}

/** Loads the persisted address/username once per run. The password is never read from Storage. */
export async function loadWebDavConfig(force = false): Promise<void> {
  if (webDavLoaded && !force) return;
  webDavLoaded = true;
  try {
    const raw = await Storage.getItem(WEBDAV_CONFIG_KEY);
    if (!raw) return;
    let parsed: any;
    try {
      parsed = JSON.parse(raw);
    } catch {
      return;
    }
    if (!parsed || typeof parsed !== "object") return;
    const url = typeof parsed.url === "string" ? normalizeWebDavBase(parsed.url) : null;
    if (!url) return;
    const user = typeof parsed.user === "string" ? parsed.user.trim() : "";
    const hasPassword = webDavSecret !== null && webDavSecret.endpoint === targetKey(url, user) && webDavSecret.password.length > 0;
    if (webDavUrl().length === 0) webDavUrl.set(url);
    if (webDavUser().length === 0) webDavUser.set(user);
    webDavSaved.set({ url, user, hasPassword });
  } catch {
    /* storage unavailable: keep empty config */
  }
}

/** Saves the validated https directory URL and username; keeps the password only for this run. */
export async function saveWebDavConfig(): Promise<BackupNotice | null> {
  if (webDavBusy() !== "idle") return null;
  const normalized = normalizeWebDavBase(webDavUrl());
  if (!normalized) {
    return setNotice("error", "WebDAV 地址无效：需要 https 目录，不能内嵌账号密码或带查询参数/片段");
  }
  const user = webDavUser().trim();
  const password = webDavPassword();
  const saved = webDavSaved();
  const endpointChanged = normalized !== saved.url || user !== saved.user;
  if (password.length === 0 && endpointChanged && saved.hasPassword) {
    // Never reuse the old password for a different endpoint or username.
    webDavSecret = null;
    webDavSaved.set({ ...saved, hasPassword: false });
    return setNotice("error", "WebDAV 地址或用户名已变更，请重新输入应用密码后保存");
  }
  const nextSecret =
    password.length > 0
      ? { endpoint: targetKey(normalized, user), password }
      : endpointChanged
        ? null
        : webDavSecret && webDavSecret.endpoint === targetKey(normalized, user)
          ? webDavSecret
          : null;
  webDavBusy.set("save");
  webDavNotice.set(null);
  try {
    await Storage.setItem(WEBDAV_CONFIG_KEY, JSON.stringify({ url: normalized, user }));
    webDavSecret = nextSecret;
    webDavUrl.set(normalized);
    webDavUser.set(user);
    webDavPassword.set("");
    webDavSaved.set({
      url: normalized,
      user,
      hasPassword: nextSecret !== null && nextSecret.password.length > 0,
    });
    const notice = setNotice("success", `已保存 WebDAV 配置 · ${webDavHostLabel(normalized)}`);
    return notice;
  } catch (err) {
    return setNotice("error", `保存配置失败：${errorText(err, "无法写入应用存储")}`);
  } finally {
    webDavBusy.set("idle");
  }
}

/** Removes persisted URL/username and wipes the in-memory password. */
export async function clearWebDavCredentials(): Promise<BackupNotice | null> {
  if (webDavBusy() !== "idle") return null;
  webDavBusy.set("save");
  webDavNotice.set(null);
  let removeFailed = false;
  try {
    await Storage.removeItem(WEBDAV_CONFIG_KEY);
  } catch {
    removeFailed = true;
  }
  webDavSecret = null;
  webDavUrl.set("");
  webDavUser.set("");
  webDavPassword.set("");
  webDavSaved.set({ url: "", user: "", hasPassword: false });
  webDavBusy.set("idle");
  if (removeFailed) return setNotice("error", "清除凭据失败：无法更新应用存储");
  return setNotice("info", "已清除 WebDAV 凭据");
}

function readyClient(): { client: ReturnType<typeof createWebDavClient>; url: string } | { error: string } {
  const saved = webDavSaved();
  const normalized = normalizeWebDavBase(saved.url);
  if (!normalized) return { error: "请先配置并保存 WebDAV 地址与账号" };
  const secret =
    webDavSecret !== null && webDavSecret.endpoint === targetKey(normalized, saved.user)
      ? webDavSecret.password
      : "";
  if (saved.user.length > 0 && secret.length === 0) {
    return { error: "请先输入 WebDAV 密码并保存配置" };
  }
  return {
    client: createWebDavClient({ baseUrl: normalized, username: saved.user, password: secret }),
    url: normalized,
  };
}

/** Uploads the current sanitized backup snapshot to mytranscript-sync.json (overwrites the remote file). */
export async function runWebDavUpload(nowMs: number = Date.now()): Promise<BackupNotice | null> {
  if (webDavBusy() !== "idle") return null;
  const ready = readyClient();
  if ("error" in ready) return setNotice("error", ready.error);
  webDavBusy.set("upload");
  webDavNotice.set(null);
  try {
    let text: string;
    try {
      text = exportSnapshot(nowMs);
    } catch (err) {
      return setNotice("error", `上传失败：${errorText(err, "无法生成备份")}`);
    }
    await ready.client.put(text);
    return setNotice("success", `已上传备份到 WebDAV · ${webDavHostLabel(ready.url)}`);
  } catch (err) {
    return setNotice("error", `上传失败：${errorText(err, "WebDAV 上传失败")}`);
  } finally {
    webDavBusy.set("idle");
  }
}

/** Downloads mytranscript-sync.json, validates it and merges it into local data (never clears local-only records). */
export async function runWebDavDownload(): Promise<BackupNotice | null> {
  if (webDavBusy() !== "idle") return null;
  const ready = readyClient();
  if ("error" in ready) return setNotice("error", ready.error);
  webDavBusy.set("download");
  webDavNotice.set(null);
  try {
    const remote = await ready.client.get();
    if (remote === null) {
      return setNotice("info", "远端暂无同步数据");
    }
    if (utf8ByteLength(remote) > MAX_BACKUP_TEXT_BYTES) {
      return setNotice("error", "下载失败：备份文件超过 8 MB 上限");
    }
    const parsed = parseSnapshot(remote);
    if (!parsed.ok) {
      const first = parsed.errors[0] ?? "备份内容无效";
      const extra = parsed.errors.length > 1 ? `（共 ${parsed.errors.length} 项错误）` : "";
      return setNotice("error", `下载失败：${first}${extra}`);
    }
    let summary: string;
    try {
      const report = await applySnapshot(parsed.snapshot);
      summary = restoreSummary(report);
    } catch (err) {
      return setNotice("error", `下载失败：${errorText(err, "应用备份失败")}`);
    }
    return setNotice("success", `下载成功：${summary}`);
  } catch (err) {
    return setNotice("error", `下载失败：${errorText(err, "WebDAV 下载失败")}`);
  } finally {
    webDavBusy.set("idle");
  }
}
