import { Picker, Scroll, View } from "nsh";
import {
  activeThemeId,
  customThemes,
  exportThemeJson,
  importThemeJson,
  lyricStyleSlot,
  playerStyleSlot,
  removeCustomTheme,
  resolvedTheme,
  setActiveTheme,
  setLyricStyleSlot,
  setPlayerStyleSlot,
  showToast,
  themeSpecs,
} from "../store";
import { alpha } from "../theme/color";
import type { PlayerControl, ThemeSpec } from "../theme/types";
import { themeHasLyricStyle, themeHasPlayerStyle } from "../theme/runtime";
import { BUILTIN_THEMES } from "../theme/builtin";
import { Chip, Cover, Icon, IconButton, ScreenHeader, Txt } from "../ui";
import type { IconName } from "../ui";

function isBuiltinTheme(id: string): boolean {
  return BUILTIN_THEMES.some((b) => b.id === id);
}

async function pickThemeFile(): Promise<void> {
  try {
    const files = await Picker.pickFiles({
      filters: [{ name: "主题 JSON", extensions: ["json"] }],
      maxSize: 512 * 1024,
    });
    if (!files || files.length === 0) return;
    const picked = files[0];
    if (!picked.file) {
      showToast("文件过大");
      return;
    }
    const text = await picked.file.text();
    const res = importThemeJson(text);
    showToast(res.message);
  } catch {
    showToast("无法读取主题文件");
  }
}

function ThemeRow(props: { spec: ThemeSpec }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const spec = props.spec;
    const selected = activeThemeId() === spec.id;
    const colors = spec.light ?? spec.dark ?? { bg: "#ffffff", panel: "#f5f5f5", ink: "#111111", accent: "#333333" };
    const isBuiltin = isBuiltinTheme(spec.id);
    const removable = !isBuiltin && !spec.readonly;
    const tags: string[] = [];
    if (isBuiltin) tags.push("内置");
    else tags.push("已导入");
    if (spec.readonly) tags.push("只读");
    if (spec.schema === 2) tags.push("v2");

    return (
      <View
        role="button"
        accessibilityLabel={`应用主题 ${spec.name}`}
        accessibilityState={{ selected }}
        testID={`theme-row-${spec.id}`}
        onPress={() => setActiveTheme(spec.id)}
        style={{
          flexDirection: "row",
          alignItems: "center",
          gap: 12,
          paddingVertical: 10,
          paddingHorizontal: 10,
          borderRadius: r.radius + 2,
          backgroundColor: selected ? alpha(p.accent, 0.1) : "transparent",
        }}
      >
        <View style={{ flexDirection: "row", width: 58 }}>
          <View style={{ width: 24, height: 24, borderRadius: 12, backgroundColor: colors.bg, marginLeft: 0 }} />
          <View style={{ width: 24, height: 24, borderRadius: 12, backgroundColor: (colors as any).accent, marginLeft: -8 }} />
          <View style={{ width: 24, height: 24, borderRadius: 12, backgroundColor: colors.ink, marginLeft: -8 }} />
        </View>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15.5} weight={selected ? 700 : 600} tone={selected ? "accent" : "ink"} numberOfLines={1}>
            {spec.name}
          </Txt>
          <Txt size={12} tone="muted" numberOfLines={1}>
            {tags.join(" · ")} · {spec.id}
          </Txt>
        </View>
        {selected ? <Icon name="check" size={18} color={p.accent} /> : null}
        <IconButton
          icon="download"
          label={`导出 ${spec.name}`}
          testID={`theme-export-${spec.id}`}
          size={34}
          iconSize={17}
          color={p.muted}
          onPress={() => void exportThemeJson(spec.id)}
        />
        {removable ? (
          <IconButton
            icon="trash"
            label={`移除 ${spec.name}`}
            testID={`theme-remove-${spec.id}`}
            size={34}
            iconSize={17}
            color={p.muted}
            onPress={() => {
              const res = removeCustomTheme(spec.id);
              showToast(res.message);
            }}
          />
        ) : null}
      </View>
    );
  };
}

function controlIcon(c: PlayerControl): IconName {
  switch (c) {
    case "prev": return "prev";
    case "next": return "next";
    case "shuffle": return "shuffle";
    case "repeat": return "repeat";
    case "like": return "heart";
    case "queue": return "queue";
    default: return "play";
  }
}

export function PlayerStylePreview() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ps = r.playerStyle;
    const coverSize = ps.archetype === "poster" ? 110 : ps.archetype === "minimal" ? 56 : 84;
    return (
      <View
        testID="player-style-preview"
        style={{
          borderRadius: r.cardRadius,
          backgroundColor: p.panel,
          padding: 18,
          gap: 12,
          alignItems: ps.archetype === "minimal" || ps.archetype === "poster" ? "stretch" : "center",
        }}
      >
        {ps.archetype === "vinyl" ? (
          <Cover title="夜航" size={coverSize} shape={ps.cover === "disc" ? "disc" : ps.cover === "circle" ? "circle" : ps.cover === "hidden" ? "hidden" : "square"} tone="hsl(212, 44%, 36%)" testID={`preview-cover-${ps.cover}`} />
        ) : ps.archetype === "minimal" ? (
          <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
            <Cover title="夜航" size={coverSize} shape={ps.cover === "hidden" ? "hidden" : ps.cover === "circle" ? "circle" : ps.cover === "disc" ? "disc" : "square"} tone="hsl(212, 44%, 36%)" testID={`preview-cover-${ps.cover}`} />
            <View style={{ flex: 1, gap: 2 }}>
              <Txt size={16} weight={700}>夜航</Txt>
              <Txt size={12.5} tone="muted">MyTranscript Studio</Txt>
            </View>
          </View>
        ) : (
          <Cover title="夜航" size={coverSize} shape={ps.cover === "circle" ? "circle" : ps.cover === "disc" ? "disc" : ps.cover === "hidden" ? "hidden" : "square"} radius={ps.archetype === "poster" ? r.cardRadius : undefined} tone="hsl(212, 44%, 36%)" testID={`preview-cover-${ps.cover}`} />
        )}
        {ps.archetype !== "minimal" ? (
          <View style={{ alignItems: "center", gap: 2 }}>
            <Txt size={16} weight={700}>夜航</Txt>
            <Txt size={12.5} tone="muted">MyTranscript Studio</Txt>
          </View>
        ) : null}
        {ps.progress === "line" ? (
          <View testID="preview-progress-line" style={{ width: "100%", height: 4, borderRadius: 2, backgroundColor: p.track, overflow: "hidden" }}>
            <View style={{ width: "42%", height: 4, borderRadius: 2, backgroundColor: p.accent }} />
          </View>
        ) : ps.progress === "segmented" ? (
          <View testID="preview-progress-segmented" style={{ width: "100%", flexDirection: "row", gap: 4 }}>
            {[0, 1, 2, 3, 4, 5].map((i) => (
              <View style={{ flex: 1, height: 4, borderRadius: 2, backgroundColor: i < 3 ? p.accent : p.track }} />
            ))}
          </View>
        ) : ps.progress === "waveform" ? (
          <View testID="preview-progress-waveform" style={{ width: "100%", height: 24, flexDirection: "row", alignItems: "center", gap: 3 }}>
            {[6, 12, 18, 10, 22, 14, 8, 20, 16, 24, 11, 17, 9, 21, 13, 7, 19, 15, 23, 10, 16, 12, 20, 8].map((h, i) => (
              <View style={{ flex: 1, height: h, borderRadius: 2, backgroundColor: i < 10 ? p.accent : p.track }} />
            ))}
          </View>
        ) : null}
        <View style={{ flexDirection: "row", alignItems: "center", gap: 14 }}>
          {ps.controls.map((c, idx) => {
            if (c === "play") {
              return (
                <View style={{ width: 44, height: 44, borderRadius: 22, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
                  <Icon name="play" size={20} color={p.on_accent} />
                </View>
              );
            }
            return <Icon name={controlIcon(c)} size={19} color={p.soft} />;
          })}
        </View>
      </View>
    );
  };
}

export function LyricStylePreview() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ls = r.lyricStyle;
    const align: "left" | "center" = ls.align;
    const baseSize = 16;
    const effectShadow =
      ls.effect === "glow"
        ? `0 0 ${Math.round(10 * ls.effect_intensity + 4)}px ${alpha(p.accent, 0.7)}`
        : undefined;
    const currentStyle: any = {
      color: p.accent,
      fontWeight: 700 as any,
      fontSize: baseSize * ls.sizes.current,
      fontFamily: r.typography.body,
      textAlign: align,
      ...(effectShadow ? { textShadow: effectShadow } : {}),
    };
    if (ls.highlight === "gradient") {
      currentStyle.backgroundImage = `linear-gradient(90deg, ${p.accent}, ${p.accent2})`;
      currentStyle.backgroundClip = "text";
      currentStyle.color = "transparent";
    } else if (ls.highlight === "word_sweep") {
      currentStyle.backgroundImage = `linear-gradient(90deg, ${p.accent} 0%, ${p.accent2} 55%, ${p.muted} 55%)`;
      currentStyle.backgroundClip = "text";
      currentStyle.color = "transparent";
    } else if (ls.highlight === "line") {
      currentStyle.color = p.accent;
    }
    const otherSize = baseSize * ls.sizes.other;
    const lines = ["你听 风从江面吹过来", "夜航的人不问终点", "只把心事交给频率和远方"];
    const prev = lines[0];
    const cur = lines[1];
    const next = lines[2];
    const width = ls.layout === "split" ? "72%" : ls.layout === "paper" ? "58%" : "100%";

    return (
      <View
        testID="lyric-style-preview"
        style={{
          borderRadius: r.cardRadius,
          backgroundColor: p.panel,
          padding: 20,
          gap: 10,
          alignItems: align === "center" ? "center" : "flex-start",
          width: "100%",
        }}
      >
        <Txt size={otherSize} color={p.muted} leading={28} font="title" style={{ textAlign: align, width, opacity: 0.75 }}>
          {prev}
        </Txt>
        <Txt testID="lyric-preview-current" style={[currentStyle, { width }]}>
          {cur}
        </Txt>
        <Txt size={otherSize} color={p.dim} leading={28} font="body" style={{ textAlign: align, width, opacity: 0.6 }}>
          {next}
        </Txt>
      </View>
    );
  };
}

function SectionTitle(props: { title: string; right?: string }) {
  return () => {
    return (
      <View style={{ flexDirection: "row", alignItems: "baseline", justifyContent: "space-between" }}>
        <Txt font="title" size={18} weight={700}>{props.title}</Txt>
        {props.right ? <Txt size={12.5} tone="dim">{props.right}</Txt> : null}
      </View>
    );
  };
}

export function ThemesPage() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const themes = themeSpecs();
    const playerSources = themes.filter(themeHasPlayerStyle);
    const lyricSources = themes.filter(themeHasLyricStyle);
    const pSlot = playerStyleSlot();
    const lSlot = lyricStyleSlot();

    return (
      <View style={{ flex: 1 }}>
        <ScreenHeader
          title="我的主题"
          right={
            <View
              role="button"
              accessibilityLabel="导入主题 JSON"
              testID="theme-import"
              onPress={() => void pickThemeFile()}
              style={{ flexDirection: "row", alignItems: "center", gap: 4, height: 36, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2 }}
            >
              <Icon name="download" size={16} color={p.soft} />
              <Txt size={13.5} weight={600} tone="soft">导入</Txt>
            </View>
          }
        />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", maxWidth: 820, alignSelf: "center", paddingHorizontal: 20, paddingBottom: 140, gap: 26 }}>
            <View style={{ gap: 6 }}>
              <SectionTitle title="主题" right={`${themes.length} 套 · 自定义 ${customThemes().length}`} />
              <View testID="theme-list">
                {themes.map((spec) => (
                  <ThemeRow spec={spec} />
                ))}
              </View>
            </View>

            <View style={{ gap: 10 }}>
              <SectionTitle title="播放器样式" right="独立于主题配色" />
              <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                <Chip label="跟随主题" selected={pSlot === null} testID="player-slot-follow" onPress={() => setPlayerStyleSlot(null)} />
                {playerSources.map((spec) => (
                  <Chip
                    label={`${spec.name} · ${spec.player_style?.archetype ?? "cover"}`}
                    selected={pSlot === spec.id}
                    testID={`player-slot-${spec.id}`}
                    onPress={() => setPlayerStyleSlot(spec.id)}
                  />
                ))}
              </View>
              <PlayerStylePreview />
            </View>

            <View style={{ gap: 10 }}>
              <SectionTitle title="歌词样式" right="独立于主题配色" />
              <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                <Chip label="跟随主题" selected={lSlot === null} testID="lyric-slot-follow" onPress={() => setLyricStyleSlot(null)} />
                {lyricSources.map((spec) => (
                  <Chip
                    label={`${spec.name} · ${spec.lyric_style?.layout ?? "scroll"}`}
                    selected={lSlot === spec.id}
                    testID={`lyric-slot-${spec.id}`}
                    onPress={() => setLyricStyleSlot(spec.id)}
                  />
                ))}
              </View>
              <LyricStylePreview />
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
