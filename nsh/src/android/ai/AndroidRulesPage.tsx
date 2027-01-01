// Android 原生智能规则页：列表、启停、排序、条件轮换与删除确认。
// 规则判定与持久化复用 src/ai/rules.ts 与 src/ai/rules_state.ts。
import { Scroll, View, effect, signal } from "nsh";
import { goBack, playback, podcastSubscriptions, resolvedTheme, track } from "../../store";
import { ScreenHeader, Txt, pressMotion } from "../../ui";
import {
  applyRule,
  cycleDays,
  cycleLen,
  cycleLimit,
  moveRuleAt,
  addRuleEntry,
  nextSort,
  nextStatus,
  patchRuleAt,
  removeRuleAt,
  ruleSummary,
  sortLabel,
  statusLabel,
  toggleRuleAt,
  type RuleCtx,
  type RuleEpisode,
} from "../../ai/rules";
import { commitRules, ruleEntries } from "../../ai/rules_state";
import { isSampleEpisode } from "../../ai/library";
import { transcriptDoc, transcriptMeta } from "../../ai/state";
import type { PodcastSubscription } from "../../content/podcast";
import { downloads, ensureLibraryBoot, episodeFavorites, localHistoryEntries } from "../library/state";
import { ActionChip } from "../transcript/AndroidUi";
import { ConfirmDialog, PillButton } from "../settings/parts";

const pendingDelete = signal<number | null>(null);

function utc8Stamp(ms: number | null): [number, number, number] {
  if (!ms || !Number.isFinite(ms)) return [0, 0, 0];
  const d = new Date(ms + 8 * 3600 * 1000);
  return [d.getUTCFullYear(), d.getUTCMonth() + 1, d.getUTCDate()];
}

function episodesFromSubs(subs: PodcastSubscription[]): RuleEpisode[] {
  const out: RuleEpisode[] = [];
  for (const sub of subs) {
    for (const item of sub.items) {
      if (!(item.audioUrl || item.videoUrl)) continue;
      out.push({
        id: `episode:${sub.id}:${item.guid}`,
        slug: sub.id,
        title: item.title,
        desc: item.description || "",
        seconds: item.durationSec || 0,
        stamp: utc8Stamp(item.pubDateMillis),
        audio_url: item.audioUrl ?? "",
      });
    }
  }
  return out;
}

function ruleCtx(eps: RuleEpisode[]): RuleCtx {
  const subs = podcastSubscriptions();
  const cur = track();
  const progress: Record<string, number> = {};
  for (const rec of localHistoryEntries()) {
    if (!rec) continue;
    const id = `episode:${rec.subId}:${rec.guid}`;
    const pos = rec.finished ? Math.max(rec.positionSec, rec.durationSec || rec.positionSec) : rec.positionSec;
    if (pos > 0) progress[id] = Math.max(progress[id] ?? 0, pos);
  }
  if (cur && cur.kind === "podcast") progress[cur.id] = Math.max(progress[cur.id] ?? 0, playback().current);
  const favorites = new Set<string>();
  for (const f of episodeFavorites()) favorites.add(`episode:${f.subId}:${f.guid}`);
  const downloaded = new Set<string>();
  const indexed = new Set<string>();
  for (const d of downloads()) {
    if (d.status !== "done") continue;
    const id = `episode:${d.subId}:${d.guid}`;
    downloaded.add(id);
    if (d.transcriptSaved) indexed.add(id);
  }
  const meta = transcriptMeta();
  if (transcriptDoc().cues.length > 0 && !isSampleEpisode(meta)) {
    for (const ep of eps) {
      if (ep.title === meta.title) indexed.add(ep.id);
    }
  }
  return {
    today: utc8Stamp(Date.now()),
    progress,
    favorites,
    downloaded,
    indexed,
    subscribed_shows: new Set(subs.map((s) => s.id)),
  };
}

export function AndroidRulesPage() {
  void ensureLibraryBoot();
  effect(() => {
    queueMicrotask(() => pendingDelete.set(null));
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const entries = ruleEntries();
    const eps = episodesFromSubs(podcastSubscriptions());
    const ctx = ruleCtx(eps);
    const titleOf = (id: string) => eps.find((e) => e.id === id)?.title ?? id;
    const activeIndex = entries.findIndex((e) => e.enabled);
    const pending = pendingDelete();
    const pendingEntry = pending !== null ? entries[pending] : undefined;

    return (
      <View style={{ flex: 1, backgroundColor: p.bg, position: "relative" }} testID="android-rules-page">
        <ScreenHeader title="智能规则" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 4, paddingBottom: 150, gap: 18 }}>
            <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 10 }}>
              <Txt size={12.5} tone="muted" style={{ flex: 1 }}>靠前的启用规则优先生效</Txt>
              <PillButton label="新建规则" primary testID="rules-add" onPress={() => commitRules(addRuleEntry(entries))} />
            </View>

            {eps.length === 0 ? <Txt size={13} tone="dim" testID="rules-no-episodes">还没有可应用的节目，订阅播客后生效</Txt> : null}

            {entries.length === 0 ? <Txt size={13.5} tone="muted" testID="rules-empty">还没有规则</Txt> : null}

            {entries.map((entry, i) => {
              const rule = entry.rule;
              const results = entry.enabled ? applyRule(rule, eps, ctx) : [];
              const isActive = i === activeIndex;
              return (
                <View testID={`rule-row-${i}`} style={{ gap: 8, paddingVertical: 2 }}>
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
                    <Txt size={16} weight={700} style={{ flex: 1 }} numberOfLines={1} testID={`rule-name-${i}`}>{rule.name}</Txt>
                    {isActive ? <Txt size={11.5} weight={600} tone="accent" testID={`rule-active-${i}`}>当前生效</Txt> : null}
                    <ActionChip
                      label={entry.enabled ? "已启用" : "已停用"}
                      selected={entry.enabled}
                      testID={`rule-toggle-${i}`}
                      height={32}
                      onPress={() => commitRules(toggleRuleAt(entries, i))}
                    />
                  </View>
                  <Txt size={12.5} tone="dim" testID={`rule-summary-${i}`}>{ruleSummary(rule)}</Txt>
                  <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                    <ActionChip
                      label={statusLabel(rule.status)}
                      testID={`rule-status-${i}`}
                      height={32}
                      onPress={() => commitRules(patchRuleAt(entries, i, (x) => { x.status = nextStatus(x.status); }))}
                    />
                    <ActionChip
                      label={sortLabel(rule.sort)}
                      testID={`rule-sort-${i}`}
                      height={32}
                      onPress={() => commitRules(patchRuleAt(entries, i, (x) => { x.sort = nextSort(x.sort); }))}
                    />
                    <ActionChip
                      label={rule.days === 0 ? "不限时间" : `近 ${rule.days} 天`}
                      testID={`rule-days-${i}`}
                      height={32}
                      onPress={() => commitRules(patchRuleAt(entries, i, (x) => cycleDays(x)))}
                    />
                    <ActionChip
                      label={
                        rule.min_min === 0 && rule.max_min === 0
                          ? "不限时长"
                          : rule.min_min === 0
                            ? `≤${rule.max_min} 分钟`
                            : rule.max_min === 0
                              ? `≥${rule.min_min} 分钟`
                              : `${rule.min_min}–${rule.max_min} 分钟`
                      }
                      testID={`rule-len-${i}`}
                      height={32}
                      onPress={() => commitRules(patchRuleAt(entries, i, (x) => cycleLen(x)))}
                    />
                    <ActionChip
                      label={rule.limit > 0 ? `最多 ${rule.limit} 集` : "不限集数"}
                      testID={`rule-limit-${i}`}
                      height={32}
                      onPress={() => commitRules(patchRuleAt(entries, i, (x) => cycleLimit(x)))}
                    />
                  </View>
                  <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                    <RuleAction r={r} p={p} label="上移" a11y={`上移 ${rule.name}`} testID={`rule-up-${i}`} dim={i === 0} onPress={() => commitRules(moveRuleAt(entries, i, -1))} />
                    <RuleAction r={r} p={p} label="下移" a11y={`下移 ${rule.name}`} testID={`rule-down-${i}`} dim={i === entries.length - 1} onPress={() => commitRules(moveRuleAt(entries, i, 1))} />
                    <RuleAction r={r} p={p} label="删除" a11y={`删除 ${rule.name}`} testID={`rule-delete-${i}`} onPress={() => pendingDelete.set(i)} />
                  </View>
                  {entry.enabled ? (
                    <View style={{ gap: 4 }}>
                      <Txt size={12.5} weight={500} tone={results.length > 0 ? "accent" : "dim"} testID={`rule-applied-${i}`}>{`命中 ${results.length} 集`}</Txt>
                      {results.slice(0, 3).map((id, j) => (
                        <Txt size={13.5} tone="soft" numberOfLines={1} testID={`rule-result-${i}-${j}`}>{`${j + 1}. ${titleOf(id)}`}</Txt>
                      ))}
                    </View>
                  ) : (
                    <Txt size={12.5} tone="dim" testID={`rule-off-${i}`}>未启用</Txt>
                  )}
                </View>
              );
            })}
          </View>
        </Scroll>

        {pendingEntry ? (
          <ConfirmDialog
            testID="rule-delete-dialog"
            title={`删除「${pendingEntry.rule.name}」`}
            message="该规则将从列表中移除。"
            confirmLabel="删除"
            danger
            onCancel={() => pendingDelete.set(null)}
            onConfirm={() => {
              const idx = pendingDelete();
              if (idx !== null) commitRules(removeRuleAt(ruleEntries(), idx));
              pendingDelete.set(null);
            }}
          />
        ) : null}
      </View>
    );
  };
}

function RuleAction(props: { r: any; p: any; label: string; a11y: string; testID: string; dim?: boolean; onPress: () => void }) {
  return (
    <View
      role="button"
      accessibilityLabel={props.a11y}
      testID={props.testID}
      onPress={props.onPress}
      style={
        {
          height: 32,
          paddingHorizontal: 12,
          borderRadius: 999,
          backgroundColor: props.p.panel2,
          alignItems: "center",
          justifyContent: "center",
          opacity: props.dim ? 0.4 : 1,
          ...pressMotion(props.r),
        } as any
      }
    >
      <Txt size={12.5} weight={600} tone="soft">{props.label}</Txt>
    </View>
  );
}
