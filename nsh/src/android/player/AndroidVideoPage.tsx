import { Image, Scroll, View, effect, signal } from "nsh";
import {
  goBack,
  openScreen,
  playback,
  playbackActive,
  resolvedTheme,
  showToast,
  track,
} from "../../store";
import { firstVideoStream } from "../../media/video";
import { readerMetrics, readerPrefs } from "../transcript/transcriptState";
import {
  downloadFor,
  episodeKey as downloadEpisodeKey,
  startDownload,
  type EpisodeRef,
} from "../library/state";
import { Chip, Cover, Icon, IconButton, Txt, formatTime, pressMotion } from "../../ui";
import {
  Notice,
  SectionLabel,
  Sheet,
  copyLineQuote,
  currentPlaybackError,
  playbackStatusLabel,
  shareLineQuote,
} from "./parts";
import type { SubtitleLine, VideoEpisode } from "./video/types";
import {
  collectVideoEpisodes,
  jumpToVideoTime,
  openPlayerForVideo,
  playVideoEpisode,
  retryVideoEpisode,
  toggleVideoEpisode,
  videoTrackId,
} from "./video/playback";
import {
  attachLoadedSubtitle,
  ensureVideoSubtitle,
  subtitleStateFor,
  subtitleStates,
} from "./video/subtitles";
import {
  LOCAL_VIDEO_TRACK_ID,
  formatBytes,
  invalidateLocalPick,
  localPlaybackLabel,
  localVideo,
  pickLocalVideo,
  previewLocalFrameAt,
  retryLocalFrame,
  toggleLocalPlayback,
  videoSelKey,
  videoSource,
} from "./video/local";
import { StageProgress } from "./video/StageProgress";
import { SubtitleStyleSheet } from "./video/SubtitleStyleSheet";

type VideoSheet = "none" | "style";
const videoSheet = signal<VideoSheet>("none");
const FRAME_FRACTIONS: Array<[string, string, number]> = [
  ["开头", "0", 0],
  ["25%", "25", 0.25],
  ["50%", "50", 0.5],
  ["75%", "75", 0.75],
];

function formatDate(ms: number): string {
  try {
    const d = new Date(ms);
    if (!Number.isFinite(d.getTime())) return "";
    const y = d.getFullYear();
    const m = String(d.getMonth() + 1).padStart(2, "0");
    const day = String(d.getDate()).padStart(2, "0");
    return `${y}-${m}-${day}`;
  } catch {
    return "";
  }
}

// ---------- Top bar ----------

function VideoTopBar() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ height: 58, paddingHorizontal: 8, flexDirection: "row", alignItems: "center", gap: 4 }}>
        <IconButton icon="back" label="返回" testID="android-video-back" size={42} iconSize={22} onPress={goBack} />
        <Txt font="title" size={21} weight={700} style={{ flex: 1 }} numberOfLines={1} testID="android-video-title">
          视频播放
        </Txt>
        <View
          role="button"
          accessibilityLabel="选择本地视频文件"
          testID="android-video-pick"
          onPress={() => void pickLocalVideo()}
          style={{
            height: 34,
            paddingHorizontal: 14,
            borderRadius: 999,
            backgroundColor: p.panel2,
            flexDirection: "row",
            alignItems: "center",
            gap: 6,
            ...pressMotion(r),
          } as any}
          activeStyle={{ opacity: 0.72 } as any}
        >
          <Icon name="plus" size={14} color={p.soft} />
          <Txt size={13} weight={600} tone="soft">
            本地文件
          </Txt>
        </View>
      </View>
    );
  };
}

// ---------- Stage ----------

function StageShell(props: { children?: any; badge?: string }) {
  return () => {
    const r = resolvedTheme();
    void r;
    return (
      <View
        testID="android-video-stage"
        style={{
          width: "100%",
          aspectRatio: 16 / 9,
          borderRadius: 22,
          backgroundColor: "#0d0e11",
          overflow: "hidden",
          alignItems: "center",
          justifyContent: "center",
        } as any}
      >
        {props.children}
        {props.badge ? (
          <View
            style={{
              position: "absolute",
              left: 12,
              top: 12,
              height: 26,
              paddingHorizontal: 10,
              borderRadius: 999,
              backgroundColor: "rgba(0,0,0,0.55)",
              alignItems: "center",
              justifyContent: "center",
            }}
          >
            <Txt size={11.5} weight={600} color="#ffffff" numberOfLines={1}>
              {props.badge}
            </Txt>
          </View>
        ) : null}
      </View>
    );
  };
}

function EpisodeStage(props: { ep: VideoEpisode }) {
  return () => {
    const r = resolvedTheme();
    const { ep } = props;
    const t = track();
    const isCur = t?.id === videoTrackId(ep.sub, ep.item);
    const state = playback();
    const playing = isCur && playbackActive();
    const buffering = isCur && state.buffering;
    const loading = isCur && state.status === "loading";
    const err = isCur ? currentPlaybackError() : null;
    const artwork = ep.item.imageUrl || ep.sub.imageUrl;
    const statusText = isCur ? (buffering || loading ? "缓冲中…" : playbackStatusLabel(state.status, false) || "未播放") : "未播放";
    return (
      <StageShell badge={`视频 · ${statusText}`}>
        {artwork ? (
          <Image
            src={artwork}
            fadeDuration={160}
            style={{ position: "absolute", left: 0, top: 0, width: "100%", height: "100%", objectFit: "cover", opacity: 0.78 } as any}
          />
        ) : (
          <Icon name="disc" size={54} color="#4a4d55" />
        )}
        <View style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundColor: "rgba(0,0,0,0.32)" }} />
        {err ? (
          <View style={{ alignItems: "center", gap: 10, paddingHorizontal: 24, marginBottom: 26 }}>
            <Txt size={14} weight={600} color="#ffffff" align="center" numberOfLines={3} testID="android-video-error">
              {`视频播放失败：${err.slice(0, 70)}`}
            </Txt>
            <Chip label="重试视频" testID="android-video-retry" onPress={() => retryVideoEpisode(ep)} />
          </View>
        ) : (
          <View style={{ alignItems: "center", gap: 10, marginBottom: 26 }}>
            <View
              role="button"
              accessibilityLabel={playing ? "暂停" : "播放"}
              testID="android-video-toggle"
              onPress={() => toggleVideoEpisode(ep)}
              style={{
                width: playing ? 48 : 62,
                height: playing ? 48 : 62,
                borderRadius: playing ? 24 : 31,
                backgroundColor: playing ? "rgba(255,255,255,0.24)" : "rgba(255,255,255,0.92)",
                alignItems: "center",
                justifyContent: "center",
                ...pressMotion(r),
              } as any}
              activeStyle={{ opacity: 0.8, transform: [{ scale: 0.95 }] } as any}
            >
              <Icon name={playing || buffering || loading ? "pause" : "play"} size={playing ? 20 : 26} color={playing ? "#ffffff" : "#111111"} />
            </View>
            <Txt size={12} weight={500} color="rgba(255,255,255,0.86)" testID="android-video-surface-note">
              音频播放 · 视频画面未接入
            </Txt>
          </View>
        )}
        {err === null && (buffering || loading) ? (
          <View
            testID="android-video-buffering"
            style={{
              position: "absolute",
              bottom: 54,
              paddingHorizontal: 10,
              paddingVertical: 4,
              borderRadius: 999,
              backgroundColor: "rgba(0,0,0,0.4)",
            }}
          >
            <Txt size={11} weight={500} color="#ffffff" numberOfLines={1}>
              视频缓冲中…
            </Txt>
          </View>
        ) : null}
        <StageProgress trackId={videoTrackId(ep.sub, ep.item)} fallbackDuration={ep.item.durationSec || 0} />
      </StageShell>
    );
  };
}

function LocalStage() {
  return () => {
    const lv = localVideo();
    if (!lv || lv.phase === "loading") {
      return (
        <StageShell badge="本地文件">
          <Txt size={13.5} color="rgba(255,255,255,0.78)">
            正在读取文件…
          </Txt>
        </StageShell>
      );
    }
    if (lv.phase === "error") {
      return (
        <StageShell badge="本地文件">
          <View style={{ paddingHorizontal: 26, alignItems: "center", gap: 8 }}>
            <Txt size={14} weight={600} color="#ffffff" align="center" testID="android-video-local-error">
              {lv.error ?? "无法读取"}
            </Txt>
            {lv.name ? (
              <Txt size={12} color="rgba(255,255,255,0.7)" numberOfLines={1}>
                {lv.name}
              </Txt>
            ) : null}
          </View>
        </StageShell>
      );
    }
    const vstream = lv.probe ? firstVideoStream(lv.probe) : null;
    const badge = lv.frame ? `本地文件 · ${lv.frame.timeSecs.toFixed(1)}s` : "本地文件";
    return (
      <StageShell badge={badge}>
        {lv.frame ? (
          <Image src={lv.frame.dataUrl} style={{ position: "absolute", left: 0, top: 0, width: "100%", height: "100%", objectFit: "cover" } as any} />
        ) : (
          <View style={{ paddingHorizontal: 26, alignItems: "center", gap: 8, marginBottom: 22 }}>
            <Icon name="disc" size={46} color="#4a4d55" />
            <Txt size={13} color="rgba(255,255,255,0.78)" align="center" numberOfLines={3} testID="android-video-frame-note">
              {lv.frameLoading ? "正在抽取画面…" : !vstream && lv.probe ? "这个文件没有视频轨" : lv.frameError ?? "未提取到画面"}
            </Txt>
          </View>
        )}
        {lv.frame && lv.frameLoading ? (
          <View
            testID="android-video-frame-loading"
            style={{
              position: "absolute",
              right: 12,
              top: 12,
              height: 26,
              paddingHorizontal: 10,
              borderRadius: 999,
              backgroundColor: "rgba(0,0,0,0.55)",
              alignItems: "center",
              justifyContent: "center",
            }}
          >
            <Txt size={11.5} weight={600} color="#ffffff" numberOfLines={1}>
              抽取画面中…
            </Txt>
          </View>
        ) : null}
        <StageProgress trackId={LOCAL_VIDEO_TRACK_ID} fallbackDuration={lv.probe?.durationSecs || 0} testID="android-video-local-progress" />
      </StageShell>
    );
  };
}

// ---------- Episode details ----------

function VideoCue(props: { ep: VideoEpisode; index: number; line: SubtitleLine; active: boolean }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const prefs = readerPrefs();
    const m = readerMetrics(prefs);
    const { ep, index, line, active } = props;
    const enSize = (active ? 15.5 : 14.5) * m.scale;
    const enLeading = (active ? 22 : 21) * m.scale * m.leadScale;
    const zhSize = (active ? 12.5 : 11.5) * m.scale;
    const zhLeading = 18 * m.scale * m.leadScale;
    return (
      <View
        role="button"
        accessibilityLabel={`${formatTime(line.time)} ${line.speaker} ${line.text}`}
        testID={`android-video-cue-${index}`}
        onPress={() => jumpToVideoTime(ep, line.time)}
        onLongPress={() => void copyLineQuote(line.text)}
        style={{
          paddingVertical: 10,
          paddingHorizontal: 14,
          borderRadius: 16,
          backgroundColor: active ? p.panel2 : "transparent",
          gap: 3,
          ...pressMotion(r),
        } as any}
        activeStyle={{ opacity: 0.72 } as any}
      >
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <Txt font="mono" size={11} tone="accent">
            {formatTime(line.time)}
          </Txt>
          {line.speaker ? (
            <Txt size={12} weight={600} tone={active ? "ink" : "muted"} numberOfLines={1}>
              {line.speaker}
            </Txt>
          ) : null}
        </View>
        <Txt size={enSize} weight={active ? 600 : 400} tone={active ? "ink" : "soft"} leading={enLeading} numberOfLines={4}>
          {line.text}
        </Txt>
        {prefs.bilingual && line.zh ? (
          <Txt size={zhSize} weight={500} tone={active ? "soft" : "dim"} leading={zhLeading} numberOfLines={3}>
            {line.zh}
          </Txt>
        ) : null}
      </View>
    );
  };
}

function EpisodeDetail(props: { ep: VideoEpisode }) {
  return () => {
    const { ep } = props;
    const t = track();
    const isCur = t?.id === videoTrackId(ep.sub, ep.item);
    const st = subtitleStateFor(ep.key);
    const prefs = readerPrefs();
    const gap = Math.max(4, Math.round(4 + (prefs.paraDp - 6) * 0.25));
    const lines = st.lines;
    const current = playback().current;
    let activeIdx = 0;
    if (isCur && lines.length > 0) {
      for (let i = 0; i < lines.length; i++) {
        if (lines[i].time <= current + 0.05) activeIdx = i;
        else break;
      }
    }
    const date = ep.item.pubDateMillis ? formatDate(ep.item.pubDateMillis) : "";
    const meta = [
      ep.sub.title,
      date,
      ep.item.durationSec > 0 ? formatTime(ep.item.durationSec) : "",
      ep.item.videoMime ?? "",
    ]
      .filter(Boolean)
      .join(" · ");
    const dl = downloadFor(ep.sub.id, ep.item.guid);
    const frac =
      dl && dl.status === "downloading" ? (dl.total > 0 ? Math.max(0, Math.min(1, dl.received / dl.total)) : null) : null;
    const dlLabel = dl?.status === "done" ? "已下载" : frac !== null ? `下载中 ${Math.round(frac * 100)}%` : "下载本集";
    const handleDownload = () => {
      if (!ep.item.audioUrl && !ep.item.videoUrl) {
        showToast("该集没有可下载的音频或视频地址");
        return;
      }
      if (dl?.status === "done") {
        showToast("已下载这一集");
        return;
      }
      if (dl?.status === "downloading") {
        showToast("正在下载这一集…");
        return;
      }
      const ref: EpisodeRef = {
        key: downloadEpisodeKey(ep.sub.id, ep.item.guid),
        sub: ep.sub,
        item: ep.item,
      };
      startDownload(ref);
    };
    return (
      <View style={{ gap: 12 }}>
        <View style={{ gap: 5 }}>
          <Txt font="title" size={22} weight={700} numberOfLines={3} testID="android-video-episode-title">
            {ep.item.title}
          </Txt>
          <Txt size={12.5} tone="muted" numberOfLines={1} testID="android-video-episode-meta">
            {meta}
          </Txt>
        </View>
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          <Chip label="打开播放页" testID="android-video-open-player" onPress={() => openPlayerForVideo(ep)} />
          <Chip
            label="文字稿"
            testID="android-video-open-transcript"
            onPress={() => {
              attachLoadedSubtitle(ep);
              openScreen("android-reader");
            }}
          />
          <Chip
            label="分享"
            testID="android-video-share"
            onPress={() => {
              const link = ep.item.link || ep.item.videoUrl || "";
              void shareLineQuote(`${ep.item.title}${link ? `\n${link}` : ""}`, ep.item.title);
            }}
          />
          <Chip
            label={dlLabel}
            selected={dl?.status === "done"}
            testID="android-video-download"
            onPress={handleDownload}
          />
          <Chip
            label="从头播放"
            testID="android-video-restart"
            onPress={() => playVideoEpisode(ep, { openPlayer: false, fromBeginning: true })}
          />
          {lines.length > 0 ? (
            <Chip label="字幕样式" testID="android-video-subtitle-style" onPress={() => videoSheet.set("style")} />
          ) : null}
        </View>
        <View style={{ gap: 6 }}>
          <SectionLabel>字幕</SectionLabel>
          {st.phase === "idle" || st.phase === "loading" ? (
            <Txt size={13.5} tone="muted" style={{ paddingVertical: 8 }} testID="android-video-subtitle-loading">
              正在加载字幕…
            </Txt>
          ) : st.phase === "error" ? (
            <View style={{ gap: 8, paddingVertical: 4 }}>
              <Txt size={13} tone="muted" numberOfLines={3} testID="android-video-subtitle-error">
                {st.error || "加载字幕失败"}
              </Txt>
              <View style={{ flexDirection: "row" }}>
                <Chip
                  label="重新加载字幕"
                  testID="android-video-reload-subtitle"
                  onPress={() => void ensureVideoSubtitle(ep, true)}
                />
              </View>
            </View>
          ) : lines.length > 0 ? (
            <View style={{ gap }}>
              {lines.map((line, i) => (
                <VideoCue ep={ep} index={i} line={line} active={isCur && i === activeIdx} />
              ))}
            </View>
          ) : (
            <Txt size={13.5} tone="muted" style={{ paddingVertical: 10 }} testID="android-video-no-cues">
              这一集没有可显示的字幕
            </Txt>
          )}
        </View>
        <Notice
          text="当前版本只播放音频，不渲染视频画面"
          detail="单集视频流仅作为音轨交给播放引擎；本地文件可探测元数据并抽取真实画面帧，画面播放仍需运行时提供视频 Surface。"
        />
      </View>
    );
  };
}

function EpisodeList() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const eps = collectVideoEpisodes();
    const sel = videoSelKey();
    return (
      <View style={{ gap: 6 }}>
        <View style={{ flexDirection: "row", alignItems: "baseline", gap: 8 }}>
          <SectionLabel style={{ flex: 1 }}>视频单集</SectionLabel>
          {eps.length > 0 ? (
            <Txt size={12} tone="dim">
              {eps.length} 集
            </Txt>
          ) : null}
        </View>
        {eps.length === 0 ? (
          <Txt size={13.5} tone="muted" style={{ paddingVertical: 8 }} testID="android-video-empty">
            暂无视频单集
          </Txt>
        ) : (
          eps.map((ep) => {
            const selected = sel === ep.key || (sel === null && eps[0].key === ep.key);
            return (
              <View
                role="button"
                accessibilityLabel={`选择 ${ep.item.title}`}
                accessibilityState={{ selected }}
                testID={`android-video-ep-${ep.key}`}
                onPress={() => {
                  videoSelKey.set(ep.key);
                  videoSource.set("episodes");
                }}
                style={{
                  flexDirection: "row",
                  alignItems: "center",
                  gap: 11,
                  paddingVertical: 8,
                  paddingHorizontal: 10,
                  borderRadius: 14,
                  backgroundColor: selected ? p.panel2 : "transparent",
                  ...pressMotion(r),
                } as any}
                activeStyle={{ opacity: 0.72 } as any}
              >
                <Cover title={ep.sub.title || ep.item.title} artwork={ep.item.imageUrl || ep.sub.imageUrl || undefined} size={44} radius={12} glyphSize={17} />
                <View style={{ flex: 1, gap: 2 }}>
                  <Txt size={14.5} weight={selected ? 700 : 600} tone={selected ? "accent" : "ink"} numberOfLines={1}>
                    {ep.item.title}
                  </Txt>
                  <Txt size={12} tone="muted" numberOfLines={1}>
                    {ep.sub.title}
                    {ep.item.durationSec > 0 ? ` · ${formatTime(ep.item.durationSec)}` : ""}
                  </Txt>
                </View>
                <Icon name="play" size={14} color={selected ? p.accent : p.dim} />
              </View>
            );
          })
        )}
      </View>
    );
  };
}

function LocalDetail() {
  return () => {
    const lv = localVideo();
    if (!lv) return null;
    const probe = lv.probe;
    const vstream = probe ? firstVideoStream(probe) : null;
    const streams = probe?.streams ?? [];
    const streamText = vstream
      ? [vstream.codec, vstream.width > 0 && vstream.height > 0 ? `${vstream.width}×${vstream.height}` : ""].filter(Boolean).join(" · ")
      : "";
    const isLocalTrack = track()?.id === LOCAL_VIDEO_TRACK_ID;
    const playErr = isLocalTrack ? currentPlaybackError() : null;
    return (
      <View style={{ gap: 10 }}>
        {lv.phase === "error" ? (
          <Notice testID="android-video-local-error-detail" tone="danger" text={lv.error ?? "无法读取"} />
        ) : null}
        {probe ? (
          <View testID="android-video-local-probe" style={{ gap: 8 }}>
            <View style={{ gap: 4 }}>
              <Txt font="title" size={19} weight={700} numberOfLines={2} testID="android-video-local-name">
                {lv.name}
              </Txt>
              <Txt size={12.5} tone="muted" numberOfLines={2}>
                {[probe.format, probe.mime, probe.durationSecs > 0 ? formatTime(probe.durationSecs) : "", formatBytes(probe.sizeBytes || lv.size || 0)]
                  .filter(Boolean)
                  .join(" · ")}
              </Txt>
              <Txt size={12.5} tone="dim" numberOfLines={1}>
                {streams.length} 条轨道
                {streamText ? ` · 视频 ${streamText}` : " · 无视频轨"}
              </Txt>
            </View>
            {lv.frame ? (
              <Txt size={12} tone="dim" testID="android-video-local-frame-meta">
                已抽取 {lv.frame.timeSecs.toFixed(1)}s 画面 · {lv.frame.width}×{lv.frame.height}
              </Txt>
            ) : lv.frameError ? (
              <Notice testID="android-video-local-frame-error" text={lv.frameError} tone="muted" />
            ) : null}
            {lv.frameLoading ? (
              <Txt size={12} tone="dim" testID="android-video-local-frame-loading">
                正在抽取画面…
              </Txt>
            ) : null}
            {vstream && probe.durationSecs > 0 ? (
              <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                {FRAME_FRACTIONS.map(([label, id, f]) => (
                  <Chip label={label} testID={`android-video-local-frame-${id}`} onPress={() => previewLocalFrameAt(f)} />
                ))}
              </View>
            ) : null}
            {playErr ? (
              <Notice
                testID="android-video-local-play-error"
                tone="danger"
                text={`音轨播放失败：${playErr}`}
                actionLabel="重试"
                onAction={toggleLocalPlayback}
              />
            ) : null}
          </View>
        ) : null}
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          {probe ? <Chip label={localPlaybackLabel()} testID="android-video-local-play" onPress={toggleLocalPlayback} /> : null}
          <Chip label="重新选择" testID="android-video-local-repick" onPress={() => void pickLocalVideo()} />
          {probe && !lv.frame && !lv.frameLoading ? <Chip label="重试抽帧" testID="android-video-local-reframe" onPress={retryLocalFrame} /> : null}
          <Chip label="返回单集" testID="android-video-local-back" onPress={() => videoSource.set("episodes")} />
        </View>
        <Txt size={13} tone="muted" style={{ lineHeight: 19 }}>
          本地文件只预览与播放音轨，不加入队列。
        </Txt>
      </View>
    );
  };
}

// ---------- Page ----------

export function AndroidVideoPage() {
  effect(() => {
    queueMicrotask(() => {
      videoSource.set("episodes");
      videoSelKey.set(null);
      invalidateLocalPick();
      videoSheet.set("none");
    });
    return () => {
      videoSource.set("episodes");
      videoSelKey.set(null);
      invalidateLocalPick();
      videoSheet.set("none");
    };
  });

  // Load subtitles for the selected video episode (reactive to subscription/selection changes).
  effect(() => {
    const eps = collectVideoEpisodes();
    const source = videoSource();
    const selKey = videoSelKey();
    if (source !== "episodes") return;
    const sel = eps.find((e) => e.key === selKey) ?? eps[0];
    if (!sel) return;
    queueMicrotask(() => {
      void ensureVideoSubtitle(sel);
    });
  });

  // Attach cached subtitle lines whenever the matching episode becomes the current track.
  effect(() => {
    const t = track();
    const eps = collectVideoEpisodes();
    const source = videoSource();
    const selKey = videoSelKey();
    if (source !== "episodes") return;
    const sel = eps.find((e) => e.key === selKey) ?? eps[0];
    if (!sel) return;
    const states = subtitleStates();
    if (!t || t.id !== videoTrackId(sel.sub, sel.item)) return;
    const st = states[sel.key];
    if (st && st.phase === "ready" && st.lines.length > 0) {
      queueMicrotask(() => attachLoadedSubtitle(sel));
    }
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const source = videoSource();
    const eps = collectVideoEpisodes();
    const selKey = videoSelKey();
    const sel = eps.find((e) => e.key === selKey) ?? eps[0] ?? null;
    const showLocal = source === "local";
    return (
      <View testID="android-video-page" style={{ flex: 1, backgroundColor: p.bg }}>
        <VideoTopBar />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }} testID="android-video-scroll">
          <View style={{ width: "100%", paddingHorizontal: 16, paddingTop: 2, paddingBottom: 170, gap: 14 }}>
            {showLocal ? (
              <>
                <LocalStage />
                <LocalDetail />
                <EpisodeList />
              </>
            ) : sel ? (
              <>
                <EpisodeStage ep={sel} />
                <EpisodeDetail ep={sel} />
                <EpisodeList />
              </>
            ) : (
              <>
                <StageShell badge="视频">
                  <View style={{ alignItems: "center", gap: 8, paddingHorizontal: 24 }}>
                    <Icon name="disc" size={46} color="#4a4d55" />
                    <Txt size={13.5} color="rgba(255,255,255,0.78)" align="center">
                      暂无视频单集
                    </Txt>
                  </View>
                </StageShell>
                <View style={{ flexDirection: "row", gap: 8 }}>
                  <Chip label="选择本地视频" testID="android-video-empty-pick" onPress={() => void pickLocalVideo()} />
                  <Chip label="全部节目" testID="android-video-empty-subscribe" onPress={() => openScreen("android-all-shows")} />
                </View>
                <EpisodeList />
              </>
            )}
          </View>
        </Scroll>
        <Sheet open={videoSheet() === "style"} title="字幕样式" onClose={() => videoSheet.set("none")}>
          <SubtitleStyleSheet />
        </Sheet>
      </View>
    );
  };
}
