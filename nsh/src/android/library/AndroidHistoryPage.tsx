// Android-first listening history: episode resume timeline + radio station history.

import { View, effect, signal } from "nsh";
import { goBack, history as radioStationHistory, playStation, resolvedTheme, showToast, stationById, stations } from "../../store";
import { Chip, Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, EpisodeCover, IconAction, ProgressLine, SectionTitle } from "./ui";
import {
  clearHistory,
  clearRadioHistory,
  findEpisodeRef,
  formatDate,
  formatDuration,
  historyTimeline,
  openEpisode,
  playEpisodeRef,
  removeHistoryEntry,
  removeRadioHistory,
} from "./state";

const historyTab = signal<"episodes" | "radio">("episodes");
const confirmClear = signal(false);
const confirmClearRadio = signal(false);

function selectHistoryTab(tab: "episodes" | "radio"): void {
  historyTab.set(tab);
  confirmClear.set(false);
  confirmClearRadio.set(false);
}

function EpisodeHistory() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const entries = historyTimeline();
    const confirming = confirmClear();
    if (entries.length === 0) {
      return (
        <EmptyState
          testID="history-empty"
          title="还没有收听历史"
          actionLabel="返回"
          onAction={goBack}
        />
      );
    }
    return (
      <View style={{ gap: 4 }}>
        <SectionTitle
          title={`${entries.length} 条记录`}
          trailing={
            confirming ? (
              <View style={{ flexDirection: "row", gap: 8 }}>
                <ActionPill label="取消" small testID="history-clear-cancel" onPress={() => confirmClear.set(false)} />
                <ActionPill
                  label="确认清空"
                  small
                  primary
                  testID="history-clear-confirm"
                  onPress={() => {
                    clearHistory();
                    confirmClear.set(false);
                  }}
                />
              </View>
            ) : (
              <ActionPill label="清空" small testID="history-clear" onPress={() => confirmClear.set(true)} />
            )
          }
        />
        {entries.map((entry) => {
          const ref = findEpisodeRef(entry.subId, entry.guid);
          const partial = !entry.finished && entry.positionSec > 2;
          const pct = entry.durationSec > 0 ? entry.positionSec / entry.durationSec : 0;
          return (
            <View testID={`history-entry-${entry.key}`} style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 10 }}>
              <View
                role="button"
                accessibilityLabel={`打开单集 ${entry.title}`}
                onPress={() => {
                  if (ref) openEpisode(ref.sub.id, ref.item.guid);
                  else showToast("该单集已不在当前订阅");
                }}
                style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 }}
              >
                {ref ? (
                  <EpisodeCover title={entry.title} artwork={ref.item.imageUrl || ref.sub.imageUrl} toneId={entry.subId} size={50} radius={13} />
                ) : (
                  <View style={{ width: 50, height: 50, borderRadius: 13, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
                    <Txt size={14} weight={700} tone="dim">
                      集
                    </Txt>
                  </View>
                )}
                <View style={{ flex: 1, gap: 3 }}>
                  <Txt size={14.5} weight={600} numberOfLines={2}>
                    {entry.title}
                  </Txt>
                  <Txt size={12} tone={entry.finished ? "dim" : "muted"} numberOfLines={1}>
                    {`${entry.show || ref?.sub.title || "未知节目"} · ${
                      entry.finished
                        ? "已听完"
                        : partial
                          ? `听到 ${formatDuration(entry.positionSec)}${entry.durationSec > 0 ? ` / ${formatDuration(entry.durationSec)}` : ""}`
                          : entry.listenedSeconds > 0
                            ? `已听 ${formatDuration(entry.listenedSeconds)}`
                            : "已播放"
                    }${entry.dateLabel ? ` · ${entry.dateLabel}` : ""}`}
                  </Txt>
                  {partial && entry.durationSec > 0 ? <ProgressLine value={pct} /> : null}
                </View>
              </View>
              {ref ? (
                <IconAction
                  icon="play"
                  label={entry.finished ? `重播 ${entry.title}` : `继续播放 ${entry.title}`}
                  testID={`history-play-${entry.key}`}
                  color={p.accent}
                  onPress={() => playEpisodeRef(ref, { openPlayer: true, startAt: entry.finished ? 0 : entry.positionSec > 2 ? entry.positionSec : undefined, fromStart: entry.finished })}
                />
              ) : null}
              <IconAction
                icon="close"
                label={`删除记录 ${entry.title}`}
                testID={`history-remove-${entry.key}`}
                onPress={() => removeHistoryEntry(entry)}
              />
            </View>
          );
        })}
      </View>
    );
  };
}

function RadioHistory() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ids = radioStationHistory();
    const list = ids.map((id) => stationById(id)).filter(Boolean) as ReturnType<typeof stations>;
    const confirmingRadio = confirmClearRadio();
    if (list.length === 0) {
      return <EmptyState testID="history-radio-empty" title="还没有电台收听历史" />;
    }
    return (
      <View style={{ gap: 2 }}>
        <SectionTitle
          title={`${list.length} 个电台`}
          trailing={
            confirmingRadio ? (
              <View style={{ flexDirection: "row", gap: 8 }}>
                <ActionPill label="取消" small testID="history-radio-clear-cancel" onPress={() => confirmClearRadio.set(false)} />
                <ActionPill
                  label="确认清空"
                  small
                  primary
                  testID="history-radio-clear-confirm"
                  onPress={() => {
                    clearRadioHistory();
                    confirmClearRadio.set(false);
                  }}
                />
              </View>
            ) : (
              <ActionPill label="清空" small testID="history-radio-clear" onPress={() => confirmClearRadio.set(true)} />
            )
          }
        />
        {list.map((s) => (
          <View style={{ flexDirection: "row", alignItems: "center", gap: 10, paddingVertical: 8 }}>
            <View
              role="button"
              accessibilityLabel={`播放 ${s.name}`}
              onPress={() => playStation(s, list, { openPlayer: true })}
              style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 }}
            >
              <EpisodeCover title={s.name} artwork={s.favicon} toneId={s.id} size={46} radius={12} />
              <View style={{ flex: 1, gap: 2 }}>
                <Txt size={14.5} weight={600} numberOfLines={1}>
                  {s.name}
                </Txt>
                <Txt size={12} tone="dim" numberOfLines={1}>
                  {[s.country || s.countryCode, s.tags].filter(Boolean).join(" · ")}
                </Txt>
              </View>
            </View>
            <IconAction icon="close" label={`从历史移除 ${s.name}`} testID={`history-radio-remove-${s.id}`} onPress={() => removeRadioHistory(s.id)} />
          </View>
        ))}
      </View>
    );
  };
}

export function AndroidHistoryPage() {
  effect(() => {
    queueMicrotask(() => {
      historyTab.set("episodes");
      confirmClear.set(false);
      confirmClearRadio.set(false);
    });
  });
  return () => {
    const tab = historyTab();
    return (
      <AndroidPage title="收听历史" testID="android-history-page">
        <View style={{ flexDirection: "row", gap: 8 }}>
          <Chip label="单集" selected={tab === "episodes"} testID="history-tab-episodes" onPress={() => selectHistoryTab("episodes")} />
          <Chip label="电台" selected={tab === "radio"} testID="history-tab-radio" onPress={() => selectHistoryTab("radio")} />
        </View>
        {tab === "episodes" ? <EpisodeHistory /> : <RadioHistory />}
      </AndroidPage>
    );
  };
}

