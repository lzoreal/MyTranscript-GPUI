// Android transcript sheets: More, Export, Reader settings, line actions and sentence note.

import { Input } from "nsh/base";
import { View } from "nsh";
import { openScreen, playback, resolvedTheme, showToast, track } from "../../store";
import { Txt, pressMotion } from "../../ui";
import { alpha, luminance } from "../../theme/color";
import { captureExcerpt } from "../../study/excerpts";
import { clockLabel } from "../../transcript/document";
import {
  commitExcerpts,
  currentEpisodeId,
  excerptStore,
  transcriptDoc,
  transcriptMeta,
} from "../../ai/state";
import {
  ActionChip,
  InlineError,
  SheetFrame,
  SheetLabel,
  SheetRow,
  SheetScroll,
  SheetSupporting,
  StepperRow,
  SwitchRow,
} from "./AndroidUi";
import {
  INTENSIVE_EMPTY_TOAST,
  addLocalNote,
  closeTrSheet,
  fontLabel,
  isBookmarked,
  intensiveOpen,
  leadLabel,
  lineSheetIndex,
  lineSheetNoteDraft,
  openLineSheet,
  openTrSheet,
  paraLabel,
  pendingStudyTab,
  readerPrefs,
  snapFont,
  snapLead,
  snapPara,
  toggleBookmark,
  trLookup,
  trSearchOpen,
  trSearchQuery,
  trSheet,
  updateReaderPrefs,
} from "./transcriptState";
import { activeCueIndex, repeatLoop, seekToTranscriptTime, stopRepeat, toggleRepeatAt } from "./transcriptPlayback";
import { AskPanel, AdPanel, AsrPanel, openAdPanel, openAskPanel, openAsrPanel } from "./TranscriptPanels";
import { effectiveLiveSession } from "../player/video/live";
import {
  copyTranscriptText,
  exportExt,
  exportTranscript,
  importSubtitleFromClipboard,
  pickAndImportSubtitle,
  reloadSavedTranscript,
  shareTranscriptText,
  transferBusy,
  transferError,
  translateAllCues,
  translateBusy,
  transcriptPlainText,
  type ExportFormat,
} from "./transcriptTransfer";

function captureCurrentLineExcerpt(index: number): void {
  const doc = transcriptDoc();
  const meta = transcriptMeta();
  const epId = currentEpisodeId();
  const ex = captureExcerpt(
    { episodeId: epId, episodeTitle: meta.title, show: meta.show },
    doc.cues.map((c) => ({ t: c.t, end: c.end, en: c.en || c.zh || "" })),
    index,
    Date.now(),
  );
  if (!ex) return;
  const store = excerptStore();
  if (!store.add(ex)) {
    showToast("已在摘录中");
    return;
  }
  commitExcerpts(store);
  showToast("已加入摘录");
}

function currentLineIndex(): number {
  const doc = transcriptDoc();
  if (doc.cues.length === 0) return -1;
  if (!track()) return 0;
  const idx = activeCueIndex(doc, playback().current);
  return Math.min(doc.cues.length - 1, Math.max(0, idx));
}

export function MoreSheet() {
  return () => {
    const p = resolvedTheme().palette;
    const pref = readerPrefs();
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const epId = currentEpisodeId();
    const idx = currentLineIndex();
    const hasLines = doc.cues.length > 0;
    const repeat = repeatLoop();
    const exCount = excerptStore().items.filter((x) => x.episodeId === epId).length;
    const busyExport = transferBusy();
    const zhCount = doc.cues.filter((c) => (c.zh ?? "").trim()).length;
    const liveActive = effectiveLiveSession(track()).phase !== "off";
    return (
      <SheetFrame title="更多" closeLabel="关闭更多" onClose={closeTrSheet}>
        <SheetScroll testID="more-sheet-scroll">
          <SheetLabel text="阅读" />
          <SheetRow
            testID="more-bilingual"
            label="双语译文"
            value={pref.bilingual ? "开" : "关"}
            selected={pref.bilingual}
            onPress={() => updateReaderPrefs({ bilingual: !pref.bilingual })}
          />
          <SheetRow
            testID="more-tr-lang"
            label="译文排版"
            value={!pref.bilingual ? "先开双语译文" : pref.trLang === "zh" ? "仅译文" : "上下对照"}
            selected={pref.bilingual && pref.trLang === "zh"}
            disabled={!pref.bilingual}
            onPress={() => updateReaderPrefs({ trLang: pref.trLang === "zh" ? "en" : "zh" })}
          />
          <SheetRow
            testID="more-word-mode"
            label="逐词高亮"
            value={pref.wordMode ? "逐词" : "逐句"}
            selected={pref.wordMode}
            onPress={() => updateReaderPrefs({ wordMode: !pref.wordMode })}
          />
          {!liveActive ? (
            <SheetRow
              testID="more-search"
              label="本集内查找"
              onPress={() => {
                trSearchQuery.set("");
                trSearchOpen.set(true);
                trLookup.set(false);
                closeTrSheet();
              }}
            />
          ) : null}
          <SheetRow
            testID="more-reader-style"
            label="阅读设置"
            value={fontLabel(pref.fontSp)}
            onPress={() => openTrSheet("reader")}
          />
          <SheetLabel text="本集文字稿" />
          <SheetRow
            testID="more-line"
            label="当前句操作"
            value={hasLines && idx >= 0 ? clockLabel(doc.cues[idx].t) : ""}
            disabled={!hasLines || idx < 0}
            onPress={() => {
              if (idx >= 0) openLineSheet(idx);
            }}
          />
          <SheetRow
            testID="more-copy-all"
            label="复制全文"
            value={hasLines ? `${doc.cues.length} 句` : ""}
            onPress={() => void copyTranscriptText("全文", transcriptPlainText())}
          />
          {!hasLines ? <SheetSupporting text="当前没有可复制的文字稿" /> : null}
          <SheetRow
            testID="more-export"
            label="导出文字稿"
            value={busyExport ? "导出中…" : "SRT / VTT / JSON"}
            onPress={() => openTrSheet("export")}
          />
          <SheetRow
            testID="more-share-card"
            label="分享卡片"
            value="当前句"
            onPress={() => {
              closeTrSheet();
              openScreen("share");
            }}
          />
          <SheetRow
            testID="more-translate"
            label={translateBusy() ? "翻译中…" : zhCount > 0 ? "重新翻译字幕" : "翻译字幕"}
            value={zhCount > 0 ? `${zhCount} 句译文` : ""}
            disabled={translateBusy()}
            onPress={() => void translateAllCues()}
          />
          <SheetRow testID="more-import-file" label="导入字幕文件" onPress={() => void pickAndImportSubtitle()} />
          <SheetRow testID="more-import-clipboard" label="从剪贴板导入字幕" onPress={() => void importSubtitleFromClipboard()} />
          <SheetRow testID="more-reload" label="重新加载文字稿" onPress={() => void reloadSavedTranscript()} />
          <InlineError text={transferError()} testID="more-transfer-error" />
          <SheetLabel text="学习工具" />
          {!liveActive ? (
            <SheetRow
              testID="more-intensive"
              label={intensiveOpen() ? "收起精听模式" : "精听模式"}
              value={intensiveOpen() ? "进行中" : ""}
              selected={intensiveOpen()}
              onPress={() => {
                if (!intensiveOpen() && !hasLines) {
                  showToast(INTENSIVE_EMPTY_TOAST);
                  return;
                }
                intensiveOpen.set(!intensiveOpen());
                closeTrSheet();
              }}
            />
          ) : null}
          {!liveActive ? (
            <SheetRow
              testID="more-lookup"
              label={trLookup() ? "退出查词" : "查词模式"}
              value={trLookup() ? "已开启" : ""}
              selected={trLookup()}
              onPress={() => {
                trLookup.set(!trLookup());
                if (trLookup()) trSearchOpen.set(false);
                closeTrSheet();
              }}
            />
          ) : null}
          <SheetRow
            testID="more-repeat"
            label={repeat ? "停止复读" : "复读当前句"}
            value={repeat ? `剩 ${repeat.left} 遍` : ""}
            selected={!!repeat}
            disabled={!hasLines && !repeat}
            onPress={() => {
              if (repeat) {
                stopRepeat();
                closeTrSheet();
                return;
              }
              if (idx < 0) {
                showToast("这一集还没有可复读的文字稿。");
                return;
              }
              const cue = doc.cues[idx];
              toggleRepeatAt(cue.t, cue.end > cue.t ? cue.end : cue.t + 2);
              closeTrSheet();
            }}
          />
          <SheetRow testID="more-ask" label="本集问答" onPress={openAskPanel} />
          <SheetRow testID="more-ad" label="广告区间" onPress={openAdPanel} />
          <SheetRow
            testID="more-capture"
            label="摘录当前句"
            value={`${exCount} 条`}
            disabled={idx < 0}
            onPress={() => {
              if (idx >= 0) captureCurrentLineExcerpt(idx);
              closeTrSheet();
            }}
          />
          <SheetRow
            testID="more-open-excerpts"
            label="打开摘录本"
            onPress={() => {
              closeTrSheet();
              pendingStudyTab.set("excerpts");
              openScreen("study");
            }}
          />
          <SheetLabel text="离线" />
          <SheetRow testID="more-asr" label="离线转写" value="音频 / 字幕" onPress={openAsrPanel} />
          <View style={{ height: 6 }} />
        </SheetScroll>
      </SheetFrame>
    );
  };
}

export function ExportSheet() {
  return () => {
    const p = resolvedTheme().palette;
    const doc = transcriptDoc();
    const hasLines = doc.cues.length > 0;
    const busy = transferBusy();
    const formats: Array<[ExportFormat, string]> = [
      ["srt", "SRT 字幕"],
      ["vtt", "VTT 字幕"],
      ["txt", "纯文本"],
      ["md", "Markdown"],
      ["json", "JSON 数据"],
      ["docx", "Word 文档"],
    ];
    return (
      <SheetFrame title="导出文字稿" closeLabel="关闭导出" onClose={closeTrSheet}>
        <SheetScroll testID="export-sheet-scroll">
          <SheetLabel text="选择格式" />
          {formats.map(([fmt, label]) => (
            <SheetRow
              testID={`export-${fmt}`}
              label={label}
              value={busy === fmt ? "导出中…" : hasLines ? exportExt(fmt) : ""}
              disabled={!hasLines || !!busy}
              onPress={() => void exportTranscript(fmt)}
            />
          ))}
          {!hasLines ? <SheetSupporting text="当前没有可导出的文字稿" /> : null}
          <InlineError text={transferError()} testID="export-error" />
        </SheetScroll>
      </SheetFrame>
    );
  };
}

export function ReaderSettingsSheet() {
  return () => {
    const pref = readerPrefs();
    const doc = transcriptDoc();
    const zhCount = doc.cues.filter((c) => (c.zh ?? "").trim()).length;
    return (
      <SheetFrame title="阅读设置" closeLabel="关闭阅读设置" onClose={closeTrSheet}>
        <SheetScroll testID="reader-sheet-scroll">
          <SheetLabel text="字幕样式" />
          <StepperRow
            testID="reader-font"
            label="字号"
            valueLabel={fontLabel(pref.fontSp)}
            onMinus={() => updateReaderPrefs({ fontSp: snapFont(pref.fontSp - 0.5) })}
            onPlus={() => updateReaderPrefs({ fontSp: snapFont(pref.fontSp + 0.5) })}
            minusDisabled={snapFont(pref.fontSp) <= 16}
            plusDisabled={snapFont(pref.fontSp) >= 28}
          />
          <StepperRow
            testID="reader-lead"
            label="行距"
            valueLabel={leadLabel(pref.lead)}
            onMinus={() => updateReaderPrefs({ lead: snapLead(pref.lead - 0.05) })}
            onPlus={() => updateReaderPrefs({ lead: snapLead(pref.lead + 0.05) })}
            minusDisabled={snapLead(pref.lead) <= 1.3}
            plusDisabled={snapLead(pref.lead) >= 1.65}
          />
          <StepperRow
            testID="reader-para"
            label="段间距"
            valueLabel={paraLabel(pref.paraDp)}
            onMinus={() => updateReaderPrefs({ paraDp: snapPara(pref.paraDp - 1) })}
            onPlus={() => updateReaderPrefs({ paraDp: snapPara(pref.paraDp + 1) })}
            minusDisabled={snapPara(pref.paraDp) <= 6}
            plusDisabled={snapPara(pref.paraDp) >= 36}
          />
          <SwitchRow
            testID="reader-bilingual"
            label="双语译文"
            value={pref.bilingual}
            onChange={(v) => updateReaderPrefs({ bilingual: v })}
          />
          <SheetRow
            testID="reader-tr-lang"
            label="译文排版"
            value={!pref.bilingual ? "先开双语译文" : pref.trLang === "zh" ? "仅译文" : "上下对照"}
            selected={pref.bilingual && pref.trLang === "zh"}
            disabled={!pref.bilingual}
            onPress={() => updateReaderPrefs({ trLang: pref.trLang === "zh" ? "en" : "zh" })}
          />
          <SwitchRow
            testID="reader-autoscroll"
            label="跟随播放自动滚动"
            value={pref.autoScroll}
            onChange={(v) => updateReaderPrefs({ autoScroll: v })}
          />
          <SwitchRow
            testID="reader-word-mode"
            label="逐词高亮"
            value={pref.wordMode}
            onChange={(v) => updateReaderPrefs({ wordMode: v })}
          />
          <SheetLabel text="译文" />
          <SheetRow
            testID="reader-translate"
            label={translateBusy() ? "翻译中…" : zhCount > 0 ? "重新翻译字幕" : "翻译字幕"}
            value={zhCount > 0 ? `${zhCount} 句译文` : "在线翻译"}
            disabled={translateBusy()}
            onPress={() => void translateAllCues()}
          />
          <InlineError text={transferError()} testID="reader-transfer-error" />
          <View style={{ height: 6 }} />
        </SheetScroll>
      </SheetFrame>
    );
  };
}

export function LineSheet() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const epId = currentEpisodeId();
    const idx = lineSheetIndex();
    const cue = idx >= 0 ? doc.cues[idx] : undefined;
    if (!cue) return <View />;
    const marked = isBookmarked(epId, cue.t);
    const quote = cue.en || cue.zh || "";
    const fullText = [cue.en.trim(), (cue.zh ?? "").trim()].filter(Boolean).join("\n");
    return (
      <SheetFrame title={`句子 ${clockLabel(cue.t)}`} closeLabel="关闭句子操作" onClose={closeTrSheet}>
        <SheetScroll testID="line-sheet-scroll">
          <View style={{ paddingHorizontal: 20, paddingBottom: 10 }}>
            <View style={{ borderRadius: 18, paddingHorizontal: 14, paddingVertical: 11, backgroundColor: alpha(p.ink, dark ? 0.06 : 0.04) }}>
              <Txt size={15} weight={600} color={p.ink} leading={22} numberOfLines={4}>
                {quote}
              </Txt>
              {cue.zh && cue.zh.trim() !== quote.trim() ? (
                <Txt size={12.5} weight={500} color={p.muted} leading={18} numberOfLines={3} style={{ marginTop: 4 }}>
                  {cue.zh}
                </Txt>
              ) : null}
            </View>
            <View style={{ flexDirection: "row", gap: 8, marginTop: 12, flexWrap: "wrap" }}>
              <ActionChip
                testID="line-jump"
                label="跳到这句"
                tone="accent"
                onPress={() => {
                  seekToTranscriptTime(cue.t);
                  closeTrSheet();
                }}
              />
              <ActionChip
                testID="line-repeat"
                label={repeatLoop() ? "停止复读" : "复读 3 遍"}
                onPress={() => {
                  if (repeatLoop()) stopRepeat();
                  else toggleRepeatAt(cue.t, cue.end > cue.t ? cue.end : cue.t + 2);
                  closeTrSheet();
                }}
              />
              <ActionChip
                testID="line-copy"
                label="复制句子"
                onPress={() => {
                  void copyTranscriptText("句子", fullText);
                  closeTrSheet();
                }}
              />
              <ActionChip
                testID="line-share"
                label="分享这句"
                onPress={() => {
                  const src = [meta.show, meta.title].filter(Boolean).join(" · ");
                  const body = [`“${quote}”`, (cue.zh ?? "").trim() !== quote.trim() ? cue.zh : "", src ? `—— ${src} ${clockLabel(cue.t)}` : ""]
                    .filter((s) => s && s.trim())
                    .join("\n");
                  closeTrSheet();
                  void shareTranscriptText(body, meta.title || "MyTranscript", "句子");
                }}
              />
              <ActionChip
                testID="line-excerpt"
                label="摘录这句"
                onPress={() => {
                  captureCurrentLineExcerpt(idx);
                  closeTrSheet();
                }}
              />
              <ActionChip
                testID="line-bookmark"
                label={marked ? "取消书签" : "收藏书签"}
                selected={marked}
                onPress={() => {
                  const added = toggleBookmark({
                    episodeId: epId,
                    startSec: cue.t,
                    quote,
                    zh: cue.zh ?? "",
                    source: meta.show || meta.title,
                  });
                  showToast(added ? "已加入书签" : "已取消书签");
                  closeTrSheet();
                }}
              />
              <ActionChip
                testID="line-note"
                label="记一条笔记"
                onPress={() => {
                  lineSheetNoteDraft.set("");
                  trSheet.set("note");
                }}
              />
            </View>
          </View>
        </SheetScroll>
      </SheetFrame>
    );
  };
}

export function LineNoteSheet() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const dark = luminance(p.bg) < 0.5;
    const doc = transcriptDoc();
    const meta = transcriptMeta();
    const idx = lineSheetIndex();
    const cue = idx >= 0 ? doc.cues[idx] : undefined;
    if (!cue) return <View />;
    const quote = cue.en || cue.zh || "";
    const save = () => {
      const body = lineSheetNoteDraft().trim();
      if (!body) {
        showToast("先写一句笔记");
        return;
      }
      addLocalNote({
        episodeId: currentEpisodeId(),
        episodeTitle: meta.title,
        show: meta.show,
        kind: "line",
        title: "句子笔记",
        body,
        quote,
        source: `${meta.show || meta.title} · ${clockLabel(cue.t)}`,
        startSec: cue.t,
      });
      showToast("已存为笔记");
      closeTrSheet();
    };
    return (
      <SheetFrame title="记一条笔记" closeLabel="关闭笔记" onClose={closeTrSheet}>
        <SheetScroll testID="note-sheet-scroll">
          <View style={{ paddingHorizontal: 20, paddingBottom: 10 }}>
            <Txt size={14} weight={600} color={p.ink} leading={21} numberOfLines={3}>
              {quote}
            </Txt>
            <View style={{ marginTop: 10, borderRadius: 18, paddingHorizontal: 14, paddingVertical: 10, backgroundColor: alpha(p.ink, dark ? 0.06 : 0.04) }}>
              <Input
                testID="note-input"
                value={lineSheetNoteDraft()}
                multiline
                placeholder="写一条笔记"
                onChange={(e: { value: string }) => lineSheetNoteDraft.set(e.value)}
                style={{
                  minHeight: 90,
                  color: p.ink,
                  placeholderColor: p.dim,
                  caretColor: p.accent,
                  fontSize: 15,
                  fontWeight: 500,
                  fontFamily: r.typography.ui,
                  backgroundColor: "transparent",
                } as any}
              />
            </View>
            <View
              role="button"
              accessibilityLabel="保存笔记"
              testID="note-save"
              onPress={save}
              style={{ height: 48, borderRadius: 24, marginTop: 12, alignItems: "center", justifyContent: "center", backgroundColor: p.accent, ...pressMotion(r) } as any}
              activeStyle={{ opacity: 0.82, transform: [{ scale: 0.98 }] } as any}
            >
              <Txt size={15} weight={700} color={p.on_accent}>
                保存笔记
              </Txt>
            </View>
          </View>
        </SheetScroll>
      </SheetFrame>
    );
  };
}

export function TranscriptPanelSheet() {
  return () => {
    const kind = trSheet();
    if (kind === "ask") return <AskSheetFrame />;
    if (kind === "ad") return <AdSheetFrame />;
    if (kind === "asr") return <AsrSheetFrame />;
    return <View />;
  };
}

function AskSheetFrame() {
  return () => (
    <SheetFrame title="本集问答" closeLabel="关闭本集问答" onClose={closeTrSheet}>
      <SheetScroll testID="ask-sheet-scroll">
        <AskPanel />
      </SheetScroll>
    </SheetFrame>
  );
}

function AdSheetFrame() {
  return () => (
    <SheetFrame title="广告区间" closeLabel="关闭广告区间" onClose={closeTrSheet}>
      <SheetScroll testID="ad-sheet-scroll">
        <AdPanel />
      </SheetScroll>
    </SheetFrame>
  );
}

function AsrSheetFrame() {
  return () => (
    <SheetFrame title="转写与导入" closeLabel="关闭转写" onClose={closeTrSheet}>
      <SheetScroll testID="asr-sheet-scroll">
        <AsrPanel />
      </SheetScroll>
    </SheetFrame>
  );
}
