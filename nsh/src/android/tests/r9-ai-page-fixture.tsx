// Test-only entry for round 9 Android AI page tests: renders the real page with controls
// to replace the current transcript document / episode and to leave the page.
import { View, mount } from "nsh";
import { bootstrap, openScreen, resolvedTheme, screen } from "../../store";
import { bootstrapAiState, commitTranscript } from "../../ai/state";
import type { Doc } from "../../transcript/document";
import { Txt } from "../../ui";
import { AndroidAiPage } from "../ai/AndroidAiPage";
import { AndroidAiSettingsPage } from "../ai/AndroidAiSettingsPage";
import { AndroidTranscriptPage } from "../transcript/AndroidTranscriptPage";

const META_A = { title: "第一集", show: "测试节目", date: "2027-01-01" };
const META_B = { title: "第二集", show: "另一节目", date: "2027-01-02" };
const META_EMPTY = { title: "空集", show: "测试节目", date: "2027-01-03" };

function cue(t: number, en: string, zh = ""): Doc["cues"][number] {
  return { t, end: t + 5, en, zh, words: [], speaker: null };
}

const DOC_A: Doc = {
  audio_secs: 60,
  speakers: [],
  speaker_inferred: false,
  cues: [cue(0, "Alpha first line about vision"), cue(10, "Alpha second line about habits")],
};

const DOC_B: Doc = {
  audio_secs: 60,
  speakers: [],
  speaker_inferred: false,
  cues: [cue(0, "Beta first line about focus"), cue(12, "Beta second line about rest")],
};

const DOC_A2: Doc = {
  audio_secs: 60,
  speakers: [],
  speaker_inferred: false,
  cues: [cue(0, "Alpha document two first line"), cue(8, "Alpha document two second line")],
};

const DOC_B2: Doc = {
  audio_secs: 60,
  speakers: [],
  speaker_inferred: false,
  cues: [cue(0, "Beta document two first line"), cue(9, "Beta document two second line")],
};

const DOC_EMPTY: Doc = {
  audio_secs: 0,
  speakers: [],
  speaker_inferred: false,
  cues: [],
};

function FixtureButton(props: { id: string; label: string; onPress: () => void }) {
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
  void bootstrapAiState();
  return () => {
    const p = resolvedTheme().palette;
    const cur = screen();
    return (
      <View style={{ flex: 1, backgroundColor: p.bg }} testID="r9-ai-fixture">
        {cur === "ai-settings" ? (
          <AndroidAiSettingsPage />
        ) : cur === "transcript" ? (
          <AndroidTranscriptPage />
        ) : (
          <View style={{ flex: 1 }}>
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 4, paddingHorizontal: 6, paddingTop: 40, paddingBottom: 4 }}>
              <FixtureButton id="fixture-switch-a" label="切到第一集" onPress={() => commitTranscript(DOC_A, META_A)} />
              <FixtureButton id="fixture-switch-b" label="切到第二集" onPress={() => commitTranscript(DOC_B, META_B)} />
              <FixtureButton id="fixture-switch-b2" label="第二集换文档" onPress={() => commitTranscript(DOC_B2, { ...META_B })} />
              <FixtureButton id="fixture-switch-a2" label="第一集换文档" onPress={() => commitTranscript(DOC_A2, { ...META_A })} />
              <FixtureButton id="fixture-switch-empty" label="空转写" onPress={() => commitTranscript(DOC_EMPTY, META_EMPTY)} />
              <FixtureButton id="fixture-leave" label="离开" onPress={() => openScreen("ai-settings")} />
            </View>
            <View style={{ flex: 1 }}>
              <AndroidAiPage />
            </View>
          </View>
        )}
      </View>
    );
  };
}

mount(Preview);
