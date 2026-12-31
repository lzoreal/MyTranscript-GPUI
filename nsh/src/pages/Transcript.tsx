import { Picker, Scroll, View, signal } from "nsh";
import { Clipboard } from "nsh";
import { goBack, openScreen, resolvedTheme, showToast } from "../store";
import { ScreenHeader, Txt, pressMotion } from "../ui";
import { docStats, clockLabel, importExperiment } from "../transcript/document";
import { DEFAULT_LANGUAGE, DEFAULT_MODEL, detectAsrEngine, segmentsToDoc, transcribeAudio } from "../media/asr";
import { looksSrt, parseSrt } from "../media/subtitles";
import { TranslateCache, translateBatch } from "../transcript/translate";
import { docText, markdownExport, safeFilename, srt, transcriptDocx, vtt } from "../transcript/export";
import { saveBytesFile } from "../ai/files";
import { captureLineExcerpt, excerptStore, copyText, settings, transcriptDoc, transcriptMeta } from "../ai/state";
import { transcriptDoc as docSignal } from "../ai/state";

const error = signal<string | null>(null);
const busy = signal(false);
const asrStatus = signal<string | null>(null);
const asrRunning = signal(false);
let asrCancelRequested = false;
const translateCache = new TranslateCache();

function Action(props: { label: string; testID?: string; onPress: () => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        testID={props.testID}
        onPress={props.onPress}
        style={{ height: 34, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
      >
        <Txt size={13} weight={600} tone="soft">{props.label}</Txt>
      </View>
    );
  };
}

export function TranscriptPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const st = docStats(doc);
    const err = error();
    const status = asrStatus();
    const running = asrRunning();

    const importFromClipboard = async () => {
      error.set(null);
      try {
        const raw = await Clipboard.readText();
        if (!raw.trim()) {
          error.set("剪贴板为空");
          return;
        }
        let next;
        if (looksSrt(raw)) {
          next = parseSrt(raw);
          if (next.cues.length === 0) throw new Error("SRT 没有可用字幕");
        } else {
          next = importExperiment(raw, "clipboard.vtt", doc);
        }
        docSignal.set(next);
        showToast("已导入字幕");
      } catch (e: any) {
        error.set(e?.message ?? String(e));
      }
    };

    const transcribeLocal = async () => {
      error.set(null);
      if (busy() || asrRunning()) return;
      try {
        const files = await Picker.pickFiles({
          multiple: false,
          maxSize: 320 * 1024 * 1024,
          filters: [
            { name: "音频", extensions: ["mp3", "m4a", "wav", "aac", "flac", "ogg", "opus"] },
            { name: "视频", extensions: ["mp4", "mov", "m4v", "webm", "mkv"] },
          ],
        });
        if (!files || files.length === 0) return;
        const picked = files[0];
        if (!picked.file) {
          error.set("文件过大，无法读取");
          return;
        }
        const bytes = new Uint8Array(await picked.file.arrayBuffer());
        asrCancelRequested = false;
        asrRunning.set(true);
        asrStatus.set("检测转写引擎…");
        const engine = await detectAsrEngine();
        if (!engine.ok) {
          error.set(engine.reason ?? "本机没有可用的本地转写引擎");
          return;
        }
        asrStatus.set("准备音频…");
        const res = await transcribeAudio(
          { bytes, fileName: picked.name },
          { model: DEFAULT_MODEL, language: DEFAULT_LANGUAGE },
          {
            onProgress: (p) => {
              if (p.phase === "loading") asrStatus.set("加载模型…");
              else if (p.phase === "running") asrStatus.set(`转写中 ${Math.round(p.pct)}%`);
              else asrStatus.set("准备音频…");
            },
            shouldCancel: () => asrCancelRequested,
          },
        );
        if (!res.ok) {
          if (!res.cancelled) error.set(res.error || "转写失败");
          return;
        }
        const next = segmentsToDoc(res.segments, res.durationSecs);
        if (next.cues.length === 0) {
          error.set("没有识别出文字");
          return;
        }
        docSignal.set(next);
        transcriptMeta.set({ title: picked.name.replace(/\.[^.]+$/, ""), show: "本地转写", date: "" });
        showToast("转写完成");
      } catch (e: any) {
        error.set(e?.message ?? String(e));
      } finally {
        asrRunning.set(false);
        asrStatus.set(null);
      }
    };

    const translateAll = async () => {
      error.set(null);
      busy.set(true);
      try {
        const cfg = settings().translate;
        const texts = doc.cues.map((c) => c.en || c.zh || "");
        const { results } = await translateBatch(cfg, texts, translateCache);
        const next = { ...doc, cues: doc.cues.map((c, i) => ({ ...c, zh: results[i] || c.zh })) };
        docSignal.set(next);
        showToast("已完成翻译");
      } catch (e: any) {
        error.set(e?.message ?? String(e));
      } finally {
        busy.set(false);
      }
    };

    const exportWord = async () => {
      const bytes = transcriptDocx(meta, doc, excerptStore().items.filter((x) => x.episodeId === "demo:night-flight"));
      const name = `${safeFilename(meta.title)}.docx`;
      const ok = await saveBytesFile(name, bytes);
      if (!ok) error.set("Word 导出需桌面保存，已复制 Markdown");
      if (!ok) await copyText("Markdown", markdownExport(meta, doc));
    };

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="转写与字幕" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 820, alignSelf: "center", paddingHorizontal: 20, paddingTop: 8, paddingBottom: 150, gap: 16 }}>
            <View style={{ gap: 4 }}>
              <Txt size={18} weight={700} testID="transcript-title">{meta.title}</Txt>
              <Txt size={12.5} tone="dim" testID="transcript-stats">{`${st.cues} 句 · ${st.words} 词 · ${clockLabel(st.duration)}${st.zhCues ? ` · ${st.zhCues} 句译文` : ""}`}</Txt>
            </View>

            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <Action label="导入字幕" testID="transcript-import" onPress={() => void importFromClipboard()} />
              <Action label={running ? "转写中" : "转写音频"} testID="transcript-asr" onPress={() => void transcribeLocal()} />
              {running ? <Action label="取消转写" testID="transcript-asr-cancel" onPress={() => { asrCancelRequested = true; }} /> : null}
              <Action label="复制 SRT" testID="transcript-copy-srt" onPress={() => void copyText("SRT", srt(doc))} />
              <Action label="复制 VTT" testID="transcript-copy-vtt" onPress={() => void copyText("VTT", vtt(doc))} />
              <Action label="复制文本" testID="transcript-copy-text" onPress={() => void copyText("文本", docText(doc, { timestamps: true }))} />
              <Action label="复制 Markdown" testID="transcript-copy-md" onPress={() => void copyText("Markdown", markdownExport(meta, doc))} />
              <Action label="导出 Word" testID="transcript-export-word" onPress={() => void exportWord()} />
              <Action label={busy() ? "翻译中" : "翻译字幕"} testID="transcript-translate" onPress={() => void translateAll()} />
              <Action label="分享卡片" testID="transcript-share" onPress={() => openScreen("share")} />
            </View>
            {err ? <Txt size={13} tone="danger" testID="transcript-error">{err}</Txt> : null}
            {status ? <Txt size={12.5} tone="dim" testID="transcript-asr-status">{status}</Txt> : null}

            <View style={{ gap: 6 }}>
              {doc.cues.map((c, i) => (
                <View style={{ flexDirection: "row", gap: 10, paddingVertical: 8 }} testID={`transcript-row-${i}`}>
                  <Txt size={12} font="mono" tone="dim" style={{ width: 40, paddingTop: 2 }}>{clockLabel(c.t)}</Txt>
                  <View style={{ flex: 1, gap: 2 }}>
                    <Txt size={14.5} leading={21} tone="soft">{c.en || c.zh}</Txt>
                    {c.zh && c.en && c.zh !== c.en ? <Txt size={13} leading={20} tone="muted">{c.zh}</Txt> : null}
                  </View>
                  <View
                    role="button"
                    accessibilityLabel="摘录这一句"
                    testID={`transcript-excerpt-${i}`}
                    onPress={() => captureLineExcerpt(i)}
                    style={{ height: 26, paddingHorizontal: 10, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
                  >
                    <Txt size={11.5} weight={600} tone="muted">摘录</Txt>
                  </View>
                </View>
              ))}
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}

