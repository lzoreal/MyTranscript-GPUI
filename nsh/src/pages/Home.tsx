import { Scroll, View } from "nsh";
import { Input } from "nsh/base";
import { CATEGORIES, type DeclarativeSlotConfig } from "../data/content";
import { pickStationsForSlot } from "../plugins";
import {
  history,
  homeQuery,
  jumpToCategory,
  matchesStation,
  navigateTab,
  openScreen,
  playback,
  playDemo,
  playStation,
  playerTab,
  plugins,
  resolvedTheme,
  stationById,
  stations,
  track,
  togglePlayback,
} from "../store";
import { alpha } from "../theme/color";
import { Cover, Icon, IconButton, StationRow, Txt } from "../ui";

function PluginSlot(props: { slot: "home.picks" | "home.headlines" }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const active = plugins().filter(
      (pl) => pl.enabled && pl.manifest.runtime === "declarative" && pl.manifest.declarative?.slot === props.slot,
    );
    if (active.length === 0) return null;
    return (
      <>
        {active.map((pl) => {
          const cfg = pl.manifest.declarative as DeclarativeSlotConfig;
          const picks = pickStationsForSlot(cfg, stations());
          if (picks.length === 0) return <View />;
          return (
            <View testID={`plugin-slot-${pl.manifest.id}`} style={{ gap: 12 }}>
              <View style={{ flexDirection: "row", alignItems: "baseline", justifyContent: "space-between" }}>
                <Txt font="title" size={20} weight={700}>
                  {cfg.title}
                </Txt>
                <Txt size={12.5} tone="dim">
                  {pl.manifest.name}
                </Txt>
              </View>
              <Scroll horizontal style={{ width: "100%" }} contentStyle={{ flexDirection: "row", gap: 16 } as any}>
                {picks.map((s) => (
                  <View
                    role="button"
                    accessibilityLabel={`播放 ${s.name}`}
                    testID={`plugin-pick-${pl.manifest.id}-${s.id}`}
                    onPress={() => playStation(s, picks, { openPlayer: true })}
                    style={{ width: 148, gap: 8 }}
                  >
                    <Cover title={s.name} artwork={s.favicon || undefined} size={148} shape="square" radius={r.cardRadius} glyphSize={44} tone={s.favicon ? p.coverbg : undefined} />
                    <Txt size={14} weight={600} numberOfLines={1}>
                      {s.name}
                    </Txt>
                    <Txt size={12} tone="muted" numberOfLines={1}>
                      {s.country || s.countryCode}
                    </Txt>
                  </View>
                ))}
              </Scroll>
            </View>
          );
        })}
      </>
    );
  };
}

function ContinueCard() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    if (!t) return null;
    const st = playback();
    const statusText = st.status === "playing" ? "播放中" : st.status === "loading" ? "缓冲中" : st.status === "paused" ? "已暂停" : st.status === "error" ? "连接失败" : st.status === "ended" ? "已播完" : "";
    return (
      <View style={{ gap: 12 }}>
        <Txt font="title" size={20} weight={700}>
          继续收听
        </Txt>
        <View
          role="button"
          accessibilityLabel={`打开播放器 ${t.title}`}
          testID="continue-card"
          onPress={() => openScreen("player")}
          style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 4 }}
        >
          <Cover title={t.title} artwork={t.artwork} tone={t.tone} size={52} shape="square" radius={14} glyphSize={20} />
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={15.5} weight={600} numberOfLines={1}>
              {t.title}
            </Txt>
            <Txt size={12.5} tone="muted" numberOfLines={1}>
              {statusText}{statusText ? " · " : ""}{t.subtitle}
            </Txt>
          </View>
          <IconButton
            icon={st.status === "playing" || st.status === "loading" ? "pause" : "play"}
            label={st.status === "playing" || st.status === "loading" ? "暂停" : "播放"}
            testID="continue-toggle"
            size={42}
            iconSize={20}
            color={p.on_accent}
            style={{ backgroundColor: p.accent }}
            onPress={togglePlayback}
          />
        </View>
      </View>
    );
  };
}

// Content below the search field is its own reactive region so typing only
// refreshes the results, never the Input itself (keeps caret and focus).
function HomeContent() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const q = homeQuery();
    const query = q.trim();
    const catalog = stations();
    const results = query ? catalog.filter((s) => matchesStation(s, query, "all")) : [];
    const recentIds = history().slice(0, 4);
    const fallbackIndexes = [4, 60, 100, 150];
    const recentStations = (recentIds.length > 0
      ? recentIds.map(stationById).filter(Boolean)
      : fallbackIndexes.map((i) => catalog[Math.min(i, Math.max(0, catalog.length - 1))]).filter(Boolean)) as typeof catalog;

    if (query) {
      return (
        <View style={{ gap: 8 }}>
          <Txt size={13} tone="muted" testID="home-search-count">
            找到 {results.length} 个电台
          </Txt>
          {results.length === 0 ? (
            <View style={{ paddingVertical: 32, alignItems: "center", gap: 12 }}>
              <Txt size={16} weight={600} tone="soft">没有匹配的电台</Txt>
              <Txt size={13} tone="dim">换个关键词试试</Txt>
            </View>
          ) : (
            results.slice(0, 12).map((s) => (
              <StationRow station={s} onPlay={(st) => playStation(st, results, { openPlayer: true })} showFollow={false} />
            ))
          )}
        </View>
      );
    }

    return (
      <>
        <View
          testID="home-hero"
          style={{
            borderRadius: r.cardRadius,
            backgroundColor: p.accent,
            backgroundImage: `linear-gradient(135deg, ${p.accent}, ${p.accent2})`,
            padding: 24,
            flexDirection: "row",
            alignItems: "center",
            gap: 16,
            minHeight: 188,
          }}
        >
          <View style={{ flex: 1, gap: 8 }}>
            <Txt size={12} weight={600} color={alpha(p.on_accent, 0.8)} tracking={1.2}>
              内置试听
            </Txt>
            <Txt font="title" size={34} weight={800} color={p.on_accent} tracking={-0.5}>
              夜航
            </Txt>
            <Txt size={13.5} color={alpha(p.on_accent, 0.82)}>
              MyTranscript Studio · 0:28
            </Txt>
            <View style={{ flexDirection: "row", gap: 10, marginTop: 6 }}>
              <View
                role="button"
                accessibilityLabel="播放 夜航"
                testID="hero-play"
                onPress={() => playDemo({ openPlayer: true })}
                style={{ flexDirection: "row", alignItems: "center", gap: 6, height: 40, paddingHorizontal: 18, borderRadius: 999, backgroundColor: p.on_accent }}
              >
                <Icon name="play" size={16} color={p.accent} />
                <Txt size={14} weight={700} color={p.accent}>播放</Txt>
              </View>
              <View
                role="button"
                accessibilityLabel="查看 夜航 歌词与转写"
                testID="hero-open"
                onPress={() => {
                  if (!track()) {
                    playerTab.set("lyrics");
                    playDemo({ openPlayer: true });
                  } else {
                    openScreen("player");
                  }
                }}
                style={{ height: 40, paddingHorizontal: 16, borderRadius: 999, alignItems: "center", justifyContent: "center", backgroundColor: alpha(p.on_accent, 0.16) }}
              >
                <Txt size={14} weight={600} color={p.on_accent}>歌词与转写</Txt>
              </View>
            </View>
          </View>
          <View
            style={{
              width: 108,
              height: 108,
              borderRadius: 54,
              backgroundColor: alpha(p.on_accent, 0.14),
              alignItems: "center",
              justifyContent: "center",
            }}
          >
            <Icon name="disc" size={72} color={alpha(p.on_accent, 0.82)} strokeWidth={1.4} />
          </View>
        </View>

        <View
          role="button"
          accessibilityLabel="打开音乐"
          testID="home-music-entry"
          onPress={() => openScreen("music")}
          style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingHorizontal: 14, paddingVertical: 12, borderRadius: r.cardRadius, backgroundColor: p.panel2 }}
        >
          <View style={{ width: 38, height: 38, borderRadius: 12, backgroundColor: p.panel, alignItems: "center", justifyContent: "center" }}>
            <Icon name="disc" size={20} color={p.accent} />
          </View>
          <Txt font="title" size={16} weight={700} style={{ flex: 1 }}>
            音乐
          </Txt>
          <Icon name="chevron-right" size={18} color={p.dim} />
        </View>

        <ContinueCard />

        <PluginSlot slot="home.headlines" />

        <View style={{ gap: 12 }}>
          <Txt font="title" size={20} weight={700}>
            频道
          </Txt>
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
            {CATEGORIES.map((c) => (
              <View
                role="button"
                accessibilityLabel={c.label}
                testID={`home-category-${c.id}`}
                onPress={() => jumpToCategory(c.id)}
                style={{ height: 36, paddingHorizontal: 16, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
              >
                <Txt size={14} weight={500} tone="soft">
                  {c.label}
                </Txt>
              </View>
            ))}
          </View>
        </View>

        <PluginSlot slot="home.picks" />

        <View style={{ gap: 6 }}>
          <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between", marginBottom: 4 }}>
            <Txt font="title" size={20} weight={700}>
              {recentIds.length > 0 ? "最近收听" : "精选电台"}
            </Txt>
            <View role="button" accessibilityLabel="查看全部电台" testID="home-see-all" onPress={() => navigateTab("radio")}>
              <Txt size={13.5} weight={600} tone="accent">
                全部
              </Txt>
            </View>
          </View>
          {recentStations.slice(0, 4).map((s) => (
            <StationRow station={s} onPlay={(st) => playStation(st, recentStations, { openPlayer: true })} showFollow={false} />
          ))}
        </View>
      </>
    );
  };
}

export function HomePage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;

    return (
      <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
        <View style={{ width: "100%", maxWidth: 920, alignSelf: "center", paddingHorizontal: 20, paddingTop: 14, paddingBottom: 160, gap: 26 }}>
          <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between" }}>
            <Txt font="title" size={26} weight={800} tracking={-0.4}>
              MyTranscript
            </Txt>
            <View
              role="button"
              accessibilityLabel={`当前主题 ${r.spec.name}`}
              testID="home-theme-chip"
              onPress={() => openScreen("themes")}
              style={{ flexDirection: "row", alignItems: "center", gap: 6, height: 34, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2 }}
            >
              <Icon name="theme" size={16} color={p.muted} />
              <Txt size={13} weight={600} tone="soft" numberOfLines={1}>
                {r.spec.name}
              </Txt>
            </View>
          </View>

          <View style={{ gap: 10 }}>
            <Input
              testID="home-search"
              value={homeQuery()}
              placeholder="搜索电台、节目"
              onChange={(e: { value: string }) => homeQuery.set(e.value)}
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

          <HomeContent />
        </View>
      </Scroll>
    );
  };
}
