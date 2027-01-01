// In-stage progress overlay for the 16:9 video stage: thin bar, elapsed / total, tap to seek.

import { View, signal } from "nsh";
import { playback, seekTo, track } from "../../../store";
import { Txt, formatTime } from "../../../ui";

const stageSeekWidth = signal(0);

export interface StageProgressProps {
  trackId: string;
  fallbackDuration: number;
  testID?: string;
}

export function StageProgress(props: StageProgressProps) {
  return () => {
    const t = track();
    if (!t || t.id !== props.trackId) return null;
    const state = playback();
    const dur = state.duration > 0 ? state.duration : props.fallbackDuration || 0;
    const cur = dur > 0 ? Math.max(0, Math.min(state.current, dur)) : Math.max(0, state.current);
    const frac = dur > 0 ? Math.max(0, Math.min(1, cur / dur)) : 0;
    return (
      <View
        testID={props.testID ?? "android-video-progress"}
        style={{
          position: "absolute",
          left: 0,
          right: 0,
          bottom: 0,
          paddingHorizontal: 14,
          paddingTop: 18,
          paddingBottom: 10,
          backgroundImage: "linear-gradient(180deg, rgba(0,0,0,0) 0%, rgba(0,0,0,0.62) 100%)",
        } as any}
      >
        <View
          role="adjustable"
          accessibilityLabel="视频进度"
          accessibilityValue={{
            min: 0,
            max: Math.round(dur),
            now: Math.round(cur),
            text: `${formatTime(cur)} / ${formatTime(dur)}`,
          }}
          onLayout={(e: any) => {
            const bw = e?.bounds?.width;
            if (typeof bw === "number" && bw > 0) stageSeekWidth.set(bw);
          }}
          onPress={(e: any) => {
            const w = stageSeekWidth();
            if (w <= 0 || dur <= 0) return;
            const x = Math.max(0, Math.min(w, e?.position?.x ?? 0));
            seekTo((x / w) * dur);
          }}
          style={{ height: 26, justifyContent: "center" }}
        >
          <View style={{ height: 4, borderRadius: 2, backgroundColor: "rgba(255,255,255,0.26)", overflow: "hidden" }}>
            <View style={{ height: 4, width: `${frac * 100}%`, backgroundColor: "#ffffff", borderRadius: 2 }} />
          </View>
        </View>
        <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
          <Txt font="mono" size={10.5} weight={500} color="rgba(255,255,255,0.86)">
            {formatTime(cur)}
          </Txt>
          <Txt font="mono" size={10.5} weight={500} color="rgba(255,255,255,0.86)">
            {dur > 0 ? formatTime(dur) : "--:--"}
          </Txt>
        </View>
      </View>
    );
  };
}
