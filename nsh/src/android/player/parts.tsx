// Shared Android-player chrome: local glyphs, bottom sheets, notices and playback helpers.
// Only used by src/android/player/**; shared store/theme modules stay untouched.

import { Canvas, Clipboard, View, type ViewStyle } from "nsh";
import {
  playback,
  playbackError,
  playbackRate,
  playbackStatus,
  queue,
  queueIndex,
  resolvedTheme,
  seekTo,
  setSleepTimer,
  showToast,
  sleepTimer,
  startTrack,
  togglePlayback,
  track,
  type PlaybackStatus,
  type PlaybackState,
  type Track,
} from "../../store";
import { formatTime, pressMotion, Txt, type Tone } from "../../ui";
import { shareText } from "../../platform/android";

// ---------- Local glyphs (Canvas) ----------

export type GlyphName =
  | "more"
  | "mic"
  | "timer"
  | "speed"
  | "up"
  | "down"
  | "caps"
  | "video"
  | "live"
  | "person"
  | "share"
  | "chevron-down"
  | "back15"
  | "fwd30";

function drawGlyph(cx: any, s: number, name: GlyphName, color: string, sw: number): void {
  const k = s / 24;
  cx.clearRect(0, 0, s, s);
  cx.save();
  cx.scale(k, k);
  cx.strokeStyle = color;
  cx.fillStyle = color;
  cx.lineWidth = sw;
  cx.lineCap = "round";
  cx.lineJoin = "round";
  const line = (x1: number, y1: number, x2: number, y2: number) => {
    cx.beginPath();
    cx.moveTo(x1, y1);
    cx.lineTo(x2, y2);
    cx.stroke();
  };
  switch (name) {
    case "more":
      for (const y of [6, 12, 18]) {
        cx.beginPath();
        cx.arc(12, y, 1.45, 0, Math.PI * 2);
        cx.fill();
      }
      break;
    case "mic":
      cx.beginPath();
      cx.arc(12, 8, 3, Math.PI, 0);
      cx.lineTo(15, 13);
      cx.arc(12, 13, 3, 0, Math.PI);
      cx.closePath();
      cx.stroke();
      cx.beginPath();
      cx.arc(12, 13, 6.4, 0.15 * Math.PI, 0.85 * Math.PI);
      cx.stroke();
      line(12, 19.4, 12, 21.5);
      break;
    case "timer":
      cx.beginPath();
      cx.arc(12, 13.5, 7, 0, Math.PI * 2);
      cx.stroke();
      line(12, 13.5, 12, 9.5);
      line(12, 13.5, 15.2, 15.4);
      line(9.5, 3.2, 14.5, 3.2);
      line(12, 3.2, 12, 6.5);
      break;
    case "speed":
      cx.beginPath();
      cx.arc(12, 13.5, 7.6, Math.PI, Math.PI * 2);
      cx.stroke();
      line(12, 13.5, 16.4, 9.2);
      cx.beginPath();
      cx.arc(12, 13.5, 1.6, 0, Math.PI * 2);
      cx.fill();
      break;
    case "up":
      cx.beginPath();
      cx.moveTo(6, 14.5);
      cx.lineTo(12, 8.5);
      cx.lineTo(18, 14.5);
      cx.stroke();
      break;
    case "down":
      cx.beginPath();
      cx.moveTo(6, 9.5);
      cx.lineTo(12, 15.5);
      cx.lineTo(18, 9.5);
      cx.stroke();
      break;
    case "chevron-down":
      cx.beginPath();
      cx.moveTo(5.5, 9);
      cx.lineTo(12, 15.5);
      cx.lineTo(18.5, 9);
      cx.stroke();
      break;
    case "caps":
      cx.beginPath();
      cx.moveTo(5, 6);
      cx.lineTo(19, 6);
      cx.quadraticCurveTo(21, 6, 21, 8);
      cx.lineTo(21, 16);
      cx.quadraticCurveTo(21, 18, 19, 18);
      cx.lineTo(5, 18);
      cx.quadraticCurveTo(3, 18, 3, 16);
      cx.lineTo(3, 8);
      cx.quadraticCurveTo(3, 6, 5, 6);
      cx.closePath();
      cx.stroke();
      line(7, 10.5, 12.2, 10.5);
      line(7, 14, 17, 14);
      break;
    case "video":
      cx.beginPath();
      cx.moveTo(4, 6.5);
      cx.lineTo(20, 6.5);
      cx.quadraticCurveTo(21, 6.5, 21, 7.8);
      cx.lineTo(21, 16.2);
      cx.quadraticCurveTo(21, 17.5, 20, 17.5);
      cx.lineTo(4, 17.5);
      cx.quadraticCurveTo(3, 17.5, 3, 16.2);
      cx.lineTo(3, 7.8);
      cx.quadraticCurveTo(3, 6.5, 4, 6.5);
      cx.closePath();
      cx.stroke();
      cx.beginPath();
      cx.moveTo(10, 9.5);
      cx.lineTo(15.5, 12);
      cx.lineTo(10, 14.5);
      cx.closePath();
      cx.fill();
      break;
    case "live":
      cx.beginPath();
      cx.arc(12, 12, 1.8, 0, Math.PI * 2);
      cx.fill();
      cx.beginPath();
      cx.arc(12, 12, 5.2, -0.78, 0.78);
      cx.stroke();
      cx.beginPath();
      cx.arc(12, 12, 5.2, Math.PI - 0.78, Math.PI + 0.78);
      cx.stroke();
      cx.beginPath();
      cx.arc(12, 12, 9.2, -0.72, 0.72);
      cx.stroke();
      cx.beginPath();
      cx.arc(12, 12, 9.2, Math.PI - 0.72, Math.PI + 0.72);
      cx.stroke();
      break;
    case "person":
      cx.beginPath();
      cx.arc(12, 8.4, 3.4, 0, Math.PI * 2);
      cx.stroke();
      cx.beginPath();
      cx.arc(12, 20.2, 7.2, Math.PI * 1.12, Math.PI * 1.88);
      cx.stroke();
      break;
    case "share":
      cx.beginPath();
      cx.moveTo(12, 15);
      cx.lineTo(12, 4.5);
      cx.stroke();
      cx.beginPath();
      cx.moveTo(8, 8);
      cx.lineTo(12, 4);
      cx.lineTo(16, 8);
      cx.stroke();
      cx.beginPath();
      cx.moveTo(6, 12.5);
      cx.lineTo(6, 19.5);
      cx.lineTo(18, 19.5);
      cx.lineTo(18, 12.5);
      cx.stroke();
      break;
    case "back15":
    case "fwd30": {
      // Circular arrow: counter-clockwise for rewind, clockwise for fast-forward.
      const ccw = name === "back15";
      cx.beginPath();
      if (ccw) cx.arc(12, 12, 8, -Math.PI * 0.15, -Math.PI * 1.35, true);
      else cx.arc(12, 12, 8, Math.PI * 0.15, Math.PI * 1.35, true);
      cx.stroke();
      // Arrow head at the open end of the arc.
      const tipX = ccw ? 12 + 8 * Math.cos(-Math.PI * 1.35) : 12 + 8 * Math.cos(Math.PI * 0.15);
      const tipY = ccw ? 12 + 8 * Math.sin(-Math.PI * 1.35) : 12 + 8 * Math.sin(Math.PI * 0.15);
      cx.beginPath();
      cx.moveTo(tipX + (ccw ? 2.6 : -2.6), tipY - 2.4);
      cx.lineTo(tipX, tipY);
      cx.lineTo(tipX + (ccw ? 3.4 : -3.4), tipY + 2.6);
      cx.stroke();
      cx.font = "700 8.5px sans-serif";
      cx.textAlign = "center";
      cx.textBaseline = "middle";
      cx.fillText(ccw ? "15" : "30", 12, 12.6);
      break;
    }
    default:
      break;
  }
  cx.restore();
}

export interface GlyphProps {
  name: GlyphName;
  size?: number;
  color?: string;
  strokeWidth?: number;
}

export function Glyph(props: GlyphProps) {
  return () => {
    const { name, size = 22, color, strokeWidth = 1.8 } = props;
    const r = resolvedTheme();
    return (
      <Canvas
        style={{ width: size, height: size }}
        draw={(cx, canvasSize) => {
          const palette = resolvedTheme().palette;
          drawGlyph(cx, Math.min(canvasSize.width, canvasSize.height), name, color ?? palette.ink, strokeWidth);
        }}
      />
    );
  };
}

export interface GlyphButtonProps {
  glyph: GlyphName;
  onPress: () => void;
  label: string;
  testID?: string;
  size?: number;
  iconSize?: number;
  color?: string;
  disabled?: boolean;
  style?: ViewStyle | ViewStyle[];
}

export function GlyphButton(props: GlyphButtonProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { glyph, onPress, label, testID, size = 40, iconSize = 21, color, disabled, style } = props;
    return (
      <View
        role="button"
        accessibilityLabel={label}
        accessibilityState={{ disabled: Boolean(disabled) }}
        testID={testID}
        disabled={disabled}
        onPress={onPress}
        style={[
          {
            width: size,
            height: size,
            borderRadius: size / 2,
            alignItems: "center",
            justifyContent: "center",
            ...pressMotion(r),
          } as ViewStyle,
          style as any,
        ]}
        activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as ViewStyle}
      >
        <Glyph name={glyph} size={iconSize} color={color ?? (disabled ? p.dim : p.soft)} />
      </View>
    );
  };
}

/** Top-left "我的" entry used by the Android radio page (aligns with the home pages). */
export function MeEntry(props: { onPress: () => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel="我的"
        testID="android-player-me"
        onPress={props.onPress}
        style={{
          height: 36,
          paddingHorizontal: 12,
          borderRadius: 999,
          backgroundColor: p.panel2,
          flexDirection: "row",
          alignItems: "center",
          gap: 6,
          ...pressMotion(r),
        } as any}
        activeStyle={{ opacity: 0.7 } as ViewStyle}
      >
        <Glyph name="person" size={16} color={p.soft} />
        <Txt size={13.5} weight={600} tone="soft">
          我的
        </Txt>
      </View>
    );
  };
}

// ---------- Sheet ----------

export interface SheetProps {
  open: boolean;
  onClose: () => void;
  title?: string;
  children?: any;
}

/** In-page bottom sheet: scrim + surface sliding up from the bottom edge. */
export function Sheet(props: SheetProps) {
  return () => {
    if (!props.open) return null;
    const r = resolvedTheme();
    const p = r.palette;
    const dark = r.mode === "dark";
    return (
      <View style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, zIndex: 30 }}>
        <View
          role="button"
          accessibilityLabel="关闭浮层"
          testID="android-sheet-scrim"
          onPress={props.onClose}
          style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, backgroundColor: dark ? "rgba(0,0,0,0.52)" : "rgba(0,0,0,0.30)" }}
        />
        <View
          testID="android-sheet"
          style={{
            position: "absolute",
            left: 0,
            right: 0,
            bottom: 0,
            maxHeight: "86%",
            backgroundColor: p.bg,
            borderTopLeftRadius: 26,
            borderTopRightRadius: 26,
            paddingTop: 6,
            paddingBottom: 22,
            overflow: "hidden",
          } as any}
        >
          {props.title !== undefined ? (
            <View style={{ flexDirection: "row", alignItems: "center", paddingLeft: 20, paddingRight: 8, height: 52 }}>
              <Txt font="title" size={18} weight={700} style={{ flex: 1 }} numberOfLines={1}>
                {props.title}
              </Txt>
              <GlyphButton glyph="chevron-down" label="关闭浮层" testID="android-sheet-close" size={38} iconSize={18} color={p.muted} onPress={props.onClose} />
            </View>
          ) : null}
          {props.children}
        </View>
      </View>
    );
  };
}

export interface SheetActionProps {
  glyph?: GlyphName;
  leading?: any;
  label: string;
  hint?: string;
  tone?: Tone;
  testID?: string;
  disabled?: boolean;
  onPress: () => void;
}

export function SheetAction(props: SheetActionProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const tint = props.tone === "danger" ? "#d64541" : props.disabled ? p.dim : p.soft;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        accessibilityState={{ disabled: Boolean(props.disabled) }}
        testID={props.testID}
        disabled={props.disabled}
        onPress={props.onPress}
        style={{
          height: 50,
          paddingHorizontal: 14,
          borderRadius: 16,
          flexDirection: "row",
          alignItems: "center",
          gap: 12,
          ...pressMotion(r),
        } as any}
        activeStyle={{ opacity: 0.65 } as ViewStyle}
      >
        {props.leading ?? (props.glyph ? <Glyph name={props.glyph} size={19} color={props.disabled ? p.dim : p.muted} /> : null)}
        <View style={{ flex: 1, gap: 1 }}>
          <Txt size={15} weight={500} color={tint} numberOfLines={1}>
            {props.label}
          </Txt>
          {props.hint ? (
            <Txt size={12} tone="muted" numberOfLines={2}>
              {props.hint}
            </Txt>
          ) : null}
        </View>
      </View>
    );
  };
}

export function SectionLabel(props: { children: any; style?: ViewStyle }) {
  return () => (
    <Txt size={12.5} weight={600} tone="dim" style={[{ letterSpacing: 0.4 }, props.style] as any}>
      {props.children}
    </Txt>
  );
}

export interface NoticeProps {
  text: string;
  detail?: string;
  tone?: "muted" | "danger" | "accent";
  actionLabel?: string;
  onAction?: () => void;
  testID?: string;
}

export function Notice(props: NoticeProps) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const color = props.tone === "danger" ? "#d64541" : props.tone === "accent" ? p.accent : p.muted;
    return (
      <View
        testID={props.testID}
        style={{
          borderRadius: Math.min(16, r.radius + 4),
          backgroundColor: props.tone === "danger" ? "rgba(214,69,65,0.12)" : p.panel2,
          paddingHorizontal: 14,
          paddingVertical: 11,
          flexDirection: "row",
          alignItems: "center",
          gap: 10,
        }}
      >
        <View style={{ flex: 1, gap: 3 }}>
          <Txt size={13.5} weight={500} color={color} numberOfLines={3}>
            {props.text}
          </Txt>
          {props.detail ? (
            <Txt size={12} tone="muted" numberOfLines={4}>
              {props.detail}
            </Txt>
          ) : null}
        </View>
        {props.actionLabel && props.onAction ? (
          <View
            role="button"
            accessibilityLabel={props.actionLabel}
            testID={props.testID ? `${props.testID}-action` : undefined}
            onPress={props.onAction}
            style={{
              height: 32,
              paddingHorizontal: 13,
              borderRadius: 999,
              backgroundColor: props.tone === "danger" ? "#d64541" : p.accent,
              alignItems: "center",
              justifyContent: "center",
              ...pressMotion(r),
            } as any}
            activeStyle={{ opacity: 0.75 } as ViewStyle}
          >
            <Txt size={13} weight={600} color={props.tone === "danger" ? "#ffffff" : p.on_accent}>
              {props.actionLabel}
            </Txt>
          </View>
        ) : null}
      </View>
    );
  };
}

// ---------- Pure helpers ----------

export function isRadioTrack(t: Track | null | undefined): boolean {
  return Boolean(t && (t.kind === "radio" || t.isLive));
}

export function displayKindLabel(t: Track): string {
  if (t.kind === "radio" || t.isLive) return "直播";
  if (t.kind === "podcast") return "播客";
  if (t.kind === "music") return "音乐";
  return "内置试听";
}

export function playbackStatusLabel(status: PlaybackStatus, isLive: boolean): string {
  switch (status) {
    case "loading":
      return isLive ? "连接中" : "缓冲中";
    case "playing":
      return isLive ? "直播中" : "播放中";
    case "paused":
      return "已暂停";
    case "ended":
      return "已播完";
    case "error":
      return "连接失败";
    default:
      return "";
  }
}

export function speedLabel(rate: number): string {
  const rounded = Math.round(rate * 100) / 100;
  return `${Number.isInteger(rounded) ? String(rounded) : String(rounded)}×`;
}

export function longClock(sec: number): string {
  return formatTime(sec);
}

export function sleepSummary(): string {
  const timer = sleepTimer();
  if (timer.kind === "off") return "定时关闭";
  if (timer.kind === "end-of-track") return "本曲结束后关闭";
  return `定时 ${formatTime(Math.max(0, Math.ceil(timer.remainingSec)))}`;
}

export function metadataLine(t: Track): string {
  const parts: string[] = [];
  if (t.codec) parts.push(t.codec);
  if (t.bitrate && t.bitrate > 0) parts.push(`${t.bitrate} kbps`);
  return parts.join(" · ");
}

/** Reorders one queue entry (store lacks a move operation; derived here without touching store.ts). */
export function moveQueueItem(from: number, to: number): boolean {
  const list = queue().slice();
  if (from < 0 || from >= list.length || to < 0 || to >= list.length || from === to) return false;
  const current = queueIndex();
  const [item] = list.splice(from, 1);
  list.splice(to, 0, item);
  let nextCurrent = current;
  if (current === from) nextCurrent = to;
  else if (from < current && to >= current) nextCurrent = current - 1;
  else if (from > current && to <= current) nextCurrent = current + 1;
  queue.set(list);
  queueIndex.set(nextCurrent);
  return true;
}

/** Restores a queue snapshot captured before "清空" (used for the undo strip). */
export function restoreQueueSnapshot(list: Track[], index: number): void {
  if (list.length === 0) return;
  queue.set(list.slice());
  queueIndex.set(Math.max(0, Math.min(list.length - 1, index)));
}

/** Sleep timer: extends an active countdown by `minutes`; starts one if none is armed. */
export function extendSleepTimer(minutes: number): void {
  const timer = sleepTimer();
  if (timer.kind === "duration") {
    const total = Math.max(1, Math.ceil(timer.remainingSec / 60) + minutes);
    setSleepTimer(total);
    return;
  }
  if (timer.kind === "end-of-track") {
    setSleepTimer(minutes);
    return;
  }
  setSleepTimer(minutes);
}

/**
 * Play/pause toggle that replays from the start once the current track has ended.
 * The store's resume path keeps the finished AudioPlayer and would report "playing" at the end.
 */
export function togglePlaybackOrRestart(): void {
  const t = track();
  if (t && playback().status === "ended") {
    startTrack(t, { keepQueue: true });
    return;
  }
  togglePlayback();
}

export function seekBy(delta: number): void {
  const t = track();
  if (!t || t.isLive) return;
  const state: PlaybackState = playback();
  const next = Math.max(0, state.current + delta);
  const max = Number.isFinite(state.duration) && state.duration > 0 ? state.duration : next;
  seekTo(Math.min(max, next));
}

export function currentPlaybackError(): string | null {
  return playbackStatus() === "error" ? playbackError() || "无法播放该音频源" : null;
}

/** Copies a line quote and reports the result through the toast channel. */
export async function copyLineQuote(text: string): Promise<void> {
  try {
    const res = await Clipboard.writeText(text);
    showToast(res === "failed" ? "复制失败" : "已复制");
  } catch {
    showToast("复制失败");
  }
}

/** Shares text through the native Android share sheet with a clipboard fallback. */
export async function shareLineQuote(text: string, title?: string): Promise<void> {
  const mode = await shareText(text, title);
  if (mode === "unavailable") showToast("无法分享");
  else if (mode === "clipboard") showToast("已复制到剪贴板");
}

export function countLabel(n: number): string {
  if (n >= 10000) return `${(n / 10000).toFixed(1)} 万家`;
  return `${n} 家`;
}

export function ratePresetLabel(rate: number): string {
  return `${rate}×`;
}

export function currentRate(): number {
  return playbackRate();
}
