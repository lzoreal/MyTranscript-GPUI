// Android floating mini capsule: live radio tile or podcast/music capsule with a progress
// ring, title/subtitle and the play/pause control. Hidden by the shell on the player page.

import { Canvas, View, createMotion, effect, untracked, type MotionSpec } from "nsh";
import { Cover, Icon, Txt } from "../../ui";
import { alpha } from "../../theme/color";
import { openScreen, playback, playbackActive, resolvedTheme, togglePlayback, track } from "../../store";
import { androidGlass, androidPressMotion } from "./visual";

const MINI_ENTER: MotionSpec = {
  keyframes: { opacity: [0, 1], translateY: [12, 0] },
  duration: 200,
  easing: "easeOut",
};

export function AndroidMiniPlayer() {
  const motion = createMotion({ initial: { opacity: 0, translateY: 12 } });
  effect(() => {
    const reduced = untracked(() => resolvedTheme().reduceMotion);
    if (reduced) {
      motion.opacity.set(1);
      motion.translateY.set(0);
      return;
    }
    void motion.play(MINI_ENTER);
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    if (!t) return null;
    const st = playback();
    const active = playbackActive();
    const isRadio = t.kind === "radio" || t.isLive;
    const duration = Number.isFinite(st.duration) ? st.duration : 0;
    const progress = !isRadio && duration > 0 ? Math.max(0, Math.min(1, st.current / duration)) : 0;
    const toggleLabel = active ? (isRadio ? "暂停电台" : "暂停") : isRadio ? "播放电台" : "播放";

    return (
      <View
        testID="android-mini-player"
        style={[
          {
            width: "100%",
            height: 64,
            borderRadius: 999,
            flexDirection: "row",
            alignItems: "center",
            paddingLeft: 10,
            paddingRight: 8,
          },
          androidGlass(r, "mini"),
          motion.style as any,
        ]}
      >
        <View
          role="button"
          accessibilityLabel="打开播放器"
          testID="android-mini-open"
          onPress={() => openScreen("player")}
          style={{
            flex: 1,
            height: 64,
            flexDirection: "row",
            alignItems: "center",
            ...androidPressMotion(r),
          }}
          activeStyle={{ opacity: 0.78 }}
        >
          {isRadio ? (
            <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={44} shape="circle" glyphSize={17} />
          ) : (
            <View style={{ width: 44, height: 44, alignItems: "center", justifyContent: "center" }}>
              <Canvas
                style={{ width: 44, height: 44 }}
                draw={(cx, canvasSize) => {
                  const theme = resolvedTheme();
                  const palette = theme.palette;
                  const s = Math.min(canvasSize.width, canvasSize.height) || 44;
                  const sw = 3;
                  const radius = s / 2 - sw / 2;
                  cx.lineWidth = sw;
                  cx.lineCap = "round";
                  cx.beginPath();
                  cx.arc(s / 2, s / 2, radius, 0, Math.PI * 2);
                  cx.strokeStyle = alpha(palette.ink, theme.mode === "dark" ? 0.18 : 0.14);
                  cx.stroke();
                  if (progress > 0.004) {
                    cx.beginPath();
                    cx.arc(s / 2, s / 2, radius, -Math.PI / 2, -Math.PI / 2 + Math.PI * 2 * progress);
                    cx.strokeStyle = palette.accent;
                    cx.stroke();
                  }
                }}
              />
              <View style={{ position: "absolute", left: 7, top: 7 }}>
                <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={30} shape="circle" glyphSize={12} />
              </View>
            </View>
          )}
          <View style={{ flex: 1, marginLeft: 11, justifyContent: "center", gap: 2 }}>
            <Txt testID="android-mini-title" size={14.5} weight={600} leading={17} numberOfLines={1}>
              {t.title}
            </Txt>
            {t.subtitle ? (
              <Txt testID="android-mini-subtitle" size={11.5} tone="muted" leading={14} numberOfLines={1}>
                {t.subtitle}
              </Txt>
            ) : null}
          </View>
        </View>
        <View style={{ width: 8 }} />
        <View
          role="button"
          accessibilityLabel={toggleLabel}
          testID="android-mini-toggle"
          onPress={() => togglePlayback()}
          style={{
            width: 44,
            height: 44,
            borderRadius: 22,
            backgroundColor: p.accent,
            alignItems: "center",
            justifyContent: "center",
            ...androidPressMotion(r),
          }}
          activeStyle={{ opacity: 0.86, transform: [{ scale: 0.94 }] }}
        >
          <Icon name={active ? "pause" : "play"} size={21} color={p.on_accent} />
        </View>
      </View>
    );
  };
}
