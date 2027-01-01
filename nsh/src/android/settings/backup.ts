// Pure backup format: versioned MyTranscript snapshot, strict parser, merge rules and summary.
// No nsh / IO imports here so the codec stays testable and reusable; runtime wiring lives in backupRuntime.ts.

import type { Appearance } from "../../store";
import type { PodcastSubscription, RssItem, PodcastChapter, PodcastPerson, PodcastAlternate } from "../../content/podcast";
import type { SavedEpisode, BookmarkRecord, EpisodeNote, InboxState, DownloadPrefs, PlaybackRecord } from "../library/state";
import type { ListeningEntry } from "../../study/yearreview";
import type { ListeningLog } from "../../study/listening";
import type { VocabItem } from "../../study/srs";
import { cleanWord } from "../../study/srs";
import type { Excerpt } from "../../study/excerpts";
import type { ReaderPrefs, LocalBookmark, LocalNote, UnifiedBookmark, UnifiedNote } from "../transcript/transcriptState";
import type { AdPlayerSettings } from "../../ai/adplayer";
import { parseRuleEntries, type RuleEntry } from "../../ai/rules";
import type { RadioSort, RadioGroupBy } from "../../content/radio";
import type { A11ySettings } from "../../theme/types";

export const BACKUP_APP_ID = "MyTranscript";
export const BACKUP_PLATFORM = "android";
export const BACKUP_SCHEMA_VERSION = 1;
export const MAX_BACKUP_TEXT_BYTES = 8 * 1024 * 1024;
export const MAX_BACKUP_ITEMS_PER_SUB = 100;

/** Credential-bearing fields deliberately kept out of snapshots; paths are listed in each export's `skipped`. */
export const SKIPPED_SENSITIVE_FIELDS: readonly string[] = [
  "settings.llm.key",
  "settings.translate.key",
  "settings.webdav（WebDAV 地址、用户名与密码）",
  "plugins（插件配置与凭据）",
];

/**
 * Known gaps versus the old Android BackupRules/SyncCodec (recorded for follow-up, not silently dropped):
 * - WebDAV sync covers manual upload/download with merge on download; there is no background/automatic sync.
 * - The WebDAV password is kept in memory only for this run: nsh has no Keystore/Keychain secret API yet,
 *   and writing it to the plain app Storage would leak a reusable credential to disk.
 * - Custom theme/style binary assets and installed plugin configs are excluded (plugin configs may hold credentials).
 * - Local download files / local file paths are device-bound and not portable.
 */
export const BACKUP_COVERAGE_GAPS: readonly string[] = [
  "webdav：已支持手动上传/下载同步与下载合并恢复；密码仅保存在本次运行内存（nsh 无 Keystore/Keychain 接口，不落盘），重启后需重新输入；无后台自动同步",
  "themes/plugins：自定义主题二进制资产与插件配置（可能含凭据）未纳入",
  "downloads/localFiles：设备本地文件与路径不可跨设备恢复，未纳入（播放进度 records 已纳入并取较大值合并）",
];

export interface BackupAiPreferences {
  llm: { provider: string; endpoint: string; model: string };
  translate: { engine: string; target: string; endpoint: string; region: string; model: string };
  lang: string;
  studyTarget: string;
}

export interface BackupPreferences {
  appearance: Appearance;
  a11y: A11ySettings;
  playbackRate: number;
  radioSort: RadioSort;
  radioGroup: RadioGroupBy;
  adPlayer: AdPlayerSettings;
  ai: BackupAiPreferences;
  rules: RuleEntry[];
  speakerNames: Record<string, string>;
}

export interface BackupNotes {
  version: number;
  bookmarks: UnifiedBookmark[];
  notes: UnifiedNote[];
}

export interface BackupData {
  subscriptions: PodcastSubscription[];
  library: {
    followed: string[];
    favorites: string[];
    history: string[];
    episodeFavorites: SavedEpisode[];
    bookmarks: BookmarkRecord[];
    notes: EpisodeNote[];
    inbox: InboxState;
    downloadPrefs: DownloadPrefs;
    records: PlaybackRecord[];
  };
  listening: ListeningLog;
  study: { vocab: VocabItem[]; status: Record<string, string> };
  excerpts: Excerpt[];
  reading: {
    readerPrefs: ReaderPrefs;
    bookmarks: LocalBookmark[];
    notes: LocalNote[];
    intensiveProgress: Record<string, boolean[]>;
  };
  preferences: BackupPreferences;
  /** Canonical unified notes/bookmarks (round 9); optional so old snapshots without this section still parse. */
  notes?: BackupNotes;
}

export interface BackupSnapshot {
  app: string;
  platform: string;
  schemaVersion: number;
  exportedAt: string;
  skipped: string[];
  data: BackupData;
}

export type ParseSnapshotResult =
  | { ok: true; snapshot: BackupSnapshot }
  | { ok: false; errors: string[] };

export interface RestoreReport {
  subscriptions: number;
  following: number;
  favorites: number;
  history: number;
  playbackRecords: number;
  episodeFavorites: number;
  bookmarks: number;
  notes: number;
  readingBookmarks: number;
  readingNotes: number;
  listeningEntries: number;
  listeningFinished: number;
  vocab: number;
  excerpts: number;
  preferences: boolean;
  total: number;
}

// ---------- Limits ----------

const LIMIT = {
  subscriptions: 2000,
  itemsPerSub: 500,
  chapters: 500,
  persons: 100,
  alternates: 50,
  alternateSources: 20,
  sameRoot: 100,
  stringIds: 5000,
  history: 24,
  playbackRecords: 5000,
  savedEpisodes: 5000,
  bookmarks: 2000,
  notes: 2000,
  unifiedBookmarks: 5000,
  unifiedNotes: 5000,
  inboxKeys: 10000,
  listening: 50000,
  vocab: 10000,
  statusKeys: 10000,
  excerpts: 5000,
  readingBookmarks: 500,
  readingNotes: 1000,
  intensive: 500,
  speakerNames: 2000,
  rules: 20,
  excerptVocab: 200,
  rulesShows: 100,
  rulesExcluded: 500,
} as const;

const MAX_ERRORS = 12;

// ---------- Validator ----------

type RawObj = Record<string, unknown>;

class Validator {
  errors: string[] = [];
  total = 0;

  add(path: string, message: string): void {
    this.total++;
    if (this.errors.length < MAX_ERRORS) this.errors.push(`${path}：${message}`);
  }

  finalize(): string[] {
    if (this.total > this.errors.length) {
      return [...this.errors, `（另有 ${this.total - this.errors.length} 项错误未列出）`];
    }
    return this.errors;
  }
}

function isObject(v: unknown): v is RawObj {
  return Boolean(v) && typeof v === "object" && !Array.isArray(v);
}

interface StringOptions {
  required?: boolean;
  nonEmpty?: boolean;
  max?: number;
  allowed?: readonly string[];
}

function readString(parent: RawObj, key: string, path: string, c: Validator, opts: StringOptions = {}): string | undefined {
  const raw = parent[key];
  if (raw === undefined) {
    if (opts.required) c.add(path, "缺少该字段");
    return undefined;
  }
  if (typeof raw !== "string") {
    c.add(path, "应为字符串");
    return undefined;
  }
  if (opts.max !== undefined && raw.length > opts.max) {
    c.add(path, `长度不能超过 ${opts.max}`);
    return undefined;
  }
  if (opts.nonEmpty && raw.trim().length === 0) {
    c.add(path, "不能为空");
    return undefined;
  }
  if (opts.allowed && !opts.allowed.includes(raw)) {
    c.add(path, `取值无效（允许：${opts.allowed.join(" / ")}）`);
    return undefined;
  }
  return raw;
}

function readNullableString(parent: RawObj, key: string, path: string, c: Validator, max?: number): string | null {
  const raw = parent[key];
  if (raw === undefined) return null;
  if (raw === null) return null;
  if (typeof raw !== "string") {
    c.add(path, "应为字符串或 null");
    return null;
  }
  if (max !== undefined && raw.length > max) {
    c.add(path, `长度不能超过 ${max}`);
    return null;
  }
  return raw;
}

interface NumberOptions {
  required?: boolean;
  min?: number;
  max?: number;
  integer?: boolean;
}

function readNumber(parent: RawObj, key: string, path: string, c: Validator, opts: NumberOptions = {}): number | undefined {
  const raw = parent[key];
  if (raw === undefined) {
    if (opts.required) c.add(path, "缺少该字段");
    return undefined;
  }
  if (typeof raw !== "number" || !Number.isFinite(raw)) {
    c.add(path, "应为有限数字");
    return undefined;
  }
  if (opts.integer && !Number.isInteger(raw)) {
    c.add(path, "应为整数");
    return undefined;
  }
  if (opts.min !== undefined && raw < opts.min) {
    c.add(path, `不能小于 ${opts.min}`);
    return undefined;
  }
  if (opts.max !== undefined && raw > opts.max) {
    c.add(path, `不能大于 ${opts.max}`);
    return undefined;
  }
  return raw;
}

function readNullableNumber(parent: RawObj, key: string, path: string, c: Validator): number | null {
  const raw = parent[key];
  if (raw === undefined || raw === null) return null;
  if (typeof raw !== "number" || !Number.isFinite(raw)) {
    c.add(path, "应为有限数字或 null");
    return null;
  }
  return raw;
}

function readBoolean(parent: RawObj, key: string, path: string, c: Validator, required = false): boolean | undefined {
  const raw = parent[key];
  if (raw === undefined) {
    if (required) c.add(path, "缺少该字段");
    return undefined;
  }
  if (typeof raw !== "boolean") {
    c.add(path, "应为布尔值");
    return undefined;
  }
  return raw;
}

function readObject(parent: RawObj, key: string, path: string, c: Validator, required = false): RawObj | undefined {
  const raw = parent[key];
  if (raw === undefined) {
    if (required) c.add(path, "缺少该字段");
    return undefined;
  }
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return undefined;
  }
  return raw;
}

function readArray<T>(
  parent: RawObj,
  key: string,
  path: string,
  c: Validator,
  max: number,
  parse: (raw: unknown, path: string) => T | null,
  opts: { required?: boolean; min?: number } = {},
): T[] | undefined {
  const raw = parent[key];
  if (raw === undefined) {
    if (opts.required) c.add(path, "缺少该字段");
    return undefined;
  }
  if (!Array.isArray(raw)) {
    c.add(path, "应为数组");
    return undefined;
  }
  if (opts.min !== undefined && raw.length < opts.min) {
    c.add(path, `至少需要 ${opts.min} 项`);
    return undefined;
  }
  if (raw.length > max) {
    c.add(path, `最多允许 ${max} 项`);
    return undefined;
  }
  const out: T[] = [];
  for (let i = 0; i < raw.length; i++) {
    const parsed = parse(raw[i], `${path}[${i}]`);
    if (parsed !== null) out.push(parsed);
  }
  return out;
}

function safeKey(k: string): boolean {
  return k.length > 0 && k.length <= 400 && k !== "__proto__" && k !== "constructor" && k !== "prototype";
}

function readNumberRecord(parent: RawObj, key: string, path: string, c: Validator, opts: { required?: boolean; maxKeys: number }): Record<string, number> | undefined {
  const obj = readObject(parent, key, path, c, opts.required);
  if (!obj) return undefined;
  const entries = Object.entries(obj);
  if (entries.length > opts.maxKeys) {
    c.add(path, `最多允许 ${opts.maxKeys} 项`);
    return undefined;
  }
  const out: Record<string, number> = {};
  for (const [k, raw] of entries) {
    if (!safeKey(k)) {
      c.add(`${path}.${k}`, "键名无效");
      continue;
    }
    if (typeof raw !== "number" || !Number.isFinite(raw)) {
      c.add(`${path}.${k}`, "应为有限数字");
      continue;
    }
    out[k] = raw;
  }
  return out;
}

function readStringRecord(
  parent: RawObj,
  key: string,
  path: string,
  c: Validator,
  opts: { required?: boolean; maxKeys: number; maxValue?: number; nonEmpty?: boolean; allowed?: readonly string[] },
): Record<string, string> | undefined {
  const obj = readObject(parent, key, path, c, opts.required);
  if (!obj) return undefined;
  const entries = Object.entries(obj);
  if (entries.length > opts.maxKeys) {
    c.add(path, `最多允许 ${opts.maxKeys} 项`);
    return undefined;
  }
  const out: Record<string, string> = {};
  for (const [k, raw] of entries) {
    if (!safeKey(k)) {
      c.add(`${path}.${k}`, "键名无效");
      continue;
    }
    if (typeof raw !== "string") {
      c.add(`${path}.${k}`, "应为字符串");
      continue;
    }
    if (opts.maxValue !== undefined && raw.length > opts.maxValue) {
      c.add(`${path}.${k}`, `长度不能超过 ${opts.maxValue}`);
      continue;
    }
    if (opts.nonEmpty && raw.trim().length === 0) {
      c.add(`${path}.${k}`, "不能为空");
      continue;
    }
    if (opts.allowed && !opts.allowed.includes(raw)) {
      c.add(`${path}.${k}`, `取值无效（允许：${opts.allowed.join(" / ")}）`);
      continue;
    }
    out[k] = raw;
  }
  return out;
}

function readBoolRecordKeyed(parent: RawObj, key: string, path: string, c: Validator, opts: { required?: boolean; maxKeys: number }): Record<string, boolean[]> | undefined {
  const obj = readObject(parent, key, path, c, opts.required);
  if (!obj) return undefined;
  const entries = Object.entries(obj);
  if (entries.length > opts.maxKeys) {
    c.add(path, `最多允许 ${opts.maxKeys} 项`);
    return undefined;
  }
  const out: Record<string, boolean[]> = {};
  for (const [k, raw] of entries) {
    if (!safeKey(k)) {
      c.add(`${path}.${k}`, "键名无效");
      continue;
    }
    if (!Array.isArray(raw)) {
      c.add(`${path}.${k}`, "应为布尔数组");
      continue;
    }
    if (raw.length > 4) {
      c.add(`${path}.${k}`, "最多允许 4 项");
      continue;
    }
    if (raw.some((v) => typeof v !== "boolean")) {
      c.add(`${path}.${k}`, "应为布尔数组");
      continue;
    }
    const steps = [0, 1, 2, 3].map((i) => raw[i] === true);
    if (steps.some(Boolean)) out[k] = steps;
  }
  return out;
}

// ---------- Item parsers ----------

function parseChapter(raw: unknown, path: string, c: Validator): PodcastChapter | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const startSec = readNumber(raw, "startSec", `${path}.startSec`, c, { required: true, min: 0, max: 1e7 });
  const title = readString(raw, "title", `${path}.title`, c, { max: 1000 }) ?? "";
  if (startSec === undefined) return null;
  return { startSec, title };
}

function parsePerson(raw: unknown, path: string, c: Validator): PodcastPerson | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const name = readString(raw, "name", `${path}.name`, c, { max: 500 }) ?? "";
  const role = readString(raw, "role", `${path}.role`, c, { max: 200 }) ?? "";
  const href = readString(raw, "href", `${path}.href`, c, { max: 8192 }) ?? "";
  const img = readString(raw, "img", `${path}.img`, c, { max: 8192 }) ?? "";
  return { name, role, href, img };
}

function parseAlternate(raw: unknown, path: string, c: Validator): PodcastAlternate | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const type = readString(raw, "type", `${path}.type`, c, { max: 200 }) ?? "";
  const length = readNumber(raw, "length", `${path}.length`, c, { min: 0, max: 1e12 }) ?? 0;
  const sourcesRaw = raw["sources"];
  const sources: Array<{ uri: string; contentType: string }> = [];
  if (sourcesRaw !== undefined) {
    if (!Array.isArray(sourcesRaw)) {
      c.add(`${path}.sources`, "应为数组");
    } else if (sourcesRaw.length > LIMIT.alternateSources) {
      c.add(`${path}.sources`, `最多允许 ${LIMIT.alternateSources} 项`);
    } else {
      for (let i = 0; i < sourcesRaw.length; i++) {
        const item = sourcesRaw[i];
        const sp = `${path}.sources[${i}]`;
        if (!isObject(item)) {
          c.add(sp, "应为对象");
          continue;
        }
        sources.push({
          uri: readString(item, "uri", `${sp}.uri`, c, { max: 8192 }) ?? "",
          contentType: readString(item, "contentType", `${sp}.contentType`, c, { max: 200 }) ?? "",
        });
      }
    }
  }
  return { type, length, sources };
}

function parseRssItem(raw: unknown, path: string, c: Validator): RssItem | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const guid = readString(raw, "guid", `${path}.guid`, c, { required: true, nonEmpty: true, max: 1024 });
  const title = readString(raw, "title", `${path}.title`, c, { required: true, nonEmpty: true, max: 2000 });
  const pubDateMillis = readNullableNumber(raw, "pubDateMillis", `${path}.pubDateMillis`, c);
  const durationSec = readNumber(raw, "durationSec", `${path}.durationSec`, c, { min: 0, max: 1e7 }) ?? 0;
  const audioUrl = readNullableString(raw, "audioUrl", `${path}.audioUrl`, c, 8192);
  const videoUrl = readNullableString(raw, "videoUrl", `${path}.videoUrl`, c, 8192);
  const videoMime = readNullableString(raw, "videoMime", `${path}.videoMime`, c, 200);
  const description = readString(raw, "description", `${path}.description`, c, { max: 500000 }) ?? "";
  const link = readString(raw, "link", `${path}.link`, c, { max: 8192 }) ?? "";
  const transcriptUrl = readNullableString(raw, "transcriptUrl", `${path}.transcriptUrl`, c, 8192);
  const chapters = readArray(raw, "chapters", `${path}.chapters`, c, LIMIT.chapters, (v, p) => parseChapter(v, p, c)) ?? [];
  const chaptersUrl = readNullableString(raw, "chaptersUrl", `${path}.chaptersUrl`, c, 8192);
  const imageUrl = readString(raw, "imageUrl", `${path}.imageUrl`, c, { max: 8192 }) ?? "";
  const persons = readArray(raw, "persons", `${path}.persons`, c, LIMIT.persons, (v, p) => parsePerson(v, p, c)) ?? [];
  const alternates = readArray(raw, "alternates", `${path}.alternates`, c, LIMIT.alternates, (v, p) => parseAlternate(v, p, c)) ?? [];
  if (guid === undefined || title === undefined) return null;
  return {
    guid,
    title,
    pubDateMillis,
    durationSec,
    audioUrl,
    videoUrl,
    videoMime,
    description,
    link,
    transcriptUrl,
    chapters,
    chaptersUrl,
    imageUrl,
    persons,
    alternates,
  };
}

function parseSubscription(raw: unknown, path: string, c: Validator): PodcastSubscription | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 256 });
  const title = readString(raw, "title", `${path}.title`, c, { required: true, nonEmpty: true, max: 1000 });
  const feedUrl = readString(raw, "feedUrl", `${path}.feedUrl`, c, { required: true, nonEmpty: true, max: 8192 });
  const htmlUrl = readString(raw, "htmlUrl", `${path}.htmlUrl`, c, { max: 8192 }) ?? "";
  const imageUrl = readString(raw, "imageUrl", `${path}.imageUrl`, c, { max: 8192 }) ?? "";
  const description = readString(raw, "description", `${path}.description`, c, { max: 500000 }) ?? "";
  const link = readString(raw, "link", `${path}.link`, c, { max: 8192 }) ?? "";
  const lastFetchedAt = readNumber(raw, "lastFetchedAt", `${path}.lastFetchedAt`, c, { min: 0 }) ?? 0;
  const items = readArray(raw, "items", `${path}.items`, c, LIMIT.itemsPerSub, (v, p) => parseRssItem(v, p, c), { required: true }) ?? [];
  if (id === undefined || title === undefined || feedUrl === undefined) return null;
  return { id, title, feedUrl, htmlUrl, imageUrl, description, link, lastFetchedAt, items };
}

function parseStringList(raw: unknown, path: string, c: Validator, max: number, maxLen = 1024, nonEmpty = true): string[] {
  if (!Array.isArray(raw)) {
    c.add(path, "应为数组");
    return [];
  }
  if (raw.length > max) {
    c.add(path, `最多允许 ${max} 项`);
    return [];
  }
  const out: string[] = [];
  for (let i = 0; i < raw.length; i++) {
    const item = raw[i];
    const p = `${path}[${i}]`;
    if (typeof item !== "string") {
      c.add(p, "应为字符串");
      continue;
    }
    if (nonEmpty && item.trim().length === 0) {
      c.add(p, "不能为空");
      continue;
    }
    if (item.length > maxLen) {
      c.add(p, `长度不能超过 ${maxLen}`);
      continue;
    }
    out.push(item);
  }
  return out;
}

function parseStringIdList(parent: RawObj, key: string, path: string, c: Validator, max: number): string[] {
  const raw = parent[key];
  if (raw === undefined) {
    c.add(path, "缺少该字段");
    return [];
  }
  return parseStringList(raw, path, c, max);
}

function parseSavedEpisode(raw: unknown, path: string, c: Validator): SavedEpisode | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const subId = readString(raw, "subId", `${path}.subId`, c, { required: true, nonEmpty: true, max: 256 });
  const guid = readString(raw, "guid", `${path}.guid`, c, { required: true, nonEmpty: true, max: 1024 });
  const title = readString(raw, "title", `${path}.title`, c, { required: true, max: 2000 });
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const artwork = readString(raw, "artwork", `${path}.artwork`, c, { max: 8192 }) ?? "";
  const durationSec = readNumber(raw, "durationSec", `${path}.durationSec`, c, { min: 0, max: 1e7 }) ?? 0;
  const savedAt = readNumber(raw, "savedAt", `${path}.savedAt`, c, { min: 0 }) ?? 0;
  if (subId === undefined || guid === undefined || title === undefined) return null;
  return { subId, guid, title, show, artwork, durationSec, savedAt };
}

function parsePlaybackRecord(raw: unknown, path: string, c: Validator): PlaybackRecord | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const key = readString(raw, "key", `${path}.key`, c, { required: true, nonEmpty: true, max: 1200 });
  const subId = readString(raw, "subId", `${path}.subId`, c, { required: true, nonEmpty: true, max: 256 });
  const guid = readString(raw, "guid", `${path}.guid`, c, { required: true, nonEmpty: true, max: 1024 });
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const title = readString(raw, "title", `${path}.title`, c, { max: 2000 }) ?? "";
  const artwork = readString(raw, "artwork", `${path}.artwork`, c, { max: 8192 }) ?? "";
  const positionSec = readNumber(raw, "positionSec", `${path}.positionSec`, c, { required: true, min: 0, max: 1e7 });
  const durationSec = readNumber(raw, "durationSec", `${path}.durationSec`, c, { min: 0, max: 1e7 }) ?? 0;
  const finished = readBoolean(raw, "finished", `${path}.finished`, c) ?? false;
  const updatedAt = readNumber(raw, "updatedAt", `${path}.updatedAt`, c, { required: true, min: 0 });
  if (key === undefined || subId === undefined || guid === undefined || positionSec === undefined || updatedAt === undefined) return null;
  return { key, subId, guid, show, title, artwork, positionSec, durationSec, finished, updatedAt };
}

function parseLibraryBookmark(raw: unknown, path: string, c: Validator): BookmarkRecord | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 200 });
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { required: true, nonEmpty: true, max: 1024 });
  const episodeTitle = readString(raw, "episodeTitle", `${path}.episodeTitle`, c, { max: 2000 }) ?? "";
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const subId = readString(raw, "subId", `${path}.subId`, c, { max: 256 }) ?? "";
  const guid = readString(raw, "guid", `${path}.guid`, c, { max: 1024 }) ?? "";
  const startSec = readNumber(raw, "startSec", `${path}.startSec`, c, { required: true, min: 0, max: 1e7 });
  const endSec = readNumber(raw, "endSec", `${path}.endSec`, c, { min: 0, max: 1e7 }) ?? 0;
  const text = readString(raw, "text", `${path}.text`, c, { required: true, max: 50000 });
  const zh = readString(raw, "zh", `${path}.zh`, c, { max: 50000 }) ?? "";
  const createdAt = readNumber(raw, "createdAt", `${path}.createdAt`, c, { min: 0 }) ?? 0;
  if (id === undefined || episodeId === undefined || startSec === undefined || text === undefined) return null;
  return { id, episodeId, episodeTitle, show, subId, guid, startSec, endSec, text, zh, createdAt };
}

function parseEpisodeNote(raw: unknown, path: string, c: Validator): EpisodeNote | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 200 });
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { required: true, nonEmpty: true, max: 1024 });
  const subId = readString(raw, "subId", `${path}.subId`, c, { max: 256 }) ?? "";
  const guid = readString(raw, "guid", `${path}.guid`, c, { max: 1024 }) ?? "";
  const episodeTitle = readString(raw, "episodeTitle", `${path}.episodeTitle`, c, { max: 2000 }) ?? "";
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const body = readString(raw, "body", `${path}.body`, c, { required: true, max: 100000 });
  const createdAt = readNumber(raw, "createdAt", `${path}.createdAt`, c, { min: 0 }) ?? 0;
  if (id === undefined || episodeId === undefined || body === undefined) return null;
  return { id, episodeId, subId, guid, episodeTitle, show, body, createdAt };
}

function parseInbox(raw: RawObj, path: string, c: Validator): InboxState {
  const auto = readBoolean(raw, "auto", `${path}.auto`, c, true) ?? true;
  const read = readNumberRecord(raw, "read", `${path}.read`, c, { required: true, maxKeys: LIMIT.inboxKeys }) ?? {};
  const removed = readNumberRecord(raw, "removed", `${path}.removed`, c, { required: true, maxKeys: LIMIT.inboxKeys }) ?? {};
  return { auto, read, removed };
}

function parseDownloadPrefs(raw: RawObj, path: string, c: Validator): DownloadPrefs {
  const includeTranscript = readBoolean(raw, "includeTranscript", `${path}.includeTranscript`, c, true) ?? false;
  const wifiOnly = readBoolean(raw, "wifiOnly", `${path}.wifiOnly`, c, true) ?? false;
  return { includeTranscript, wifiOnly };
}

function parseListenEntry(raw: unknown, path: string, c: Validator): ListeningEntry | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { required: true, nonEmpty: true, max: 1024 });
  const month = readString(raw, "month", `${path}.month`, c, { required: true, max: 7 });
  const date = readString(raw, "date", `${path}.date`, c, { required: true, max: 10 });
  const seconds = readNumber(raw, "seconds", `${path}.seconds`, c, { required: true, min: 0.1, max: 1e8 });
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "未知节目";
  const title = readString(raw, "title", `${path}.title`, c, { max: 2000 }) ?? "未命名单集";
  if (month !== undefined && !/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) {
    c.add(`${path}.month`, "应为 YYYY-MM");
  }
  if (date !== undefined && !/^\d{4}-\d{2}-\d{2}$/.test(date)) {
    c.add(`${path}.date`, "应为 YYYY-MM-DD");
  } else if (date !== undefined && month !== undefined && !date.startsWith(`${month}-`)) {
    c.add(`${path}.date`, "应与 month 一致");
  }
  if (episodeId === undefined || month === undefined || date === undefined || seconds === undefined) return null;
  return { episodeId, show, title, seconds: Math.round(seconds * 10) / 10, month, date };
}

function parseRootWord(raw: unknown, path: string, c: Validator): { word: string; meaning: string } | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const word = readString(raw, "word", `${path}.word`, c, { max: 200 }) ?? "";
  const meaning = readString(raw, "meaning", `${path}.meaning`, c, { max: 2000 }) ?? "";
  return { word, meaning };
}

function parseVocabItem(raw: unknown, path: string, c: Validator): VocabItem | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const word = readString(raw, "word", `${path}.word`, c, { required: true, nonEmpty: true, max: 200 });
  if (word === undefined) return null;
  const at = readNumber(raw, "at", `${path}.at`, c, { min: 0 }) ?? 0;
  const item: VocabItem = {
    word,
    phonetic: readString(raw, "phonetic", `${path}.phonetic`, c, { max: 500 }) ?? "",
    meaning: readString(raw, "meaning", `${path}.meaning`, c, { max: 5000 }) ?? "",
    example: readString(raw, "example", `${path}.example`, c, { max: 10000 }) ?? "",
    example_zh: readString(raw, "example_zh", `${path}.example_zh`, c, { max: 5000 }) ?? "",
    source: readString(raw, "source", `${path}.source`, c, { max: 1000 }) ?? "",
    at,
    status: readString(raw, "status", `${path}.status`, c, { allowed: ["learning", "known", "ignored"] }) ?? "learning",
    ease: readNumber(raw, "ease", `${path}.ease`, c, { min: 0.01, max: 10 }) ?? 2.5,
    interval: readNumber(raw, "interval", `${path}.interval`, c, { min: 0, max: 1e6 }) ?? 0,
    reps: readNumber(raw, "reps", `${path}.reps`, c, { integer: true, min: 0, max: 1e9 }) ?? 0,
    lapses: readNumber(raw, "lapses", `${path}.lapses`, c, { integer: true, min: 0, max: 1e9 }) ?? 0,
    due: readNumber(raw, "due", `${path}.due`, c, { min: 0 }) ?? at,
    last_review: readNumber(raw, "last_review", `${path}.last_review`, c, { min: 0 }) ?? 0,
    start: readNumber(raw, "start", `${path}.start`, c, { min: 0, max: 1e7 }) ?? 0,
    end: readNumber(raw, "end", `${path}.end`, c, { min: 0, max: 1e7 }) ?? 0,
    episode_id: readString(raw, "episode_id", `${path}.episode_id`, c, { max: 1024 }) ?? "",
    show_slug: readString(raw, "show_slug", `${path}.show_slug`, c, { max: 500 }) ?? "",
    episode_title: readString(raw, "episode_title", `${path}.episode_title`, c, { max: 2000 }) ?? "",
    root_breakdown: readString(raw, "root_breakdown", `${path}.root_breakdown`, c, { max: 10000 }) ?? "",
    root_meaning: readString(raw, "root_meaning", `${path}.root_meaning`, c, { max: 5000 }) ?? "",
    same_root: readArray(raw, "same_root", `${path}.same_root`, c, LIMIT.sameRoot, (v, p) => parseRootWord(v, p, c)) ?? [],
    memory_hook: readString(raw, "memory_hook", `${path}.memory_hook`, c, { max: 10000 }) ?? "",
  };
  return item;
}

function parseExcerpt(raw: unknown, path: string, c: Validator): Excerpt | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 500 });
  const text = readString(raw, "text", `${path}.text`, c, { required: true, nonEmpty: true, max: 50000 });
  const start = readNumber(raw, "start", `${path}.start`, c, { required: true, min: 0, max: 1e7 });
  const end = readNumber(raw, "end", `${path}.end`, c, { required: true, min: 0, max: 1e7 });
  const note = readString(raw, "note", `${path}.note`, c, { max: 20000 }) ?? "";
  const createdAt = readNumber(raw, "createdAt", `${path}.createdAt`, c, { min: 0 }) ?? 0;
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { max: 1024 }) ?? "";
  const episodeTitle = readString(raw, "episodeTitle", `${path}.episodeTitle`, c, { max: 2000 }) ?? "";
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const vocabRaw = raw["vocab"];
  let vocab: string[] = [];
  if (vocabRaw === undefined) vocab = [];
  else if (!Array.isArray(vocabRaw)) c.add(`${path}.vocab`, "应为数组");
  else if (vocabRaw.length > LIMIT.excerptVocab) c.add(`${path}.vocab`, `最多允许 ${LIMIT.excerptVocab} 项`);
  else {
    for (let i = 0; i < vocabRaw.length; i++) {
      if (typeof vocabRaw[i] !== "string") c.add(`${path}.vocab[${i}]`, "应为字符串");
      else if ((vocabRaw[i] as string).length > 200) c.add(`${path}.vocab[${i}]`, "长度不能超过 200");
      else vocab.push(vocabRaw[i] as string);
    }
  }
  if (id === undefined || text === undefined || start === undefined || end === undefined) return null;
  return { id, text, start, end, note, createdAt, episodeId, episodeTitle, show, vocab };
}

function parseReaderPrefs(raw: RawObj, path: string, c: Validator): ReaderPrefs {
  const fontSp = readNumber(raw, "fontSp", `${path}.fontSp`, c, { required: true, min: 16, max: 28 }) ?? 17;
  const lead = readNumber(raw, "lead", `${path}.lead`, c, { required: true, min: 1.3, max: 1.65 }) ?? 1.5;
  const paraDp = readNumber(raw, "paraDp", `${path}.paraDp`, c, { required: true, min: 6, max: 36 }) ?? 18;
  const bilingual = readBoolean(raw, "bilingual", `${path}.bilingual`, c, true) ?? true;
  const trLang = readString(raw, "trLang", `${path}.trLang`, c, { required: true, allowed: ["zh", "en"] });
  const wordMode = readBoolean(raw, "wordMode", `${path}.wordMode`, c, true) ?? true;
  const autoScroll = readBoolean(raw, "autoScroll", `${path}.autoScroll`, c, true) ?? true;
  return { fontSp, lead, paraDp, bilingual, trLang: trLang === "zh" ? "zh" : "en", wordMode, autoScroll };
}

function parseLocalBookmark(raw: unknown, path: string, c: Validator): LocalBookmark | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 500 });
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { required: true, nonEmpty: true, max: 1024 });
  const startSec = readNumber(raw, "startSec", `${path}.startSec`, c, { required: true, min: 0, max: 1e7 });
  const quote = readString(raw, "quote", `${path}.quote`, c, { max: 50000 }) ?? "";
  const zh = readString(raw, "zh", `${path}.zh`, c, { max: 50000 }) ?? "";
  const source = readString(raw, "source", `${path}.source`, c, { max: 1000 }) ?? "";
  const createdAt = readNumber(raw, "createdAt", `${path}.createdAt`, c, { min: 0 }) ?? 0;
  if (id === undefined || episodeId === undefined || startSec === undefined) return null;
  return { id, episodeId, startSec, quote, zh, source, createdAt };
}

function parseLocalNote(raw: unknown, path: string, c: Validator): LocalNote | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 500 });
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { required: true, nonEmpty: true, max: 1024 });
  const episodeTitle = readString(raw, "episodeTitle", `${path}.episodeTitle`, c, { max: 2000 }) ?? "";
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const kind = readString(raw, "kind", `${path}.kind`, c, { allowed: ["intensive", "line"] });
  const title = readString(raw, "title", `${path}.title`, c, { max: 500 }) ?? "";
  const body = readString(raw, "body", `${path}.body`, c, { required: true, max: 100000 });
  const quote = readString(raw, "quote", `${path}.quote`, c, { max: 50000 }) ?? "";
  const source = readString(raw, "source", `${path}.source`, c, { max: 1000 }) ?? "";
  const startSec = readNumber(raw, "startSec", `${path}.startSec`, c, { min: 0, max: 1e7 }) ?? 0;
  const at = readNumber(raw, "at", `${path}.at`, c, { min: 0 }) ?? 0;
  if (id === undefined || episodeId === undefined || body === undefined) return null;
  return {
    id,
    episodeId,
    episodeTitle,
    show,
    kind: kind === "intensive" ? "intensive" : "line",
    title,
    body,
    quote,
    source,
    startSec,
    at,
  };
}

function parseUnifiedBookmark(raw: unknown, path: string, c: Validator): UnifiedBookmark | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 500 });
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { required: true, nonEmpty: true, max: 1024 });
  const subId = readString(raw, "subId", `${path}.subId`, c, { max: 256 }) ?? "";
  const guid = readString(raw, "guid", `${path}.guid`, c, { max: 1024 }) ?? "";
  const episodeTitle = readString(raw, "episodeTitle", `${path}.episodeTitle`, c, { max: 2000 }) ?? "";
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const startSec = readNumber(raw, "startSec", `${path}.startSec`, c, { required: true, min: 0, max: 1e7 });
  const endSec = readNumber(raw, "endSec", `${path}.endSec`, c, { min: 0, max: 1e7 }) ?? 0;
  const quote = readString(raw, "quote", `${path}.quote`, c, { max: 50000 }) ?? "";
  const zh = readString(raw, "zh", `${path}.zh`, c, { max: 50000 }) ?? "";
  const source = readString(raw, "source", `${path}.source`, c, { max: 1000 }) ?? "";
  const title = readString(raw, "title", `${path}.title`, c, { max: 500 }) ?? "";
  const createdAt = readNumber(raw, "createdAt", `${path}.createdAt`, c, { min: 0 }) ?? 0;
  const origin = readString(raw, "origin", `${path}.origin`, c, { required: true, allowed: ["library", "transcript"] }) as
    | "library"
    | "transcript"
    | undefined;
  if (id === undefined || episodeId === undefined || startSec === undefined || origin === undefined) return null;
  return { id, episodeId, subId, guid, episodeTitle, show, startSec, endSec, quote, zh, source, title, createdAt, origin };
}

function parseUnifiedNote(raw: unknown, path: string, c: Validator): UnifiedNote | null {
  if (!isObject(raw)) {
    c.add(path, "应为对象");
    return null;
  }
  const id = readString(raw, "id", `${path}.id`, c, { required: true, nonEmpty: true, max: 500 });
  const episodeId = readString(raw, "episodeId", `${path}.episodeId`, c, { required: true, nonEmpty: true, max: 1024 });
  const subId = readString(raw, "subId", `${path}.subId`, c, { max: 256 }) ?? "";
  const guid = readString(raw, "guid", `${path}.guid`, c, { max: 1024 }) ?? "";
  const episodeTitle = readString(raw, "episodeTitle", `${path}.episodeTitle`, c, { max: 2000 }) ?? "";
  const show = readString(raw, "show", `${path}.show`, c, { max: 1000 }) ?? "";
  const kind = readString(raw, "kind", `${path}.kind`, c, { required: true, allowed: ["episode", "line", "intensive"] }) as
    | "episode"
    | "line"
    | "intensive"
    | undefined;
  const title = readString(raw, "title", `${path}.title`, c, { max: 500 }) ?? "";
  const body = readString(raw, "body", `${path}.body`, c, { required: true, max: 100000 });
  const quote = readString(raw, "quote", `${path}.quote`, c, { max: 50000 }) ?? "";
  const source = readString(raw, "source", `${path}.source`, c, { max: 1000 }) ?? "";
  const startSec = readNumber(raw, "startSec", `${path}.startSec`, c, { min: 0, max: 1e7 }) ?? 0;
  const createdAt = readNumber(raw, "createdAt", `${path}.createdAt`, c, { min: 0 }) ?? 0;
  const updatedAt = readNumber(raw, "updatedAt", `${path}.updatedAt`, c, { min: 0 }) ?? createdAt;
  const origin = readString(raw, "origin", `${path}.origin`, c, { required: true, allowed: ["library", "transcript"] }) as
    | "library"
    | "transcript"
    | undefined;
  if (id === undefined || episodeId === undefined || kind === undefined || body === undefined || origin === undefined) return null;
  return { id, episodeId, subId, guid, episodeTitle, show, kind, title, body, quote, source, startSec, createdAt, updatedAt, origin };
}

// ---------- Unified notes normalization (shared by snapshot create & parse) ----------

function normKeyText(s: string): string {
  return s.trim().toLowerCase().replace(/\s+/g, " ");
}

function backupBookmarkKey(b: UnifiedBookmark): string {
  return `${b.episodeId.trim()}@${b.startSec.toFixed(2)}@${normKeyText(b.quote)}`;
}

function backupNoteKey(n: UnifiedNote): string {
  return `${n.episodeId.trim()}@${Math.round(n.createdAt)}@${normKeyText(n.body)}@${normKeyText(n.quote)}`;
}

function mergeBackupBookmarkPair(a: UnifiedBookmark, b: UnifiedBookmark): UnifiedBookmark {
  const primary = a.createdAt > b.createdAt || (a.createdAt === b.createdAt && a.id <= b.id) ? a : b;
  const secondary = primary === a ? b : a;
  return {
    id: primary.id,
    episodeId: primary.episodeId,
    subId: primary.subId || secondary.subId,
    guid: primary.guid || secondary.guid,
    episodeTitle: primary.episodeTitle || secondary.episodeTitle,
    show: primary.show || secondary.show,
    startSec: primary.startSec,
    endSec: primary.endSec || secondary.endSec,
    quote: primary.quote || secondary.quote,
    zh: primary.zh || secondary.zh,
    source: primary.source || secondary.source,
    title: primary.title || secondary.title,
    createdAt: Math.max(a.createdAt, b.createdAt),
    origin: primary.origin,
  };
}

function mergeBackupNotePair(a: UnifiedNote, b: UnifiedNote): UnifiedNote {
  const newerA = a.updatedAt || a.createdAt;
  const newerB = b.updatedAt || b.createdAt;
  const primary =
    newerA > newerB ||
    (newerA === newerB && (a.createdAt > b.createdAt || (a.createdAt === b.createdAt && a.id <= b.id)))
      ? a
      : b;
  const secondary = primary === a ? b : a;
  return {
    id: primary.id,
    episodeId: primary.episodeId,
    subId: primary.subId || secondary.subId,
    guid: primary.guid || secondary.guid,
    episodeTitle: primary.episodeTitle || secondary.episodeTitle,
    show: primary.show || secondary.show,
    kind: primary.kind,
    title: primary.title || secondary.title,
    body: primary.body || secondary.body,
    quote: primary.quote || secondary.quote,
    source: primary.source || secondary.source,
    startSec: primary.startSec || secondary.startSec,
    createdAt: primary.createdAt || secondary.createdAt,
    updatedAt: Math.max(a.updatedAt || a.createdAt, b.updatedAt || b.createdAt),
    origin: primary.origin,
  };
}

function mergeBackupBookmarks(lists: UnifiedBookmark[][]): UnifiedBookmark[] {
  const byId = new Map<string, UnifiedBookmark>();
  const order: string[] = [];
  for (const list of lists) {
    for (const rec of list) {
      const prev = byId.get(rec.id);
      if (prev) byId.set(rec.id, mergeBackupBookmarkPair(prev, rec));
      else {
        byId.set(rec.id, rec);
        order.push(rec.id);
      }
    }
  }
  const byKey = new Map<string, string>();
  const out: UnifiedBookmark[] = [];
  for (const id of order) {
    const rec = byId.get(id)!;
    const key = backupBookmarkKey(rec);
    const prevId = byKey.get(key);
    if (prevId) {
      const idx = out.findIndex((x) => x.id === prevId);
      if (idx >= 0) {
        const merged = mergeBackupBookmarkPair(out[idx], rec);
        out[idx] = merged;
        byKey.set(key, merged.id);
      }
    } else {
      byKey.set(key, rec.id);
      out.push(rec);
    }
  }
  return out;
}

function mergeBackupNotes(lists: UnifiedNote[][]): UnifiedNote[] {
  const byId = new Map<string, UnifiedNote>();
  const order: string[] = [];
  for (const list of lists) {
    for (const rec of list) {
      const prev = byId.get(rec.id);
      if (prev) byId.set(rec.id, mergeBackupNotePair(prev, rec));
      else {
        byId.set(rec.id, rec);
        order.push(rec.id);
      }
    }
  }
  const byKey = new Map<string, string>();
  const out: UnifiedNote[] = [];
  for (const id of order) {
    const rec = byId.get(id)!;
    const key = backupNoteKey(rec);
    const prevId = byKey.get(key);
    if (prevId) {
      const idx = out.findIndex((x) => x.id === prevId);
      if (idx >= 0) {
        const merged = mergeBackupNotePair(out[idx], rec);
        out[idx] = merged;
        byKey.set(key, merged.id);
      }
    } else {
      byKey.set(key, rec.id);
      out.push(rec);
    }
  }
  return out;
}

function fromLibraryBookmark(b: BookmarkRecord): UnifiedBookmark {
  return {
    id: b.id,
    episodeId: b.episodeId,
    subId: b.subId,
    guid: b.guid,
    episodeTitle: b.episodeTitle,
    show: b.show,
    startSec: b.startSec,
    endSec: b.endSec,
    quote: b.text,
    zh: b.zh,
    source: "",
    title: "",
    createdAt: b.createdAt,
    origin: "library",
  };
}

function fromTranscriptBookmark(b: LocalBookmark): UnifiedBookmark {
  return {
    id: b.id,
    episodeId: b.episodeId,
    subId: "",
    guid: "",
    episodeTitle: "",
    show: "",
    startSec: b.startSec,
    endSec: 0,
    quote: b.quote,
    zh: b.zh,
    source: b.source,
    title: "",
    createdAt: b.createdAt,
    origin: "transcript",
  };
}

function toLibraryBookmark(b: UnifiedBookmark): BookmarkRecord {
  return {
    id: b.id,
    episodeId: b.episodeId,
    episodeTitle: b.episodeTitle,
    show: b.show,
    subId: b.subId,
    guid: b.guid,
    startSec: b.startSec,
    endSec: b.endSec,
    text: b.quote,
    zh: b.zh,
    createdAt: b.createdAt,
  };
}

function toTranscriptBookmark(b: UnifiedBookmark): LocalBookmark {
  return {
    id: b.id,
    episodeId: b.episodeId,
    startSec: b.startSec,
    quote: b.quote,
    zh: b.zh,
    source: b.source,
    createdAt: b.createdAt,
  };
}

function fromLibraryNote(n: EpisodeNote): UnifiedNote {
  return {
    id: n.id,
    episodeId: n.episodeId,
    subId: n.subId,
    guid: n.guid,
    episodeTitle: n.episodeTitle,
    show: n.show,
    kind: "episode",
    title: "",
    body: n.body,
    quote: "",
    source: "",
    startSec: 0,
    createdAt: n.createdAt,
    updatedAt: n.createdAt,
    origin: "library",
  };
}

function fromTranscriptNote(n: LocalNote): UnifiedNote {
  return {
    id: n.id,
    episodeId: n.episodeId,
    subId: "",
    guid: "",
    episodeTitle: n.episodeTitle,
    show: n.show,
    kind: n.kind === "intensive" ? "intensive" : "line",
    title: n.title,
    body: n.body,
    quote: n.quote,
    source: n.source,
    startSec: n.startSec,
    createdAt: n.at,
    updatedAt: n.at,
    origin: "transcript",
  };
}

function toLibraryNote(n: UnifiedNote): EpisodeNote {
  return {
    id: n.id,
    episodeId: n.episodeId,
    subId: n.subId,
    guid: n.guid,
    episodeTitle: n.episodeTitle,
    show: n.show,
    body: n.body,
    createdAt: n.createdAt,
  };
}

function toTranscriptNote(n: UnifiedNote): LocalNote {
  return {
    id: n.id,
    episodeId: n.episodeId,
    episodeTitle: n.episodeTitle,
    show: n.show,
    kind: n.kind === "intensive" ? "intensive" : "line",
    title: n.title,
    body: n.body,
    quote: n.quote,
    source: n.source,
    startSec: n.startSec,
    at: n.createdAt,
  };
}

/**
 * Merge legacy `library/bookmarks|notes` + `reading/bookmarks|notes` with the canonical `notes` section,
 * dedupe (id + episode/time/content) and regenerate both legacy partitions for old restore paths.
 */
export function normalizeBackupData(data: BackupData): BackupData {
  const notesSection = data.notes;
  const canonicalBookmarks = mergeBackupBookmarks([
    data.library.bookmarks.map(fromLibraryBookmark),
    data.reading.bookmarks.map(fromTranscriptBookmark),
    notesSection ? notesSection.bookmarks : [],
  ]).sort((a, b) => b.createdAt - a.createdAt || a.id.localeCompare(b.id));
  const canonicalNotes = mergeBackupNotes([
    data.library.notes.map(fromLibraryNote),
    data.reading.notes.map(fromTranscriptNote),
    notesSection ? notesSection.notes : [],
  ]).sort((a, b) => b.createdAt - a.createdAt || a.id.localeCompare(b.id));
  return {
    subscriptions: data.subscriptions,
    library: {
      followed: data.library.followed,
      favorites: data.library.favorites,
      history: data.library.history,
      episodeFavorites: data.library.episodeFavorites,
      bookmarks: canonicalBookmarks.filter((b) => b.origin === "library").map(toLibraryBookmark),
      notes: canonicalNotes.filter((n) => n.origin === "library").map(toLibraryNote),
      inbox: data.library.inbox,
      downloadPrefs: data.library.downloadPrefs,
      records: data.library.records,
    },
    listening: data.listening,
    study: data.study,
    excerpts: data.excerpts,
    reading: {
      readerPrefs: data.reading.readerPrefs,
      bookmarks: canonicalBookmarks.filter((b) => b.origin === "transcript").map(toTranscriptBookmark),
      notes: canonicalNotes.filter((n) => n.origin === "transcript").map(toTranscriptNote),
      intensiveProgress: data.reading.intensiveProgress,
    },
    preferences: data.preferences,
    notes: { version: 2, bookmarks: canonicalBookmarks, notes: canonicalNotes },
  };
}

function parseAiPrefs(raw: RawObj, path: string, c: Validator): BackupAiPreferences {
  const llm = readObject(raw, "llm", `${path}.llm`, c, true);
  const llmOut = {
    provider: llm ? readString(llm, "provider", `${path}.llm.provider`, c, { required: true, nonEmpty: true, max: 100 }) ?? "" : "",
    endpoint: llm ? readString(llm, "endpoint", `${path}.llm.endpoint`, c, { max: 2048 }) ?? "" : "",
    model: llm ? readString(llm, "model", `${path}.llm.model`, c, { max: 200 }) ?? "" : "",
  };
  const tr = readObject(raw, "translate", `${path}.translate`, c, true);
  const translateOut = {
    engine: tr ? readString(tr, "engine", `${path}.translate.engine`, c, { required: true, nonEmpty: true, max: 100 }) ?? "" : "",
    target: tr ? readString(tr, "target", `${path}.translate.target`, c, { required: true, nonEmpty: true, max: 100 }) ?? "" : "",
    endpoint: tr ? readString(tr, "endpoint", `${path}.translate.endpoint`, c, { max: 2048 }) ?? "" : "",
    region: tr ? readString(tr, "region", `${path}.translate.region`, c, { max: 100 }) ?? "" : "",
    model: tr ? readString(tr, "model", `${path}.translate.model`, c, { max: 200 }) ?? "" : "",
  };
  const lang = readString(raw, "lang", `${path}.lang`, c, { required: true, nonEmpty: true, max: 100 }) ?? "简体中文";
  const studyTarget = readString(raw, "studyTarget", `${path}.studyTarget`, c, { required: true, nonEmpty: true, max: 100 }) ?? "简体中文";
  return { llm: llmOut, translate: translateOut, lang, studyTarget };
}

function parseRules(raw: unknown, path: string, c: Validator): RuleEntry[] {
  if (!Array.isArray(raw)) {
    c.add(path, "应为数组");
    return [];
  }
  if (raw.length > LIMIT.rules) {
    c.add(path, `最多允许 ${LIMIT.rules} 项`);
    return [];
  }
  let validShapes = true;
  for (let i = 0; i < raw.length; i++) {
    const item = raw[i];
    const p = `${path}[${i}]`;
    if (!isObject(item)) {
      c.add(p, "应为对象");
      validShapes = false;
      continue;
    }
    if ("rule" in item && !isObject(item.rule)) {
      c.add(`${p}.rule`, "应为对象");
      validShapes = false;
    }
    if ("enabled" in item && typeof item.enabled !== "boolean") {
      c.add(`${p}.enabled`, "应为布尔值");
      validShapes = false;
    }
  }
  if (!validShapes) return [];
  const parsed = parseRuleEntries(raw);
  if (!parsed) {
    c.add(path, "规则列表格式无效");
    return [];
  }
  return parsed;
}

function parsePreferences(raw: RawObj, path: string, c: Validator): BackupPreferences {
  const appearance = readString(raw, "appearance", `${path}.appearance`, c, { required: true, allowed: ["system", "light", "dark"] }) as Appearance | undefined;
  const a11yRaw = readObject(raw, "a11y", `${path}.a11y`, c, true);
  const a11y: A11ySettings = {
    highContrast: a11yRaw ? readBoolean(a11yRaw, "highContrast", `${path}.a11y.highContrast`, c, true) ?? false : false,
    eink: a11yRaw ? readBoolean(a11yRaw, "eink", `${path}.a11y.eink`, c, true) ?? false : false,
    reduceMotion: a11yRaw ? readBoolean(a11yRaw, "reduceMotion", `${path}.a11y.reduceMotion`, c, true) ?? false : false,
    fontScale: a11yRaw ? readNumber(a11yRaw, "fontScale", `${path}.a11y.fontScale`, c, { required: true, min: 0.8, max: 1.6 }) ?? 1 : 1,
  };
  const playbackRate = readNumber(raw, "playbackRate", `${path}.playbackRate`, c, { required: true, min: 0.5, max: 2 }) ?? 1;
  const radioSort = readString(raw, "radioSort", `${path}.radioSort`, c, { required: true, allowed: ["default", "name", "bitrate", "quality"] }) as RadioSort | undefined;
  const radioGroup = readString(raw, "radioGroup", `${path}.radioGroup`, c, { required: true, allowed: ["none", "country", "language", "category"] }) as RadioGroupBy | undefined;
  const adRaw = readObject(raw, "adPlayer", `${path}.adPlayer`, c, true);
  const adPlayer: AdPlayerSettings = {
    autoSkip: adRaw ? readBoolean(adRaw, "autoSkip", `${path}.adPlayer.autoSkip`, c, true) ?? false : false,
    level: adRaw ? (readString(adRaw, "level", `${path}.adPlayer.level`, c, { required: true, allowed: ["off", "ads", "ads_promo", "all"] }) as AdPlayerSettings["level"]) ?? "ads" : "ads",
    strongOnly: adRaw ? readBoolean(adRaw, "strongOnly", `${path}.adPlayer.strongOnly`, c, true) ?? true : true,
    mark: adRaw ? readBoolean(adRaw, "mark", `${path}.adPlayer.mark`, c, true) ?? true : true,
  };
  const aiRaw = readObject(raw, "ai", `${path}.ai`, c, true);
  const ai = aiRaw ? parseAiPrefs(aiRaw, `${path}.ai`, c) : { llm: { provider: "", endpoint: "", model: "" }, translate: { engine: "", target: "", endpoint: "", region: "", model: "" }, lang: "简体中文", studyTarget: "简体中文" };
  let rules: RuleEntry[] = [];
  if (raw["rules"] === undefined) c.add(`${path}.rules`, "缺少该字段");
  else rules = parseRules(raw["rules"], `${path}.rules`, c);
  const speakerNames = readStringRecord(raw, "speakerNames", `${path}.speakerNames`, c, { required: true, maxKeys: LIMIT.speakerNames, maxValue: 64, nonEmpty: true }) ?? {};
  return {
    appearance: appearance ?? "system",
    a11y,
    playbackRate,
    radioSort: radioSort ?? "default",
    radioGroup: radioGroup ?? "none",
    adPlayer,
    ai,
    rules,
    speakerNames,
  };
}

// ---------- Snapshot parse ----------

export function parseSnapshot(text: string): ParseSnapshotResult {
  const c = new Validator();
  if (typeof text !== "string" || text.trim().length === 0) {
    return { ok: false, errors: ["备份文件为空"] };
  }
  if (utf8ByteLength(text) > MAX_BACKUP_TEXT_BYTES) {
    return { ok: false, errors: [`备份文件过大（上限 ${Math.round(MAX_BACKUP_TEXT_BYTES / 1024 / 1024)} MB）`] };
  }
  let rootRaw: unknown;
  try {
    rootRaw = JSON.parse(text);
  } catch (err) {
    const msg = err instanceof Error && err.message ? err.message : "无法解析";
    return { ok: false, errors: [`文件不是有效的 JSON：${msg}`] };
  }
  if (!isObject(rootRaw)) return { ok: false, errors: ["备份文件格式不正确：根节点应为对象"] };
  const root = rootRaw;

  const app = readString(root, "app", "app", c, { required: true, max: 100 });
  if (app !== undefined && app !== BACKUP_APP_ID) {
    return { ok: false, errors: [`不是 ${BACKUP_APP_ID} 备份文件`] };
  }
  const platform = readString(root, "platform", "platform", c, { required: true, max: 50 });
  if (platform !== undefined && platform !== BACKUP_PLATFORM) {
    return { ok: false, errors: [`备份平台不受支持：${platform}`] };
  }
  const versionRaw = root["schemaVersion"];
  if (versionRaw === undefined) {
    return { ok: false, errors: ["缺少备份格式版本（schemaVersion）"] };
  }
  if (typeof versionRaw !== "number" || !Number.isInteger(versionRaw)) {
    return { ok: false, errors: ["备份格式版本无效（schemaVersion 应为整数）"] };
  }
  if (versionRaw !== BACKUP_SCHEMA_VERSION) {
    return { ok: false, errors: [`不支持的备份版本：${versionRaw}（仅支持 ${BACKUP_SCHEMA_VERSION}）`] };
  }
  const exportedAt = readString(root, "exportedAt", "exportedAt", c, { required: true, nonEmpty: true, max: 100 });
  if (exportedAt !== undefined && Number.isNaN(Date.parse(exportedAt))) {
    c.add("exportedAt", "导出时间无效");
  }
  let skipped: string[] = [];
  if (root["skipped"] !== undefined) {
    skipped = parseStringList(root["skipped"], "skipped", c, 50, 200, false);
  }
  const dataRaw = readObject(root, "data", "data", c, true);
  if (!dataRaw || c.total > 0) return { ok: false, errors: c.finalize() };

  // Each section is parsed independently so multiple failures are reported together.
  const subscriptions = readArray(dataRaw, "subscriptions", "data.subscriptions", c, LIMIT.subscriptions, (v, p) => parseSubscription(v, p, c), { required: true }) ?? [];

  const libraryRaw = readObject(dataRaw, "library", "data.library", c, true);
  let library: BackupData["library"] = {
    followed: [],
    favorites: [],
    history: [],
    episodeFavorites: [],
    bookmarks: [],
    notes: [],
    inbox: { auto: true, read: {}, removed: {} },
    downloadPrefs: { includeTranscript: false, wifiOnly: false },
    records: [],
  };
  if (libraryRaw) {
    const lp = "data.library";
    library = {
      followed: parseStringIdList(libraryRaw, "followed", `${lp}.followed`, c, LIMIT.stringIds),
      favorites: parseStringIdList(libraryRaw, "favorites", `${lp}.favorites`, c, LIMIT.stringIds),
      history: parseStringIdList(libraryRaw, "history", `${lp}.history`, c, LIMIT.stringIds),
      episodeFavorites:
        readArray(libraryRaw, "episodeFavorites", `${lp}.episodeFavorites`, c, LIMIT.savedEpisodes, (v, p) => parseSavedEpisode(v, p, c), { required: true }) ?? [],
      bookmarks: readArray(libraryRaw, "bookmarks", `${lp}.bookmarks`, c, LIMIT.bookmarks, (v, p) => parseLibraryBookmark(v, p, c), { required: true }) ?? [],
      notes: readArray(libraryRaw, "notes", `${lp}.notes`, c, LIMIT.notes, (v, p) => parseEpisodeNote(v, p, c), { required: true }) ?? [],
      inbox: (() => {
        const inboxRaw = readObject(libraryRaw, "inbox", `${lp}.inbox`, c, true);
        return inboxRaw ? parseInbox(inboxRaw, `${lp}.inbox`, c) : { auto: true, read: {}, removed: {} };
      })(),
      downloadPrefs: (() => {
        const dpRaw = readObject(libraryRaw, "downloadPrefs", `${lp}.downloadPrefs`, c, true);
        return dpRaw ? parseDownloadPrefs(dpRaw, `${lp}.downloadPrefs`, c) : { includeTranscript: false, wifiOnly: false };
      })(),
      records:
        libraryRaw["records"] === undefined
          ? []
          : readArray(libraryRaw, "records", `${lp}.records`, c, LIMIT.playbackRecords, (v, p) => parsePlaybackRecord(v, p, c)) ?? [],
    };
  }

  const listeningRaw = readObject(dataRaw, "listening", "data.listening", c, true);
  let listening: ListeningLog = { entries: [], finished: [] };
  if (listeningRaw) {
    listening = {
      entries: readArray(listeningRaw, "entries", "data.listening.entries", c, LIMIT.listening, (v, p) => parseListenEntry(v, p, c), { required: true }) ?? [],
      finished: readArray(listeningRaw, "finished", "data.listening.finished", c, LIMIT.listening, (v, p) => parseListenEntry(v, p, c), { required: true }) ?? [],
    };
  }

  const studyRaw = readObject(dataRaw, "study", "data.study", c, true);
  let study: BackupData["study"] = { vocab: [], status: {} };
  if (studyRaw) {
    study = {
      vocab: readArray(studyRaw, "vocab", "data.study.vocab", c, LIMIT.vocab, (v, p) => parseVocabItem(v, p, c), { required: true }) ?? [],
      status:
        readStringRecord(studyRaw, "status", "data.study.status", c, {
          required: true,
          maxKeys: LIMIT.statusKeys,
          maxValue: 200,
          nonEmpty: true,
          allowed: ["learning", "known", "ignored"],
        }) ?? {},
    };
  }

  const excerpts = readArray(dataRaw, "excerpts", "data.excerpts", c, LIMIT.excerpts, (v, p) => parseExcerpt(v, p, c), { required: true }) ?? [];

  const readingRaw = readObject(dataRaw, "reading", "data.reading", c, true);
  let reading: BackupData["reading"] = {
    readerPrefs: { fontSp: 17, lead: 1.5, paraDp: 18, bilingual: true, trLang: "en", wordMode: true, autoScroll: true },
    bookmarks: [],
    notes: [],
    intensiveProgress: {},
  };
  if (readingRaw) {
    const rp = "data.reading";
    const prefsRaw = readObject(readingRaw, "readerPrefs", `${rp}.readerPrefs`, c, true);
    reading = {
      readerPrefs: prefsRaw ? parseReaderPrefs(prefsRaw, `${rp}.readerPrefs`, c) : { fontSp: 17, lead: 1.5, paraDp: 18, bilingual: true, trLang: "en", wordMode: true, autoScroll: true },
      bookmarks: readArray(readingRaw, "bookmarks", `${rp}.bookmarks`, c, LIMIT.readingBookmarks, (v, p) => parseLocalBookmark(v, p, c), { required: true }) ?? [],
      notes: readArray(readingRaw, "notes", `${rp}.notes`, c, LIMIT.readingNotes, (v, p) => parseLocalNote(v, p, c), { required: true }) ?? [],
      intensiveProgress: readBoolRecordKeyed(readingRaw, "intensiveProgress", `${rp}.intensiveProgress`, c, { required: true, maxKeys: LIMIT.intensive }) ?? {},
    };
  }

  let notesSection: BackupNotes | undefined;
  if (dataRaw["notes"] !== undefined) {
    const np = "data.notes";
    const notesRaw = readObject(dataRaw, "notes", np, c, true);
    if (notesRaw) {
      readNumber(notesRaw, "version", `${np}.version`, c, { min: 1, max: 10, integer: true });
      const nBookmarks =
        readArray(notesRaw, "bookmarks", `${np}.bookmarks`, c, LIMIT.unifiedBookmarks, (v, p) => parseUnifiedBookmark(v, p, c), { required: true }) ?? [];
      const nNotes =
        readArray(notesRaw, "notes", `${np}.notes`, c, LIMIT.unifiedNotes, (v, p) => parseUnifiedNote(v, p, c), { required: true }) ?? [];
      notesSection = { version: 2, bookmarks: nBookmarks, notes: nNotes };
    }
  }

  const preferencesRaw = readObject(dataRaw, "preferences", "data.preferences", c, true);
  const preferences: BackupPreferences = preferencesRaw
    ? parsePreferences(preferencesRaw, "data.preferences", c)
    : {
        appearance: "system",
        a11y: { highContrast: false, eink: false, reduceMotion: false, fontScale: 1 },
        playbackRate: 1,
        radioSort: "default",
        radioGroup: "none",
        adPlayer: { autoSkip: false, level: "ads", strongOnly: true, mark: true },
        ai: { llm: { provider: "", endpoint: "", model: "" }, translate: { engine: "", target: "", endpoint: "", region: "", model: "" }, lang: "简体中文", studyTarget: "简体中文" },
        rules: [],
        speakerNames: {},
      };

  if (c.total > 0) return { ok: false, errors: c.finalize() };
  const normalizedData = normalizeBackupData({
    subscriptions,
    library,
    listening,
    study,
    excerpts,
    reading,
    preferences,
    notes: notesSection,
  });
  return {
    ok: true,
    snapshot: {
      app: BACKUP_APP_ID,
      platform: BACKUP_PLATFORM,
      schemaVersion: BACKUP_SCHEMA_VERSION,
      exportedAt: exportedAt ?? new Date(0).toISOString(),
      skipped,
      data: normalizedData,
    },
  };
}

// ---------- Snapshot creation ----------

export function createSnapshot(data: BackupData, nowMs: number = Date.now()): BackupSnapshot {
  const date = new Date(nowMs);
  if (!Number.isFinite(nowMs) || Number.isNaN(date.getTime())) throw new RangeError("无效的导出时间");
  const clone = JSON.parse(JSON.stringify(data)) as BackupData;
  return {
    app: BACKUP_APP_ID,
    platform: BACKUP_PLATFORM,
    schemaVersion: BACKUP_SCHEMA_VERSION,
    exportedAt: date.toISOString(),
    skipped: [...SKIPPED_SENSITIVE_FIELDS],
    data: normalizeBackupData(clone),
  };
}

export function serializeSnapshot(snapshot: BackupSnapshot): string {
  return JSON.stringify(snapshot, null, 2) + "\n";
}

export function utf8ByteLength(text: string): number {
  let bytes = 0;
  for (const ch of text) {
    const cp = ch.codePointAt(0) ?? 0;
    bytes += cp <= 0x7f ? 1 : cp <= 0x7ff ? 2 : cp <= 0xffff ? 3 : 4;
  }
  return bytes;
}

function pad2(n: number): string {
  return String(n).padStart(2, "0");
}

/** Local-time file name: MyTranscript-backup-YYYYMMDD-HHmm.json */
export function backupFilename(nowMs: number = Date.now()): string {
  const d = new Date(nowMs);
  if (Number.isNaN(d.getTime())) throw new RangeError("无效的导出时间");
  const date = `${d.getFullYear()}${pad2(d.getMonth() + 1)}${pad2(d.getDate())}`;
  const time = `${pad2(d.getHours())}${pad2(d.getMinutes())}`;
  return `MyTranscript-backup-${date}-${time}.json`;
}

export function emptyBackupData(): BackupData {
  return {
    subscriptions: [],
    library: {
      followed: [],
      favorites: [],
      history: [],
      episodeFavorites: [],
      bookmarks: [],
      notes: [],
      inbox: { auto: true, read: {}, removed: {} },
      downloadPrefs: { includeTranscript: false, wifiOnly: false },
      records: [],
    },
    listening: { entries: [], finished: [] },
    study: { vocab: [], status: {} },
    excerpts: [],
    reading: {
      readerPrefs: { fontSp: 17, lead: 1.5, paraDp: 18, bilingual: true, trLang: "en", wordMode: true, autoScroll: true },
      bookmarks: [],
      notes: [],
      intensiveProgress: {},
    },
    preferences: {
      appearance: "system",
      a11y: { highContrast: false, eink: false, reduceMotion: false, fontScale: 1 },
      playbackRate: 1,
      radioSort: "default",
      radioGroup: "none",
      adPlayer: { autoSkip: false, level: "ads", strongOnly: true, mark: true },
      ai: {
        llm: { provider: "openai", endpoint: "", model: "" },
        translate: { engine: "mymemory", target: "简体中文", endpoint: "", region: "", model: "" },
        lang: "简体中文",
        studyTarget: "简体中文",
      },
      rules: [],
      speakerNames: {},
    },
    notes: { version: 2, bookmarks: [], notes: [] },
  };
}

// ---------- Merge rules (never clear current data; incoming overrides matching keys) ----------

export function mergeUniqueStrings(local: readonly string[], incoming: readonly string[]): string[] {
  const out: string[] = [];
  const seen = new Set<string>();
  for (const item of [...local, ...incoming]) {
    if (seen.has(item)) continue;
    seen.add(item);
    out.push(item);
  }
  return out;
}

/** Imported history is newest-first; keep it visible inside the store's 24-entry cap while retaining local tail. */
export function mergeHistory(local: readonly string[], incoming: readonly string[]): string[] {
  return mergeUniqueStrings(incoming, local).slice(0, LIMIT.history);
}

function subscriptionKey(sub: PodcastSubscription): string {
  const feed = sub.feedUrl.trim().toLowerCase();
  return feed ? `feed:${feed}` : `id:${sub.id}`;
}

export function mergeSubscriptions(local: readonly PodcastSubscription[], incoming: readonly PodcastSubscription[]): PodcastSubscription[] {
  const map = new Map<string, PodcastSubscription>();
  for (const sub of local) map.set(subscriptionKey(sub), sub);
  for (const sub of incoming) map.set(subscriptionKey(sub), sub);
  return [...map.values()];
}

function episodeKey(subId: string, guid: string): string {
  return `${subId}|${guid}`;
}

export function mergeSavedEpisodes(local: readonly SavedEpisode[], incoming: readonly SavedEpisode[]): SavedEpisode[] {
  const map = new Map<string, SavedEpisode>();
  for (const item of local) map.set(episodeKey(item.subId, item.guid), item);
  for (const item of incoming) map.set(episodeKey(item.subId, item.guid), item);
  return [...map.values()];
}

export function mergeById<T extends { id: string }>(local: readonly T[], incoming: readonly T[]): T[] {
  const map = new Map<string, T>();
  for (const item of local) map.set(item.id, item);
  for (const item of incoming) map.set(item.id, item);
  return [...map.values()];
}

export function mergeInbox(local: InboxState, incoming: InboxState): InboxState {
  return {
    auto: incoming.auto,
    read: { ...local.read, ...incoming.read },
    removed: { ...local.removed, ...incoming.removed },
  };
}

function listenKey(entry: ListeningEntry): string {
  return `${entry.episodeId}|${entry.date}`;
}

export function mergeListening(local: ListeningLog, incoming: ListeningLog): ListeningLog {
  const entries = new Map<string, ListeningEntry>();
  for (const item of local.entries) entries.set(listenKey(item), item);
  for (const item of incoming.entries) {
    const prev = entries.get(listenKey(item));
    if (!prev || item.seconds >= prev.seconds) entries.set(listenKey(item), item);
  }
  const finished = new Map<string, ListeningEntry>();
  for (const item of local.finished) finished.set(listenKey(item), item);
  for (const item of incoming.finished) {
    if (!finished.has(listenKey(item))) finished.set(listenKey(item), item);
  }
  return { entries: [...entries.values()], finished: [...finished.values()] };
}

function vocabKey(word: string): string {
  return cleanWord(word) ?? word.trim().toLowerCase();
}

export function mergeStudy(local: { vocab: readonly VocabItem[]; status: Record<string, string> }, incoming: { vocab: readonly VocabItem[]; status: Record<string, string> }): { vocab: VocabItem[]; status: Record<string, string> } {
  const vocab = new Map<string, VocabItem>();
  for (const item of local.vocab) vocab.set(vocabKey(item.word), item);
  for (const item of incoming.vocab) vocab.set(vocabKey(item.word), item);
  return {
    vocab: [...vocab.values()],
    status: { ...local.status, ...incoming.status },
  };
}

export function mergeExcerpts(local: readonly Excerpt[], incoming: readonly Excerpt[]): Excerpt[] {
  return mergeById(local, incoming);
}

export function mergeIntensive(local: Record<string, boolean[]>, incoming: Record<string, boolean[]>): Record<string, boolean[]> {
  return { ...local, ...incoming };
}

export function mergeReading(local: BackupData["reading"], incoming: BackupData["reading"]): BackupData["reading"] {
  return {
    readerPrefs: { ...incoming.readerPrefs },
    bookmarks: mergeById(local.bookmarks, incoming.bookmarks),
    notes: mergeById(local.notes, incoming.notes),
    intensiveProgress: mergeIntensive(local.intensiveProgress, incoming.intensiveProgress),
  };
}

export function mergeSpeakerNames(local: Record<string, string>, incoming: Record<string, string>): Record<string, string> {
  return { ...local, ...incoming };
}

export function mergeRules(local: readonly RuleEntry[], incoming: readonly RuleEntry[]): RuleEntry[] {
  const map = new Map<number, RuleEntry>();
  for (const entry of local) map.set(entry.rule.id, entry);
  for (const entry of incoming) map.set(entry.rule.id, entry);
  return [...map.values()];
}

// ---------- Restore report ----------

export function restoreReportFor(data: BackupData): RestoreReport {
  const canonical = normalizeBackupData(data).notes ?? { version: 2, bookmarks: [], notes: [] };
  const report: RestoreReport = {
    subscriptions: data.subscriptions.length,
    following: data.library.followed.length,
    favorites: data.library.favorites.length,
    history: data.library.history.length,
    playbackRecords: data.library.records.length,
    episodeFavorites: data.library.episodeFavorites.length,
    bookmarks: canonical.bookmarks.length,
    notes: canonical.notes.length,
    readingBookmarks: 0,
    readingNotes: 0,
    listeningEntries: data.listening.entries.length,
    listeningFinished: data.listening.finished.length,
    vocab: data.study.vocab.length,
    excerpts: data.excerpts.length,
    preferences: true,
    total: 0,
  };
  report.total =
    report.subscriptions +
    report.following +
    report.favorites +
    report.history +
    report.playbackRecords +
    report.episodeFavorites +
    report.bookmarks +
    report.notes +
    report.readingBookmarks +
    report.readingNotes +
    report.listeningEntries +
    report.listeningFinished +
    report.vocab +
    report.excerpts;
  return report;
}

export function restoreSummary(report: RestoreReport): string {
  const parts: string[] = [];
  if (report.subscriptions > 0) parts.push(`订阅 ${report.subscriptions}`);
  const favorites = report.favorites + report.episodeFavorites;
  if (favorites > 0) parts.push(`收藏 ${favorites}`);
  if (report.following > 0) parts.push(`关注 ${report.following}`);
  if (report.history > 0) parts.push(`历史 ${report.history}`);
  if (report.playbackRecords > 0) parts.push(`播放进度 ${report.playbackRecords}`);
  const listening = report.listeningEntries + report.listeningFinished;
  if (listening > 0) parts.push(`收听 ${listening}`);
  if (report.vocab > 0) parts.push(`生词 ${report.vocab}`);
  if (report.excerpts > 0) parts.push(`摘录 ${report.excerpts}`);
  const marks = report.bookmarks + report.readingBookmarks;
  if (marks > 0) parts.push(`书签 ${marks}`);
  const notes = report.notes + report.readingNotes;
  if (notes > 0) parts.push(`笔记 ${notes}`);
  if (parts.length === 0) return "已恢复偏好设置";
  return `已恢复 ${report.total} 条：${parts.join(" · ")}`;
}
