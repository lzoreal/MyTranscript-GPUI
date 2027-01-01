// Runtime wiring for backup: collects real app state and applies validated snapshots back into stores.

import { Storage } from "nsh";
import {
  a11y,
  appearance,
  favorites,
  flushPersistence,
  followed,
  history,
  playbackRate,
  podcastSubscriptions,
  radioGroup,
  radioSort,
  setAppearance,
  setPlaybackRate,
  updateA11y,
} from "../../store";
import {
  bootstrapAiState,
  commitExcerpts,
  commitStudy,
  excerptStore,
  settings,
  speakerNames,
  studyStore,
  updateSettings,
} from "../../ai/state";
import { adPlayerSettings, updateAdPlayerSettings } from "../../ai/adplayer_state";
import { commitRules, ruleEntries } from "../../ai/rules_state";
import { KEYS } from "../../study/store";
import { flushListening, listeningLog } from "../../study/listening_store";
import { Study } from "../../study/srs";
import { ExcerptStore } from "../../study/excerpts";
import {
  bookmarks as libraryBookmarks,
  downloadPrefs,
  ensureLibraryBoot,
  episodeFavorites,
  episodeNotes,
  exportPlaybackRecords,
  inboxState,
  persistSoon as persistLibrarySoon,
  restorePlaybackRecords,
  updateDownloadPrefs,
} from "../library/state";
import {
  bookmarks as readerBookmarks,
  bootstrapAndroidTranscript,
  intensiveProgress,
  localNotes,
  readerPrefs,
  updateReaderPrefs,
} from "../transcript/transcriptState";
import {
  backupFilename,
  createSnapshot,
  MAX_BACKUP_ITEMS_PER_SUB,
  MAX_BACKUP_TEXT_BYTES,
  mergeById,
  mergeExcerpts,
  mergeHistory,
  mergeInbox,
  mergeIntensive,
  mergeListening,
  mergeRules,
  mergeSavedEpisodes,
  mergeSpeakerNames,
  mergeStudy,
  mergeSubscriptions,
  mergeUniqueStrings,
  restoreReportFor,
  serializeSnapshot,
  utf8ByteLength,
  type BackupData,
  type BackupPreferences,
  type BackupSnapshot,
  type RestoreReport,
} from "./backup";

// Mirrors the private KEYS table in ../transcript/transcriptState.ts (bulk restore writes those stores directly).
const READING_KEYS = {
  bookmarks: "mt.android.transcript.bookmarks",
  notes: "mt.android.transcript.notes",
  intensive: "mt.android.transcript.intensive",
} as const;

export interface BackupOverview {
  subscriptions: number;
  following: number;
  favorites: number;
  history: number;
  playbackRecords: number;
  episodeFavorites: number;
  libraryBookmarks: number;
  readingBookmarks: number;
  libraryNotes: number;
  readingNotes: number;
  listeningEntries: number;
  listeningFinished: number;
  vocab: number;
  excerpts: number;
}

export function backupOverview(): BackupOverview {
  const log = listeningLog();
  const study = studyStore();
  const excerpts = excerptStore();
  return {
    subscriptions: podcastSubscriptions().length,
    following: followed().length,
    favorites: favorites().length,
    history: history().length,
    playbackRecords: exportPlaybackRecords().length,
    episodeFavorites: episodeFavorites().length,
    libraryBookmarks: libraryBookmarks().length,
    readingBookmarks: readerBookmarks().length,
    libraryNotes: episodeNotes().length,
    readingNotes: localNotes().length,
    listeningEntries: log.entries.length,
    listeningFinished: log.finished.length,
    vocab: study.vocab.length,
    excerpts: excerpts.items.length,
  };
}

/** Builds the sanitized snapshot payload from live stores. Credentials are never read into it. */
export function collectBackupData(): BackupData {
  const ai = settings();
  const preferences: BackupPreferences = {
    appearance: appearance(),
    a11y: { ...a11y() },
    playbackRate: playbackRate(),
    radioSort: radioSort(),
    radioGroup: radioGroup(),
    adPlayer: { ...adPlayerSettings() },
    ai: {
      llm: { provider: ai.llm.provider, endpoint: ai.llm.endpoint, model: ai.llm.model },
      translate: {
        engine: ai.translate.engine,
        target: ai.translate.target,
        endpoint: ai.translate.endpoint,
        region: ai.translate.region,
        model: ai.translate.model,
      },
      lang: ai.lang,
      studyTarget: ai.studyTarget,
    },
    rules: ruleEntries(),
    speakerNames: { ...speakerNames() },
  };
  const log = listeningLog();
  const study = studyStore();
  const inbox = inboxState();
  return {
    subscriptions: podcastSubscriptions().map((sub) => ({
      ...sub,
      items: sub.items.slice(0, MAX_BACKUP_ITEMS_PER_SUB),
    })),
    library: {
      followed: followed(),
      favorites: favorites(),
      history: history(),
      episodeFavorites: episodeFavorites(),
      bookmarks: libraryBookmarks(),
      notes: episodeNotes(),
      inbox: { auto: inbox.auto, read: { ...inbox.read }, removed: { ...inbox.removed } },
      downloadPrefs: { ...downloadPrefs() },
      records: exportPlaybackRecords(),
    },
    listening: { entries: log.entries, finished: log.finished },
    study: { vocab: study.vocab, status: { ...study.status } },
    excerpts: excerptStore().items,
    reading: {
      readerPrefs: { ...readerPrefs() },
      bookmarks: readerBookmarks(),
      notes: localNotes(),
      intensiveProgress: { ...intensiveProgress() },
    },
    preferences,
  };
}

/** Exports the current app data as versioned JSON text. Throws when the snapshot exceeds the size limit. */
export function exportSnapshot(nowMs: number = Date.now()): string {
  const snapshot = createSnapshot(collectBackupData(), nowMs);
  const text = serializeSnapshot(snapshot);
  if (utf8ByteLength(text) > MAX_BACKUP_TEXT_BYTES) {
    throw new Error(`备份内容过大（上限 ${Math.round(MAX_BACKUP_TEXT_BYTES / 1024 / 1024)} MB）`);
  }
  return text;
}

export { backupFilename };

/**
 * Merges a validated snapshot into live state and triggers every affected store's persistence.
 * Current data is never cleared: incoming records override matching keys and local-only records stay.
 */
export async function applySnapshot(snapshot: BackupSnapshot): Promise<RestoreReport> {
  await Promise.all([ensureLibraryBoot(), bootstrapAndroidTranscript(), bootstrapAiState()]).catch(() => {});
  const data = snapshot.data;

  // Main store: subscriptions, radio lists, appearance, playback and AI/rules preferences.
  podcastSubscriptions.set(mergeSubscriptions(podcastSubscriptions(), data.subscriptions));
  followed.set(mergeUniqueStrings(followed(), data.library.followed));
  favorites.set(mergeUniqueStrings(favorites(), data.library.favorites));
  history.set(mergeHistory(history(), data.library.history));
  setAppearance(data.preferences.appearance);
  updateA11y({ ...data.preferences.a11y });
  setPlaybackRate(data.preferences.playbackRate);
  radioSort.set(data.preferences.radioSort);
  radioGroup.set(data.preferences.radioGroup);
  updateAdPlayerSettings({ ...data.preferences.adPlayer });

  // AI settings: apply non-secret preferences, preserve the device's existing API keys.
  const curAi = settings();
  const ai = data.preferences.ai;
  updateSettings({
    llm: { ...curAi.llm, provider: ai.llm.provider, endpoint: ai.llm.endpoint, model: ai.llm.model },
    translate: {
      ...curAi.translate,
      engine: ai.translate.engine,
      target: ai.translate.target,
      endpoint: ai.translate.endpoint,
      region: ai.translate.region,
      model: ai.translate.model,
    },
    lang: ai.lang,
    studyTarget: ai.studyTarget,
  });
  commitRules(mergeRules(ruleEntries(), data.preferences.rules));
  const names = mergeSpeakerNames(speakerNames(), data.preferences.speakerNames);
  speakerNames.set(names);
  void Storage.setItem(KEYS.speakers, JSON.stringify(names)).catch(() => {});

  // Library: episode favorites, bookmarks, notes, inbox read/removed state and download prefs.
  episodeFavorites.set(mergeSavedEpisodes(episodeFavorites(), data.library.episodeFavorites));
  libraryBookmarks.set(mergeById(libraryBookmarks(), data.library.bookmarks));
  episodeNotes.set(mergeById(episodeNotes(), data.library.notes));
  inboxState.set(mergeInbox(inboxState(), data.library.inbox));
  updateDownloadPrefs({ ...data.library.downloadPrefs });
  restorePlaybackRecords(data.library.records);
  persistLibrarySoon();

  // Listening history.
  listeningLog.set(mergeListening(listeningLog(), data.listening));
  await flushListening();

  // Study + excerpts.
  const mergedStudy = mergeStudy({ vocab: studyStore().vocab, status: { ...studyStore().status } }, data.study);
  commitStudy(Study.fromJSON(mergedStudy));
  const mergedExcerpts = mergeExcerpts(excerptStore().items, data.excerpts);
  const nextExcerpts = new ExcerptStore();
  nextExcerpts.items = mergedExcerpts;
  commitExcerpts(nextExcerpts);

  // Local transcript/reading state (persisted under the transcript store's own keys).
  updateReaderPrefs({ ...data.reading.readerPrefs });
  const rb = mergeById(readerBookmarks(), data.reading.bookmarks);
  readerBookmarks.set(rb);
  void Storage.setItem(READING_KEYS.bookmarks, JSON.stringify(rb)).catch(() => {});
  const rn = mergeById(localNotes(), data.reading.notes);
  localNotes.set(rn);
  void Storage.setItem(READING_KEYS.notes, JSON.stringify(rn)).catch(() => {});
  const ip = mergeIntensive(intensiveProgress(), data.reading.intensiveProgress);
  intensiveProgress.set(ip);
  void Storage.setItem(READING_KEYS.intensive, JSON.stringify(ip)).catch(() => {});

  await flushPersistence();
  return restoreReportFor(data);
}
