import { Scroll, View, effect, signal } from "nsh";
import {
  goBack,
  openScreen,
  playDemo,
  playback,
  playbackActive,
  resolvedTheme,
  track,
  type Track,
} from "../../store";
import { detectAsrEngine, type AsrEngineStatus } from "../../media/asr";
import { Chip, Cover, IconButton, Txt, formatTime, pressMotion } from "../../ui";
import { Glyph, Notice, SectionLabel, displayKindLabel, isRadioTrack, playbackStatusLabel } from "./parts";

interface ProbeState {
  phase: "idle" | "checking" | "done";
  status?: AsrEngineStatus;
}

const asrProbe = signal<ProbeState>({ phase: "idle" });
let probeSeq = 0;

async function refreshAsrProbe(): Promise<void> {
  const seq = ++probeSeq;
  asrProbe.set({ phase: "checking" });
  try {
    const status = await detectAsrEngine();
    if (seq === probeSeq) asrProbe.set({ phase: "done", status });
  } catch (err) {
    if (seq !== probeSeq) return;
    asrProbe.set({
      phase: "done",
      status: {
        ok: false,
        backend: "unknown",
        python: "",
        version: "",
        reason: `检测失败：${err instanceof Error ? err.message : String(err)}`,
        platform: "unknown",
      },
    });
  }
}

function activeLine(t: Track): { time: number; speaker: string; text: string } | null {
  const lines = t.transcript ?? [];
  if (lines.length === 0) return null;
  const current = playback().current;
  let idx = 0;
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].time <= current + 0.05) idx = i;
    else break;
  }
  return lines[idx];
}

function liveStatus(): { text: string; tone: "accent" | "danger" | "muted" } {
  const probe = asrProbe();
  const t = track();
  if (probe.phase === "checking") return { text: "正在检测识别能力…", tone: "muted" };
  if (probe.phase === "done" && probe.status && !probe.status.ok) return { text: "实时识别不可用", tone: "danger" };
  if (!t) return { text: "还没有播放内容", tone: "muted" };
  if (playback().status === "paused") return { text: "已暂停", tone: "muted" };
  if (probe.phase === "done" && probe.status?.ok) return { text: "等待音频采集", tone: "accent" };
  return { text: "实时识别不可用", tone: "muted" };
}

function engineSummary(): { label: string; detail: string } {
  const probe = asrProbe();
  if (probe.phase === "idle") return { label: "未检测", detail: "点击重新检测以探测本机识别引擎" };
  if (probe.phase === "checking") return { label: "检测中…", detail: "正在探测本地转写引擎" };
  const st = probe.status;
  if (!st) return { label: "未检测", detail: "" };
  if (st.ok) {
    return {
      label: "本地引擎可用",
      detail: [st.backend, st.version, st.platform].filter(Boolean).join(" · "),
    };
  }
  return {
    label: "不可用",
    detail: [st.reason || "未检测到本地转写引擎", st.platform ? `平台 ${st.platform}` : ""].filter(Boolean).join(" · "),
  };
}

function LiveTopBar() {
  return () => {
    return (
      <View style={{ height: 58, paddingHorizontal: 8, flexDirection: "row", alignItems: "center", gap: 4 }}>
        <IconButton icon="back" label="返回" testID="android-live-back" size={42} iconSize={22} onPress={goBack} />
        <Txt font="title" size={21} weight={700} style={{ flex: 1 }} numberOfLines={1} testID="android-live-title">
          实时识别
        </Txt>
      </View>
    );
  };
}

function StatusHeader() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const status = liveStatus();
    const color = status.tone === "danger" ? "#d64541" : status.tone === "accent" ? p.accent : p.muted;
    const playing = playbackActive();
    return (
      <View testID="android-live-status" style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
        <View style={{ width: 10, height: 10, borderRadius: 5, backgroundColor: color, opacity: status.tone === "muted" ? 0.7 : 1 }} />
        <Txt size={15} weight={700} color={color} style={{ flex: 1 }} numberOfLines={2}>
          {status.text}
        </Txt>
        {playing ? (
          <Txt size={11.5} weight={600} tone="dim" tracking={0.6}>
            跟随播放
          </Txt>
        ) : null}
      </View>
    );
  };
}

function CaptionBlock() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const probe = asrProbe();
    const status = liveStatus();
    const line = t ? activeLine(t) : null;
    let caption = "";
    let meta = "";
    if (status.tone === "danger") {
      caption = "实时识别不可用";
    } else if (!t) {
      caption = "未在播放";
    } else if (playback().status === "paused") {
      caption = "已暂停";
    } else if (line) {
      caption = line.text;
      meta = `${formatTime(line.time)} · ${line.speaker}`;
    } else if (probe.phase === "done" && probe.status?.ok) {
      caption = "等待音频采集";
    } else {
      caption = "实时识别中…";
    }
    const waiting = !line && t && status.tone !== "danger" && playback().status !== "paused";
    return (
      <View
        testID="android-live-caption"
        style={{
          borderRadius: Math.min(20, r.radius + 8),
          backgroundColor: p.panel2,
          paddingHorizontal: 18,
          paddingVertical: 22,
          minHeight: 152,
          justifyContent: "center",
          gap: 10,
        }}
      >
        {meta ? (
          <Txt font="mono" size={11.5} tone="accent" numberOfLines={1}>
            {meta}
          </Txt>
        ) : null}
        <Txt
          font="title"
          size={line ? 22 : 18}
          weight={line ? 700 : 500}
          tone={line ? "ink" : status.tone === "danger" ? "danger" : "muted"}
          leading={line ? 34 : 28}
          numberOfLines={4}
          testID="android-live-caption-text"
        >
          {caption}
        </Txt>
        {waiting ? (
          <Txt size={12.5} tone="dim" numberOfLines={2}>
            没有可用字幕行
          </Txt>
        ) : null}
      </View>
    );
  };
}

function NowPlayingRow() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    if (!t) {
      return (
        <View
          testID="android-live-empty-current"
          style={{
            borderRadius: r.cardRadius,
            backgroundColor: p.panel2,
            padding: 16,
            flexDirection: "row",
            alignItems: "center",
            gap: 12,
          }}
        >
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={14.5} weight={600} tone="soft">
              还没有播放内容
            </Txt>
            <Txt size={12.5} tone="muted">
              开始播放后在这里查看识别状态
            </Txt>
          </View>
          <View
            role="button"
            accessibilityLabel="播放内置试听"
            testID="android-live-demo"
            onPress={() => playDemo({ openPlayer: false })}
            style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
            activeStyle={{ opacity: 0.8 } as any}
          >
            <Txt size={13} weight={600} color={p.on_accent}>
              内置试听
            </Txt>
          </View>
        </View>
      );
    }
    const statusText = playbackStatusLabel(playback().status, isRadioTrack(t));
    return (
      <View
        testID="android-live-current"
        style={{
          borderRadius: r.cardRadius,
          backgroundColor: p.panel2,
          padding: 13,
          flexDirection: "row",
          alignItems: "center",
          gap: 12,
        }}
      >
        <View
          role="button"
          accessibilityLabel={`打开播放页 ${t.title}`}
          onPress={() => openScreen("player")}
          style={{ flex: 1, flexDirection: "row", alignItems: "center", gap: 12 } as any}
        >
          <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={46} radius={13} glyphSize={18} />
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={14.5} weight={600} numberOfLines={1}>
              {t.title}
            </Txt>
            <Txt size={12} tone="muted" numberOfLines={1}>
              {t.subtitle} · {displayKindLabel(t)}
              {statusText ? ` · ${statusText}` : ""}
            </Txt>
          </View>
        </View>
      </View>
    );
  };
}

function CapabilityPanel() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const probe = asrProbe();
    const engine = engineSummary();
    const status = probe.status;
    return (
      <View style={{ gap: 10 }}>
        <View style={{ flexDirection: "row", gap: 10 }}>
          <View style={{ flex: 1, borderRadius: 16, backgroundColor: p.panel2, padding: 14, gap: 4 }}>
            <Txt size={11.5} weight={600} tone="dim">
              识别引擎
            </Txt>
            <Txt size={14} weight={700} tone={status && !status.ok ? "danger" : "ink"} numberOfLines={1} testID="android-live-engine-label">
              {engine.label}
            </Txt>
            <Txt size={11.5} tone="muted" numberOfLines={3} testID="android-live-engine-detail">
              {engine.detail}
            </Txt>
          </View>
          <View style={{ flex: 1, borderRadius: 16, backgroundColor: p.panel2, padding: 14, gap: 4 }}>
            <Txt size={11.5} weight={600} tone="dim">
              音频采集
            </Txt>
            <Txt size={14} weight={700}>
              未接入
            </Txt>
            <Txt size={11.5} tone="muted" numberOfLines={3}>
              运行时未提供实时音频流采集
            </Txt>
          </View>
        </View>
        {probe.phase === "done" && status && !status.ok ? (
          <Notice
            testID="android-live-limited"
            tone="danger"
            text="实时识别不可用"
            detail={status.reason || "本机没有可用的本地转写引擎"}
            actionLabel="重新检测"
            onAction={() => void refreshAsrProbe()}
          />
        ) : probe.phase === "done" && status?.ok ? (
          <Notice
            testID="android-live-limited"
            tone="muted"
            text="等待音频采集"
            detail={`本地识别引擎可用（${status.backend} ${status.version}），但当前运行时不提供播放音频流或麦克风采集，无法生成实时字幕。`}
          />
        ) : probe.phase === "checking" || probe.phase === "idle" ? (
          <Notice testID="android-live-checking" text="正在检测本机识别引擎…" />
        ) : null}
      </View>
    );
  };
}

function ActionsRow() {
  return () => {
    const t = track();
    const busy = asrProbe().phase === "checking";
    return (
      <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
        <Chip
          label={busy ? "检测中…" : "重新检测"}
          testID="android-live-reprobe"
          onPress={() => {
            if (!busy) void refreshAsrProbe();
          }}
        />
        <Chip label="打开转写" testID="android-live-open-transcript" onPress={() => openScreen("android-reader")} />
        {t ? <Chip label="播放页" testID="android-live-open-player" onPress={() => openScreen("player")} /> : null}
        <Chip label="视频" testID="android-live-open-video" onPress={() => openScreen("android-video")} />
      </View>
    );
  };
}

export function AndroidLivePage() {
  effect(() => {
    queueMicrotask(() => {
      if (asrProbe().phase === "idle") void refreshAsrProbe();
    });
    return () => {
      probeSeq++;
    };
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    return (
      <View testID="android-live-page" style={{ flex: 1, backgroundColor: p.bg }}>
        <LiveTopBar />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }} testID="android-live-scroll">
          <View style={{ width: "100%", paddingHorizontal: 16, paddingTop: 4, paddingBottom: 170, gap: 16 }}>
            <StatusHeader />
            <CaptionBlock />
            <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
              <Glyph name="mic" size={15} color={p.dim} />
              <SectionLabel>当前字幕</SectionLabel>
            </View>
            <CaptionMeta t={t} />
            <NowPlayingRow />
            <CapabilityPanel />
            <ActionsRow />
          </View>
        </Scroll>
      </View>
    );
  };
}

function CaptionMeta(props: { t: Track | null }) {
  return () => {
    const t = props.t;
    const lines = t?.transcript ?? [];
    if (!t) return null;
    if (lines.length === 0) {
      return (
        <Txt size={12.5} tone="dim" testID="android-live-caption-source">
          当前内容没有文字稿
        </Txt>
      );
    }
    return (
      <Txt size={12.5} tone="dim" testID="android-live-caption-source">
        跟随播放 · 共 {lines.length} 行文字稿
      </Txt>
    );
  };
}
