import { Scroll, View, effect } from "nsh";
import {
  goBack,
  openScreen,
  playDemo,
  playback,
  playbackActive,
  resolvedTheme,
  showToast,
  track,
  type Track,
} from "../../store";
import { Chip, Cover, IconButton, Txt, pressMotion } from "../../ui";
import { Glyph, Notice, SectionLabel, displayKindLabel, isRadioTrack, playbackStatusLabel } from "./parts";
import {
  asrProbe,
  copyLiveSubtitle,
  effectiveLiveSession,
  engineSummary,
  invalidateAsrProbe,
  liveCaptionView,
  liveStatusView,
  micPermission,
  micPermissionDetail,
  micPermissionLabel,
  refreshAsrProbe,
  refreshMicPermission,
  requestMicPermission,
  startLiveSession,
  stopLiveSession,
} from "./video/live";

async function handleRequestMic(): Promise<void> {
  const st = await requestMicPermission();
  showToast(
    st === "granted"
      ? "已授予麦克风权限"
      : st === "denied"
        ? "麦克风权限被拒绝"
        : st === "prompt"
          ? "未授权麦克风权限"
          : "当前环境无法请求麦克风权限",
  );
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
    const t = track();
    const status = liveStatusView(t);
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

function SessionControls() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const sess = effectiveLiveSession(t);
    const starting = sess.phase === "starting";
    const active = starting || sess.phase === "follow" || sess.phase === "error";
    return (
      <View testID="android-live-session" style={{ flexDirection: "row", alignItems: "center", gap: 10, flexWrap: "wrap" }}>
        {!active ? (
          <View
            role="button"
            accessibilityLabel="开始实时识别"
            testID="android-live-start"
            onPress={() => void startLiveSession()}
            style={{
              height: 40,
              paddingHorizontal: 18,
              borderRadius: 999,
              backgroundColor: p.accent,
              alignItems: "center",
              justifyContent: "center",
              ...pressMotion(r),
            } as any}
            activeStyle={{ opacity: 0.8 } as any}
          >
            <Txt size={14} weight={600} color={p.on_accent}>
              开始实时识别
            </Txt>
          </View>
        ) : (
          <View
            role="button"
            accessibilityLabel={starting ? "取消启动" : "停止实时识别"}
            testID="android-live-stop"
            onPress={stopLiveSession}
            style={{
              height: 40,
              paddingHorizontal: 18,
              borderRadius: 999,
              backgroundColor: p.panel2,
              alignItems: "center",
              justifyContent: "center",
              ...pressMotion(r),
            } as any}
            activeStyle={{ opacity: 0.75 } as any}
          >
            <Txt size={14} weight={600} tone="soft">
              {starting ? "取消" : "停止"}
            </Txt>
          </View>
        )}
        {sess.phase === "follow" && t ? (
          <Chip label="复制字幕" testID="android-live-copy" onPress={() => void copyLiveSubtitle(t)} />
        ) : null}
        {starting ? (
          <Txt size={12.5} tone="muted" numberOfLines={1} testID="android-live-starting-note">
            正在检查识别引擎与权限…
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
    const view = liveCaptionView(t);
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
        {view.meta ? (
          <Txt font="mono" size={11.5} tone="accent" numberOfLines={1}>
            {view.meta}
          </Txt>
        ) : null}
        <Txt
          font="title"
          size={view.hasLine ? 22 : 18}
          weight={view.hasLine ? 700 : 500}
          tone={view.hasLine ? "ink" : view.tone === "danger" ? "danger" : "muted"}
          leading={view.hasLine ? 34 : 28}
          numberOfLines={4}
          testID="android-live-caption-text"
        >
          {view.caption}
        </Txt>
        {view.waiting ? (
          <Txt size={12.5} tone="dim" numberOfLines={2}>
            没有可用字幕行
          </Txt>
        ) : null}
      </View>
    );
  };
}

function SessionNotice() {
  return () => {
    const t = track();
    const sess = effectiveLiveSession(t);
    if (sess.phase === "follow") {
      return (
        <Notice
          testID="android-live-session-notice"
          tone="accent"
          text="字幕跟随中"
          detail={sess.notice}
          actionLabel="停止"
          onAction={stopLiveSession}
        />
      );
    }
    if (sess.phase === "error" && sess.error) {
      const detail = sess.error.replace(/^实时识别不可用：/, "");
      return (
        <Notice
          testID="android-live-session-error"
          tone="danger"
          text="实时识别不可用"
          detail={detail}
          actionLabel="重试"
          onAction={() => void startLiveSession()}
        />
      );
    }
    return null;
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
    const mic = micPermission();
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
        <View
          testID="android-live-mic"
          style={{
            borderRadius: 16,
            backgroundColor: p.panel2,
            padding: 14,
            flexDirection: "row",
            alignItems: "center",
            gap: 10,
          }}
        >
          <View style={{ flex: 1, gap: 4 }}>
            <Txt size={11.5} weight={600} tone="dim">
              麦克风权限
            </Txt>
            <Txt size={14} weight={700} tone={mic === "denied" ? "danger" : "ink"} numberOfLines={1} testID="android-live-mic-label">
              {micPermissionLabel(mic)}
            </Txt>
            <Txt size={11.5} tone="muted" numberOfLines={2} testID="android-live-mic-detail">
              {micPermissionDetail(mic)}
            </Txt>
          </View>
          {mic === "prompt" || mic === "denied" ? (
            <Chip label="请求权限" testID="android-live-mic-request" onPress={() => void handleRequestMic()} />
          ) : null}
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
      if (micPermission() === "unknown") void refreshMicPermission();
    });
    return () => {
      invalidateAsrProbe();
      // Follow/starting sessions belong to this page; leaving cancels any in-flight start and clears stale state.
      stopLiveSession();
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
            <SessionControls />
            <CaptionBlock />
            <SessionNotice />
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
    const sess = effectiveLiveSession(t);
    if (lines.length === 0) {
      return (
        <Txt size={12.5} tone="dim" testID="android-live-caption-source">
          当前内容没有文字稿
        </Txt>
      );
    }
    return (
      <Txt size={12.5} tone="dim" testID="android-live-caption-source">
        {sess.phase === "follow" ? "字幕跟随" : "跟随播放"} · 共 {lines.length} 行文字稿
      </Txt>
    );
  };
}
