// Android-first Episode detail: hero, play/favorite/download/queue/share, progress, notes and panels.

import { View, effect, signal } from "nsh";
import { Input } from "nsh/base";
import {
  openScreen,
  playback,
  resolvedTheme,
  showToast,
  togglePlayback,
  track,
} from "../../store";
import { Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, EpisodeCover, ProgressLine, SectionTitle } from "./ui";
import { EpisodePanels } from "./EpisodePanels";
import { bootstrapAndroidTranscript } from "../transcript/transcriptState";
import {
  addEpisodeNote,
  downloadFor,
  enqueueEpisode,
  findEpisodeRef,
  formatDate,
  formatDuration,
  isEpisodeFavorite,
  notesForEpisode,
  openShow,
  playEpisodeRef,
  progressForKey,
  removeEpisodeNote,
  resumeDownload,
  retryDownload,
  selectedEpisode,
  shareEpisode,
  startDownload,
  toggleEpisodeFavorite,
  type EpisodeRef,
} from "./state";

const episodeNoteDraft = signal("");

function EpisodeNoteSection(props: { episode: EpisodeRef }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { sub, item, key } = props.episode;
    const notes = notesForEpisode(key);
    const draft = episodeNoteDraft();
    return (
      <View style={{ gap: 8 }}>
        <SectionTitle title="笔记" trailing={<Txt size={12} tone="dim">{notes.length > 0 ? `${notes.length} 条` : ""}</Txt>} />
        <View style={{ flexDirection: "row", gap: 8, alignItems: "flex-end" }}>
          <View style={{ flex: 1 }}>
            <Input
              testID="episode-note-input"
              value={draft}
              placeholder="记录这一集的想法"
              onChange={(e: { value: string }) => episodeNoteDraft.set(e.value)}
              style={{ minHeight: 44, paddingHorizontal: 14, paddingVertical: 9, borderRadius: 16, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
            />
          </View>
          <ActionPill
            label="保存"
            small
            primary
            disabled={!draft.trim()}
            testID="episode-note-save"
            onPress={() => {
              const saved = addEpisodeNote({
                episodeId: key,
                subId: sub.id,
                guid: item.guid,
                episodeTitle: item.title,
                show: sub.title,
                body: draft,
              });
              if (saved) {
                episodeNoteDraft.set("");
                showToast("已保存笔记");
              }
            }}
          />
        </View>
        {notes.map((n) => (
          <View testID={`episode-note-${n.id}`} style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 8 }}>
            <Txt size={13.5} tone="soft" leading={20} style={{ flex: 1 }}>
              {n.body}
            </Txt>
            <ActionPill label="删除" small testID={`episode-note-remove-${n.id}`} onPress={() => removeEpisodeNote(n.id)} />
          </View>
        ))}
      </View>
    );
  };
}

export function AndroidEpisodePage() {
  void bootstrapAndroidTranscript();
  let lastSelectionKey: string | null = null;
  effect(() => {
    const sel = selectedEpisode();
    const key = sel ? `${sel.subId}|${sel.guid}` : null;
    if (key === lastSelectionKey) return;
    lastSelectionKey = key;
    queueMicrotask(() => episodeNoteDraft.set(""));
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const sel = selectedEpisode();
    const ref = sel ? findEpisodeRef(sel.subId, sel.guid) : null;
    if (!ref) {
      return (
        <AndroidPage title="单集" testID="android-episode-page">
          <EmptyState testID="episode-missing-empty" title="单集已不在当前订阅" />
        </AndroidPage>
      );
    }
    const { sub, item } = ref;
    const t = track();
    const pb = playback();
    const isCurrent = t?.id === `episode:${sub.id}:${item.guid}`;
    const playing = isCurrent && (pb.status === "playing" || pb.status === "loading");
    const prog = progressForKey(ref.key);
    const savedPos = prog && !prog.finished ? prog.positionSec : 0;
    const duration = isCurrent && pb.duration > 0 ? pb.duration : prog?.durationSec || item.durationSec || 0;
    const pct = duration > 0 ? (isCurrent ? pb.current : savedPos) / duration : 0;
    const fav = isEpisodeFavorite(sub.id, item.guid);
    const dl = downloadFor(sub.id, item.guid);
    const date = formatDate(item.pubDateMillis);
    const durLabel = formatDuration(item.durationSec);
    const meta = [sub.title, date, durLabel, item.chapters?.length ? `${item.chapters.length} 章` : ""].filter(Boolean).join(" · ");
    const hasSource = Boolean(item.audioUrl || item.videoUrl);
    const dlLabel =
      dl?.status === "done"
        ? "已下载"
        : dl?.status === "downloading"
          ? `下载中 ${dl.total > 0 ? `${Math.min(99, Math.round((dl.received / dl.total) * 100))}%` : ""}`
          : dl?.status === "paused"
            ? "继续下载"
            : dl?.status === "error"
              ? "重试下载"
              : "下载";

    return (
      <AndroidPage title={sub.title || "单集"} testID="android-episode-page">
        <View style={{ flexDirection: "row", alignItems: "flex-start", gap: 16, paddingTop: 2 }}>
          <View
            role="button"
            accessibilityLabel={`打开节目 ${sub.title}`}
            testID="episode-open-show"
            onPress={() => openShow(sub.id)}
          >
            <EpisodeCover title={item.title} artwork={item.imageUrl || sub.imageUrl} toneId={sub.id} size={108} radius={22} />
          </View>
          <View style={{ flex: 1, gap: 6, paddingTop: 2 }}>
            <Txt font="title" size={21} weight={800} leading={28} numberOfLines={4}>
              {item.title}
            </Txt>
            <Txt size={12.5} tone="dim" leading={18} numberOfLines={2}>
              {meta}
            </Txt>
          </View>
        </View>

        {duration > 0 && (isCurrent || savedPos > 2) ? (
          <View style={{ gap: 6 }}>
            <ProgressLine value={pct} height={4} />
            <Txt size={12} tone="dim">
              {isCurrent
                ? `${pb.status === "ended" ? "已听完" : playing ? "正在播放" : "已暂停"} · ${formatDuration(Math.max(0, pb.current))} / ${formatDuration(duration)}`
                : `${prog?.finished ? "已听完" : `听到 ${formatDuration(savedPos)}`} / ${formatDuration(duration)}`}
            </Txt>
          </View>
        ) : null}

        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
          <ActionPill
            label={playing ? "暂停" : isCurrent ? "继续播放" : savedPos > 2 ? `继续 ${formatDuration(savedPos)}` : "播放"}
            primary
            disabled={!hasSource}
            testID="episode-play"
            onPress={() => {
              if (!hasSource) {
                showToast("该单集没有可播放的音频");
                return;
              }
              if (isCurrent) togglePlayback();
              else playEpisodeRef(ref, { openPlayer: false });
            }}
          />
          {savedPos > 2 && !playing ? (
            <ActionPill label="从头播放" testID="episode-replay" onPress={() => playEpisodeRef(ref, { openPlayer: false, fromStart: true })} />
          ) : null}
          <ActionPill label={fav ? "已收藏" : "收藏"} active={fav} testID="episode-favorite" onPress={() => toggleEpisodeFavorite(ref)} />
          <ActionPill
            label={dlLabel}
            testID="episode-download"
            active={dl?.status === "done"}
            disabled={!hasSource || dl?.status === "downloading"}
            onPress={() => {
              if (!hasSource) {
                showToast("该集没有可下载的音频或视频地址");
                return;
              }
              if (dl?.status === "done") {
                openScreen("android-downloads");
                return;
              }
              if (dl?.status === "paused") {
                resumeDownload(ref.key);
                return;
              }
              if (dl?.status === "error") {
                retryDownload(ref.key);
                return;
              }
              startDownload(ref);
            }}
          />
          <ActionPill label="加入队列" disabled={!hasSource} testID="episode-queue" onPress={() => enqueueEpisode(ref)} />
          <ActionPill label="分享" testID="episode-share" onPress={() => void shareEpisode(ref)} />
        </View>
        {dl?.status === "error" && dl.error ? (
          <Txt size={12} tone="danger" testID="episode-download-error">
            {dl.error}
          </Txt>
        ) : null}

        <EpisodePanels episode={ref} />
        <EpisodeNoteSection episode={ref} />
      </AndroidPage>
    );
  };
}

