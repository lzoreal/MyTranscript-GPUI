import { List, View } from "nsh";
import { Input } from "nsh/base";
import { CATEGORIES } from "../data/content";
import { RADIO_STATIONS } from "../data/radio";
import {
  filteredStations,
  playStation,
  radioCategory,
  radioQuery,
  resolvedTheme,
} from "../store";
import { Chip, HorizontalChips, StationRow, Txt } from "../ui";

function RadioCount() {
  return () => {
    const list = filteredStations();
    return (
      <Txt size={13} tone="muted" testID="radio-count">
        {list.length} / {RADIO_STATIONS.length} 个
      </Txt>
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

function RadioResults() {
  return () => {
    const list = filteredStations();
    const cat = radioCategory();
    const q = radioQuery();
    const filtering = cat !== "all" || q.trim().length > 0;
    return (
      <List
        testID="radio-list"
        style={{ flex: 1, width: "100%", maxWidth: 920, alignSelf: "center" }}
        each={list}
        keyExtractor={(s) => s.id}
        contentStyle={{ paddingHorizontal: 20, paddingTop: 6, paddingBottom: 180 }}
        empty={
          <View style={{ paddingVertical: 56, alignItems: "center", gap: 14 }}>
            <Txt size={16} weight={600} tone="soft">没有匹配的电台</Txt>
            {filtering ? (
              <Chip
                label="清除筛选"
                testID="radio-clear-filter"
                onPress={() => {
                  radioCategory.set("all");
                  radioQuery.set("");
                }}
              />
            ) : null}
          </View>
        }
      >
        {(item) => {
          const s = item();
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
          <View style={{ flexDirection: "row", alignItems: "baseline", justifyContent: "space-between" }}>
            <Txt font="title" size={26} weight={800} tracking={-0.4}>
              电台
            </Txt>
            <RadioCount />
          </View>
          <Input
            testID="radio-search"
            value={radioQuery()}
            placeholder="搜索电台、国家、标签"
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

        <RadioResults />
      </View>
    );
  };
}
