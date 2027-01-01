import { Scroll, Text, View, createAnimatedValue, effect, signal, windowSize } from "nsh";
import {
  clearSleepTimer,
  cycleRepeat,
  goBack,
  nextTrack,
  openScreen,
  playDemo,
  playback,
  playbackActive,
  playbackRate,
  prevTrack,
  queue,
  resolvedTheme,
  repeat,
  seekTo,
  setPlaybackRate,
  setSleepTimer,
  shuffle,
  sleepTimer,
  toggleFavorite,
  toggleShuffle,
  track,
  favorites,
  type Track,
} from "../../store";
import type { LyricLine } from "../../data/content";
import { Chip, Cover, Icon, IconButton, Txt, formatTime, pressMotion } from "../../ui";
import { alpha } from "../../theme/color";
import { findEpisodeRef, isEpisodeFavorite, openEpisode, toggleEpisodeFavorite } from "../library/state";
import {
  Glyph,
  GlyphButton,
  Notice,
  Sheet,
  SheetAction,
  copyLineQuote,
  currentPlaybackError,
  displayKindLabel,
  extendSleepTimer,
  isRadioTrack,
  longClock,
  metadataLine,
  playbackStatusLabel,
  seekBy,
  shareLineQuote,
  sleepSummary,
  speedLabel,
  togglePlaybackOrRestart,
} from "./parts";
import { LyricEffectLayer, lyricFxPhase } from "./lyric/LyricEffectLayer";
import { LyricTuningEntry, LyricTuningSheet } from "./lyric/LyricTuningSheet";
import { clamp01, lyricDimAlpha, lyricLineProgress, lyricWordSpans } from "./lyric/render";
import { bootstrapLyricTuning, lyricTuning } from "./lyric/state";
import { effectiveLyricTuning, lyricTuningCaps, type EffectiveLyricTuning } from "./lyric/tuning";
import { ensureFloatingSubtitleWatcher, pushFloatingSubtitleFromPlayback } from "../../platform/androidFloatingSubtitle";

type PlayerSheet = "more" | "speed" | "sleep" | "line" | "tuning" | null;

interface LineTarget {
  time: number;
  text: string;
  speaker?: string;
  title: string;
}

const sheet = signal<PlayerSheet>(null);
const lineTarget = signal<LineTarget | null>(null);
const seekWidth = signal(0);
const playerDragY = createAnimatedValue(0);

function lineIndexAt(lines: readonly { time: number }[], current: number): number {
  if (lines.length === 0) return -1;
  let idx = 0;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].time <= current + 0.05) idx = i;
    else break;
  }
  return idx;
}

function closeSheet(): void {
  sheet.set(null);
}

function leaveTo(target: Parameters<typeof openScreen>[0]): void {
  sheet.set(null);
  openScreen(target);
}

function episodeRefFor(t: Track | null) {
  return t && t.podcastId && t.episodeGuid ? findEpisodeRef(t.podcastId, t.episodeGuid) : null;
}

/** Favorites use whichever real store backs this track: radio stations or saved podcast episodes. */
function isTrackFavorite(t: Track): boolean {
  if (t.stationId) return favorites().includes(t.stationId);
  if (t.podcastId && t.episodeGuid) return isEpisodeFavorite(t.podcastId, t.episodeGuid);
  return false;
}

function toggleTrackFavorite(t: Track): void {
  if (t.stationId) {
    toggleFavorite(t.stationId);
    return;
  }
  const ref = episodeRefFor(t);
  if (ref) toggleEpisodeFavorite(ref);
}

// ---------- Top bar ----------

function PlayerTopBar() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const qCount = queue().length;
    return (
      <View
        testID="android-player-topbar"
        pan={{ y: playerDragY }}
        onPanEnd={(e: any) => {
          const tx = e?.translation?.x ?? 0;
          const ty = e?.translation?.y ?? 0;
          const vy = e?.velocity?.y ?? 0;
          if (e?.cancelled) {
            playerDragY.timing(0, { duration: r.reduceMotion ? 0 : 160 });
            return;
          }
          if (Math.abs(tx) > Math.abs(ty) && Math.abs(tx) > 72) {
            playerDragY.set(0);
            if (tx > 0) {
              // Swipe right: subtitles / transcript.
              if ((track()?.transcript?.length ?? 0) > 0) setTrackTab("transcript");
              else openScreen("android-reader");
            } else {
              // Swipe left: details & more actions.
              sheet.set("more");
            }
            return;
          }
          if (ty > 96 || vy > 820) {
            playerDragY.set(0);
            goBack();
          } else {
            playerDragY.timing(0, { duration: r.reduceMotion ? 0 : 180 });
          }
        }}
        style={{
          height: 58,
          paddingHorizontal: 8,
          flexDirection: "row",
          alignItems: "center",
          gap: 2,
        }}
      >
        <GlyphButton glyph="chevron-down" label="收起播放页" testID="android-player-back" size={42} iconSize={24} color={p.ink} onPress={goBack} />
        <View style={{ flex: 1, alignItems: "center", paddingHorizontal: 4 }}>
          <Txt size={10.5} weight={700} tone="dim" tracking={1.4} numberOfLines={1}>
            正在播放
          </Txt>
          {t?.subtitle ? (
            <Txt size={12.5} weight={600} tone="soft" numberOfLines={1}>
              {t.subtitle}
            </Txt>
          ) : null}
        </View>
        <GlyphButton glyph="mic" label="实时识别" testID="android-player-live" size={40} iconSize={19} onPress={() => leaveTo("android-live")} />
        <IconButton icon="queue" label={`播放队列，${qCount} 项`} testID="android-player-queue" size={40} iconSize={19} onPress={() => leaveTo("android-queue")} />
        <GlyphButton glyph="more" label="更多功能" testID="android-player-more" size={40} iconSize={20} onPress={() => sheet.set("more")} />
      </View>
    );
  };
}

// ---------- Now playing ----------

function EmptyPlayer() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View testID="android-player-empty" style={{ flex: 1, alignItems: "center", justifyContent: "center", gap: 18, paddingHorizontal: 32 }}>
        <View
          style={{
            width: 76,
            height: 76,
            borderRadius: 38,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Icon name="disc" size={34} color={p.dim} />
        </View>
        <Txt font="title" size={19} weight={700} tone="soft" align="center">
          还没有播放内容
        </Txt>
        <View
          role="button"
          accessibilityLabel="播放内置试听"
          testID="android-player-empty-demo"
          onPress={() => playDemo({ openPlayer: false })}
          style={{
            height: 44,
            paddingHorizontal: 22,
            borderRadius: 999,
            backgroundColor: p.accent,
            alignItems: "center",
            justifyContent: "center",
            ...pressMotion(r),
          } as any}
          activeStyle={{ opacity: 0.8 } as any}
        >
          <Txt size={14.5} weight={600} color={p.on_accent}>
            播放内置试听
          </Txt>
        </View>
      </View>
    );
  };
}

function SeekBar(props: { t: Track }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const state = playback();
    const dur = state.duration > 0 ? state.duration : props.t.durationSec ?? 0;
    const frac = dur > 0 ? Math.max(0, Math.min(1, state.current / dur)) : 0;
    const label = `${formatTime(state.current)} / ${formatTime(dur)}`;
    return (
      <View testID="android-player-progress" style={{ gap: 5 }}>
        <View
          role="adjustable"
          accessibilityLabel="播放进度"
          accessibilityValue={{ min: 0, max: Math.round(dur), now: Math.round(state.current), text: label }}
          onLayout={(e: any) => {
            const bw = e?.bounds?.width;
            if (typeof bw === "number" && bw > 0) seekWidth.set(bw);
          }}
          onPress={(e: any) => {
            const w = seekWidth();
            if (w <= 0 || dur <= 0) return;
            const x = Math.max(0, Math.min(w, e?.position?.x ?? 0));
            seekTo((x / w) * dur);
          }}
          style={{ height: 30, justifyContent: "center" }}
        >
          <View style={{ height: 4, borderRadius: 2, backgroundColor: p.track, overflow: "hidden" }}>
            <View style={{ height: 4, width: `${frac * 100}%`, backgroundColor: p.accent, borderRadius: 2 }} />
          </View>
        </View>
        <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
          <Txt font="mono" size={11.5} tone="muted">
            {formatTime(state.current)}
          </Txt>
          <Txt font="mono" size={11.5} tone="muted">
            {dur > 0 ? formatTime(dur) : "--:--"}
          </Txt>
        </View>
      </View>
    );
  };
}

function LiveStatusRow(props: { t: Track }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const status = playback().status;
    const buffering = playback().buffering;
    const live = isRadioTrack(props.t);
    return (
      <View testID="android-player-live-status" style={{ flexDirection: "row", alignItems: "center", gap: 8, height: 34 }}>
        <View
          style={{
            width: 8,
            height: 8,
            borderRadius: 4,
            backgroundColor: status === "error" ? "#d64541" : status === "loading" ? p.dim : p.accent,
          }}
        />
        <Txt size={13} weight={600} tone={status === "error" ? "danger" : "soft"} style={{ flex: 1 }} numberOfLines={1}>
          {buffering ? "缓冲中…" : playbackStatusLabel(status, live)}
        </Txt>
        <Txt size={12} tone="dim">
          直播
        </Txt>
      </View>
    );
  };
}

function TransportRow(props: { t: Track }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const status = playback().status;
    const playing = status === "playing";
    const loading = status === "loading";
    const live = isRadioTrack(props.t);
    return (
      <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "center", gap: 12, paddingVertical: 4 }}>
        <IconButton icon="prev" label="上一首" testID="android-player-prev" size={44} iconSize={25} color={p.ink} onPress={prevTrack} />
        <GlyphButton
          glyph="back15"
          label="后退 15 秒"
          testID="android-player-skip-back"
          size={44}
          iconSize={24}
          color={p.soft}
          disabled={live}
          onPress={() => seekBy(-15)}
        />
        <View
          role="button"
          accessibilityLabel={playing ? "暂停" : "播放"}
          accessibilityState={{ busy: loading }}
          testID="android-player-toggle"
          onPress={togglePlaybackOrRestart}
          style={{
            width: 68,
            height: 68,
            borderRadius: 34,
            backgroundColor: p.accent,
            alignItems: "center",
            justifyContent: "center",
            ...pressMotion(r),
          } as any}
          activeStyle={{ opacity: 0.82, transform: [{ scale: 0.96 }] } as any}
        >
          <Icon name={playing || loading ? "pause" : "play"} size={28} color={p.on_accent} />
        </View>
        <GlyphButton
          glyph="fwd30"
          label="前进 30 秒"
          testID="android-player-skip-forward"
          size={44}
          iconSize={24}
          color={p.soft}
          disabled={live}
          onPress={() => seekBy(30)}
        />
        <IconButton icon="next" label="下一首" testID="android-player-next" size={44} iconSize={25} color={p.ink} onPress={nextTrack} />
      </View>
    );
  };
}

function ModeRow() {
  return () => {
    const p = resolvedTheme().palette;
    const sh = shuffle();
    const rp = repeat();
    return (
      <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "center", gap: 24 }}>
        <IconButton
          icon="shuffle"
          label={sh ? "关闭随机播放" : "开启随机播放"}
          testID="android-player-shuffle"
          size={36}
          iconSize={18}
          color={sh ? p.accent : p.muted}
          onPress={toggleShuffle}
        />
        <IconButton
          icon={rp === "one" ? "repeat-one" : "repeat"}
          label={rp === "off" ? "循环播放：关" : rp === "one" ? "单曲循环" : "列表循环"}
          testID="android-player-repeat"
          size={36}
          iconSize={18}
          color={rp === "off" ? p.muted : p.accent}
          onPress={cycleRepeat}
        />
      </View>
    );
  };
}

function LyricsLineView(props: { index: number; line: LyricLine; title: string; tuning: EffectiveLyricTuning }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const current = playback().current;
    const lines = track()?.lyrics ?? [];
    const tuning = props.tuning;
    const active = lineIndexAt(lines, current) === props.index;
    const layout = tuning.layout;
    const align = tuning.align === "left" ? "left" : "center";
    const size = active ? 16 * tuning.currentScale : 15.5 * tuning.otherScale;
    const leading = Math.round(size * (active ? 1.46 : 1.55));
    const paddingBase = layout === "focus" ? 12 : layout === "paper" ? 10 : layout === "split" ? 6 : 8;
    const paddingVertical = Math.round(paddingBase * tuning.lineGapScale * 10) / 10;
    const opacity = active ? 1 : lyricDimAlpha(tuning);
    const textStyle: Record<string, any> = {};
    let color = active ? p.ink : p.muted;
    const weight: 500 | 700 = active ? 700 : 500;
    let wordSpans: ReturnType<typeof lyricWordSpans> | null = null;

    if (active) {
      if (tuning.highlight === "gradient") {
        textStyle.backgroundImage = `linear-gradient(90deg, ${p.accent}, ${p.accent2})`;
        textStyle.backgroundClip = "text";
        color = "transparent";
      } else if (tuning.highlight === "word" || tuning.highlight === "word_sweep") {
        const nextTime = lines[props.index + 1]?.time ?? props.line.time + 4;
        const progress = clamp01(lyricLineProgress(current, props.line.time, nextTime));
        wordSpans = lyricWordSpans(props.line.text, tuning.highlight, progress);
      }
      if (tuning.effect === "glow") {
        textStyle.textShadow = `0 0 ${Math.round(10 * tuning.effectIntensity + 4)}px ${alpha(p.accent, 0.75)}`;
      } else if (tuning.effect === "snow") {
        textStyle.textShadow = `0 0 ${Math.round(8 * tuning.effectIntensity + 2)}px ${alpha(p.bright || p.accent, 0.35)}`;
      } else if (tuning.effect === "sand") {
        textStyle.textShadow = `0 1px ${Math.round(6 * tuning.effectIntensity + 1)}px ${alpha(p.accent2 || p.accent, 0.45)}`;
      } else if (tuning.effect === "ripple" || tuning.effect === "wave") {
        textStyle.textShadow = `0 ${Math.round(2 + tuning.effectIntensity * 4)}px ${Math.round(8 * tuning.effectIntensity + 2)}px ${alpha(p.accent, 0.4)}`;
      }
    }

    return (
      <View
        role="button"
        accessibilityLabel={`${formatTime(props.line.time)} ${props.line.text}`}
        testID={`android-player-lyric-${props.index}`}
        onPress={() => seekTo(props.line.time)}
        onLongPress={() => {
          lineTarget.set({ time: props.line.time, text: props.line.text, title: props.title });
          sheet.set("line");
        }}
        delayLongPress={420}
        style={{
          width: layout === "split" ? "50%" : "100%",
          paddingVertical,
          paddingHorizontal: layout === "split" ? 4 : 0,
          alignItems: align === "left" ? "flex-start" : "center",
        }}
      >
        <Txt
          testID={`android-player-lyric-text-${props.index}`}
          size={size}
          weight={weight}
          color={color}
          leading={leading}
          align={align}
          style={{ width: "100%", opacity, ...textStyle }}
        >
          {wordSpans && wordSpans.length > 0
            ? wordSpans.map((span) => (
                <Text style={{ opacity: span.opacity, color: span.current ? p.accent : p.ink }}>
                  {span.text}
                </Text>
              ))
            : props.line.text}
        </Txt>
      </View>
    );
  };
}

function focusLyricIndexes(count: number, active: number): number[] {
  const center = active >= 0 ? Math.min(count - 1, active) : 0;
  const start = Math.max(0, center - 1);
  const end = Math.min(count, start + 3);
  const out: number[] = [];
  for (let i = start; i < end; i++) out.push(i);
  return out;
}

function TranscriptLineView(props: { index: number; time: number; speaker: string; text: string; title: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const current = playback().current;
    const lines = track()?.transcript ?? [];
    const active = lineIndexAt(lines, current) === props.index;
    return (
      <View
        role="button"
        accessibilityLabel={`${formatTime(props.time)} ${props.speaker} ${props.text}`}
        testID={`android-player-transcript-${props.index}`}
        onPress={() => seekTo(props.time)}
        onLongPress={() => {
          lineTarget.set({ time: props.time, text: props.text, speaker: props.speaker, title: props.title });
          sheet.set("line");
        }}
        delayLongPress={420}
        style={{
          paddingVertical: 10,
          paddingHorizontal: 12,
          borderRadius: 14,
          backgroundColor: active ? p.panel2 : "transparent",
          gap: 4,
        }}
      >
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <Txt font="mono" size={11} tone="accent">
            {formatTime(props.time)}
          </Txt>
          <Txt size={12} weight={600} tone={active ? "ink" : "muted"} numberOfLines={1}>
            {props.speaker}
          </Txt>
        </View>
        <Txt size={active ? 15.5 : 14.5} weight={active ? 600 : 400} tone={active ? "ink" : "soft"} leading={23}>
          {props.text}
        </Txt>
      </View>
    );
  };
}

function PanelTabs(props: { t: Track }) {
  return () => {
    const hasTranscript = (props.t.transcript?.length ?? 0) > 0;
    const hasLyrics = (props.t.lyrics?.length ?? 0) > 0;
    if (!hasTranscript && !hasLyrics) return null;
    const tab = trackTab(props.t);
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
        {hasLyrics ? (
          <Chip label="歌词" selected={tab === "lyrics"} testID="android-player-tab-lyrics" onPress={() => setTrackTab("lyrics")} />
        ) : null}
        {hasTranscript ? (
          <Chip
            label="文字稿"
            selected={tab === "transcript"}
            testID="android-player-tab-transcript"
            onPress={() => setTrackTab("transcript")}
          />
        ) : null}
      </View>
    );
  };
}

const tabOverride = signal<"lyrics" | "transcript" | null>(null);
/** Resolves the visible panel: explicit choice when that panel exists, otherwise the first available one. */
function trackTab(t: Track): "lyrics" | "transcript" {
  const hasLyrics = (t.lyrics?.length ?? 0) > 0;
  const hasTranscript = (t.transcript?.length ?? 0) > 0;
  const override = tabOverride();
  if (override === "lyrics" && hasLyrics) return "lyrics";
  if (override === "transcript" && hasTranscript) return "transcript";
  if (hasLyrics) return "lyrics";
  if (hasTranscript) return "transcript";
  return "lyrics";
}
function setTrackTab(tab: "lyrics" | "transcript"): void {
  tabOverride.set(tab);
}

function LyricsPanel(props: { t: Track }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = props.t;
    const lines = t.lyrics ?? [];
    const transcript = t.transcript ?? [];
    const tab = trackTab(t);
    if (tab === "transcript") {
      return (
        <View style={{ gap: 10 }}>
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
            <Chip label="转写页" testID="android-player-open-transcript" onPress={() => leaveTo("android-reader")} />
            <Chip label="摘录本" testID="android-player-open-study" onPress={() => leaveTo("study")} />
            <Chip label="分享卡片" testID="android-player-open-share" onPress={() => leaveTo("share")} />
            <Chip label="AI 助手" testID="android-player-open-ai" onPress={() => leaveTo("ai")} />
          </View>
          <View style={{ gap: 2 }}>
            {transcript.map((line, i) => (
              <TranscriptLineView index={i} time={line.time} speaker={line.speaker} text={line.text} title={t.title} />
            ))}
          </View>
        </View>
      );
    }
    if (lines.length === 0) {
      if (isRadioTrack(t)) {
        return (
          <View style={{ gap: 12, paddingTop: 4 }}>
            <Txt size={14.5} tone="muted">
              直播电台暂无歌词
            </Txt>
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
              <Chip label="实时识别" testID="android-player-radio-live" onPress={() => leaveTo("android-live")} />
              {transcript.length > 0 ? (
                <Chip label="文字稿" selected={false} onPress={() => setTrackTab("transcript")} />
              ) : null}
            </View>
          </View>
        );
      }
      return (
        <View style={{ gap: 12, paddingTop: 4 }}>
          <Txt size={14.5} tone="muted">
            暂无歌词
          </Txt>
          {transcript.length === 0 ? (
            <View style={{ flexDirection: "row", gap: 8 }}>
              <Chip label="打开文字稿" testID="android-player-no-lyrics-transcript" onPress={() => leaveTo("android-reader")} />
            </View>
          ) : null}
        </View>
      );
    }
    const tune = lyricTuning();
    const caps = lyricTuningCaps(r);
    const tuning = effectiveLyricTuning(r.lyricStyle, tune, caps);
    const layout = tuning.layout;
    const gapBase = layout === "scroll" ? 2 : layout === "focus" ? 4 : layout === "split" ? 4 : 6;
    const linesGap = gapBase * tuning.lineGapScale;
    const current = playback().current;
    const activeIndex = lineIndexAt(lines, current);
    const indexes = layout === "focus" ? focusLyricIndexes(lines.length, activeIndex) : lines.map((_, i) => i);
    const paper = layout === "paper";
    return (
      <View style={{ gap: 8, paddingBottom: 8 }}>
        {!isRadioTrack(t) ? <LyricTuningEntry onOpen={() => sheet.set("tuning")} /> : null}
        <View
          testID="android-lyric-tuning-surface"
          style={[
            { position: "relative", overflow: "hidden" },
            paper ? { backgroundColor: p.panel2, borderRadius: 18, padding: 16 } : null,
          ]}
        >
          {tuning.effect !== "none" && tuning.effectIntensity > 0 ? (
            <LyricEffectLayer effect={tuning.effect} intensity={tuning.effectIntensity} />
          ) : null}
          <View
            style={{
              flexDirection: layout === "split" ? "row" : "column",
              flexWrap: layout === "split" ? "wrap" : "nowrap",
              alignItems: "flex-start",
              gap: linesGap,
            }}
          >
            {indexes.map((i) => (
              <LyricsLineView index={i} line={lines[i]} title={t.title} tuning={tuning} />
            ))}
          </View>
        </View>
      </View>
    );
  };
}

function NowPlayingBody() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    if (!t) return <EmptyPlayer />;
    const win: any = windowSize();
    const width = typeof win === "number" ? win : win?.width ?? 360;
    const style = r.playerStyle;
    const minimal = style.archetype === "minimal";
    const playing = playbackActive();
    const status = playback().status;
    const buffering = playback().buffering;
    const err = currentPlaybackError();
    const live = isRadioTrack(t);
    const coverSize = minimal ? 108 : Math.max(168, Math.min(width - 108, 292));
    const shape = style.cover === "disc" ? "disc" : style.cover === "circle" ? "circle" : style.cover === "hidden" ? "hidden" : "square";
    const spinning = (playing || buffering) && (shape === "disc" || style.archetype === "vinyl") && !r.reduceMotion;
    const meta = metadataLine(t);
    const canFav = Boolean(t.stationId || episodeRefFor(t));
    const trackFav = isTrackFavorite(t);
    const accentTone = t.tone ?? p.panel2;
    const hasLines = (t.lyrics?.length ?? 0) > 0 || (t.transcript?.length ?? 0) > 0;
    return (
      <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }} testID="android-player-scroll">
        <View
          style={{
            flexGrow: 1,
            paddingHorizontal: 24,
            paddingTop: 6,
            paddingBottom: 44,
            gap: minimal ? 16 : 18,
            backgroundImage: `linear-gradient(170deg, ${accentTone}33 0%, rgba(0,0,0,0) 42%)`,
          } as any}
        >
          {minimal ? (
            <View style={{ flexDirection: "row", alignItems: "center", gap: 16, paddingTop: 6 }}>
              <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={coverSize} shape={shape === "hidden" ? "square" : shape} radius={18} spinning={spinning} testID="android-player-cover" />
              <View style={{ flex: 1, gap: 6 }}>
                <Txt font="title" size={21} weight={800} numberOfLines={2} testID="android-player-title">
                  {t.title}
                </Txt>
                <Txt size={14} tone="muted" numberOfLines={1}>
                  {t.subtitle}
                </Txt>
                <Txt size={12} tone="dim" numberOfLines={1}>
                  {displayKindLabel(t)}
                  {meta ? ` · ${meta}` : ""}
                </Txt>
              </View>
              {canFav ? (
                <IconButton
                  icon={trackFav ? "heart-filled" : "heart"}
                  label={trackFav ? `取消收藏 ${t.title}` : `收藏 ${t.title}`}
                  testID="android-player-favorite"
                  size={42}
                  iconSize={20}
                  color={trackFav ? p.accent : p.muted}
                  onPress={() => toggleTrackFavorite(t)}
                />
              ) : null}
            </View>
          ) : (
            <View style={{ alignItems: "center", gap: 22, paddingTop: 2 }}>
              <View
                style={{
                  borderRadius: shape === "square" ? 24 : coverSize / 2,
                  shadowColor: "#000000",
                  shadowOpacity: r.mode === "dark" ? 0.42 : 0.18,
                  shadowRadius: 28,
                  shadowOffset: { width: 0, height: 14 },
                } as any}
              >
                <Cover
                  title={t.title}
                  artwork={t.artwork}
                  tone={t.tone}
                  size={coverSize}
                  shape={shape === "hidden" ? "square" : shape}
                  radius={24}
                  glyphSize={Math.round(coverSize * 0.3)}
                  spinning={spinning}
                  testID="android-player-cover"
                />
              </View>
              <View style={{ width: "100%", flexDirection: "row", alignItems: "center", gap: 12 }}>
                <View style={{ flex: 1, gap: 5, alignItems: "center" }}>
                  <Txt font="title" size={24} weight={800} align="center" numberOfLines={2} testID="android-player-title">
                    {t.title}
                  </Txt>
                  <Txt size={14.5} tone="muted" align="center" numberOfLines={1} testID="android-player-subtitle">
                    {t.subtitle}
                  </Txt>
                  <Txt size={12} tone="dim" align="center" numberOfLines={1} testID="android-player-meta">
                    {displayKindLabel(t)}
                    {meta ? ` · ${meta}` : ""}
                    {buffering ? " · 缓冲中…" : ""}
                  </Txt>
                </View>
                {canFav ? (
                  <IconButton
                    icon={trackFav ? "heart-filled" : "heart"}
                    label={trackFav ? `取消收藏 ${t.title}` : `收藏 ${t.title}`}
                    testID="android-player-favorite"
                    size={42}
                    iconSize={20}
                    color={trackFav ? p.accent : p.muted}
                    onPress={() => toggleTrackFavorite(t)}
                  />
                ) : null}
              </View>
            </View>
          )}

          {err ? (
            <Notice
              testID="android-player-error"
              tone="danger"
              text={err}
              actionLabel="重试"
              onAction={() => togglePlaybackOrRestart()}
            />
          ) : null}

          {live ? <LiveStatusRow t={t} /> : <SeekBar t={t} />}

          <TransportRow t={t} />
          <ModeRow />

          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, justifyContent: "center" }}>
            <Chip label={`倍速 ${speedLabel(playbackRate())}`} testID="android-player-speed-chip" onPress={() => sheet.set("speed")} />
            <Chip label={sleepSummary()} selected={sleepTimer().kind !== "off"} testID="android-player-sleep-chip" onPress={() => sheet.set("sleep")} />
            <Chip label={`队列 ${queue().length}`} testID="android-player-queue-chip" onPress={() => leaveTo("android-queue")} />
          </View>

          <View style={{ gap: 8, paddingTop: 4 }}>
            {hasLines ? <PanelTabs t={t} /> : null}
            <LyricsPanel t={t} />
          </View>
        </View>
      </Scroll>
    );
  };
}

// ---------- Sheets ----------

function MoreSheet() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const epRef = episodeRefFor(t);
    const fav = t ? isTrackFavorite(t) : false;
    return (
      <Sheet open={sheet() === "more"} title="更多" onClose={closeSheet}>
        <Scroll style={{ maxHeight: 470 }} contentStyle={{ paddingHorizontal: 8, paddingBottom: 8, gap: 2 }}>
          <SheetAction
            leading={<Icon name="queue" size={19} color={p.muted} />}
            label="播放队列"
            hint={`${queue().length} 项`}
            testID="android-player-more-queue"
            onPress={() => leaveTo("android-queue")}
          />
          {epRef ? (
            <SheetAction
              leading={<Icon name="info" size={19} color={p.muted} />}
              label="单集详情"
              testID="android-player-more-episode"
              onPress={() => {
                sheet.set(null);
                openEpisode(epRef.sub.id, epRef.item.guid);
              }}
            />
          ) : null}
          <SheetAction
            leading={<Glyph name="caps" size={19} color={p.muted} />}
            label="文字稿"
            testID="android-player-more-transcript"
            onPress={() => leaveTo("android-reader")}
          />
          <SheetAction
            leading={<Icon name="search" size={19} color={p.muted} />}
            label="AI 助手"
            testID="android-player-more-ai"
            onPress={() => leaveTo("ai")}
          />
          <SheetAction
            leading={<Glyph name="mic" size={19} color={p.muted} />}
            label="实时识别"
            testID="android-player-more-live"
            onPress={() => leaveTo("android-live")}
          />
          <SheetAction
            leading={<Glyph name="video" size={19} color={p.muted} />}
            label="视频播放"
            testID="android-player-more-video"
            onPress={() => leaveTo("android-video")}
          />
          <SheetAction
            leading={<Glyph name="speed" size={19} color={p.muted} />}
            label="播放速度"
            hint={speedLabel(playbackRate())}
            testID="android-player-more-speed"
            onPress={() => sheet.set("speed")}
          />
          <SheetAction
            leading={<Glyph name="timer" size={19} color={p.muted} />}
            label="睡眠定时"
            hint={sleepSummary()}
            testID="android-player-more-sleep"
            onPress={() => sheet.set("sleep")}
          />
          {t && (t.stationId || epRef) ? (
            <SheetAction
              leading={<Icon name={fav ? "heart-filled" : "heart"} size={19} color={p.muted} />}
              label={
                t.stationId
                  ? fav
                    ? "取消收藏电台"
                    : "收藏电台"
                  : fav
                    ? "取消收藏单集"
                    : "收藏单集"
              }
              testID="android-player-more-favorite"
              onPress={() => toggleTrackFavorite(t)}
            />
          ) : null}
          <SheetAction
            leading={<Icon name="library" size={19} color={p.muted} />}
            label="摘录与笔记"
            testID="android-player-more-notes"
            onPress={() => leaveTo("android-notes")}
          />
          <SheetAction
            leading={<Icon name="download" size={19} color={p.muted} />}
            label="下载管理"
            testID="android-player-more-downloads"
            onPress={() => leaveTo("android-downloads")}
          />
          <SheetAction
            leading={<Icon name="settings" size={19} color={p.muted} />}
            label="设置"
            testID="android-player-more-settings"
            onPress={() => leaveTo("android-settings")}
          />
        </Scroll>
      </Sheet>
    );
  };
}

const SPEED_PRESETS = [0.5, 0.75, 1, 1.25, 1.5, 1.75, 2];

function SpeedSheet() {
  return () => {
    const rate = playbackRate();
    return (
      <Sheet open={sheet() === "speed"} title="播放速度" onClose={closeSheet}>
        <View style={{ paddingHorizontal: 20, paddingTop: 4, paddingBottom: 8, gap: 16, alignItems: "center" }}>
          <Txt font="mono" size={40} weight={700} tone="accent" testID="android-player-speed-value">
            {speedLabel(rate)}
          </Txt>
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, justifyContent: "center" }}>
            {SPEED_PRESETS.map((preset) => (
              <SpeedPresetChip preset={preset} />
            ))}
          </View>
          <View style={{ flexDirection: "row", gap: 10, alignItems: "center" }}>
            <Chip label="− 0.05" testID="android-player-speed-down" onPress={() => setPlaybackRate(Math.max(0.5, Math.round((rate - 0.05) * 100) / 100))} />
            <Chip label="恢复 1×" testID="android-player-speed-reset" onPress={() => setPlaybackRate(1)} />
            <Chip label="＋ 0.05" testID="android-player-speed-up" onPress={() => setPlaybackRate(Math.min(2, Math.round((rate + 0.05) * 100) / 100))} />
          </View>
        </View>
      </Sheet>
    );
  };
}

function SpeedPresetChip(props: { preset: number }) {
  return () => (
    <Chip
      label={`${props.preset}×`}
      selected={Math.abs(playbackRate() - props.preset) < 0.001}
      testID={`android-player-speed-${props.preset}`}
      onPress={() => setPlaybackRate(props.preset)}
    />
  );
}

const SLEEP_PRESETS = [15, 30, 45, 60];

function SleepSheet() {
  return () => {
    const timer = sleepTimer();
    const active = timer.kind !== "off";
    return (
      <Sheet open={sheet() === "sleep"} title="睡眠定时" onClose={closeSheet}>
        <View style={{ paddingHorizontal: 20, paddingTop: 4, paddingBottom: 8, gap: 16 }}>
          <View style={{ alignItems: "center", gap: 4 }}>
            <Txt font="mono" size={36} weight={700} tone={active ? "accent" : "muted"} testID="android-player-sleep-value">
              {timer.kind === "duration"
                ? formatTime(Math.max(0, Math.ceil(timer.remainingSec)))
                : timer.kind === "end-of-track"
                  ? "本曲结束"
                  : "未开启"}
            </Txt>
          </View>
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, justifyContent: "center" }}>
            {SLEEP_PRESETS.map((m) => (
              <SleepPresetChip minutes={m} />
            ))}
            <Chip
              label="本曲结束"
              selected={timer.kind === "end-of-track"}
              testID="android-player-sleep-end"
              onPress={() => setSleepTimer("end-of-track")}
            />
          </View>
          {active ? (
            <View style={{ flexDirection: "row", gap: 10, justifyContent: "center", flexWrap: "wrap" }}>
              <Chip label="＋5 分钟" testID="android-player-sleep-extend" onPress={() => extendSleepTimer(5)} />
              <Chip label="关闭睡眠定时" testID="android-player-sleep-off" onPress={clearSleepTimer} />
            </View>
          ) : null}
        </View>
      </Sheet>
    );
  };
}

function SleepPresetChip(props: { minutes: number }) {
  return () => {
    const timer = sleepTimer();
    const selected = timer.kind === "duration" && Math.abs(timer.minutes - props.minutes) < 0.001;
    return (
      <Chip
        label={`${props.minutes} 分钟`}
        selected={selected}
        testID={`android-player-sleep-${props.minutes}`}
        onPress={() => setSleepTimer(props.minutes)}
      />
    );
  };
}

function LineSheet() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const target = lineTarget();
    return (
      <Sheet open={sheet() === "line" && target !== null} title={target ? `第 ${longClock(target.time)} 句` : "这一句"} onClose={closeSheet}>
        {target ? (
          <View style={{ paddingHorizontal: 20, paddingTop: 2, paddingBottom: 8, gap: 16 }}>
            <View style={{ borderRadius: Math.min(18, r.radius + 6), backgroundColor: p.panel2, padding: 16, gap: 8 }}>
              <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                <Txt font="mono" size={11.5} tone="accent">
                  {formatTime(target.time)}
                </Txt>
                {target.speaker ? (
                  <Txt size={12} weight={600} tone="muted">
                    {target.speaker}
                  </Txt>
                ) : null}
              </View>
              <Txt font="body" size={16} leading={26} tone="ink">
                {target.text}
              </Txt>
            </View>
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
              <Chip label="复制这一句" testID="android-player-line-copy" onPress={() => void copyLineQuote(`“${target.text}”`)} />
              <Chip
                label="系统分享"
                testID="android-player-line-share"
                onPress={() => void shareLineQuote(`“${target.text}”\n— ${target.title}`, target.title)}
              />
              <Chip label="分享卡片" testID="android-player-line-card" onPress={() => leaveTo("share")} />
            </View>
          </View>
        ) : null}
      </Sheet>
    );
  };
}

// ---------- Page ----------

export function AndroidPlayerPage() {
  let lastTrackId: string | null = null;
  effect(() => {
    const id = track()?.id ?? null;
    if (id === lastTrackId) return;
    lastTrackId = id;
    queueMicrotask(() => {
      tabOverride.set(null);
      // The per-line sheet points at a line from the previous track; close it when playback moves on.
      lineTarget.set(null);
      if (sheet() === "line") sheet.set(null);
    });
  });
  effect(() => {
    queueMicrotask(() => {
      sheet.set(null);
      lineTarget.set(null);
      tabOverride.set(null);
      playerDragY.set(0);
    });
    return () => {
      playerDragY.set(0);
    };
  });
  effect(() => {
    void bootstrapLyricTuning();
  });
  effect(() => {
    // Pushes the current sentence + next sentence to the system floating subtitle overlay
    // (Android host only). Reading track()/playback() here tracks every sentence change; the
    // host bridge dedupes identical frames, and the light watcher keeps it alive off-page.
    pushFloatingSubtitleFromPlayback();
    ensureFloatingSubtitleWatcher();
  });
  effect(() => {
    const r = resolvedTheme();
    const tuning = effectiveLyricTuning(r.lyricStyle, lyricTuning(), lyricTuningCaps(r));
    const t = track();
    const visible = Boolean(t && !isRadioTrack(t) && (t.lyrics?.length ?? 0) > 0 && trackTab(t) === "lyrics");
    if (!visible || tuning.effect === "none" || tuning.effectIntensity <= 0 || r.eink || r.reduceMotion) return;
    const timer = setInterval(() => lyricFxPhase.set((lyricFxPhase() + 0.015) % 1), 90);
    return () => clearInterval(timer);
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View testID="android-player-page" style={{ flex: 1, backgroundColor: p.bg, overflow: "hidden" }}>
        <View style={{ flex: 1, transform: [{ translateY: playerDragY }] as any }}>
          <PlayerTopBar />
          <NowPlayingBody />
        </View>
        <MoreSheet />
        <SpeedSheet />
        <SleepSheet />
        <LineSheet />
        <LyricTuningSheet open={sheet() === "tuning"} onClose={closeSheet} />
      </View>
    );
  };
}
