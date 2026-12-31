import { Picker, Scroll, View, signal } from "nsh";
import { Clipboard } from "nsh";
import { Input } from "nsh/base";
import { goBack, openScreen, resolvedTheme, showToast } from "../store";
import { ScreenHeader, Txt, pressMotion } from "../ui";
import { docStats, clockLabel } from "../transcript/document";
import { displayName } from "../transcript/speaker";
import { DEFAULT_LANGUAGE, DEFAULT_MODEL, detectAsrEngine, segmentsToDoc, transcribeAudio } from "../media/asr";
import { looksSrt, parseSrt } from "../media/subtitles";
import { TranslateCache, translateBatch } from "../transcript/translate";
import { docText, markdownExport, safeFilename, srt, transcriptDocx, vtt } from "../transcript/export";
import { saveBytesFile } from "../ai/files";
import { WordLookupPanel, WordTokens, isWordLookupOpen } from "./Dictionary";
import {
  captureLineExcerpt,
  commitTranscript,
  currentEpisodeId,
  excerptStore,
  copyText,
  importTranscriptText,
  renameSpeaker,
  settings,
  speakerNames,
  transcriptDoc,
  transcriptMeta,
  transcriptSavedAt,
  transcriptSaveError,
} from "../ai/state";

const error = signal<string | null>(null);
const busy = signal(false);
const asrStatus = signal<string | null>(null);
const asrRunning = signal(false);
let asrCancelRequested = false;
const translateCache = new TranslateCache();
const speakerTimers = new Map<string, ReturnType<typeof setTimeout>>();

/** Debounced speaker rename keeps typing (IME composition) uninterrupted; Enter/submit commits at once. */
function scheduleSpeakerRename(episodeId: string, speakerId: number, name: string, immediate = false): void {
  const key = `${episodeId}:${speakerId}`;
  const pending = speakerTimers.get(key);
  if (pending !== undefined) clearTimeout(pending);
  if (immediate) {
    speakerTimers.delete(key);
    renameSpeaker(episodeId, speakerId, name);
    return;
  }
  speakerTimers.set(
    key,
    setTimeout(() => {
      speakerTimers.delete(key);
      renameSpeaker(episodeId, speakerId, name);
    }, 450),
  );
}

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
    const epId = currentEpisodeId();
    const customNames = speakerNames();
    const looking = isWordLookupOpen();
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
    const applyImported = (raw: string, fileName: string): void => {
      if (looksSrt(raw)) {
        const next = parseSrt(raw);
        if (next.cues.length === 0) throw new Error("SRT 没有可用字幕");
        const stem = fileName.replace(/\.[^.]+$/, "").trim();
        const prevMeta = transcriptMeta();
        const nextMeta =
          stem && stem.toLowerCase() !== "clipboard"
            ? { ...prevMeta, title: stem }
            : prevMeta;
        commitTranscript(next, nextMeta);
      } else {
        importTranscriptText(raw, fileName);
      }
    };

    const importFromClipboard = async () => {
      error.set(null);
      try {
        const raw = await Clipboard.readText();
        if (!raw.trim()) {
          error.set("剪贴板为空");
          return;
        }
        applyImported(raw, "clipboard.vtt");
        showToast("已导入字幕");
      } catch (e: any) {
        error.set(e?.message ?? String(e));
      }
    };

    const importFromFile = async () => {
      error.set(null);
      try {
        const picked = await Picker.pickFiles({
          multiple: false,
          filters: [{ name: "字幕文件", extensions: ["vtt", "json", "srt"] }],
          maxSize: 16 * 1024 * 1024,
        });
        const item = picked[0];
        if (!item) return;
        if (item.status === "tooLarge" || !item.file) {
          error.set("文件过大，无法导入");
          return;
        }
        const raw = await item.file.text();
        applyImported(raw, item.name);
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
        commitTranscript(next, { title: picked.name.replace(/\.[^.]+$/, ""), show: "本地转写", date: "" });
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
        commitTranscript(next);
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
              <Txt size={12.5} tone="dim" testID="transcript-stats">{`${st.cues} 句 · ${st.words} 词 · ${clockLabel(st.duration)}${st.zhCues ? ` · ${st.zhCues} 句译文` : ""}${meta.date ? ` · ${meta.date}` : ""}`}</Txt>
              {transcriptSavedAt() !== null ? <Txt size={11.5} tone="dim" testID="transcript-saved">已保存到本机</Txt> : null}
              {transcriptSaveError() ? <Txt size={12} tone="danger" testID="transcript-save-error">{transcriptSaveError()}</Txt> : null}
            </View>

            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              <Action label="选择文件" testID="transcript-pick-file" onPress={() => void importFromFile()} />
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

            {looking ? <WordLookupPanel /> : null}

            {doc.speakers.length > 0 ? (
              <View style={{ gap: 8 }} testID="transcript-speakers">
                <Txt size={12.5} tone="muted">说话人</Txt>
                {doc.speakers.map((sp) => (
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }} testID={`speaker-row-${sp.id}`}>
                    <Txt size={12} tone="dim" style={{ width: 64 }}>{`说话人 ${sp.id + 1}`}</Txt>
                    <Input
                      testID={`speaker-input-${sp.id}`}
                      defaultValue={displayName(customNames, epId, sp)}
                      placeholder={sp.name}
                      onChange={(e: { value: string }) => scheduleSpeakerRename(epId, sp.id, e.value)}
                      onSubmit={(e: { text: string }) => scheduleSpeakerRename(epId, sp.id, e.text, true)}
                      style={{ flex: 1, height: 36, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 13.5, fontFamily: r.typography.ui }}
                    />
                  </View>
                ))}
              </View>
            ) : null}

            <View style={{ gap: 6 }}>
              {doc.cues.map((c, i) => (
                <View style={{ flexDirection: "row", gap: 10, paddingVertical: 8 }} testID={`transcript-row-${i}`}>
                  <Txt size={12} font="mono" tone="dim" style={{ width: 40, paddingTop: 2 }}>{clockLabel(c.t)}</Txt>
                  <View style={{ flex: 1, gap: 2 }}>
                    {c.speaker != null && doc.speakers[c.speaker] ? (
                      <Txt size={11.5} tone="dim" testID={`transcript-speaker-${i}`}>{displayName(customNames, epId, doc.speakers[c.speaker])}</Txt>
                    ) : null}
                    <WordTokens text={c.en || c.zh || ""} context={c.en || c.zh || ""} testIDPrefix={`transcript-word-${i}`} />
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

