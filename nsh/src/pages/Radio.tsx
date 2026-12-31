import { List, Scroll, View } from "nsh";
import { Input } from "nsh/base";
import { CATEGORIES } from "../data/content";
import type { RadioStation } from "../data/radio";
import {
  collectRadioFacets,
  RADIO_GROUP_LABELS,
  RADIO_SORT_LABELS,
  type RadioFacetOption,
  type RadioGroupBy,
  type RadioSort,
} from "../content/radio";
import {
  clearRadioFilters,
  favorites,
  filteredStations,
  history,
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
  stations,
  syncRadioCatalog,
} from "../store";
import { Chip, HorizontalChips, StationRow, Txt } from "../ui";

function RadioCount() {
  return () => {
    const list = filteredStations();
    return (
      <Txt size={13} tone="muted" testID="radio-count">
        {list.length} / {stations().length} 个
      </Txt>
    );
  };
}

function RadioSyncControl() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const sync = radioSync();
    const busy = sync.status === "syncing";
    let status = "";
    if (sync.status === "up-to-date") status = "已是最新";
    else if (sync.status === "updated") status = sync.source === "delta" ? `已更新 · 增量 ${sync.appliedDeltas}` : "已更新 · 完整目录";
    else if (sync.status === "error") status = sync.error || "同步失败";
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
        {status ? (
          <Txt size={12} tone={sync.status === "error" ? "danger" : "muted"} numberOfLines={1} testID="radio-sync-status">
            {status}
          </Txt>
        ) : null}
        <View
          role="button"
          accessibilityLabel="同步电台目录"
          accessibilityState={{ disabled: busy }}
          testID="radio-sync"
          onPress={() => {
            if (!busy) void syncRadioCatalog();
          }}
          style={{
            height: 32,
            paddingHorizontal: 12,
            borderRadius: 999,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Txt size={12.5} weight={600} tone={busy ? "dim" : "soft"}>
            {busy ? "同步中" : "同步"}
          </Txt>
        </View>
      </View>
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
        onPress={() => radioCategory.set(active ? "all" : props.id)}
        testID={`radio-cat-${props.id}`}
      />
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
        onPress={() => radioScope.set(props.id)}
        testID={`radio-scope-${props.id}`}
      />
    );
  };
}

function ScopeRow() {
  return () => {
    return (
      <HorizontalChips style={{ maxWidth: 920, width: "100%", alignSelf: "center" }}>
        <ScopeChip id="all" label="全部" />
        <ScopeChip id="favorites" label={`收藏 ${favorites().length}`} />
        <ScopeChip id="history" label={`最近 ${history().length}`} />
        <RadioFilterToggle />
      </HorizontalChips>
    );
  };
}

function RadioFilterToggle() {
  return () => {
    const count = radioFilterCount();
    const open = radioFiltersOpen();
    return (
      <Chip
        label={count > 0 ? `筛选 · ${count}` : "筛选"}
        selected={open || count > 0}
        onPress={() => radioFiltersOpen.update((v) => !v)}
        testID="radio-filter-toggle"
      />
    );
  };
}

function FacetChips(props: {
  options: RadioFacetOption[];
  selected: string;
  allLabel: string;
  testPrefix: string;
  onSelect: (value: string) => void;
  limit?: number;
}) {
  return () => {
    const options = props.options.slice(0, props.limit ?? 24);
    return (
      <Scroll horizontal style={{ width: "100%" }} contentStyle={{ flexDirection: "row", gap: 8 } as any}>
        <Chip
          label={props.allLabel}
          selected={props.selected === "all"}
          onPress={() => props.onSelect("all")}
          testID={`${props.testPrefix}-all`}
        />
        {options.map((opt) => (
          <Chip
            label={`${opt.label} ${opt.count}`}
            selected={props.selected.toLowerCase() === opt.value.toLowerCase()}
            onPress={() => props.onSelect(opt.value)}
            testID={`${props.testPrefix}-${encodeURIComponent(opt.value)}`}
          />
        ))}
      </Scroll>
    );
  };
}

function SortChip(props: { id: RadioSort; label: string }) {
  return () => {
    return (
      <Chip
        label={props.label}
        selected={radioSort() === props.id}
        onPress={() => radioSort.set(props.id)}
        testID={`radio-sort-${props.id}`}
      />
    );
  };
}

function GroupChip(props: { id: RadioGroupBy; label: string }) {
  return () => {
    return (
      <Chip
        label={props.label}
        selected={radioGroup() === props.id}
        onPress={() => radioGroup.set(props.id)}
        testID={`radio-group-${props.id}`}
      />
    );
  };
}

function FilterSection(props: { title: string; children: any }) {
  return () => {
    return (
      <View style={{ gap: 8 }}>
        <Txt size={12.5} weight={600} tone="dim">
          {props.title}
        </Txt>
        {props.children}
      </View>
    );
  };
}

function RadioFilterPanel() {
  return () => {
    if (!radioFiltersOpen()) return null;
    const r = resolvedTheme();
    const p = r.palette;
    const facets = collectRadioFacets(stations());
    const country = radioCountry();
    const language = radioLanguage();
    const tag = radioTag();
    const count = radioFilterCount();
    return (
      <View
        testID="radio-filter-panel"
        style={{
          width: "100%",
          maxWidth: 920,
          alignSelf: "center",
          paddingHorizontal: 20,
          paddingBottom: 6,
        }}
      >
        <View style={{ borderRadius: r.cardRadius, backgroundColor: p.panel2, padding: 14, gap: 14 }}>
          <FilterSection title="国家">
            <FacetChips
              options={facets.countries}
              selected={country}
              allLabel="全部"
              testPrefix="radio-country"
              onSelect={(v) => radioCountry.set(v)}
              limit={24}
            />
          </FilterSection>
          <FilterSection title="语言">
            <FacetChips
              options={facets.languages}
              selected={language}
              allLabel="全部"
              testPrefix="radio-language"
              onSelect={(v) => radioLanguage.set(v)}
              limit={16}
            />
          </FilterSection>
          <FilterSection title="标签">
            <FacetChips
              options={facets.tags}
              selected={tag}
              allLabel="全部"
              testPrefix="radio-tag"
              onSelect={(v) => radioTag.set(v)}
              limit={20}
            />
          </FilterSection>
          <FilterSection title="排序">
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
              {RADIO_SORT_LABELS.map((item) => (
                <SortChip id={item.id} label={item.label} />
              ))}
            </View>
          </FilterSection>
          <FilterSection title="分组">
            <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
              {RADIO_GROUP_LABELS.map((item) => (
                <GroupChip id={item.id} label={item.label} />
              ))}
            </View>
          </FilterSection>
          {count > 0 ? (
            <View role="button" accessibilityLabel="清除筛选" testID="radio-reset-filters" onPress={clearRadioFilters} style={{ alignSelf: "flex-start", paddingVertical: 4 }}>
              <Txt size={13} weight={600} tone="accent">
                清除筛选
              </Txt>
            </View>
          ) : null}
        </View>
      </View>
    );
  };
}

type RadioListRow =
  | { kind: "station"; key: string; station: RadioStation }
  | { kind: "group"; key: string; label: string; count: number };

function buildRows(list: RadioStation[], group: RadioGroupBy): RadioListRow[] {
  if (group === "none") {
    return list.map((station) => ({ kind: "station" as const, key: `s:${station.id}`, station }));
  }
  const rows: RadioListRow[] = [];
  const order: string[] = [];
  const labels = new Map<string, string>();
  const buckets = new Map<string, RadioStation[]>();
  for (const station of list) {
    let key: string;
    let label: string;
    if (group === "country") {
      label = station.country || station.countryCode || "未知国家";
      key = `country:${station.countryCode || label}`;
    } else if (group === "language") {
      const first = (station.language ?? "")
        .split(/[,，]/)
        .map((v) => v.trim().toLowerCase())
        .filter(Boolean)[0];
      label = first || "未标注语言";
      key = first ? `language:${first}` : "language:__unknown";
    } else {
      const first = station.categories[0];
      label = first || "未分类";
      key = first ? `category:${first}` : "category:__none";
    }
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
    for (const station of items) {
      rows.push({ kind: "station", key: `s:${station.id}`, station });
    }
  }
  return rows;
}

function RadioResults() {
  return () => {
    const list = filteredStations();
    const group = radioGroup();
    const rows = buildRows(list, group);
    const cat = radioCategory();
    const q = radioQuery();
    const country = radioCountry();
    const language = radioLanguage();
    const tag = radioTag();
    const scope = radioScope();
    const filtering = cat !== "all" || q.trim().length > 0 || country !== "all" || language !== "all" || tag !== "all" || scope !== "all";
    return (
      <List
        testID="radio-list"
        style={{ flex: 1, width: "100%", maxWidth: 920, alignSelf: "center" }}
        each={rows}
        keyExtractor={(row) => row.key}
        contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: 180 }}
        empty={
          <View style={{ paddingVertical: 56, alignItems: "center", gap: 14 }}>
            <Txt size={16} weight={600} tone="soft">没有匹配的电台</Txt>
            {filtering ? (
              <Chip
                label="清除筛选"
                testID="radio-clear-filter"
                onPress={clearRadioFilters}
              />
            ) : null}
          </View>
        }
      >
        {(item) => {
          const row = item();
          if (row.kind === "group") {
            return (
              <View testID={`radio-group-header-${row.key}`} style={{ flexDirection: "row", alignItems: "baseline", gap: 8, paddingTop: 14, paddingBottom: 2 }}>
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
            <StationRow
              station={s}
              testID={`radio-row-${s.id}`}
              onPlay={(st) => playStation(st, list, { openPlayer: true })}
            />
          );
        }}
      </List>
    );
  };
}

export function RadioPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;

    return (
      <View style={{ flex: 1 }}>
        <View style={{ width: "100%", maxWidth: 920, alignSelf: "center", paddingHorizontal: 20, paddingTop: 14, gap: 12 }}>
          <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", gap: 10 }}>
            <Txt font="title" size={26} weight={800} tracking={-0.4}>
              电台
            </Txt>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
              <RadioCount />
              <RadioSyncControl />
            </View>
          </View>
          <Input
            testID="radio-search"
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
        </View>

        <View style={{ marginTop: 12 }}>
          <HorizontalChips style={{ maxWidth: 920, width: "100%", alignSelf: "center" }}>
            <CategoryChip id="all" label="全部" />
            {CATEGORIES.map((c) => (
              <CategoryChip id={c.id} label={c.label} />
            ))}
          </HorizontalChips>
        </View>

        <View style={{ marginTop: 8 }}>
          <ScopeRow />
        </View>
        <View style={{ marginTop: 10 }}>
          <RadioFilterPanel />
        </View>

        <RadioResults />
      </View>
    );
  };
}
