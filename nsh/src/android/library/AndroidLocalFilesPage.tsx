// Android-first Local files: pick/save files, play/transcribe/import subtitles, delete.

import { View, Picker, effect, signal } from "nsh";
import { Input } from "nsh/base";
import { openScreen, resolvedTheme, showToast } from "../../store";
import { Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, IconAction } from "./ui";
import {
  formatBytes,
  importLocalFile,
  importLocalFromLink,
  localFiles,
  markLocalTranscribed,
  playLocalFile,
  readLocalFileBytes,
  removeLocalFile,
  type LocalFileRecord,
} from "./state";
import { DEFAULT_LANGUAGE, DEFAULT_MODEL, detectAsrEngine, segmentsToDoc, transcribeAudio } from "../../media/asr";
import { looksSrt, parseSrt } from "../../media/subtitles";
import { commitTranscript, importTranscriptText } from "../../ai/state";

const importing = signal(false);
const linkOpen = signal(false);
const linkInput = signal("");
const linkBusy = signal(false);
const pageError = signal<string | null>(null);
const transcribeId = signal<string | null>(null);
const transcribeStatus = signal<string | null>(null);
const confirmRemoveId = signal<string | null>(null);
let cancelTranscribe = false;

const MAX_LOCAL_BYTES = 64 * 1024 * 1024;

function kindLabel(rec: LocalFileRecord): string {
  return rec.kind === "audio" ? "音频" : rec.kind === "video" ? "视频" : rec.kind === "text" ? "字幕/文本" : "文件";
}

function applyTextTranscript(raw: string, name: string): void {
  const stem = name.replace(/\.[^.]+$/, "").trim();
  if (looksSrt(raw)) {
    const doc = parseSrt(raw);
    if (doc.cues.length === 0) throw new Error("SRT 没有可用字幕");
    commitTranscript(doc, { title: stem || name, show: "本地文件", date: "" });
  } else {
    importTranscriptText(raw, name);
  }
  showToast("已导入转写");
  openScreen("transcript");
}

async function openLocalFile(rec: LocalFileRecord): Promise<void> {
  pageError.set(null);
  if (rec.kind === "audio" || rec.kind === "video") {
    playLocalFile(rec);
    return;
  }
  if (rec.kind === "text") {
    try {
      const bytes = await readLocalFileBytes(rec);
      const raw = new TextDecoder("utf-8").decode(bytes);
      if (!raw.trim()) throw new Error("文件内容为空");
      applyTextTranscript(raw, rec.name);
    } catch (err) {
      pageError.set(err instanceof Error ? err.message : "无法读取文件");
    }
  } else {
    showToast("不支持预览此类型");
  }
}

async function transcribeLocal(rec: LocalFileRecord): Promise<void> {
  if (transcribeId()) return;
  pageError.set(null);
  transcribeId.set(rec.id);
  transcribeStatus.set("检测转写引擎…");
  cancelTranscribe = false;
  try {
    const engine = await detectAsrEngine();
    if (!engine.ok) {
      pageError.set(engine.reason ?? "本机没有可用的本地转写引擎");
      return;
    }
    const bytes = await readLocalFileBytes(rec);
    transcribeStatus.set("准备转写…");
    const res = await transcribeAudio(
      { bytes, fileName: rec.name },
      { model: DEFAULT_MODEL, language: DEFAULT_LANGUAGE },
      {
        onProgress: (p) => {
          if (p.phase === "loading") transcribeStatus.set("加载模型…");
          else if (p.phase === "running") transcribeStatus.set(`转写中 ${Math.round(p.pct)}%`);
          else transcribeStatus.set("准备转写…");
        },
        shouldCancel: () => cancelTranscribe,
      },
    );
    if (!res.ok) {
      if (!res.cancelled) pageError.set(res.error || "转写失败");
      return;
    }
    const next = segmentsToDoc(res.segments, res.durationSecs);
    if (next.cues.length === 0) {
      pageError.set("没有识别出文字");
      return;
    }
    commitTranscript(next, { title: rec.name.replace(/\.[^.]+$/, ""), show: "本地文件", date: "" });
    markLocalTranscribed(rec.id);
    showToast("转写完成");
    openScreen("transcript");
  } catch (err) {
    pageError.set(err instanceof Error ? err.message : "转写失败");
  } finally {
    transcribeId.set(null);
    transcribeStatus.set(null);
  }
}

async function pickLocalFiles(): Promise<void> {
  if (importing()) return;
  pageError.set(null);
  importing.set(true);
  let ok = 0;
  try {
    const picked = await Picker.pickFiles({
      multiple: true,
      maxSize: MAX_LOCAL_BYTES,
      filters: [
        { name: "音频", extensions: ["mp3", "m4a", "wav", "aac", "flac", "ogg", "opus"] },
        { name: "视频", extensions: ["mp4", "mov", "m4v", "webm", "mkv"] },
        { name: "字幕与文本", extensions: ["srt", "vtt", "txt", "json", "md"] },
      ],
    });
    for (const item of picked) {
      if (item.status === "tooLarge" || !item.file) {
        pageError.set(`${item.name} 超过 64 MB，未导入`);
        continue;
      }
      try {
        await importLocalFile({ name: item.name, type: item.type, size: item.size, file: item.file });
        ok++;
      } catch (err) {
        pageError.set(`${item.name}：${err instanceof Error ? err.message : "导入失败"}`);
      }
    }
    if (ok > 0) showToast(`已导入 ${ok} 个文件`);
  } catch (err) {
    pageError.set(err instanceof Error ? err.message : "选择文件失败");
  } finally {
    importing.set(false);
  }
}

function LinkImportForm() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const busy = linkBusy();
    return (
      <View style={{ gap: 8 }}>
        <View style={{ flexDirection: "row", gap: 8, alignItems: "center" }}>
          <View style={{ flex: 1 }}>
            <Input
              testID="localfiles-link-input"
              value={linkInput()}
              placeholder="音频或视频直链（https://…）"
              onChange={(e: { value: string }) => linkInput.set(e.value)}
              style={{ height: 42, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 14, fontFamily: r.typography.ui }}
            />
          </View>
          <ActionPill
            label={busy ? "导入中" : "导入"}
            small
            primary
            disabled={busy}
            testID="localfiles-link-import"
            onPress={() => {
              if (busy) return;
              const url = linkInput().trim();
              if (!url) {
                pageError.set("请输入 http(s) 链接");
                return;
              }
              pageError.set(null);
              linkBusy.set(true);
              void importLocalFromLink(url)
                .then((rec) => {
                  linkInput.set("");
                  linkOpen.set(false);
                  showToast(`已导入 ${rec.name}`);
                })
                .catch((err) => pageError.set(err instanceof Error ? err.message : "链接导入失败"))
                .finally(() => linkBusy.set(false));
            }}
          />
        </View>
      </View>
    );
  };
}

function LocalFileRow(props: { rec: LocalFileRecord }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const rec = props.rec;
    const active = transcribeId() === rec.id;
    const activeText = transcribeStatus() ?? "转写中";
    const status = active
      ? activeText.endsWith("…")
        ? activeText
        : `${activeText}…`
      : rec.transcribed
        ? "已转写"
        : rec.kind === "text"
          ? "可导入转写"
          : "未转写";
    const initials = rec.name.trim().slice(0, 2).toUpperCase() || "AU";
    const confirming = confirmRemoveId() === rec.id;
    return (
      <View testID={`localfile-row-${rec.id}`} style={{ paddingVertical: 10, gap: 8 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
          <View
            role="button"
            accessibilityLabel={`打开 ${rec.name}`}
            testID={`localfile-open-${rec.id}`}
            onPress={() => void openLocalFile(rec)}
            style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 }}
          >
            <View style={{ width: 48, height: 48, borderRadius: 13, backgroundColor: rec.transcribed ? p.accent : p.panel2, alignItems: "center", justifyContent: "center" }}>
              <Txt size={14} weight={700} color={rec.transcribed ? p.on_accent : p.soft}>
                {initials}
              </Txt>
            </View>
            <View style={{ flex: 1, gap: 3 }}>
              <Txt size={14.5} weight={600} numberOfLines={2}>
                {rec.name}
              </Txt>
              <Txt size={12} tone={active || rec.transcribed ? "accent" : "dim"} numberOfLines={1}>
                {`${formatBytes(rec.size)} · ${kindLabel(rec)} · ${status}`}
              </Txt>
            </View>
          </View>
          {rec.kind === "audio" || rec.kind === "video" ? (
            <ActionPill
              label={active ? "取消" : "转写"}
              small
              testID={`localfile-transcribe-${rec.id}`}
              onPress={() => {
                if (active) {
                  cancelTranscribe = true;
                  transcribeStatus.set("正在取消…");
                } else void transcribeLocal(rec);
              }}
            />
          ) : null}
          {confirming ? null : (
            <IconAction
              icon="close"
              label={`移除本地文件 ${rec.name}`}
              testID={`localfile-remove-${rec.id}`}
              onPress={() => confirmRemoveId.set(rec.id)}
            />
          )}
        </View>
        {confirming ? (
          <View style={{ flexDirection: "row", justifyContent: "flex-end", alignItems: "center", gap: 8 }}>
            <ActionPill label="取消" small testID={`localfile-remove-cancel-${rec.id}`} onPress={() => confirmRemoveId.set(null)} />
            <ActionPill
              label="确认移除"
              small
              primary
              testID={`localfile-remove-confirm-${rec.id}`}
              onPress={() => {
                removeLocalFile(rec.id);
                confirmRemoveId.set(null);
              }}
            />
          </View>
        ) : null}
      </View>
    );
  };
}

export function AndroidLocalFilesPage() {
  effect(() => {
    queueMicrotask(() => {
      confirmRemoveId.set(null);
    });
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const items = localFiles();
    const err = pageError();
    const opened = linkOpen();
    const busy = importing();
    return (
      <AndroidPage title="本地文件" testID="android-localfiles-page">
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
          <ActionPill label={busy ? "选择中…" : "选择文件"} primary disabled={busy} testID="localfiles-pick" onPress={() => void pickLocalFiles()} />
          <ActionPill
            label={opened ? "收起链接导入" : "从链接导入"}
            testID="localfiles-link-toggle"
            onPress={() => {
              linkOpen.update((v) => !v);
              pageError.set(null);
            }}
          />
        </View>
        {opened ? <LinkImportForm /> : null}
        {err ? (
          <Txt size={12.5} tone="danger" testID="localfiles-error">
            {err}
          </Txt>
        ) : null}
        {items.length === 0 ? (
          <EmptyState testID="localfiles-empty" title="还没有本地文件" />
        ) : (
          <View style={{ gap: 2 }}>
            {items.map((rec) => (
              <LocalFileRow rec={rec} />
            ))}
          </View>
        )}
      </AndroidPage>
    );
  };
}

