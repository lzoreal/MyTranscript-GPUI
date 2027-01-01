// Test-only entry for round 11: real Android transcript page / study cards page with controls
// to drive live session states, transcript documents and card availability.
import { View, mount, signal } from "nsh";
import { bootstrap, playDemo, track } from "../../../store";
import { commitTranscript, transcriptDoc } from "../../../ai/state";
import type { Doc } from "../../../transcript/document";
import { Txt } from "../../../ui";
import { AndroidTranscriptPage } from "../../transcript/AndroidTranscriptPage";
import { AndroidStudyCardsPage } from "../../study/AndroidStudyCardsPage";
import { liveSession, stopLiveSession } from "../../player/video/live";

const page = signal<"transcript" | "cards">("transcript");

function cue(t: number, en: string, zh = ""): Doc["cues"][number] {
  return { t, end: t + 5, en, zh, words: [], speaker: null };
}

const DUAL: Doc = {
  audio_secs: 80,
  speakers: [],
  speaker_inferred: false,
  cues: [
    cue(0, "First card alpha", "第一张卡片"),
    cue(12, "Second card beta", "第二张卡片"),
    cue(24, "Third card gamma", "第三张卡片"),
    cue(36, "Fourth card delta", "第四张卡片"),
    cue(48, "Fifth card epsilon", "第五张卡片"),
  ],
};

const EMPTY: Doc = { audio_secs: 0, speakers: [], speaker_inferred: false, cues: [] };

function Btn(props: { id: string; label: string; onPress: () => void }) {
  return () => (
    <View
      role="button"
      testID={props.id}
      onPress={props.onPress}
      style={{ paddingHorizontal: 8, paddingVertical: 4, borderRadius: 8, backgroundColor: "#E5E7EB" }}
    >
      <Txt size={11} weight={600}>{props.label}</Txt>
    </View>
  );
}

function Preview() {
  void bootstrap();
  return () => {
    const cur = track();
    const epId = cur?.id ?? "demo";
    const setLive = (phase: "follow" | "error" | "starting", emptyDoc = false) => {
      if (emptyDoc) transcriptDoc.set(EMPTY);
      else commitTranscript(DUAL, { title: "卡片集", show: "测试节目", date: "2027-01-01" });
      liveSession.set({
        phase,
        targetId: epId,
        startedAt: Date.now(),
        notice: phase === "follow" ? "实时音频采集未接入，当前跟随文字稿字幕显示（非语音识别结果）" : undefined,
        error: phase === "error" ? "实时识别不可用：未授予麦克风权限，请在系统设置中允许后重试" : undefined,
      });
    };
    return (
      <View style={{ flex: 1 }} testID="round11-fixture">
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 4, paddingHorizontal: 6, paddingTop: 10 }}>
          <Btn id="fx-demo" label="播放示例" onPress={() => playDemo({ openPlayer: false })} />
          <Btn id="fx-dual" label="双语稿" onPress={() => commitTranscript(DUAL, { title: "卡片集", show: "测试节目", date: "2027-01-01" })} />
          <Btn id="fx-empty" label="空稿" onPress={() => transcriptDoc.set(EMPTY)} />
          <Btn id="fx-live-follow" label="跟随" onPress={() => setLive("follow")} />
          <Btn id="fx-live-error-empty" label="空稿错误" onPress={() => setLive("error", true)} />
          <Btn id="fx-live-starting" label="启动中" onPress={() => setLive("starting", true)} />
          <Btn id="fx-live-off" label="停止" onPress={stopLiveSession} />
          <Btn id="fx-page-cards" label="卡片页" onPress={() => page.set("cards")} />
          <Btn id="fx-page-transcript" label="转写页" onPress={() => page.set("transcript")} />
        </View>
        <View style={{ flex: 1 }}>
          {page() === "cards" ? <AndroidStudyCardsPage /> : <AndroidTranscriptPage />}
        </View>
      </View>
    );
  };
}

mount(Preview);
