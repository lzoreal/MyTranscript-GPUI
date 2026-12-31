import { Scroll, View } from "nsh";
import { goBack, playback, podcastSubscriptions, resolvedTheme, track } from "../store";
import { Chip, ScreenHeader, Txt, pressMotion } from "../ui";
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
} from "../ai/rules";
import { commitRules, ruleEntries } from "../ai/rules_state";
import { isSampleEpisode } from "../ai/library";
import { transcriptDoc, transcriptMeta } from "../ai/state";
import type { PodcastSubscription } from "../content/podcast";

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
  if (cur && cur.kind === "podcast") progress[cur.id] = playback().current;
  const indexed = new Set<string>();
  const meta = transcriptMeta();
  if (transcriptDoc().cues.length > 0 && !isSampleEpisode(meta)) {
    for (const ep of eps) {
      if (ep.title === meta.title) indexed.add(ep.id);
    }
  }
  return {
    today: utc8Stamp(Date.now()),
    progress,
    favorites: new Set<string>(),
    downloaded: new Set<string>(),
    indexed,
    subscribed_shows: new Set<string>(subs.map((s) => s.id)),
  };
}

export function RulesPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const entries = ruleEntries();
    const eps = episodesFromSubs(podcastSubscriptions());
    const ctx = ruleCtx(eps);
    const titleOf = (id: string) => eps.find((e) => e.id === id)?.title ?? id;
    const activeIndex = entries.findIndex((e) => e.enabled);

    return (
      <View style={{ flex: 1, backgroundColor: p.bg }}>
        <ScreenHeader title="智能规则" onBack={goBack} />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 760, alignSelf: "center", paddingHorizontal: 20, paddingTop: 8, paddingBottom: 150, gap: 18 }}>
            <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 10 }}>
              <Txt size={12.5} tone="muted">靠前的启用规则优先生效</Txt>
              <View
                role="button"
                accessibilityLabel="新建规则"
                testID="rules-add"
                onPress={() => commitRules(addRuleEntry(entries))}
                style={{ height: 32, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
              >
                <Txt size={12.5} weight={600} color={p.on_accent}>新建规则</Txt>
              </View>
            </View>

            {eps.length === 0 ? <Txt size={13} tone="dim" testID="rules-no-episodes">还没有可应用的节目，订阅播客后生效</Txt> : null}

            {entries.length === 0 ? <Txt size={13.5} tone="muted" testID="rules-empty">还没有规则</Txt> : null}

            {entries.map((entry, i) => {
              const rule = entry.rule;
              const results = entry.enabled ? applyRule(rule, eps, ctx) : [];
              const isActive = i === activeIndex;
              return (
                <View testID={`rule-row-${i}`} style={{ gap: 8, paddingVertical: 4 }}>
                  <View style={{ flexDirection: "row", alignItems: "center", gap: 10, flexWrap: "wrap" }}>
                    <Txt size={15.5} weight={700} testID={`rule-name-${i}`}>{rule.name}</Txt>
                    {isActive ? <Txt size={11.5} tone="accent" testID={`rule-active-${i}`}>当前生效</Txt> : null}
                    <View style={{ flex: 1 }} />
                    <Chip label={entry.enabled ? "已启用" : "已停用"} selected={entry.enabled} testID={`rule-toggle-${i}`} onPress={() => commitRules(toggleRuleAt(entries, i))} />
                    <SmallBtn r={r} p={p} label="↑" a11y={`上移 ${rule.name}`} testID={`rule-up-${i}`} dim={i === 0} onPress={() => commitRules(moveRuleAt(entries, i, -1))} />
                    <SmallBtn r={r} p={p} label="↓" a11y={`下移 ${rule.name}`} testID={`rule-down-${i}`} dim={i === entries.length - 1} onPress={() => commitRules(moveRuleAt(entries, i, 1))} />
                    <SmallBtn r={r} p={p} label="删除" a11y={`删除 ${rule.name}`} testID={`rule-delete-${i}`} onPress={() => commitRules(removeRuleAt(entries, i))} />
                  </View>
                  <Txt size={12.5} tone="dim" testID={`rule-summary-${i}`}>{ruleSummary(rule)}</Txt>
                  <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
                    <Chip label={statusLabel(rule.status)} testID={`rule-status-${i}`} onPress={() => commitRules(patchRuleAt(entries, i, (x) => { x.status = nextStatus(x.status); }))} />
                    <Chip label={sortLabel(rule.sort)} testID={`rule-sort-${i}`} onPress={() => commitRules(patchRuleAt(entries, i, (x) => { x.sort = nextSort(x.sort); }))} />
                    <Chip label={rule.days === 0 ? "不限时间" : `近 ${rule.days} 天`} testID={`rule-days-${i}`} onPress={() => commitRules(patchRuleAt(entries, i, (x) => cycleDays(x)))} />
                    <Chip label={rule.min_min === 0 && rule.max_min === 0 ? "不限时长" : rule.min_min === 0 ? `≤${rule.max_min} 分钟` : rule.max_min === 0 ? `≥${rule.min_min} 分钟` : `${rule.min_min}–${rule.max_min} 分钟`} testID={`rule-len-${i}`} onPress={() => commitRules(patchRuleAt(entries, i, (x) => cycleLen(x)))} />
                    <Chip label={rule.limit > 0 ? `最多 ${rule.limit} 集` : "不限集数"} testID={`rule-limit-${i}`} onPress={() => commitRules(patchRuleAt(entries, i, (x) => cycleLimit(x)))} />
                  </View>
                  {entry.enabled ? (
                    <View style={{ gap: 4 }}>
                      <Txt size={12.5} tone={results.length > 0 ? "accent" : "dim"} testID={`rule-applied-${i}`}>{`命中 ${results.length} 集`}</Txt>
                      {results.slice(0, 3).map((id, j) => (
                        <Txt size={13.5} tone="soft" testID={`rule-result-${i}-${j}`}>{`${j + 1}. ${titleOf(id)}`}</Txt>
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
      </View>
    );
  };
}

function SmallBtn(props: { r: any; p: any; label: string; a11y: string; testID: string; dim?: boolean; onPress: () => void }) {
  return (
    <View
      role="button"
      accessibilityLabel={props.a11y}
      testID={props.testID}
      onPress={props.onPress}
      style={{ height: 28, paddingHorizontal: 10, borderRadius: 999, backgroundColor: props.p.panel2, alignItems: "center", justifyContent: "center", opacity: props.dim ? 0.45 : 1, ...pressMotion(props.r) } as any}
    >
      <Txt size={12} weight={600} tone="soft">{props.label}</Txt>
    </View>
  );
}
