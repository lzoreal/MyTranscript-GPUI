import { List, Scroll, View, effect, untracked } from "nsh";
import { Input } from "nsh/base";
import { CATEGORIES } from "../../data/content";
import type { RadioStation } from "../../data/radio";
import {
  collectRadioFacets,
  RADIO_GROUP_LABELS,
  RADIO_SORT_LABELS,
  type RadioFacetOption,
  type RadioGroupBy,
  type RadioSort,
} from "../../content/radio";
import {
  clearRadioFilters,
  favorites,
  filteredStations,
  history,
  navigateTab,
  openScreen,
  playback,
  playbackActive,
  playStation,
  radioCategory,
  radioCountry,
  radioFilterCount,
  radioFiltersOpen,
  radioGroup,
  radioLanguage,
  radioQuery,
  radioScope,
  radioSort,
  radioSync,
  radioTag,
  resolvedTheme,
  stationById,
  stations,
  syncRadioCatalog,
  togglePlayback,
  track,
} from "../../store";
import { Chip, Cover, HorizontalChips, Icon, IconButton, StationRow, Txt, pressMotion } from "../../ui";
import { countLabel, MeEntry, Notice, SectionLabel, Sheet, currentPlaybackError } from "./parts";
import { RadioNowPlayingPanel } from "./radio/RadioNowPlayingPanel";
import { runRadioNowPlayingSession } from "./radio/session";

// ---------- Derived rows ----------

type RadioRow =
  | { kind: "onair"; key: string; station: RadioStation }
  | { kind: "resume"; key: string; stations: RadioStation[] }
  | { kind: "group"; key: string; label: string; count: number }
  | { kind: "station"; key: string; station: RadioStation };

function groupKeyAndLabel(station: RadioStation, group: RadioGroupBy): { key: string; label: string } {
  if (group === "country") {
    const label = station.country || station.countryCode || "未知国家";
    return { key: `country:${station.countryCode || label}`, label };
  }
  if (group === "language") {
    const first = (station.language ?? "")
      .split(/[,，]/)
      .map((v) => v.trim().toLowerCase())
      .filter(Boolean)[0];
    return first ? { key: `language:${first}`, label: first } : { key: "language:__unknown", label: "未标注语言" };
  }
  const first = station.categories[0];
  return first ? { key: `category:${first}`, label: first } : { key: "category:__none", label: "未分类" };
}

function buildRadioRows(
  list: RadioStation[],
  group: RadioGroupBy,
  onAir: RadioStation | null,
  resume: RadioStation[],
): RadioRow[] {
  const rows: RadioRow[] = [];
  if (onAir) rows.push({ kind: "onair", key: "onair", station: onAir });
  if (resume.length > 0) rows.push({ kind: "resume", key: "resume", stations: resume });
  if (group === "none") {
    for (const station of list) rows.push({ kind: "station", key: `s:${station.id}`, station });
    return rows;
  }
  const order: string[] = [];
  const labels = new Map<string, string>();
  const buckets = new Map<string, RadioStation[]>();
  for (const station of list) {
    const { key, label } = groupKeyAndLabel(station, group);
    if (!buckets.has(key)) {
      order.push(key);
      labels.set(key, label);
      buckets.set(key, []);
    }
    buckets.get(key)!.push(station);
  }
  for (const key of order) {
    const items = buckets.get(key)!;
    rows.push({ kind: "group", key: `g:${key}`, label: labels.get(key) ?? key, count: items.length });
    for (const station of items) rows.push({ kind: "station", key: `s:${station.id}`, station });
  }
  return rows;
}

function resumeStations(onAirId: string | null): RadioStation[] {
  const seen = new Set<string>();
  const out: RadioStation[] = [];
  for (const id of [...favorites(), ...history()]) {
    if (seen.has(id) || id === onAirId) continue;
    seen.add(id);
    const s = stationById(id);
    if (s) out.push(s);
    if (out.length >= 8) break;
  }
  return out;
}

// ---------- Pieces ----------

function TopActions() {
  return () => {
    return (
      <View style={{ flexDirection: "row", alignItems: "center", paddingHorizontal: 16, height: 52, gap: 2 }}>
        <MeEntry onPress={() => navigateTab("me")} />
        <View style={{ flex: 1 }} />
        <IconButton icon="search" label="搜索" testID="android-radio-search-entry" size={38} iconSize={19} onPress={() => openScreen("android-search")} />
        <IconButton icon="settings" label="设置" testID="android-radio-settings" size={38} iconSize={19} onPress={() => openScreen("android-settings")} />
      </View>
    );
  };
}

function SyncButton() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const sync = radioSync();
    const busy = sync.status === "syncing";
    return (
      <View
        role="button"
        accessibilityLabel="同步电台目录"
        accessibilityState={{ disabled: busy }}
        testID="android-radio-sync"
        onPress={() => {
          if (!busy) void syncRadioCatalog();
        }}
        style={{
          height: 32,
          paddingHorizontal: 13,
          borderRadius: 999,
          backgroundColor: p.panel2,
          alignItems: "center",
          justifyContent: "center",
          ...pressMotion(r),
        } as any}
        activeStyle={{ opacity: 0.7 } as any}
      >
        <Txt size={12.5} weight={600} tone={busy ? "dim" : "soft"}>
          {busy ? "同步中" : "刷新"}
        </Txt>
      </View>
    );
  };
}

function CountText() {
  return () => {
    const list = filteredStations();
    const total = stations().length;
    const q = radioQuery().trim();
    return (
      <Txt size={12.5} tone="dim" testID="android-radio-count">
        {q ? `${q} · ` : ""}
        {countLabel(list.length)} / {countLabel(total)}
      </Txt>
    );
  };
}

function ScopeChip(props: { id: "all" | "favorites" | "history"; label: string }) {
  return () => {
    const active = radioScope() === props.id;
    return (
      <Chip
        label={props.label}
        selected={active}
        testID={`android-radio-scope-${props.id}`}
        onPress={() => radioScope.set(props.id)}
      />
    );
  };
}

function CategoryChip(props: { id: string; label: string }) {
  return () => {
    const active = radioCategory() === props.id;
    return (
      <Chip
        label={props.label}
        selected={active}
        testID={`android-radio-cat-${props.id}`}
        onPress={() => radioCategory.set(active ? "all" : props.id)}
      />
    );
  };
}

function FilterToggleChip() {
  return () => {
    const count = radioFilterCount();
    const open = radioFiltersOpen();
    return (
      <Chip
        label={count > 0 ? `筛选 · ${count}` : "筛选"}
        selected={open || count > 0}
        testID="android-radio-filter-toggle"
        onPress={() => radioFiltersOpen.set(!open)}
      />
    );
  };
}

function ActiveFilterRow() {
  return () => {
    const country = radioCountry();
    const language = radioLanguage();
    const tag = radioTag();
    if (country === "all" && language === "all" && tag === "all") return null;
    const r = resolvedTheme();
    const p = r.palette;
    const parts: string[] = [];
    if (country !== "all") parts.push(country);
    if (language !== "all") parts.push(language);
    if (tag !== "all") parts.push(tag);
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 8, paddingHorizontal: 16, paddingTop: 8 }}>
        <Txt size={12.5} tone="muted" numberOfLines={1} style={{ flex: 1 }}>
          {parts.join(" · ")}
        </Txt>
        <View
          role="button"
          accessibilityLabel="清除筛选"
          testID="android-radio-clear-inline"
          onPress={clearRadioFilters}
          style={{ paddingHorizontal: 10, height: 28, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
          activeStyle={{ opacity: 0.7 } as any}
        >
          <Txt size={12} weight={600} tone="accent">
            清除
          </Txt>
        </View>
      </View>
    );
  };
}

function SyncStatusLine() {
  return () => {
    const sync = radioSync();
    if (sync.status === "idle") return null;
    if (sync.status === "syncing") {
      return (
        <View style={{ paddingHorizontal: 16, paddingTop: 8 }}>
          <Notice testID="android-radio-sync-status" text="正在同步电台目录…" />
        </View>
      );
    }
    let text = "";
    if (sync.status === "up-to-date") text = "目录已是最新";
    else if (sync.status === "updated") text = sync.source === "delta" ? `已更新 · 增量 ${sync.appliedDeltas}` : "已更新 · 完整目录";
    else if (sync.status === "error") text = sync.error || "目录同步失败";
    if (!text) return null;
    return (
      <View style={{ paddingHorizontal: 16, paddingTop: 8 }}>
        <Notice
          testID="android-radio-sync-status"
          text={text}
          tone={sync.status === "error" ? "danger" : "muted"}
          actionLabel={sync.status === "error" ? "重试" : undefined}
          onAction={sync.status === "error" ? () => void syncRadioCatalog() : undefined}
        />
      </View>
    );
  };
}

function OnAirCard(props: { station: RadioStation }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const s = props.station;
    const playing = playbackActive();
    const err = currentPlaybackError();
    const loading = !err && playback().status === "loading";
    const stateLabel = err ? "播放失败" : loading ? "连接中…" : playing ? "正在播放" : "已暂停";
    const sub = err ?? [s.country || s.countryCode, s.tags].filter(Boolean).join(" · ");
    return (
      <View
        testID="android-radio-onair"
        style={{
          marginHorizontal: 16,
          marginTop: 6,
          marginBottom: 8,
          borderRadius: r.cardRadius,
          backgroundColor: p.panel2,
          padding: 14,
          flexDirection: "column",
          alignItems: "stretch",
          gap: 10,
        }}
      >
        <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
          <View
            role="button"
            accessibilityLabel={`打开正在播放 ${s.name}`}
            testID="android-radio-onair-open"
            onPress={() => openScreen("player")}
            style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 } as any}
          >
            <Cover title={s.name} artwork={s.favicon || undefined} size={54} radius={14} glyphSize={20} />
            <View style={{ flex: 1, gap: 3 }}>
              <Txt size={11.5} weight={700} color={err ? "#d64541" : p.accent} numberOfLines={1}>
                {stateLabel}
              </Txt>
              <Txt size={15.5} weight={700} numberOfLines={1}>
                {s.name}
              </Txt>
              <Txt size={12} tone={err ? "danger" : "muted"} numberOfLines={1}>
                {sub}
              </Txt>
            </View>
          </View>
          <View
            role="button"
            accessibilityLabel={err ? "重试播放" : playing || loading ? "暂停" : "继续播放"}
            testID="android-radio-onair-toggle"
            onPress={togglePlayback}
            style={{
              width: 42,
              height: 42,
              borderRadius: 21,
              backgroundColor: p.accent,
              alignItems: "center",
              justifyContent: "center",
              ...pressMotion(r),
            } as any}
            activeStyle={{ opacity: 0.8, transform: [{ scale: 0.95 }] } as any}
          >
            <Icon name={playing || loading ? "pause" : "play"} size={19} color={p.on_accent} />
          </View>
        </View>
        <RadioNowPlayingPanel station={s} />
      </View>
    );
  };
}

function ResumeShelf(props: { stations: RadioStation[] }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const playingId = track()?.stationId;
    const playing = playbackActive();
    return (
      <View style={{ marginTop: 4, marginBottom: 8 }}>
        <View style={{ flexDirection: "row", alignItems: "baseline", paddingHorizontal: 16, paddingBottom: 8 }}>
          <SectionLabel style={{ flex: 1 }}>继续收听</SectionLabel>
          <Txt size={12} tone="dim">
            {props.stations.length} 家
          </Txt>
        </View>
        <Scroll horizontal style={{ width: "100%" }} contentStyle={{ flexDirection: "row", gap: 12, paddingHorizontal: 16 } as any}>
          {props.stations.map((s) => {
            const active = playingId === s.id && playing;
            return (
              <View
                role="button"
                accessibilityLabel={`播放 ${s.name}`}
                testID={`android-radio-resume-${s.id}`}
                onPress={() => playStation(s, props.stations, { openPlayer: true })}
                style={{ width: 92, gap: 6, ...pressMotion(r) } as any}
                activeStyle={{ opacity: 0.72 } as any}
              >
                <Cover title={s.name} artwork={s.favicon || undefined} size={84} radius={20} glyphSize={26} tone={active ? p.accent : undefined} />
                <Txt size={12.5} weight={active ? 700 : 500} tone={active ? "accent" : "soft"} numberOfLines={1}>
                  {s.name}
                </Txt>
              </View>
            );
          })}
        </Scroll>
      </View>
    );
  };
}

function FacetRow(props: {
  title: string;
  options: RadioFacetOption[];
  selected: () => string;
  onSelect: (value: string) => void;
  testPrefix: string;
}) {
  return () => {
    const current = props.selected();
    return (
      <View style={{ gap: 8 }}>
        <SectionLabel style={{ paddingHorizontal: 16 }}>{props.title}</SectionLabel>
        <Scroll horizontal style={{ width: "100%" }} contentStyle={{ flexDirection: "row", gap: 8, paddingHorizontal: 16 } as any}>
          <Chip
            label="全部"
            selected={current === "all"}
            testID={`${props.testPrefix}-all`}
            onPress={() => props.onSelect("all")}
          />
          {props.options.map((opt) => (
            <Chip
              label={`${opt.label} ${opt.count}`}
              selected={current.toLowerCase() === opt.value.toLowerCase()}
              testID={`${props.testPrefix}-${encodeURIComponent(opt.value)}`}
              onPress={() => props.onSelect(opt.value)}
            />
          ))}
        </Scroll>
      </View>
    );
  };
}

function SortChip(props: { id: RadioSort; label: string }) {
  return () => (
    <Chip
      label={props.label}
      selected={radioSort() === props.id}
      testID={`android-radio-sort-${props.id}`}
      onPress={() => radioSort.set(props.id)}
    />
  );
}

function GroupChip(props: { id: RadioGroupBy; label: string }) {
  return () => (
    <Chip
      label={props.label}
      selected={radioGroup() === props.id}
      testID={`android-radio-group-${props.id}`}
      onPress={() => radioGroup.set(props.id)}
    />
  );
}

function RadioFilterSheet() {
  return () => {
    const open = radioFiltersOpen();
    const facets = collectRadioFacets(stations());
    const count = radioFilterCount();
    return (
      <Sheet open={open} title="筛选" onClose={() => radioFiltersOpen.set(false)}>
        <Scroll style={{ maxHeight: 460 }} contentStyle={{ gap: 16, paddingTop: 6, paddingBottom: 12 }}>
          <FacetRow
            title="国家 / 地区"
            options={facets.countries}
            selected={() => radioCountry()}
            onSelect={(v) => radioCountry.set(v)}
            testPrefix="android-radio-country"
          />
          <FacetRow
            title="语言"
            options={facets.languages}
            selected={() => radioLanguage()}
            onSelect={(v) => radioLanguage.set(v)}
            testPrefix="android-radio-language"
          />
          <FacetRow
            title="标签"
            options={facets.tags}
            selected={() => radioTag()}
            onSelect={(v) => radioTag.set(v)}
            testPrefix="android-radio-tag"
          />
          <View style={{ gap: 8 }}>
            <SectionLabel style={{ paddingHorizontal: 16 }}>排序</SectionLabel>
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, paddingHorizontal: 16 }}>
              {RADIO_SORT_LABELS.map((item) => (
                <SortChip id={item.id} label={item.label} />
              ))}
            </View>
          </View>
          <View style={{ gap: 8 }}>
            <SectionLabel style={{ paddingHorizontal: 16 }}>分组</SectionLabel>
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, paddingHorizontal: 16 }}>
              {RADIO_GROUP_LABELS.map((item) => (
                <GroupChip id={item.id} label={item.label} />
              ))}
            </View>
          </View>
          {count > 0 ? (
            <View style={{ paddingHorizontal: 16, flexDirection: "row", gap: 8 }}>
              <Chip label="清除筛选" testID="android-radio-reset-filters" onPress={clearRadioFilters} />
            </View>
          ) : null}
        </Scroll>
      </Sheet>
    );
  };
}

function RadioResults() {
  return () => {
    const list = filteredStations();
    const group = radioGroup();
    const onAirId = track()?.stationId ?? null;
    const onAirStation = onAirId ? stationById(onAirId) ?? null : null;
    const filtering =
      radioCategory() !== "all" ||
      radioQuery().trim().length > 0 ||
      radioCountry() !== "all" ||
      radioLanguage() !== "all" ||
      radioTag() !== "all" ||
      radioScope() !== "all";
    const resume = filtering ? [] : resumeStations(onAirId);
    const rows = buildRadioRows(list, group, onAirStation, resume);
    const sync = radioSync();
    const loading = sync.status === "syncing";
    return (
      <List
        testID="android-radio-list"
        style={{ flex: 1, width: "100%" }}
        each={rows}
        keyExtractor={(row) => row.key}
        estimatedItemSize={64}
        refreshing={loading}
        onRefresh={() => {
          if (!loading) void syncRadioCatalog();
        }}
        contentStyle={{ paddingTop: 2, paddingBottom: 176 }}
        empty={
          <View style={{ paddingVertical: 56, paddingHorizontal: 24, alignItems: "center", gap: 14 }}>
            <Txt size={15.5} weight={600} tone="soft">
              {stations().length === 0 ? (loading ? "正在加载电台目录…" : "暂无电台") : "没有匹配的电台"}
            </Txt>
            {stations().length > 0 && filtering ? (
              <Chip label="清除筛选" testID="android-radio-clear-filter" onPress={clearRadioFilters} />
            ) : null}
            {stations().length === 0 && !loading ? (
              <Chip label="刷新目录" testID="android-radio-retry-empty" onPress={() => void syncRadioCatalog()} />
            ) : null}
          </View>
        }
      >
        {(item: () => RadioRow) => {
          const row = item();
          if (row.kind === "onair") return <OnAirCard station={row.station} />;
          if (row.kind === "resume") return <ResumeShelf stations={row.stations} />;
          if (row.kind === "group") {
            return (
              <View testID={`android-radio-group-${row.key}`} style={{ flexDirection: "row", alignItems: "baseline", gap: 8, paddingHorizontal: 16, paddingTop: 14, paddingBottom: 2 }}>
                <Txt font="title" size={16} weight={700}>
                  {row.label}
                </Txt>
                <Txt size={12} tone="dim">
                  {row.count}
                </Txt>
              </View>
            );
          }
          const s = row.station;
          return (
            <View style={{ paddingHorizontal: 16 }}>
              <StationRow station={s} testID={`android-radio-row-${s.id}`} onPlay={(st) => playStation(st, list, { openPlayer: true })} />
            </View>
          );
        }}
      </List>
    );
  };
}

export function AndroidRadioPage() {
  effect(() => {
    queueMicrotask(() => {
      if (radioFiltersOpen()) radioFiltersOpen.set(false);
    });
    return () => {
      // Filters persist as preferences, but the modal sheet itself must not survive navigation.
      if (radioFiltersOpen()) radioFiltersOpen.set(false);
    };
  });

  effect(() => {
    const t = track();
    const radioId = t?.kind === "radio" ? t.stationId ?? null : null;
    const live = playbackActive();
    const station = radioId ? stationById(radioId) ?? null : null;
    return untracked(() => runRadioNowPlayingSession(station, live));
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View testID="android-radio-page" style={{ flex: 1, backgroundColor: p.bg }}>
        <TopActions />
        <View style={{ paddingHorizontal: 16, gap: 10 }}>
          <Input
            testID="android-radio-search"
            value={radioQuery()}
            placeholder="搜索电台、国家、语言、标签"
            onChange={(e: { value: string }) => radioQuery.set(e.value)}
            style={{
              height: 44,
              paddingHorizontal: 16,
              borderRadius: 999,
              backgroundColor: p.panel2,
              color: p.ink,
              placeholderColor: p.dim,
              caretColor: p.accent,
              fontSize: 15,
              fontFamily: r.typography.ui,
            }}
          />
          <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 8 }}>
            <CountText />
            <SyncButton />
          </View>
        </View>

        <View style={{ marginTop: 10 }}>
          <HorizontalChips>
            <ScopeChip id="all" label="全部" />
            <ScopeChip id="favorites" label={`收藏 ${favorites().length}`} />
            <ScopeChip id="history" label={`最近 ${history().length}`} />
            <FilterToggleChip />
          </HorizontalChips>
        </View>
        <View style={{ marginTop: 8 }}>
          <HorizontalChips>
            <CategoryChip id="all" label="全部分类" />
            {CATEGORIES.map((c) => (
              <CategoryChip id={c.id} label={c.label} />
            ))}
          </HorizontalChips>
        </View>
        <ActiveFilterRow />
        <SyncStatusLine />

        <View style={{ flex: 1, marginTop: 6 }}>
          <RadioResults />
        </View>
        <RadioFilterSheet />
      </View>
    );
  };
}
