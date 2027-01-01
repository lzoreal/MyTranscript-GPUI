// Floating caption window (悬浮字幕窗): a click-through overlay window that follows
// the playing track's current transcript/lyric line. Uses nsh/desktop's real
// multi-window API (`Window.open`, kind "overlay", granted by nsh.json's
// `windows` capability); off desktops it degrades with a clear toast.

import { signal, View } from "nsh";
import { Window, isAvailable, type WindowOptions, type WindowRef } from "nsh/desktop";
import { playback, resolvedTheme, showToast, track } from "./store";
import { Txt, formatTime } from "./ui";
import { alpha } from "./theme/color";
import { captionAt } from "./desktop/captions";

export const FLOATING_CAPTION_WINDOW_ID = "floating-captions";

/** Whether the floating caption window is currently open. */
export const floatingCaptionsOpen = signal<boolean>(false);

let unlistenClose: (() => void) | null = null;

function clearCloseListener(): void {
  if (!unlistenClose) return;
  const off = unlistenClose;
  unlistenClose = null;
  try {
    off();
  } catch {
    /* window already gone */
  }
}

export function floatingCaptionWindowOptions(): WindowOptions {
  return {
    id: FLOATING_CAPTION_WINDOW_ID,
    kind: "overlay",
    title: "悬浮字幕",
    defaultSize: { width: 560, height: 132 },
    defaultPosition: "center",
    frame: "none",
    transparent: true,
    pointerEvents: "auto",
    level: "aboveDock",
    taskbar: false,
    focusable: false,
    activate: false,
    resizable: false,
    movable: true,
    minimizable: false,
    maximizable: false,
    closable: false,
    closeOnBlur: false,
    closeOnEscape: false,
    restoreBounds: true,
  };
}

function FloatingCaptionsView() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const st = playback();
    const cap = t ? captionAt(t, st.current) : null;
    return (
      <View
        testID="floating-captions"
        desktop={{ windowDrag: true }}
        style={{
          flex: 1,
          borderRadius: 20,
          overflow: "hidden",
          backgroundColor: alpha(p.bg, 0.86),
          paddingHorizontal: 26,
          paddingVertical: 16,
          justifyContent: "center",
          gap: 6,
        }}
      >
        {t ? (
          <View style={{ gap: 6 }}>
            <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 12 }}>
              <Txt size={12.5} weight={600} tone="muted" numberOfLines={1} style={{ flex: 1 }} testID="floating-captions-title">
                {t.title}
              </Txt>
              <Txt size={11.5} font="mono" tone="dim" testID="floating-captions-meta">
                {st.status === "paused"
                  ? "已暂停"
                  : st.status === "playing" || st.status === "loading"
                    ? formatTime(st.current)
                    : ""}
              </Txt>
            </View>
            {cap ? (
              <View style={{ gap: 2 }}>
                {cap.speaker ? (
                  <Txt size={11.5} weight={600} color={p.accent} numberOfLines={1}>
                    {cap.speaker}
                  </Txt>
                ) : null}
                <Txt size={21} weight={700} leading={29} tone="ink" numberOfLines={2} testID="floating-captions-text">
                  {cap.text}
                </Txt>
              </View>
            ) : (
              <Txt size={15} tone="muted" testID="floating-captions-text">
                {t.isLive || t.kind === "radio" ? "直播电台暂无字幕" : "暂无字幕"}
              </Txt>
            )}
          </View>
        ) : (
          <Txt size={15} tone="muted" align="center" testID="floating-captions-text">
            还没有播放内容
          </Txt>
        )}
      </View>
    );
  };
}

export function openFloatingCaptions(): boolean {
  if (!isAvailable) {
    showToast("当前平台不支持悬浮字幕窗");
    return false;
  }
  if (Window.get(FLOATING_CAPTION_WINDOW_ID)) {
    floatingCaptionsOpen.set(true);
    return true;
  }
  try {
    const ref: WindowRef = Window.open(FloatingCaptionsView, floatingCaptionWindowOptions());
    clearCloseListener();
    unlistenClose = ref.on("close", () => {
      unlistenClose = null;
      floatingCaptionsOpen.set(false);
    });
    floatingCaptionsOpen.set(true);
    return true;
  } catch (err) {
    console.warn("floating captions window unavailable", err);
    floatingCaptionsOpen.set(false);
    showToast("悬浮字幕窗不可用");
    return false;
  }
}

export function closeFloatingCaptions(): void {
  if (!isAvailable) return;
  const ref = Window.get(FLOATING_CAPTION_WINDOW_ID);
  clearCloseListener();
  if (ref) {
    try {
      ref.close();
    } catch {
      /* already closed */
    }
  }
  floatingCaptionsOpen.set(false);
}

/** Ctrl+Alt+H / 视图菜单「悬浮字幕窗」/ 关于页开关. Returns whether it is open after the toggle. */
export function toggleFloatingCaptions(): boolean {
  if (!isAvailable) {
    showToast("当前平台不支持悬浮字幕窗");
    return false;
  }
  if (Window.get(FLOATING_CAPTION_WINDOW_ID)) {
    closeFloatingCaptions();
    return false;
  }
  return openFloatingCaptions();
}
