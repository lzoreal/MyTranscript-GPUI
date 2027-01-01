// Android intensive listening panel: four steps, blind hint and sentence repeat status row.

import { View, signal } from "nsh";
import { Input } from "nsh/base";
import { playback, resolvedTheme, showToast } from "../../store";
import { Txt, pressMotion } from "../../ui";
import { clockLabel } from "../../transcript/document";
import { currentEpisodeId, transcriptDoc, transcriptMeta } from "../../ai/state";
import { ActionChip } from "./AndroidUi";
import {
  INTENSIVE_EMPTY_TOAST,
  INTENSIVE_NAMES,
  doneCount,
  intensiveHint,
  intensiveOpen,
  intensiveProgress,
  intensiveRevealTick,
  markIntensiveStep,
  notesFor,
  isIntensiveBlind,
  resetIntensive,
  stepsFor,
  addLocalNote,
} from "./transcriptState";
import { activeCueIndex, repeatLoop, startRepeatLine, stopRepeat } from "./transcriptPlayback";

// 复述草稿按单集隔离，切集不会把上一集的草稿带进来。
const noteDraft = signal<{ episodeId: string; text: string }>({ episodeId: "", text: "" });

function draftFor(episodeId: string): string {
  const d = noteDraft();
  return d.episodeId === episodeId ? d.text : "";
}

export function IntensivePanel() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const epId = currentEpisodeId();
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const steps = stepsFor(epId);
    const done = doneCount(steps);
    const notesCount = notesFor(epId).filter((n) => n.kind === "intensive").length;
    const hint = doc.cues.length === 0 ? "文字稿尚未加载。" : intensiveHint(steps);
    void intensiveProgress();
    const draft = draftFor(epId);
    const markStep = (index: number) => {
      if (doc.cues.length === 0) {
        showToast(INTENSIVE_EMPTY_TOAST);
        return;
      }
      markIntensiveStep(epId, index);
      if (index === 1) {
        intensiveRevealTick.set(intensiveRevealTick() + 1);
      }
      if (index === 2) {
        const at = Math.min(doc.cues.length - 1, Math.max(0, activeCueIndex(doc, playback().current)));
        const cue = doc.cues[at];
        startRepeatLine(cue.t, cue.end > cue.t ? cue.end : cue.t + 2, 3);
        showToast("连播 3 遍当前句，跟着读。");
      }
    };
    const saveNote = () => {
      const body = draft.trim();
      if (!body) {
        showToast("先写一句复述再保存。");
        return;
      }
      addLocalNote({
        episodeId: epId,
        episodeTitle: meta.title,
        show: meta.show,
        kind: "intensive",
        title: "精听复述",
        body,
        quote: "",
        source: `${meta.show || meta.title}`,
        startSec: Math.max(0, playback().current || 0),
      });
      noteDraft.set({ episodeId: epId, text: "" });
      showToast("复述已存进本集笔记。");
    };
    return (
      <View testID="intensive-panel" style={{ paddingHorizontal: 20, paddingBottom: 8 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
          <Txt size={13} weight={700} color={p.ink}>
            精听四步
          </Txt>
          <Txt size={12} weight={700} color={p.accent}>
            {`${done}/4`}
          </Txt>
          {notesCount > 0 ? (
            <Txt size={11.5} weight={500} color={p.dim}>
              {`本集笔记 ${notesCount} 条`}
            </Txt>
          ) : null}
          <View style={{ flex: 1 }} />
          <View
            role="button"
            accessibilityLabel="重来"
            testID="intensive-reset"
            onPress={() => {
              resetIntensive(epId);
              noteDraft.set({ episodeId: epId, text: "" });
              showToast("这集的精听进度已清空。");
            }}
            style={{ paddingHorizontal: 8, paddingVertical: 6, borderRadius: 10, ...pressMotion(r) } as any}
          >
            <Txt size={12.5} weight={600} color={p.muted}>
              重来
            </Txt>
          </View>
          <View
            role="button"
            accessibilityLabel="收起"
            testID="intensive-collapse"
            onPress={() => intensiveOpen.set(false)}
            style={{ paddingHorizontal: 8, paddingVertical: 6, borderRadius: 10, ...pressMotion(r) } as any}
          >
            <Txt size={12.5} weight={600} color={p.muted}>
              收起
            </Txt>
          </View>
        </View>
        <Txt size={12} weight={500} color={p.muted} leading={18} numberOfLines={2} style={{ marginTop: 4 }}>
          {hint}
        </Txt>
        <View style={{ flexDirection: "row", gap: 8, marginTop: 8, flexWrap: "wrap", alignItems: "center" }}>
          {INTENSIVE_NAMES.map((name, index) => (
            <ActionChip
              testID={`intensive-step-${index}`}
              label={`${index + 1} ${name}`}
              selected={steps[index] === true}
              height={32}
              onPress={() => markStep(index)}
            />
          ))}
        </View>
        {steps[3] ? (
          <View style={{ marginTop: 8, flexDirection: "row", alignItems: "center", gap: 8 }}>
            <View
              style={{
                flex: 1,
                height: 40,
                borderRadius: 20,
                paddingHorizontal: 14,
                justifyContent: "center",
                backgroundColor: "rgba(127,127,127,0.10)",
              }}
            >
              <Input
                testID="intensive-note-input"
                value={draft}
                placeholder="复述这一句…"
                onChange={(e: { value: string }) => noteDraft.set({ episodeId: epId, text: e.value })}
                style={{
                  height: 38,
                  color: p.ink,
                  placeholderColor: p.dim,
                  caretColor: p.accent,
                  fontSize: 13,
                  fontWeight: 500,
                  fontFamily: r.typography.ui,
                  backgroundColor: "transparent",
                } as any}
              />
            </View>
            <View
              role="button"
              accessibilityLabel="存为笔记"
              testID="intensive-note-save"
              onPress={saveNote}
              style={{ height: 40, paddingHorizontal: 16, borderRadius: 20, alignItems: "center", justifyContent: "center", backgroundColor: p.accent, ...pressMotion(r) } as any}
            >
              <Txt size={13} weight={700} color={p.on_accent}>
                存为笔记
              </Txt>
            </View>
          </View>
        ) : null}
      </View>
    );
  };
}

export function BlindHint() {
  return () => {
    const p = resolvedTheme().palette;
    return (
      <View style={{ paddingHorizontal: 20, paddingBottom: 4 }}>
        <Txt size={12} weight={600} color={p.accent} testID="intensive-blind-hint">
          盲听中
        </Txt>
      </View>
    );
  };
}

export function RepeatStatusRow() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const loop = repeatLoop();
    if (!loop) return <View />;
    return (
      <View style={{ flexDirection: "row", alignItems: "center", paddingHorizontal: 20, paddingBottom: 6 }}>
        <Txt size={12} weight={700} color={p.accent} style={{ flex: 1 }} numberOfLines={1} testID="repeat-status">
          {`复读中 ${clockLabel(loop.startSec)}–${clockLabel(loop.endSec)} · 剩 ${loop.left} 遍`}
        </Txt>
        <View
          role="button"
          accessibilityLabel="停止复读"
          testID="repeat-stop"
          onPress={stopRepeat}
          style={{ paddingHorizontal: 8, paddingVertical: 6, borderRadius: 10, ...pressMotion(r) } as any}
        >
          <Txt size={12.5} weight={600} color={p.muted}>
            停止复读
          </Txt>
        </View>
      </View>
    );
  };
}

export function blindActiveFor(episodeId: string): boolean {
  return intensiveOpen() && isIntensiveBlind(stepsFor(episodeId));
}
