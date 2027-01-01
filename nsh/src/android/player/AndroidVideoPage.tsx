import { Image, Scroll, View, effect, signal } from "nsh";
import {
  goBack,
  openScreen,
  playback,
  playbackActive,
  playEpisode,
  podcastSubscriptions,
  resolvedTheme,
  seekTo,
  togglePlayback,
  track,
} from "../../store";
import type { PodcastSubscription, RssItem } from "../../content/podcast";
import {
  extractVideoFrame,
  firstVideoStream,
  probeMedia,
  type MediaProbeSuccess,
} from "../../media/video";
import { pickFiles } from "../../platform/android";
import { Chip, Cover, Icon, IconButton, Txt, formatTime, pressMotion } from "../../ui";
import {
  Notice,
  SectionLabel,
  currentPlaybackError,
  playbackStatusLabel,
  shareLineQuote,
} from "./parts";

type VideoSource = "episodes" | "local";

interface VideoEpisode {
  key: string;
  sub: PodcastSubscription;
  item: RssItem;
}

interface LocalVideoState {
  name: string;
  base64?: string;
  size?: number;
  phase: "loading" | "probed" | "error";
  probe?: MediaProbeSuccess;
  error?: string;
  frame?: { dataUrl: string; width: number; height: number; timeSecs: number } | null;
  frameError?: string;
}

const videoSource = signal<VideoSource>("episodes");
const videoSelKey = signal<string | null>(null);
const localVideo = signal<LocalVideoState | null>(null);
const videoSeekWidth = signal(0);

function episodeKey(sub: PodcastSubscription, item: RssItem): string {
  return `${sub.id}:${item.guid}`;
}

function episodeTrackId(sub: PodcastSubscription, item: RssItem): string {
  return `episode:${sub.id}:${item.guid}`;
}

function collectVideoEpisodes(): VideoEpisode[] {
  const out: VideoEpisode[] = [];
  for (const sub of podcastSubscriptions()) {
    for (const item of sub.items) {
      if (item.videoUrl) out.push({ key: episodeKey(sub, item), sub, item });
    }
  }
  return out;
}

function formatBytes(n: number): string {
  if (!Number.isFinite(n) || n <= 0) return "";
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`;
  if (n >= 1024) return `${(n / 1024).toFixed(1)} KB`;
  return `${n} B`;
}

async function extractFrameForLocal(state: LocalVideoState): Promise<void> {
  if (!state.base64 || !state.probe) return;
  const time = Math.min(1, Math.max(0, state.probe.durationSecs * 0.1));
  const frame = await extractVideoFrame({ kind: "base64", base64: state.base64, fileName: state.name }, time, { maxWidth: 640 });
  const cur = localVideo();
  if (!cur || cur.name !== state.name) return;
  if (frame.ok) {
    localVideo.set({
      ...cur,
      frame: { dataUrl: frame.dataUrl, width: frame.width, height: frame.height, timeSecs: frame.timeSecs },
      frameError: undefined,
    });
  } else {
    localVideo.set({ ...cur, frame: null, frameError: `抽帧失败：${frame.error.message}` });
  }
}

async function pickLocalVideo(): Promise<void> {
  videoSource.set("local");
  const previousEpisode = videoSelKey();
  localVideo.set({ name: "", phase: "loading" });
  try {
    const files = await pickFiles({
      mimeTypes: ["video/mp4", "video/webm", "video/quicktime", "video/x-matroska"],
      maxBytes: 64 * 1024 * 1024,
    });
    const file = files[0];
    if (!file) {
      // Cancelled: fall back to the episode stage.
      localVideo.set(null);
      videoSource.set("episodes");
      if (previousEpisode) videoSelKey.set(previousEpisode);
      return;
    }
    if (file.tooLarge) {
      localVideo.set({ name: file.name, phase: "error", error: "文件超过 64 MB，未读取" });
      return;
    }
    if (!file.base64) {
      localVideo.set({ name: file.name, size: file.size, phase: "error", error: "文件选择器没有返回文件字节，无法探测视频" });
      return;
    }
    const probe = await probeMedia({ kind: "base64", base64: file.base64, fileName: file.name });
    if (!probe.ok) {
      localVideo.set({ name: file.name, size: file.size, phase: "error", error: `媒体探测失败：${probe.error.message}` });
      return;
    }
    const state: LocalVideoState = {
      name: file.name,
      base64: file.base64,
      size: file.size,
      phase: "probed",
      probe,
    };
    localVideo.set(state);
    await extractFrameForLocal(state);
  } catch (err) {
    localVideo.set({
      name: "",
      phase: "error",
      error: `读取视频失败：${err instanceof Error ? err.message : String(err)}`,
    });
  }
}

function retryLocalFrame(): void {
  const cur = localVideo();
  if (!cur || cur.phase !== "probed") return;
  localVideo.set({ ...cur, frameError: undefined });
  void extractFrameForLocal(cur);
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
    const isCur = t?.id === episodeTrackId(ep.sub, ep.item);
    const status = playback().status;
    const playing = isCur && playbackActive();
    const buffering = isCur && playback().buffering;
    const err = isCur ? currentPlaybackError() : null;
    const artwork = ep.item.imageUrl || ep.sub.imageUrl;
    const statusText = isCur ? (buffering ? "缓冲中…" : playbackStatusLabel(status, false)) : "未播放";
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
          <View style={{ alignItems: "center", gap: 10, paddingHorizontal: 24 }}>
            <Txt size={14} weight={600} color="#ffffff" align="center" numberOfLines={3} testID="android-video-error">
              {err}
            </Txt>
            <Chip label="重试" testID="android-video-retry" onPress={() => playEpisode(ep.sub.id, ep.item.guid, { openPlayer: false })} />
          </View>
        ) : (
          <View style={{ alignItems: "center", gap: 10 }}>
            <View
              role="button"
              accessibilityLabel={playing ? "暂停" : "播放"}
              testID="android-video-toggle"
              onPress={() => {
                if (isCur) togglePlayback();
                else playEpisode(ep.sub.id, ep.item.guid, { openPlayer: false });
              }}
              style={{
                width: 62,
                height: 62,
                borderRadius: 31,
                backgroundColor: "rgba(255,255,255,0.92)",
                alignItems: "center",
                justifyContent: "center",
                ...pressMotion(r),
              } as any}
              activeStyle={{ opacity: 0.8, transform: [{ scale: 0.95 }] } as any}
            >
              <Icon name={playing || buffering ? "pause" : "play"} size={26} color="#111111" />
            </View>
            <Txt size={12} weight={500} color="rgba(255,255,255,0.86)" testID="android-video-surface-note">
              音频播放 · 视频画面未接入
            </Txt>
          </View>
        )}
      </StageShell>
    );
  };
}

function VideoProgress(props: { ep: VideoEpisode }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const isCur = t?.id === episodeTrackId(props.ep.sub, props.ep.item);
    if (!isCur) return null;
    const state = playback();
    const dur = state.duration > 0 ? state.duration : props.ep.item.durationSec || 0;
    const frac = dur > 0 ? Math.max(0, Math.min(1, state.current / dur)) : 0;
    return (
      <View testID="android-video-progress" style={{ gap: 5 }}>
        <View
          role="adjustable"
          accessibilityLabel="视频进度"
          accessibilityValue={{ min: 0, max: Math.round(dur), now: Math.round(state.current), text: `${formatTime(state.current)} / ${formatTime(dur)}` }}
          onLayout={(e: any) => {
            const bw = e?.bounds?.width;
            if (typeof bw === "number" && bw > 0) videoSeekWidth.set(bw);
          }}
          onPress={(e: any) => {
            const w = videoSeekWidth();
            if (w <= 0 || dur <= 0) return;
            const x = Math.max(0, Math.min(w, e?.position?.x ?? 0));
            seekTo((x / w) * dur);
          }}
          style={{ height: 28, justifyContent: "center" }}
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
    return (
      <StageShell badge="本地文件">
        {lv.frame ? (
          <Image src={lv.frame.dataUrl} style={{ position: "absolute", left: 0, top: 0, width: "100%", height: "100%", objectFit: "cover" } as any} />
        ) : (
          <View style={{ paddingHorizontal: 26, alignItems: "center", gap: 8 }}>
            <Icon name="disc" size={46} color="#4a4d55" />
            <Txt size={13} color="rgba(255,255,255,0.78)" align="center" numberOfLines={3} testID="android-video-frame-note">
              {lv.frameError ?? "未提取到画面"}
            </Txt>
          </View>
        )}
      </StageShell>
    );
  };
}

// ---------- Episode details ----------

function VideoCue(props: { index: number; time: number; speaker: string; text: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const lines = track()?.transcript ?? [];
    const current = playback().current;
    let activeIdx = 0;
    for (let i = 0; i < lines.length; i++) {
      if (lines[i].time <= current + 0.05) activeIdx = i;
      else break;
    }
    const active = activeIdx === props.index;
    return (
      <View
        role="button"
        accessibilityLabel={`${formatTime(props.time)} ${props.speaker} ${props.text}`}
        testID={`android-video-cue-${props.index}`}
        onPress={() => seekTo(props.time)}
        style={{
          paddingVertical: 9,
          paddingHorizontal: 12,
          borderRadius: 14,
          backgroundColor: active ? p.panel2 : "transparent",
          gap: 3,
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
        <Txt size={active ? 15 : 14} weight={active ? 600 : 400} tone={active ? "ink" : "soft"} leading={22}>
          {props.text}
        </Txt>
      </View>
    );
  };
}

function EpisodeDetail(props: { ep: VideoEpisode }) {
  return () => {
    const { ep } = props;
    const t = track();
    const isCur = t?.id === episodeTrackId(ep.sub, ep.item);
    const lines = isCur ? t?.transcript ?? [] : [];
    const meta = [ep.sub.title, ep.item.durationSec > 0 ? formatTime(ep.item.durationSec) : "", ep.item.videoMime ?? ""]
      .filter(Boolean)
      .join(" · ");
    return (
      <View style={{ gap: 12 }}>
        <VideoProgress ep={ep} />
        <View style={{ gap: 5 }}>
          <Txt font="title" size={18.5} weight={700} numberOfLines={2} testID="android-video-episode-title">
            {ep.item.title}
          </Txt>
          <Txt size={12.5} tone="muted" numberOfLines={1} testID="android-video-episode-meta">
            {meta}
          </Txt>
        </View>
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          <Chip label="打开播放页" testID="android-video-open-player" onPress={() => openScreen("player")} />
          <Chip label="文字稿" testID="android-video-open-transcript" onPress={() => openScreen("android-reader")} />
          <Chip
            label="分享"
            testID="android-video-share"
            onPress={() => {
              const link = ep.item.link || ep.item.videoUrl || "";
              void shareLineQuote(`${ep.item.title}${link ? `\n${link}` : ""}`, ep.item.title);
            }}
          />
        </View>
        <View style={{ gap: 6 }}>
          <SectionLabel>字幕</SectionLabel>
          {lines.length > 0 ? (
            <View style={{ gap: 2 }}>
              {lines.map((line, i) => (
                <VideoCue index={i} time={line.time} speaker={line.speaker} text={line.text} />
              ))}
            </View>
          ) : (
            <Txt size={13.5} tone="muted" style={{ paddingVertical: 6 }} testID="android-video-no-cues">
              {isCur ? "这一集没有可用字幕" : "播放这一集后显示同步字幕"}
            </Txt>
          )}
        </View>
        <Notice text="当前版本只播放音频，不渲染视频画面" detail="单集视频地址会作为音频源交给播放引擎，画面解码与显示尚未接入 nsh 运行时。" />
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
    return (
      <View style={{ gap: 10 }}>
        {lv.phase === "error" ? (
          <Notice testID="android-video-local-error-detail" tone="danger" text={lv.error ?? "无法读取"} />
        ) : null}
        {probe ? (
          <View testID="android-video-local-probe" style={{ gap: 8 }}>
            <View style={{ gap: 4 }}>
              <Txt font="title" size={17} weight={700} numberOfLines={2} testID="android-video-local-name">
                {lv.name}
              </Txt>
              <Txt size={12.5} tone="muted" numberOfLines={2}>
                {[probe.format, probe.mime, probe.durationSecs > 0 ? formatTime(probe.durationSecs) : "", formatBytes(probe.sizeBytes || lv.size || 0)]
                  .filter(Boolean)
                  .join(" · ")}
              </Txt>
              <Txt size={12.5} tone="dim" numberOfLines={1}>
                {streams.length} 条轨道
                {streamText ? ` · 视频 ${streamText}` : ""}
              </Txt>
            </View>
            {lv.frame ? (
              <Txt size={12} tone="dim" testID="android-video-local-frame-meta">
                已抽取 {lv.frame.timeSecs.toFixed(1)}s 画面 · {lv.frame.width}×{lv.frame.height}
              </Txt>
            ) : lv.frameError ? (
              <Notice testID="android-video-local-frame-error" text={lv.frameError} tone="muted" />
            ) : null}
          </View>
        ) : null}
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          <Chip label="重新选择" testID="android-video-local-repick" onPress={() => void pickLocalVideo()} />
          {probe && !lv.frame ? <Chip label="重试抽帧" testID="android-video-local-reframe" onPress={retryLocalFrame} /> : null}
          <Chip label="返回单集" testID="android-video-local-back" onPress={() => videoSource.set("episodes")} />
        </View>
        <Txt size={13} tone="muted">
          本地文件不会自动播放，也不会加入队列。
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
      localVideo.set(null);
    });
    return () => {
      videoSource.set("episodes");
      localVideo.set(null);
    };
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
      </View>
    );
  };
}
