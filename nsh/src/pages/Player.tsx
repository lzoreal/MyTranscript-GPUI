import { Image, Scroll, View, computed, signal, windowSize, type ViewStyle } from "nsh";
import {
  clearQueue,
  clearSleepTimer,
  cyclePlaybackRate,
  cycleRepeat,
  favorites,
  goBack,
  nextTrack,
  openScreen,
  playback,
  playbackActive,
  playbackBuffering,
  playbackError,
  playbackStatus,
  playbackRate,
  playDemo,
  playFromQueue,
  playerTab,
  prevTrack,
  queue,
  queueIndex,
  queueOpen,
  removeQueueItem,
  repeat,
  resolvedTheme,
  seekTo,
  setSleepTimer,
  shuffle,
  sleepTimer,
  toggleFavorite,
  togglePlayback,
  toggleQueue,
  toggleShuffle,
  track,
} from "../store";
import type { Track } from "../store";
import { activeLyricIndex } from "../content/lrc";
import type { LyricLine, TranscriptLine } from "../data/content";
import { alpha } from "../theme/color";
import { recipeTokens } from "../theme/runtime";
import type { ResolvedTheme } from "../theme/types";
import { Chip, Cover, Icon, IconButton, ScreenHeader, Txt, formatBitrate, formatTime, pressMotion } from "../ui";
import type { IconName } from "../ui";
import { captureTrackLineExcerpt, excerptNow, markMoment } from "../desktopActions";
import { captureLineExcerpt } from "../ai/state";
import { adPlayerSettings, updateAdPlayerSettings } from "../ai/adplayer_state";
import { adLevelLabel, adRangeAt, adRangesForTrack, adTagLabel, nextAdLevel } from "../ai/adplayer";

const sleepPanelOpen = signal<boolean>(false);

function formatRate(rate: number): string {
  const text = Number.isInteger(rate) ? String(rate) : String(rate);
  return `${text}×`;
}

function formatCountdown(sec: number): string {
  const s = Math.max(0, Math.ceil(sec));
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const r = s % 60;
  if (h > 0) return `${h}:${String(m).padStart(2, "0")}:${String(r).padStart(2, "0")}`;
  return `${m}:${String(r).padStart(2, "0")}`;
}

function displayKindLabel(t: Track): string {
  if (t.isLive || t.kind === "radio") return "直播";
  if (t.kind === "podcast") return "播客";
  if (t.kind === "music") return "音乐";
  return "内置试听";
}

function statusLabel(status: string, isLive: boolean): string {
  switch (status) {
    case "loading": return isLive ? "连接中" : "缓冲中";
    case "playing": return isLive ? "直播中" : "播放中";
    case "paused": return "已暂停";
    case "ended": return "已播完";
    case "error": return "连接失败";
    default: return "";
  }
}

function SeekBar(props: { style: "line" | "waveform" | "segmented"; r: ResolvedTheme }) {
  return () => {
    const p = props.r.palette;
    const st = playback();
    const current = st.current;
    const dur = Number.isFinite(st.duration) && st.duration > 0 ? st.duration : 28;
    const ratio = Math.max(0, Math.min(1, current / dur));
    let width = 0;
    const onPress = (x: number) => {
      if (width <= 0) return;
      seekTo((x / width) * dur);
    };

    if (props.style === "line") {
      return (
        <View style={{ gap: 6 }}>
          <View
            testID="player-progress"
            role="adjustable"
            accessibilityLabel="播放进度"
            accessibilityValue={{ min: 0, max: Math.round(dur), now: Math.round(current) }}
            onLayout={(e) => {
              width = e.bounds.size.width;
            }}
            onPress={(e) => onPress(e.position.x)}
            style={{ height: 22, justifyContent: "center" }}
          >
            <View style={{ height: 4, borderRadius: 2, backgroundColor: p.track, overflow: "hidden" }}>
              <View style={{ width: `${ratio * 100}%`, height: 4, borderRadius: 2, backgroundColor: p.accent }} />
            </View>
          </View>
          <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
            <Txt size={12} tone="muted" font="mono" testID="player-current">{formatTime(current)}</Txt>
            <Txt size={12} tone="muted" font="mono" testID="player-duration">{formatTime(dur)}</Txt>
          </View>
        </View>
      );
    }

    if (props.style === "waveform") {
      const heights = [8, 14, 20, 11, 24, 16, 9, 22, 18, 26, 12, 19, 10, 23, 15, 8, 21, 17, 25, 11, 18, 13, 22, 9, 20, 14, 24, 10, 17, 12, 21, 8, 19, 15, 23, 11];
      return (
        <View style={{ gap: 6 }}>
          <View
            testID="player-progress-waveform"
            role="adjustable"
            accessibilityLabel="播放进度"
            onLayout={(e) => {
              width = e.bounds.size.width;
            }}
            onPress={(e) => onPress(e.position.x)}
            style={{ height: 30, flexDirection: "row", alignItems: "center", gap: 2 }}
          >
            {heights.map((h, i) => {
              const active = i / heights.length < ratio;
              return <View style={{ flex: 1, height: h, borderRadius: 2, backgroundColor: active ? p.accent : p.track }} />;
            })}
          </View>
          <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
            <Txt size={12} tone="muted" font="mono" testID="player-current">{formatTime(current)}</Txt>
            <Txt size={12} tone="muted" font="mono" testID="player-duration">{formatTime(dur)}</Txt>
          </View>
        </View>
      );
    }

    const segments = 12;
    const filled = Math.round(ratio * segments);
    return (
      <View style={{ gap: 6 }}>
        <View
          testID="player-progress-segmented"
          role="adjustable"
          accessibilityLabel="播放进度"
          onLayout={(e) => {
            width = e.bounds.size.width;
          }}
          onPress={(e) => onPress(e.position.x)}
          style={{ height: 22, flexDirection: "row", alignItems: "center", gap: 4 }}
        >
          {Array.from({ length: segments }).map((_, i) => (
            <View style={{ flex: 1, height: 4, borderRadius: 2, backgroundColor: i < filled ? p.accent : p.track }} />
          ))}
        </View>
        <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
          <Txt size={12} tone="muted" font="mono" testID="player-current">{formatTime(current)}</Txt>
          <Txt size={12} tone="muted" font="mono" testID="player-duration">{formatTime(dur)}</Txt>
        </View>
      </View>
    );
  };
}

function Controls(props: { r: ResolvedTheme; t: Track }) {
  return () => {
    const r = props.r;
    const p = r.palette;
    const t = props.t;
    const playing = playbackActive();
    const isFav = t.stationId ? favorites().includes(t.stationId) : false;
    const repeatMode = repeat();

    const iconFor = (c: string): IconName => {
      switch (c) {
        case "prev": return "prev";
        case "next": return "next";
        case "shuffle": return "shuffle";
        case "repeat": return repeatMode === "one" ? "repeat-one" : "repeat";
        case "like": return isFav ? "heart-filled" : "heart";
        case "queue": return "queue";
        default: return "play";
      }
    };

    return (
      <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "center", gap: 18, paddingVertical: 6, flexWrap: "wrap" }}>
        {r.playerStyle.controls.map((c) => {
          if (c === "play") {
            return (
              <View
             
                role="button"
                accessibilityLabel={playing ? "暂停" : "播放"}
                testID="player-toggle"
                onPress={togglePlayback}
                style={
                  {
                    width: 66,
                    height: 66,
                    borderRadius: 33,
                    backgroundColor: p.accent,
                    alignItems: "center",
                    justifyContent: "center",
                    ...pressMotion(r),
                  } as ViewStyle
                }
                activeStyle={{ transform: [{ scale: 0.96 }], opacity: 0.88 } as ViewStyle}
              >
                <Icon name={playing ? "pause" : "play"} size={28} color={p.on_accent} />
              </View>
            );
          }
          let onPress: () => void = () => {};
          let activeColor: string | undefined;
          if (c === "prev") onPress = prevTrack;
          else if (c === "next") onPress = nextTrack;
          else if (c === "shuffle") {
            onPress = toggleShuffle;
            if (shuffle()) activeColor = p.accent;
          } else if (c === "repeat") {
            onPress = cycleRepeat;
            if (repeatMode !== "off") activeColor = p.accent;
          } else if (c === "like") {
            onPress = () => {
              if (t.stationId) toggleFavorite(t.stationId);
            };
            if (isFav) activeColor = p.accent;
          } else if (c === "queue") {
            onPress = toggleQueue;
            if (queueOpen()) activeColor = p.accent;
          }
          return (
            <IconButton
           
              icon={iconFor(c)}
              label={c === "prev" ? "上一首" : c === "next" ? "下一首" : c === "shuffle" ? "随机播放" : c === "repeat" ? "循环模式" : c === "like" ? "收藏" : "播放队列"}
              testID={`player-control-${c}`}
              size={44}
              iconSize={22}
              color={activeColor ?? p.soft}
              onPress={onPress}
            />
          );
        })}
      </View>
    );
  };
}

function PlaybackOptions(props: { r: ResolvedTheme }) {
  return () => {
    const r = props.r;
    const rate = playbackRate();
    const timer = sleepTimer();
    const open = sleepPanelOpen();
    const controls = r.playerStyle.controls;
    const repeatMode = repeat();
    const sleepLabel =
      timer.kind === "off"
        ? "定时关闭"
        : timer.kind === "end-of-track"
          ? "本曲结束后关闭"
          : `定时 ${formatCountdown(timer.remainingSec)}`;
    return (
      <View style={{ gap: 8, alignItems: "center" }}>
        <View style={{ flexDirection: "row", gap: 8, alignItems: "center", justifyContent: "center", flexWrap: "wrap" }}>
          <Chip label={formatRate(rate)} selected={rate !== 1} testID="player-rate" onPress={cyclePlaybackRate} />
          <Chip label={sleepLabel} selected={timer.kind !== "off"} testID="player-sleep" onPress={() => sleepPanelOpen.update((v) => !v)} />
          {!controls.includes("queue") ? (
            <Chip label="队列" selected={queueOpen()} testID="player-extra-queue" onPress={toggleQueue} />
          ) : null}
          {!controls.includes("shuffle") ? (
            <Chip label="随机" selected={shuffle()} testID="player-extra-shuffle" onPress={toggleShuffle} />
          ) : null}
          {!controls.includes("repeat") ? (
            <Chip
              label={repeatMode === "one" ? "单曲循环" : repeatMode === "all" ? "列表循环" : "循环"}
              selected={repeatMode !== "off"}
              testID="player-extra-repeat"
              onPress={cycleRepeat}
            />
          ) : null}
        </View>
        {open ? (
          <View testID="sleep-panel" style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", justifyContent: "center" }}>
            {[15, 30, 60].map((minutes) => (
              <Chip
                label={`${minutes} 分钟`}
                selected={timer.kind === "duration" && timer.minutes === minutes}
                testID={`sleep-${minutes}`}
                onPress={() => {
                  setSleepTimer(minutes);
                  sleepPanelOpen.set(false);
                }}
              />
            ))}
            <Chip
              label="本曲结束"
              selected={timer.kind === "end-of-track"}
              testID="sleep-end"
              onPress={() => {
                setSleepTimer("end-of-track");
                sleepPanelOpen.set(false);
              }}
            />
            <Chip
              label="关闭"
              testID="sleep-off"
              onPress={() => {
                clearSleepTimer();
                sleepPanelOpen.set(false);
              }}
            />
          </View>
        ) : null}
        {rate !== 1 ? <Txt size={11.5} tone="dim" align="center" testID="player-rate-label">倍速 {formatRate(rate)}</Txt> : null}
      </View>
    );
  };
}

function lyricLineStyle(r: ResolvedTheme, active: boolean) {
  const p = r.palette;
  const ls = r.lyricStyle;
  const size = 18 * (active ? ls.sizes.current : ls.sizes.other);
  const base: any = {
    fontSize: size,
    lineHeight: Math.round(size * 1.5),
    fontFamily: r.typography.body,
    textAlign: ls.align,
    color: active ? p.accent : p.muted,
    fontWeight: active ? (700 as any) : (400 as any),
    opacity: active ? 1 : 0.62,
    ...(r.reduceMotion ? {} : { transitionProperty: "opacity, color", transitionDuration: 220, transitionTimingFunction: "ease-out" }),
  };
  if (active) {
    if (ls.highlight === "gradient") {
      base.backgroundImage = `linear-gradient(90deg, ${p.accent}, ${p.accent2})`;
      base.backgroundClip = "text";
      base.color = "transparent";
      base.fontWeight = 700;
    } else if (ls.highlight === "word_sweep") {
      base.backgroundImage = `linear-gradient(90deg, ${p.accent} 0%, ${p.accent2} 52%, ${p.muted} 52%)`;
      base.backgroundClip = "text";
      base.color = "transparent";
      base.fontWeight = 700;
    } else if (ls.highlight === "word") {
      base.color = p.ink;
      base.fontWeight = 700;
      base.backgroundImage = `linear-gradient(90deg, ${p.accent} 0%, ${p.accent} 45%, ${p.ink} 45%)`;
      base.backgroundClip = "text";
      base.color = "transparent";
    } else {
      base.color = p.accent;
      base.fontWeight = 700;
    }
    if (ls.effect === "glow") {
      base.textShadow = `0 0 ${Math.round(10 * ls.effect_intensity + 4)}px ${alpha(p.accent, 0.75)}`;
    } else if (ls.effect === "snow") {
      base.textShadow = `0 0 ${Math.round(8 * ls.effect_intensity + 2)}px ${alpha(p.bright, 0.35)}`;
    } else if (ls.effect === "sand") {
      base.textShadow = `0 1px ${Math.round(6 * ls.effect_intensity + 1)}px ${alpha(p.accent2, 0.45)}`;
    } else if (ls.effect === "ripple" || ls.effect === "wave") {
      base.textShadow = `0 ${Math.round(2 + ls.effect_intensity * 4)}px ${Math.round(8 * ls.effect_intensity + 2)}px ${alpha(p.accent, 0.4)}`;
    }
  }
  return base;
}

function LyricsPanel(props: { r: ResolvedTheme; t: Track }) {
  return () => {
    const r = props.r;
    const p = r.palette;
    const t = props.t;
    const hasLyrics = Boolean(t.lyrics && t.lyrics.length > 0);
    const hasTranscript = Boolean(t.transcript && t.transcript.length > 0);
    const tab = playerTab();
    const panel = recipeTokens(r, "panel", { surface: p.panel, radius: r.cardRadius, padding: 20 });
    const panelBg = r.glass.enabled ? alpha(panel.surface || p.panel, r.glass.panelOpacity) : alpha(panel.surface || p.panel, 0.72);
    const panelGlass = r.glass.enabled
      ? { backdropFilter: `blur(${r.glass.blur}px)`, glassEffect: r.glass.material === "none" ? undefined : r.glass.material, glassTintColor: r.glass.tint }
      : {};

    if (!hasLyrics && !hasTranscript) {
      const liveRadio = t.isLive || t.kind === "radio";
      return (
        <View style={{ borderRadius: panel.radius, backgroundColor: panelBg, padding: 22, gap: 8, ...panelGlass }}>
          <Txt size={15} weight={600} tone="soft">歌词</Txt>
          <Txt size={13.5} tone="muted" testID="player-no-lyrics">{liveRadio ? "直播电台暂无歌词" : "暂无歌词"}</Txt>
        </View>
      );
    }

    const activeTab = tab === "transcript" && hasTranscript ? "transcript" : "lyrics";

    return (
      <View style={{ borderRadius: panel.radius, backgroundColor: panelBg, padding: 20, gap: 16, ...panelGlass }}>
        {hasTranscript ? (
          <View style={{ flexDirection: "row", gap: 8 }}>
            <Chip label="歌词" selected={activeTab === "lyrics"} testID="player-tab-lyrics" onPress={() => playerTab.set("lyrics")} />
            <Chip label="转写" selected={activeTab === "transcript"} testID="player-tab-transcript" onPress={() => playerTab.set("transcript")} />
          </View>
        ) : null}

        {activeTab === "lyrics" ? (
          <LyricsView r={r} t={t} />
        ) : (
          <TranscriptView r={r} t={t} />
        )}
      </View>
    );
  };
}

/** One lyric row: subscribes to the active-line index only, so a progress tick that stays on the same line redraws nothing. */
function LyricRow(props: { r: ResolvedTheme; line: LyricLine; index: number; active: () => number }) {
  return () => {
    const isActive = props.active() === props.index;
    return (
      <View role="button" accessibilityLabel={`跳到歌词 ${props.index + 1}`} testID={`lyric-line-${props.index}`} onPress={() => seekTo(props.line.time)} style={{ width: "100%" }}>
        <Txt testID={isActive ? "lyric-active" : undefined} style={lyricLineStyle(props.r, isActive)}>
          {props.line.text}
        </Txt>
      </View>
    );
  };
}

function LyricsView(props: { r: ResolvedTheme; t: Track }) {
  // Only the active line index is derived from the high-frequency playback signal: the binary
  // search runs per tick, but rows (and this view) re-render only when the index changes.
  const active = computed(() => activeLyricIndex(props.t.lyrics ?? [], playback().current));
  return () => {
    const r = props.r;
    const lines = props.t.lyrics ?? [];
    const ls = r.lyricStyle;
    if (lines.length === 0) return null;

    if (ls.layout === "focus") {
      const current = active();
      const from = current < 0 ? 0 : Math.max(0, current - 1);
      const to = current < 0 ? Math.min(lines.length - 1, 2) : Math.min(lines.length - 1, current + 1);
      const visible: number[] = [];
      for (let i = from; i <= to; i++) visible.push(i);
      return (
        <View style={{ gap: 14, alignItems: ls.align === "center" ? "center" : "flex-start", paddingVertical: 8 }}>
          {visible.map((i) => (
            <LyricRow r={r} line={lines[i]} index={i} active={active} />
          ))}
        </View>
      );
    }

    return (
      <View style={{ gap: 12, paddingVertical: 4 }}>
        {lines.map((line, i) => (
          <LyricRow r={r} line={line} index={i} active={active} />
        ))}
      </View>
    );
  };
}

function TranscriptRow(props: { r: ResolvedTheme; t: Track; line: TranscriptLine; index: number; demoExcerpt: boolean; active: () => number }) {
  return () => {
    const r = props.r;
    const p = r.palette;
    const line = props.line;
    const i = props.index;
    const isActive = props.active() === i;
    const adSet = adPlayerSettings();
    const ranges = adRangesForTrack(props.t);
    const adTag = adSet.mark ? adRangeAt(ranges, line.time) : null;
    return (
      <View
        role="button"
        accessibilityLabel={`跳到转写 ${formatTime(line.time)}`}
        testID={`transcript-line-${i}`}
        onPress={() => seekTo(line.time)}
        style={{
          flexDirection: "row",
          gap: 10,
          padding: 10,
          borderRadius: Math.min(14, r.radius + 2),
          backgroundColor: isActive ? alpha(p.accent, 0.12) : "transparent",
        }}
      >
        <Txt size={12} font="mono" tone={isActive ? "accent" : "dim"} style={{ width: 38, paddingTop: 2 }}>
          {formatTime(line.time)}
        </Txt>
        <View style={{ flex: 1, gap: 3 }}>
          <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
            <Txt size={12.5} weight={600} color={isActive ? p.accent : p.muted}>{line.speaker}</Txt>
            {adTag ? <Txt size={10.5} weight={700} tone="accent" testID={`transcript-ad-tag-${i}`}>{adTagLabel(adTag.tag)}</Txt> : null}
          </View>
          <Txt
            testID={isActive ? "transcript-active" : undefined}
            size={15}
            leading={23}
            font="body"
            tone={isActive ? "ink" : "soft"}
          >
            {line.text}
          </Txt>
        </View>
        <View
          role="button"
          accessibilityLabel="摘录这一句"
          testID={`transcript-excerpt-${i}`}
          onPress={() => (props.demoExcerpt ? captureLineExcerpt(i) : captureTrackLineExcerpt(props.t, i))}
          style={{ alignSelf: "flex-start", height: 26, paddingHorizontal: 10, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
        >
          <Txt size={11.5} weight={600} tone="muted">摘录</Txt>
        </View>
      </View>
    );
  };
}

function TranscriptView(props: { r: ResolvedTheme; t: Track }) {
  // Only the active cue index follows the playback tick; rows re-render when it changes.
  const activeCue = computed(() => {
    const lines = props.t.transcript ?? [];
    if (lines.length === 0) return -1;
    const current = playback().current;
    let active = 0;
    for (let i = 0; i < lines.length; i++) {
      if (lines[i].time <= current + 0.05) active = i;
    }
    return active;
  });
  return () => {
    const r = props.r;
    const lines = props.t.transcript ?? [];
    if (lines.length === 0) {
      return <Txt size={13.5} tone="muted">暂无转写</Txt>;
    }
    const demoExcerpt = props.t.id === "demo:night-flight";
    const ranges = adRangesForTrack(props.t);
    const adSet = adPlayerSettings();
    return (
      <View style={{ gap: 6 }}>
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", paddingBottom: 4 }}>
          <Chip label="AI 助手" testID="transcript-open-ai" onPress={() => openScreen("ai")} />
          <Chip label="摘录本" testID="transcript-open-study" onPress={() => openScreen("study")} />
          <Chip label="转写导出" testID="transcript-open-transcript" onPress={() => openScreen("transcript")} />
          <Chip label="分享卡片" testID="transcript-open-share" onPress={() => openScreen("share")} />
          <Chip label="标记此刻" testID="transcript-mark-now" onPress={markMoment} />
          <Chip label="摘录当前句" testID="transcript-excerpt-now" onPress={excerptNow} />
        </View>
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", alignItems: "center", paddingBottom: 2 }} testID="ad-controls">
          <Txt size={12} tone="dim" testID="ad-summary">{ranges.length > 0 ? `${ranges.length} 段广告` : "未检测到广告"}</Txt>
          <Chip label={`自动跳过 ${adSet.autoSkip ? "开" : "关"}`} selected={adSet.autoSkip} testID="ad-toggle-auto" onPress={() => updateAdPlayerSettings({ ...adSet, autoSkip: !adSet.autoSkip })} />
          <Chip label={`标记 ${adSet.mark ? "开" : "关"}`} selected={adSet.mark} testID="ad-toggle-mark" onPress={() => updateAdPlayerSettings({ ...adSet, mark: !adSet.mark })} />
          {adSet.autoSkip ? (
            <Chip label={adLevelLabel(adSet.level)} selected={adSet.level !== "off"} testID="ad-level" onPress={() => updateAdPlayerSettings({ ...adSet, level: nextAdLevel(adSet.level) })} />
          ) : null}
          {adSet.autoSkip ? (
            <Chip label={adSet.strongOnly ? "仅强匹配" : "全部匹配"} selected={adSet.strongOnly} testID="ad-strong" onPress={() => updateAdPlayerSettings({ ...adSet, strongOnly: !adSet.strongOnly })} />
          ) : null}
        </View>
        {lines.map((line, i) => (
          <TranscriptRow r={r} t={props.t} line={line} index={i} demoExcerpt={demoExcerpt} active={activeCue} />
        ))}
      </View>
    );
  };
}

function QueuePanel(props: { r: ResolvedTheme }) {
  return () => {
    const r = props.r;
    const p = r.palette;
    const list = queue();
    return (
      <View style={{ borderRadius: r.cardRadius, backgroundColor: alpha(p.panel, 0.72), padding: 18, gap: 8 }}>
        <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between" }}>
          <Txt font="title" size={17} weight={700}>播放队列</Txt>
          <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
            <Txt size={12.5} tone="muted" testID="queue-count">{list.length} 项</Txt>
            {list.length > 1 ? <Chip label="清空" testID="queue-clear" onPress={clearQueue} /> : null}
          </View>
        </View>
        {list.map((item, i) => {
          const current = i === queueIndex();
          return (
            <View
              style={{ flexDirection: "row", alignItems: "center", gap: 8 }}
            >
              <View
                role="button"
                accessibilityLabel={`播放队列 ${item.title}`}
                testID={`queue-item-${i}`}
                onPress={() => playFromQueue(i)}
                style={{ flex: 1, flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 7 }}
              >
                <Txt size={12} font="mono" tone={current ? "accent" : "dim"} style={{ width: 22 }}>
                  {current ? "▶" : String(i + 1)}
                </Txt>
                <View style={{ flex: 1, gap: 1 }}>
                  <Txt size={14.5} weight={current ? 700 : 500} tone={current ? "accent" : "ink"} numberOfLines={1}>{item.title}</Txt>
                  <Txt size={12} tone="muted" numberOfLines={1}>{item.subtitle}</Txt>
                </View>
                {item.isLive ? <Txt size={11.5} tone="dim">直播</Txt> : null}
              </View>
              <IconButton
                icon="trash"
                label={`移除 ${item.title}`}
                testID={`queue-remove-${i}`}
                size={30}
                iconSize={15}
                color={p.dim}
                onPress={() => removeQueueItem(i)}
              />
            </View>
          );
        })}
      </View>
    );
  };
}

function LiveStatus() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const status = playbackStatus();
    return (
      <View style={{ flex: 1 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <View style={{ width: 8, height: 8, borderRadius: 4, backgroundColor: status === "error" ? "#d64541" : status === "playing" || status === "loading" ? p.accent : p.dim }} />
          <Txt size={13.5} weight={600} tone={status === "error" ? "danger" : "soft"} testID="player-live-status">
            {statusLabel(status, true)}
          </Txt>
        </View>
      </View>
    );
  };
}

function ErrorBlock() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const status = playbackStatus();
    const message = playbackError();
    if (status !== "error") return null;
    return (
      <View testID="player-error" style={{ borderRadius: 14, backgroundColor: alpha("#d64541", 0.14), paddingHorizontal: 14, paddingVertical: 10, flexDirection: "row", alignItems: "center", gap: 10 }}>
        <Txt size={13.5} tone="danger" style={{ flex: 1 }} numberOfLines={2}>
          {message || "无法连接该电台"}
        </Txt>
        <View role="button" accessibilityLabel="重试" testID="player-retry" onPress={() => togglePlayback()} style={{ paddingHorizontal: 12, height: 30, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
          <Txt size={13} weight={600} color={p.on_accent}>重试</Txt>
        </View>
      </View>
    );
  };
}

export function PlayerScreen() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const ps = r.playerStyle;
    const ws = windowSize().width;
    const wide = ws >= 900;
    const viewport = ws > 0 ? ws : 420;
    const coverSize = wide ? 300 : Math.max(188, Math.min(viewport - 96, 300));

    if (!t) {
      return (
        <View style={{ flex: 1 }}>
          <ScreenHeader title="正在播放" onBack={goBack} />
          <View style={{ flex: 1, alignItems: "center", justifyContent: "center", gap: 16, padding: 24 }}>
            <Icon name="disc" size={56} color={p.dim} strokeWidth={1.4} />
            <Txt size={16} weight={600} tone="soft">还没有播放内容</Txt>
            <Chip label="播放内置试听" testID="player-empty-play" onPress={() => playDemo({ openPlayer: false })} />
          </View>
        </View>
      );
    }

    const coverShape = ps.cover;
    const showCover = coverShape !== "hidden";
    const backgroundTone = t.tone ?? p.accent;
    const showGlow = r.effects.background === "glow" && !r.eink && !r.reduceMotion;
    const coverGlow = r.effects.coverGlow && !r.eink && !r.reduceMotion;
    const bgAsset = ps.background === "asset" && ps.backgroundAssetUrl && !r.eink ? ps.backgroundAssetUrl : null;
    const coverBlur = ps.background === "cover_blur" && !r.eink;

    const coverBlock = showCover ? (
      <View style={{ alignItems: "center", justifyContent: "center" }}>
        {coverGlow ? (
          <View style={{ position: "absolute", width: ps.archetype === "poster" ? (wide ? 360 : coverSize) : ps.archetype === "minimal" ? 120 : coverSize, height: ps.archetype === "poster" ? (wide ? 360 : coverSize) : ps.archetype === "minimal" ? 120 : coverSize, borderRadius: 999, backgroundColor: alpha(backgroundTone, 0.28), filter: "blur(28px)" } as any} />
        ) : null}
        <Cover
          title={t.title}
          artwork={t.artwork}
          tone={t.tone}
          size={ps.archetype === "minimal" ? 76 : ps.archetype === "poster" ? (wide ? 360 : coverSize) : coverSize}
          shape={ps.archetype === "vinyl" ? (coverShape === "disc" || coverShape === "circle" ? coverShape : "disc") : coverShape}
          radius={ps.archetype === "poster" ? r.cardRadius : undefined}
          spinning={ps.archetype === "vinyl" && !r.reduceMotion && !r.eink && playbackActive()}
          glyphSize={ps.archetype === "minimal" ? 30 : 84}
          testID={`player-cover-${ps.archetype === "vinyl" ? "disc" : coverShape}`}
        />
      </View>
    ) : null;

    const titleBlock = (
      <View style={{ gap: 6, alignItems: ps.archetype === "minimal" ? "flex-start" : "center" }}>
        <Txt font="title" size={ps.archetype === "minimal" ? 24 : 27} weight={800} tracking={-0.4} align={ps.archetype === "minimal" ? "left" : "center"} numberOfLines={2} testID="player-title">
          {t.title}
        </Txt>
        <Txt size={14} tone="muted" align={ps.archetype === "minimal" ? "left" : "center"} numberOfLines={1} testID="player-subtitle">
          {t.subtitle}
        </Txt>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8, flexWrap: "wrap", justifyContent: ps.archetype === "minimal" ? "flex-start" : "center" }}>
          <Txt size={11.5} weight={700} color={p.accent} style={{ backgroundColor: alpha(p.accent, 0.14), paddingHorizontal: 8, paddingVertical: 3, borderRadius: 999, overflow: "hidden" }}>
            {displayKindLabel(t)}
          </Txt>
          {t.codec || (t.bitrate && t.bitrate > 0) ? (
            <Txt size={12.5} tone="dim">
              {[t.codec, t.bitrate && t.bitrate > 0 ? `${t.bitrate} kbps` : ""].filter(Boolean).join(" · ")}
            </Txt>
          ) : null}
          {playbackBuffering() ? <Txt size={12.5} tone="accent">缓冲中</Txt> : null}
        </View>
      </View>
    );

    const progressBlock = t.isLive ? (
      <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", paddingVertical: 8 }}>
        <LiveStatus />
        <Txt size={12.5} tone="dim">直播流</Txt>
      </View>
    ) : ps.progress === "hidden" ? null : (
      <SeekBar style={ps.progress} r={r} />
    );

    const errorBlock = <ErrorBlock />;

    const controlsBlock = (
      <View style={{ gap: 10 }}>
        <Controls r={r} t={t} />
        <PlaybackOptions r={r} />
        {repeat() === "one" ? (
          <Txt size={11.5} tone="dim" align="center">单曲循环</Txt>
        ) : null}
      </View>
    );

    const rightBlock = queueOpen() ? <QueuePanel r={r} /> : <LyricsPanel r={r} t={t} />;

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <View style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, pointerEvents: "none", backgroundImage: `linear-gradient(165deg, ${alpha(backgroundTone, r.eink ? 0 : coverBlur ? 0.42 : 0.22)}, transparent 46%)` }} />
        {bgAsset ? (
          <Image src={bgAsset} style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, width: "100%", height: "100%", objectFit: "cover", opacity: 0.42 } as any} />
        ) : null}
        {bgAsset || coverBlur ? (
          <View style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, pointerEvents: "none", backgroundColor: alpha(p.bg, 0.58) }} />
        ) : null}
        <ScreenHeader title="正在播放" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 1000, alignSelf: "center", paddingHorizontal: wide ? 28 : 22, paddingTop: 8, paddingBottom: 150 }}>
            {wide ? (
              <View style={{ flexDirection: "row", gap: 40, alignItems: "flex-start" }}>
                <View style={{ width: 360, gap: 20, alignItems: "stretch" }}>
                  {ps.archetype === "minimal" ? (
                    <View style={{ gap: 16 }}>
                      <View style={{ flexDirection: "row", alignItems: "center", gap: 14 }}>
                        {coverBlock}
                        <View style={{ flex: 1 }}>{titleBlock}</View>
                      </View>
                      {errorBlock}
                      {progressBlock}
                      {controlsBlock}
                    </View>
                  ) : (
                    <>
                      {coverBlock}
                      {titleBlock}
                      {errorBlock}
                      {progressBlock}
                      {controlsBlock}
                    </>
                  )}
                </View>
                <View style={{ flex: 1, paddingTop: ps.archetype === "poster" ? 12 : 0 }}>{rightBlock}</View>
              </View>
            ) : (
              <View style={{ gap: 20 }}>
                {ps.archetype === "minimal" ? (
                  <View style={{ gap: 16 }}>
                    <View style={{ flexDirection: "row", alignItems: "center", gap: 14 }}>
                      {coverBlock}
                      <View style={{ flex: 1 }}>{titleBlock}</View>
                    </View>
                    {errorBlock}
                    {progressBlock}
                    {controlsBlock}
                  </View>
                ) : (
                  <>
                    {ps.archetype === "poster" ? (
                      <View style={{ gap: 12 }}>
                        {coverBlock}
                        {titleBlock}
                      </View>
                    ) : (
                      <>
                        {coverBlock}
                        {titleBlock}
                      </>
                    )}
                    {errorBlock}
                    {progressBlock}
                    {controlsBlock}
                  </>
                )}
                {rightBlock}
              </View>
            )}
          </View>
        </Scroll>
      </View>
    );
  };
}
