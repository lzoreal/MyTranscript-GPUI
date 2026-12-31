import { Image, Picker, Scroll, View, signal } from "nsh";
import { Input } from "nsh/base";
import {
  activateGalleryTheme,
  activeThemeId,
  customThemes,
  exportThemeJson,
  exportThemePackage,
  importThemeBytes,
  lyricStyleSlot,
  playerStyleSlot,
  removeCustomTheme,
  resolvedTheme,
  selectRemoteLyric,
  selectRemotePlayer,
  setActiveTheme,
  setLyricStyleSlot,
  setPlayerStyleSlot,
  showToast,
  themeSpecs,
} from "../store";
import {
  addGalleryRepo,
  clearGalleryActionError,
  ensureGalleryLoaded,
  galleryState,
  itemKey,
  moveGalleryRepo,
  offlineSummary,
  previewKey,
  refreshGallery,
  removeGalleryRepo,
  requestGalleryPreview,
  restoreDefaultGalleryRepo,
  type GalleryItem,
  type GalleryKind,
} from "../repos/gallery";
import { alpha } from "../theme/color";
import type { PlayerControl, ThemeSpec } from "../theme/types";
import { recipeTokens, themeHasLyricStyle, themeHasPlayerStyle } from "../theme/runtime";
import { BUILTIN_THEMES } from "../theme/builtin";
import { Chip, Cover, Icon, IconButton, ScreenHeader, Txt } from "../ui";
import type { IconName } from "../ui";

function isBuiltinTheme(id: string): boolean {
  return BUILTIN_THEMES.some((b) => b.id === id);
}

let galleryStarted = false;

function kickoffGallery(): void {
  if (galleryStarted) return;
  galleryStarted = true;
  void ensureGalleryLoaded().then(() => refreshGallery(false));
}

export async function pickThemeFile(): Promise<void> {
  try {
    const files = await Picker.pickFiles({
      filters: [{ name: "主题文件", extensions: ["json", "zip"] }],
      maxSize: 16 * 1024 * 1024,
    });
    if (!files || files.length === 0) return;
    const picked = files[0];
    if (!picked.file || typeof picked.file.bytes !== "function") {
      showToast("文件过大");
      return;
    }
    const bytes = await picked.file.bytes();
    const res = await importThemeBytes(bytes);
    if (res.ok && res.warnings && res.warnings.length > 0) {
      showToast(`${res.message} · ${res.warnings.length} 条提示`);
    } else {
      showToast(res.message);
    }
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
    const tags: string[] = [isBuiltin ? "内置" : "已导入"];
    if (spec.readonly) tags.push("只读");
    if (spec.schema === 2) tags.push("v2");
    const effectTag = spec.effects?.background && spec.effects.background !== "none" ? spec.effects.background : null;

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
          <View style={{ width: 24, height: 24, borderRadius: 12, backgroundColor: colors.bg }} />
          <View style={{ width: 24, height: 24, borderRadius: 12, backgroundColor: (colors as any).accent, marginLeft: -8 }} />
          <View style={{ width: 24, height: 24, borderRadius: 12, backgroundColor: colors.ink, marginLeft: -8 }} />
        </View>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={15.5} weight={selected ? 700 : 600} tone={selected ? "accent" : "ink"} numberOfLines={1}>
            {spec.name}
          </Txt>
          <Txt size={12} tone="muted" numberOfLines={1}>
            {tags.join(" · ")}{effectTag ? ` · ${effectTag}` : ""} · {spec.id}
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
        <IconButton
          icon="download"
          label={`导出 ${spec.name} 主题包`}
          testID={`theme-export-zip-${spec.id}`}
          size={34}
          iconSize={15}
          color={p.muted}
          onPress={() => void exportThemePackage(spec.id)}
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

function glassStyle(r: ReturnType<typeof resolvedTheme>, baseSurface: string): any {
  if (!r.glass.enabled) return { backgroundColor: baseSurface };
  return {
    backgroundColor: alpha(baseSurface, r.glass.panelOpacity),
    backdropFilter: `blur(${r.glass.blur}px)`,
    glassEffect: r.glass.material === "none" ? undefined : r.glass.material,
    glassTintColor: r.glass.tint,
  };
}

export function PlayerStylePreview() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const ps = r.playerStyle;
    const card = recipeTokens(r, "card", { surface: p.panel, radius: r.cardRadius, padding: 18 });
    const surfaceStyle = glassStyle(r, card.surface);
    const coverSize = ps.archetype === "poster" ? 110 : ps.archetype === "minimal" ? 56 : 84;
    return (
      <View
        testID="player-style-preview"
        style={{
          borderRadius: card.radius,
          padding: card.padding,
          gap: 12,
          alignItems: ps.archetype === "minimal" || ps.archetype === "poster" ? "stretch" : "center",
          overflow: "hidden",
          ...surfaceStyle,
        }}
      >
        {ps.background === "asset" && ps.backgroundAssetUrl ? (
          <Image src={ps.backgroundAssetUrl} style={{ position: "absolute", left: 0, top: 0, width: "100%", height: "100%", objectFit: "cover", opacity: 0.35 } as any} />
        ) : ps.background === "cover_blur" ? (
          <View style={{ position: "absolute", left: 0, top: 0, width: "100%", height: "100%", backgroundColor: alpha(p.accent, 0.14) }} />
        ) : null}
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
          {ps.controls.map((c) => {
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
    const card = recipeTokens(r, "card", { surface: p.panel, radius: r.cardRadius, padding: 20 });
    const surfaceStyle = glassStyle(r, card.surface);
    const align: "left" | "center" = ls.align;
    const baseSize = 16;
    const lyricFont = ls.fontFamily ?? r.typography.body;
    const effectShadow =
      ls.effect === "glow"
        ? `0 0 ${Math.round(10 * ls.effect_intensity + 4)}px ${alpha(p.accent, 0.7)}`
        : ls.effect === "snow"
          ? `0 0 ${Math.round(8 * ls.effect_intensity + 2)}px ${alpha(p.bright, 0.35)}`
          : ls.effect === "sand"
            ? `0 1px ${Math.round(6 * ls.effect_intensity + 1)}px ${alpha(p.accent2, 0.45)}`
            : ls.effect === "ripple" || ls.effect === "wave"
              ? `0 ${Math.round(2 + ls.effect_intensity * 4)}px ${Math.round(8 * ls.effect_intensity + 2)}px ${alpha(p.accent, 0.4)}`
              : undefined;
    const currentStyle: any = {
      color: p.accent,
      fontWeight: 700 as any,
      fontSize: baseSize * ls.sizes.current,
      fontFamily: lyricFont,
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
          borderRadius: card.radius,
          padding: card.padding,
          gap: 10,
          alignItems: align === "center" ? "center" : "flex-start",
          width: "100%",
          ...surfaceStyle,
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

// ---------- Repository management ----------

const repoInput = signal("");
const repoError = signal<string | null>(null);

function repoHost(url: string): string {
  return url.replace(/^https:\/\//, "").replace(/^github\.com\//, "GitHub · ");
}

function RepoSection() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const st = galleryState();
    const repos = st.repos;
    const offline = offlineSummary(st);
    const add = () => {
      const value = repoInput();
      if (!addGalleryRepo(value)) {
        repoError.set("仓库地址无效，需为 https:// 开头的仓库地址");
        return;
      }
      repoError.set(null);
      repoInput.set("");
      void refreshGallery(true);
    };
    return (
      <View testID="gallery-repos" style={{ gap: 10 }}>
        <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between" }}>
          <SectionTitle title="主题仓库" right={offline ?? `${repos.length} 个仓库`} />
          <View
            role="button"
            accessibilityLabel="刷新主题仓库"
            testID="gallery-refresh"
            onPress={() => {
              if (!st.refreshing) void refreshGallery(true);
            }}
            style={{ height: 32, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
          >
            <Txt size={12.5} weight={600} tone={st.refreshing ? "dim" : "soft"}>
              {st.refreshing ? "刷新中…" : "刷新"}
            </Txt>
          </View>
        </View>

        {offline ? (
          <Txt testID="gallery-offline" size={13} tone="soft">
            {offline}
          </Txt>
        ) : null}
        {st.catalogError ? (
          <Txt testID="gallery-catalog-error" size={13} tone="muted">
            {st.catalogError}
          </Txt>
        ) : null}

        <View testID="gallery-repo-list" style={{ gap: 4 }}>
          {repos.map((repo, index) => (
            <View
              testID={`gallery-repo-${index}`}
              style={{ flexDirection: "row", alignItems: "center", gap: 8, paddingVertical: 6, paddingHorizontal: 4 }}
            >
              <View style={{ width: 20 }}>
                <Txt size={12} tone="dim">{index + 1}</Txt>
              </View>
              <View style={{ flex: 1 }}>
                <Txt size={13.5} weight={600} numberOfLines={1}>
                  {repoHost(repo)}
                </Txt>
                <Txt size={11.5} tone="dim" numberOfLines={1}>
                  {repo}
                </Txt>
              </View>
              <View
                role="button"
                accessibilityLabel={`上移 ${repo}`}
                testID={`repo-up-${index}`}
                onPress={() => {
                  if (moveGalleryRepo(repo, -1)) void refreshGallery(true);
                }}
                style={{ height: 28, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", opacity: index === 0 ? 0.4 : 1 }}
              >
                <Txt size={12} tone="soft">上移</Txt>
              </View>
              <View
                role="button"
                accessibilityLabel={`下移 ${repo}`}
                testID={`repo-down-${index}`}
                onPress={() => {
                  if (moveGalleryRepo(repo, 1)) void refreshGallery(true);
                }}
                style={{ height: 28, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", opacity: index === repos.length - 1 ? 0.4 : 1 }}
              >
                <Txt size={12} tone="soft">下移</Txt>
              </View>
              <View
                role="button"
                accessibilityLabel={`移出 ${repo}`}
                testID={`repo-remove-${index}`}
                onPress={() => {
                  if (removeGalleryRepo(repo)) void refreshGallery(true);
                }}
                style={{ height: 28, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
              >
                <Txt size={12} tone="muted">移出</Txt>
              </View>
            </View>
          ))}
        </View>

        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <View style={{ flex: 1 }}>
            <Input
              testID="repo-input"
              value={repoInput()}
              placeholder="https://github.com/owner/repo"
              onChange={(e: { value: string }) => repoInput.set(e.value)}
              onSubmit={add}
              style={{
                height: 40,
                paddingHorizontal: 14,
                borderRadius: 999,
                backgroundColor: p.panel2,
                color: p.ink,
                placeholderColor: p.dim,
                caretColor: p.accent,
                fontSize: 13.5,
                fontFamily: r.typography.ui,
              }}
            />
          </View>
          <View
            role="button"
            accessibilityLabel="添加主题仓库"
            testID="repo-add"
            onPress={add}
            style={{ height: 40, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}
          >
            <Txt size={13.5} weight={600} color={p.on_accent}>添加</Txt>
          </View>
          <View
            role="button"
            accessibilityLabel="恢复默认仓库"
            testID="repo-restore-default"
            onPress={() => {
              if (restoreDefaultGalleryRepo()) void refreshGallery(true);
            }}
            style={{ height: 40, paddingHorizontal: 12, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
          >
            <Txt size={12.5} tone="soft">默认</Txt>
          </View>
        </View>
        {repoError() ? (
          <Txt testID="repo-error" size={12.5} tone="muted">{repoError()}</Txt>
        ) : null}
      </View>
    );
  };
}

// ---------- Gallery cards ----------

function GalleryCard(props: { item: GalleryItem; kind: GalleryKind }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const item = props.item;
    const st = galleryState();
    const kind = props.kind;
    const key = previewKey(item);
    const url = st.previews[key];
    if (!url) requestGalleryPreview(item);
    const downloading = st.downloadingKey === itemKey(item.kind, item.id);
    const selected =
      kind === "player"
        ? st.selectedPlayerId === item.id && playerStyleSlot() === null
        : kind === "lyric"
          ? st.selectedLyricId === item.id && lyricStyleSlot() === null
          : activeThemeId() === item.id;
    const subtitle = [item.author, item.repoUrl.replace(/^https:\/\//, "").split("/")[0]].filter(Boolean).join(" · ");
    const onPress = () => {
      clearGalleryActionError(kind);
      if (kind === "player") void selectRemotePlayer(item);
      else if (kind === "lyric") void selectRemoteLyric(item);
      else void activateGalleryTheme(item);
    };
    return (
      <View
        role="button"
        accessibilityLabel={`使用 ${item.name}`}
        accessibilityState={{ selected }}
        testID={`gallery-card-${item.kind}-${item.id}`}
        onPress={onPress}
        style={{ width: 148, gap: 6 }}
      >
        <View style={{ width: 148, height: 84, borderRadius: r.cardRadius, overflow: "hidden", backgroundColor: p.panel2 }}>
          {url ? (
            <Image src={url} style={{ width: 148, height: 84, objectFit: "cover" } as any} />
          ) : (
            <View style={{ width: 148, height: 84, alignItems: "center", justifyContent: "center", backgroundImage: `linear-gradient(135deg, ${p.panel2}, ${alpha(p.accent, 0.16)})` }}>
              <Icon name={kind === "lyric" ? "theme" : kind === "player" ? "disc" : "theme"} size={24} color={p.muted} />
            </View>
          )}
          {selected ? (
            <View style={{ position: "absolute", right: 6, top: 6, width: 22, height: 22, borderRadius: 11, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
              <Icon name="check" size={13} color={p.on_accent} />
            </View>
          ) : null}
          {downloading ? (
            <View style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, backgroundColor: alpha(p.bg, 0.62), alignItems: "center", justifyContent: "center" }}>
              <Txt size={11.5} weight={600} tone="soft">下载中…</Txt>
            </View>
          ) : null}
        </View>
        <View style={{ gap: 1 }}>
          <Txt size={13.5} weight={selected ? 700 : 600} tone={selected ? "accent" : "ink"} numberOfLines={1}>
            {item.name}
          </Txt>
          <Txt size={11.5} tone="dim" numberOfLines={1}>
            {subtitle || item.id}
          </Txt>
        </View>
      </View>
    );
  };
}

function GalleryBlocks(props: { kind: GalleryKind }) {
  return () => {
    const kind = props.kind;
    const st = galleryState();
    const items = st.catalog.filter((i) => i.kind === kind);
    const error = st.actionErrorKind === kind ? st.actionError : null;
    if (items.length === 0 && !st.refreshing && !error) {
      const emptyText = st.catalogError
        ? "仓库暂不可用，检查网络后刷新"
        : kind === "theme"
          ? "仓库暂无主题"
          : kind === "player"
            ? "仓库暂无播放器样式"
            : "仓库暂无歌词样式";
      return (
        <View style={{ paddingVertical: 8 }}>
          <Txt testID={`gallery-empty-${kind}`} size={13} tone="muted">{emptyText}</Txt>
        </View>
      );
    }
    return (
      <View style={{ gap: 8 }}>
        {st.refreshing && items.length === 0 ? (
          <Txt testID={`gallery-loading-${kind}`} size={13} tone="muted">正在加载…</Txt>
        ) : null}
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 12 }}>
          {items.map((item) => (
            <GalleryCard item={item} kind={kind} />
          ))}
        </View>
        {error ? (
          <Txt testID={`gallery-error-${kind}`} size={12.5} tone="muted">{error}</Txt>
        ) : null}
      </View>
    );
  };
}

function slotRemoteLabel() {
  const st = galleryState();
  return {
    player: st.playerPreset && st.selectedPlayerId ? `${st.playerPreset.name} · 远程` : null,
    lyric: st.lyricPreset && st.selectedLyricId ? `${st.lyricPreset.name} · 远程` : null,
    playerSelected: Boolean(st.playerPreset && st.selectedPlayerId) && playerStyleSlot() === null,
    lyricSelected: Boolean(st.lyricPreset && st.selectedLyricId) && lyricStyleSlot() === null,
  };
}

export function ThemesPage() {
  kickoffGallery();
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const themes = themeSpecs();
    const playerSources = themes.filter(themeHasPlayerStyle);
    const lyricSources = themes.filter(themeHasLyricStyle);
    const pSlot = playerStyleSlot();
    const lSlot = lyricStyleSlot();
    const st = galleryState();
    const remote = slotRemoteLabel();
    const playerCount = st.catalog.filter((i) => i.kind === "player").length;
    const lyricCount = st.catalog.filter((i) => i.kind === "lyric").length;
    const remoteThemeCount = st.catalog.filter((i) => i.kind === "theme").length;

    return (
      <View style={{ flex: 1 }}>
        <ScreenHeader
          title="我的主题"
          right={
            <View
              role="button"
              accessibilityLabel="导入主题文件或主题包"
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
              <SectionTitle title="播放器样式" right={remote.playerSelected ? "远程样式" : "独立于主题配色"} />
              <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                <Chip label="跟随主题" selected={!remote.playerSelected && pSlot === null} testID="player-slot-follow" onPress={() => setPlayerStyleSlot(null)} />
                {remote.player ? (
                  <Chip label={remote.player} selected={remote.playerSelected} testID="player-slot-remote" onPress={() => {}} />
                ) : null}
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
              <SectionTitle title="歌词样式" right={remote.lyricSelected ? "远程样式" : "独立于主题配色"} />
              <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                <Chip label="跟随主题" selected={!remote.lyricSelected && lSlot === null} testID="lyric-slot-follow" onPress={() => setLyricStyleSlot(null)} />
                {remote.lyric ? (
                  <Chip label={remote.lyric} selected={remote.lyricSelected} testID="lyric-slot-remote" onPress={() => {}} />
                ) : null}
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

            <View style={{ gap: 14 }}>
              <SectionTitle title="在线样式" right={st.refreshing ? "刷新中…" : `${playerCount + lyricCount} 项`} />
              <RepoSection />

              <View style={{ gap: 8 }}>
                <SectionTitle title="播放器" right={`${playerCount} 个`} />
                <GalleryBlocks kind="player" />
              </View>
              <View style={{ gap: 8 }}>
                <SectionTitle title="歌词" right={`${lyricCount} 个`} />
                <GalleryBlocks kind="lyric" />
              </View>
            </View>

            <View style={{ gap: 8 }}>
              <SectionTitle title="在线主题" right={`${remoteThemeCount} 套`} />
              <GalleryBlocks kind="theme" />
            </View>
          </View>
        </Scroll>
      </View>
    );
  };
}
