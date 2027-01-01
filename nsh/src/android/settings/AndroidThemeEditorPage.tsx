// Android 主题编辑页：本地主题选择/编辑（theme.json schema v2 调色板、播放页样式、歌词样式、特效）、
// 导入导出、在线主题仓库设置与拉取。所有写入走现有 theme store 与 gallery store。
import { Image, Scroll, View, effect, signal, untracked } from "nsh";
import { Input } from "nsh/base";
import { alpha, isColor } from "../../theme/color";
import { BUILTIN_THEMES } from "../../theme/builtin";
import { buildThemePackage } from "../../theme/package";
import { resolveTheme, validateThemeSpec } from "../../theme/runtime";
import type {
  BackgroundFit,
  BackgroundLayer,
  LyricStyle,
  PlayerControl,
  PlayerStyle,
  ThemeEffects,
  ThemeMode,
  ThemeSpec,
  ThemeStyle,
} from "../../theme/types";
import {
  a11y,
  activateGalleryTheme,
  activeThemeId,
  effectiveMode,
  exportThemeJson,
  findTheme,
  goBack,
  importThemeBytes,
  importThemeText,
  removeCustomTheme,
  resolvedTheme,
  selectRemoteLyric,
  selectRemotePlayer,
  setActiveTheme,
  showToast,
  themeAssets,
  themeSpecs,
} from "../../store";
import {
  addGalleryRepo,
  clearGalleryActionError,
  ensureGalleryLoaded,
  galleryState,
  itemKey,
  loadGalleryPreview,
  moveGalleryRepo,
  offlineSummary,
  previewKey,
  refreshGallery,
  removeGalleryRepo,
  restoreDefaultGalleryRepo,
  type GalleryItem,
  type GalleryKind,
} from "../../repos/gallery";
import { pickFiles, shareFile } from "../../platform/android";
import { base64ToBytes, bytesToBase64 } from "../../plugins/base64";
import { Chip, Icon, ScreenHeader, Txt, pressMotion } from "../../ui";
import { ConfirmDialog, InfoRow, PillButton, SectionTitle, Stepper, TextField, ToggleRow } from "./parts";

const MAX_THEME_IMPORT = 16 * 1024 * 1024;
const REQUIRED_COLORS = ["bg", "panel", "ink", "accent"] as const;
const OPTIONAL_COLORS = ["soft", "muted", "line", "accent2", "track"] as const;
const CONTROL_OPTIONS: Array<[PlayerControl, string]> = [
  ["prev", "上一首"],
  ["play", "播放"],
  ["next", "下一首"],
  ["shuffle", "随机"],
  ["repeat", "循环"],
  ["like", "喜欢"],
  ["queue", "队列"],
];

const draft = signal<ThemeSpec | null>(null);
const editingId = signal<string | null>(null);
const editorError = signal<string | null>(null);
const importNote = signal<string | null>(null);
const removeTargetId = signal<string | null>(null);
const busyExportId = signal<string | null>(null);
const saving = signal<boolean>(false);
const repoInput = signal<string>("");
const repoError = signal<string | null>(null);
const onlineKind = signal<GalleryKind>("theme");
const pendingRepoRemoveId = signal<string | null>(null);
const galleryReady = signal<boolean>(false);
const previewLoading = signal<Record<string, boolean>>({});
const previewFailed = signal<Record<string, boolean>>({});

let previewGeneration = 0;
let galleryStarted = false;

function resetPreviewUi(): void {
  previewGeneration++;
  previewLoading.set({});
  previewFailed.set({});
}

/** Requests one preview per item/version; failures are remembered until refresh so renders don't retry forever. */
function ensurePreview(item: GalleryItem): void {
  const key = previewKey(item);
  if (galleryState().previews[key] || previewFailed()[key] || previewLoading()[key]) return;
  const gen = previewGeneration;
  previewLoading.update((m) => ({ ...m, [key]: true }));
  void loadGalleryPreview(item)
    .then((url) => {
      if (gen !== previewGeneration) return;
      previewLoading.update((m) => {
        const next = { ...m };
        delete next[key];
        return next;
      });
      if (!url) previewFailed.update((m) => ({ ...m, [key]: true }));
    })
    .catch(() => {
      if (gen !== previewGeneration) return;
      previewLoading.update((m) => {
        const next = { ...m };
        delete next[key];
        return next;
      });
      previewFailed.update((m) => ({ ...m, [key]: true }));
    });
}

function kickoffGallery(): void {
  if (galleryStarted) return;
  galleryStarted = true;
  galleryReady.set(false);
  void ensureGalleryLoaded().then(() => {
    untracked(() => galleryReady.set(true));
    return refreshGallery(false);
  });
}

function cloneSpec(spec: ThemeSpec): ThemeSpec {
  return JSON.parse(JSON.stringify(spec)) as ThemeSpec;
}

function isBuiltinSpec(spec: ThemeSpec): boolean {
  return BUILTIN_THEMES.some((b) => b.id === spec.id);
}

function isReadonlySpec(spec: ThemeSpec): boolean {
  return isBuiltinSpec(spec) || spec.readonly === true;
}

function uniqueCopyId(sourceId: string): string {
  const base = sourceId.replace(/[^A-Za-z0-9._-]/g, "").replace(/^[^A-Za-z0-9]+/, "").slice(0, 40) || "theme";
  let n = 1;
  let candidate = `${base}-custom`;
  while (findTheme(candidate)) candidate = `${base}-custom${++n}`;
  return candidate;
}

function closeEditor(): void {
  draft.set(null);
  editingId.set(null);
  editorError.set(null);
}

function beginEdit(id: string): void {
  const spec = findTheme(id);
  if (!spec) return;
  const copy = cloneSpec(spec);
  if (isReadonlySpec(spec)) {
    copy.id = uniqueCopyId(spec.id);
    copy.name = `${spec.name} 副本`.slice(0, 80);
    delete copy.readonly;
  }
  draft.set(copy);
  editingId.set(id);
  editorError.set(null);
  importNote.set(null);
}

function patchDraft(mutator: (d: ThemeSpec) => void): void {
  const cur = draft();
  if (!cur) return;
  const next = cloneSpec(cur);
  mutator(next);
  draft.set(next);
  editorError.set(null);
}

async function saveDraft(): Promise<void> {
  const cur = draft();
  if (!cur || saving()) return;
  const checked = validateThemeSpec(cur);
  if (!checked.ok || !checked.spec) {
    editorError.set(checked.errors[0] ?? "主题校验失败");
    return;
  }
  saving.set(true);
  editorError.set(null);
  try {
    const prevAssets = themeAssets()[cur.id] ?? {};
    let out: { ok: boolean; message: string };
    if (Object.keys(prevAssets).length > 0) {
      const built = buildThemePackage(checked.spec, prevAssets);
      if (!built.ok) {
        editorError.set(built.error);
        return;
      }
      out = await importThemeBytes(built.bytes);
    } else {
      out = await importThemeText(JSON.stringify(checked.spec));
    }
    if (!out.ok) {
      editorError.set(out.message);
      return;
    }
    setActiveTheme(checked.spec.id);
    showToast(`已保存「${checked.spec.name}」`);
    closeEditor();
  } catch (e: any) {
    editorError.set(String(e?.message ?? e ?? "保存失败"));
  } finally {
    saving.set(false);
  }
}

async function pickThemeFile(): Promise<void> {
  importNote.set(null);
  try {
    const files = await pickFiles({
      mimeTypes: ["application/json", "application/zip"],
      multiple: false,
      maxBytes: MAX_THEME_IMPORT,
    });
    if (!files || files.length === 0) return;
    const picked = files[0];
    if (picked.tooLarge) {
      importNote.set("文件过大（上限 16 MB）");
      showToast("文件过大");
      return;
    }
    let out: { ok: boolean; message: string };
    if (typeof picked.base64 === "string" && picked.base64.length > 0) {
      out = await importThemeBytes(base64ToBytes(picked.base64));
    } else if (typeof picked.text === "string") {
      out = await importThemeText(picked.text);
    } else {
      importNote.set("无法读取主题文件");
      showToast("无法读取主题文件");
      return;
    }
    if (!out.ok) {
      importNote.set(out.message);
      showToast(out.message);
      return;
    }
    showToast(out.message);
  } catch {
    importNote.set("无法读取主题文件");
    showToast("无法读取主题文件");
  }
}

async function shareThemePackage(id: string): Promise<void> {
  const spec = findTheme(id);
  if (!spec || busyExportId()) return;
  const built = buildThemePackage(spec, themeAssets()[id] ?? {});
  if (!built.ok) {
    showToast(built.error);
    return;
  }
  busyExportId.set(id);
  try {
    const ok = await shareFile({ name: `${spec.id}.myt-theme.zip`, base64: bytesToBase64(built.bytes) });
    showToast(ok ? "已打开系统分享" : "当前环境无法分享主题包");
  } finally {
    busyExportId.set(null);
  }
}

function confirmRemoveTheme(): void {
  const id = removeTargetId();
  removeTargetId.set(null);
  if (!id) return;
  const res = removeCustomTheme(id);
  showToast(res.message);
  if (res.ok && editingId() === id) closeEditor();
}

function confirmRemoveRepo(): void {
  const repo = pendingRepoRemoveId();
  pendingRepoRemoveId.set(null);
  if (!repo) return;
  if (removeGalleryRepo(repo)) {
    resetPreviewUi();
    void refreshGallery(true);
  }
}

function refreshGalleryFresh(): void {
  resetPreviewUi();
  void refreshGallery(true);
}

function submitRepo(): void {
  if (!galleryReady()) {
    repoError.set("仓库配置加载中，请稍候");
    return;
  }
  const value = repoInput().trim();
  if (!addGalleryRepo(value)) {
    repoError.set("仓库地址无效，需为 https:// 开头的仓库地址");
    return;
  }
  repoError.set(null);
  repoInput.set("");
  refreshGalleryFresh();
}

// ---------- editor controls ----------

function ColorEditor(props: { mode: ThemeMode }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const d = draft();
    if (!d) return null;
    const mode = props.mode;
    const colors = mode === "light" ? d.light : d.dark;
    if (!colors) {
      const other = mode === "light" ? d.dark : d.light;
      return (
        <View style={{ gap: 8 }}>
          <Txt size={12.5} tone="muted">{mode === "light" ? "未定义浅色调色板" : "未定义深色调色板"}</Txt>
          {other ? (
            <View style={{ flexDirection: "row" }}>
              <PillButton
                label={mode === "light" ? "从深色复制" : "从浅色复制"}
                testID={`theme-copy-palette-${mode}`}
                onPress={() => patchDraft((dd) => {
                  const src = mode === "light" ? dd.dark : dd.light;
                  if (!src) return;
                  if (mode === "light") dd.light = { ...src };
                  else dd.dark = { ...src };
                })}
              />
            </View>
          ) : null}
        </View>
      );
    }
    const keys: string[] = [...REQUIRED_COLORS, ...OPTIONAL_COLORS];
    return (
      <View style={{ gap: 8 }}>
        {keys.map((key) => {
          const required = (REQUIRED_COLORS as readonly string[]).includes(key);
          const raw = (colors as any)[key] as string | undefined;
          return (
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <View style={{ width: 22, height: 22, borderRadius: 6, backgroundColor: isColor(raw) ? raw : p.track }} />
              <View style={{ flex: 1 }}>
                <Input
                  testID={`theme-color-${mode}-${key}`}
                  value={raw ?? ""}
                  placeholder={required ? "#rrggbb" : "自动"}
                  onChange={(e: { value: string }) => {
                    const val = e.value.trim();
                    patchDraft((dd) => {
                      const c: any = mode === "light" ? dd.light : dd.dark;
                      if (!c) return;
                      if (val === "" && !required) delete c[key];
                      else c[key] = val;
                    });
                  }}
                  style={{ height: 38, paddingHorizontal: 12, borderRadius: 10, backgroundColor: p.panel2, color: p.ink, placeholderColor: p.dim, caretColor: p.accent, fontSize: 13, fontFamily: r.typography.mono }}
                />
              </View>
              <Txt size={11} tone={required ? "soft" : "dim"} style={{ width: 56 }}>{key}</Txt>
            </View>
          );
        })}
      </View>
    );
  };
}

function ChipsRow(props: { label: string; options: Array<[string, string]>; value: string; onSelect: (value: string) => void; testID?: string }) {
  return () => {
    return (
      <View style={{ gap: 8 }}>
        <Txt size={12.5} tone="muted">{props.label}</Txt>
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
          {props.options.map(([value, label]) => (
            <Chip
             
              label={label}
              selected={props.value === value}
              testID={props.testID ? `${props.testID}-${value || "none"}` : undefined}
              onPress={() => props.onSelect(value)}
            />
          ))}
        </View>
      </View>
    );
  };
}

function DraftPreview() {
  return () => {
    const d = draft();
    if (!d) return null;
    let resolved;
    try {
      resolved = resolveTheme(d, { mode: effectiveMode(), a11y: a11y() });
    } catch {
      return <Txt size={12.5} tone="danger">预览不可用</Txt>;
    }
    const pp = resolved.palette;
    return (
      <View testID="theme-editor-preview" style={{ borderRadius: 16, backgroundColor: pp.bg, padding: 16, gap: 12 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
          <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: pp.bg }} />
          <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: pp.panel, marginLeft: -14 }} />
          <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: pp.accent, marginLeft: -14 }} />
          <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: pp.ink, marginLeft: -14 }} />
          <Txt size={12.5} tone="muted" style={{ marginLeft: 4, color: pp.muted }}>
            {`${d.name || "未命名"} · ${resolved.mode === "dark" ? "深色" : "浅色"}`}
          </Txt>
        </View>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
          <View style={{ width: 52, height: 52, borderRadius: Math.min(resolved.cardRadius, 16), backgroundColor: pp.coverbg }} />
          <View style={{ flex: 1, gap: 4 }}>
            <Txt size={14} weight={600} color={pp.ink} numberOfLines={1}>示例标题</Txt>
            <Txt size={12.5} color={pp.accent} numberOfLines={1}>当前歌词行</Txt>
            <Txt size={12} color={pp.muted} numberOfLines={1}>下一句歌词预览</Txt>
          </View>
        </View>
        <View style={{ height: 4, borderRadius: 2, backgroundColor: pp.track, overflow: "hidden" }}>
          <View style={{ width: "42%", height: 4, backgroundColor: pp.accent }} />
        </View>
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
          <View style={{ height: 30, paddingHorizontal: 14, borderRadius: Math.min(resolved.radius, 15), backgroundColor: pp.accent, alignItems: "center", justifyContent: "center" }}>
            <Txt size={12.5} weight={600} color={pp.on_accent}>播放</Txt>
          </View>
          <View style={{ height: 30, paddingHorizontal: 14, borderRadius: Math.min(resolved.radius, 15), backgroundColor: pp.panel2, alignItems: "center", justifyContent: "center" }}>
            <Txt size={12.5} weight={600} color={pp.soft}>队列</Txt>
          </View>
        </View>
      </View>
    );
  };
}

function EditorForm() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const d = draft();
    if (!d) return null;
    const validation = validateThemeSpec(d);
    const editableId = editingId() !== d.id;
    const assets = d.assets ?? [];
    const images = assets.filter((a) => a.kind === "image").map((a) => a.id);
    const fonts = assets.filter((a) => a.kind === "font").map((a) => a.id);
    const style: ThemeStyle = d.style ?? {};
    const effects: ThemeEffects = d.effects ?? {};
    const ps: PlayerStyle = d.player_style ?? {};
    const ls: LyricStyle = d.lyric_style ?? {};
    const layers = d.background ?? {};
    const isSaving = saving();

    const setStyle = (mut: (s: ThemeStyle) => void) => patchDraft((dd) => {
      if (!dd.style) dd.style = {};
      mut(dd.style);
    });
    const setEffects = (mut: (e: ThemeEffects) => void) => patchDraft((dd) => {
      if (!dd.effects) dd.effects = {};
      mut(dd.effects);
    });
    const setPlayer = (mut: (x: PlayerStyle) => void) => patchDraft((dd) => {
      if (!dd.player_style) dd.player_style = {};
      mut(dd.player_style);
    });
    const setLyric = (mut: (x: LyricStyle) => void) => patchDraft((dd) => {
      if (!dd.lyric_style) dd.lyric_style = {};
      mut(dd.lyric_style);
    });
    const patchLayer = (mode: ThemeMode, mut: (layer: BackgroundLayer) => void) => patchDraft((dd) => {
      if (!dd.background) dd.background = {};
      const existing = dd.background[mode];
      if (!existing && images.length === 0) return;
      const layer: BackgroundLayer = existing ? { ...existing } : { asset: images[0] };
      mut(layer);
      dd.background[mode] = layer;
    });
    const clearLayer = (mode: ThemeMode) => patchDraft((dd) => {
      if (!dd.background) return;
      delete dd.background[mode];
      if (!dd.background.light && !dd.background.dark) delete dd.background;
    });
    const selectedControls: PlayerControl[] = ps.controls && ps.controls.length > 0 ? ps.controls : ["prev", "play", "next"];
    const toggleControl = (c: PlayerControl) => {
      const has = selectedControls.includes(c);
      if (has) {
        if (c === "play") {
          showToast("播放按钮不可移除");
          return;
        }
        setPlayer((x) => {
          x.controls = selectedControls.filter((v) => v !== c);
        });
      } else {
        setPlayer((x) => {
          x.controls = CONTROL_OPTIONS.map(([id]) => id).filter((id) => selectedControls.includes(id) || id === c);
        });
      }
    };
    const setFont = (key: "font_ui" | "font_body" | "font_title" | "font_mono", value: string) => setStyle((s) => {
      const text = value.trim();
      if (text) (s as any)[key] = text;
      else delete (s as any)[key];
    });
    const renderActions = () => (
      <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
        <PillButton label={isSaving ? "保存中" : "保存并应用"} primary disabled={isSaving} testID="theme-editor-save" onPress={() => void saveDraft()} />
        <PillButton label="取消" disabled={isSaving} testID="theme-editor-cancel" onPress={closeEditor} />
      </View>
    );

    return (
      <View testID="theme-editor-form" style={{ gap: 18 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
          <View style={{ flex: 1 }}>
            <SectionTitle label="编辑主题" />
          </View>
          {renderActions()}
        </View>

        {validation.errors.length > 0 ? (
          <View testID="theme-editor-errors" style={{ gap: 2 }}>
            {validation.errors.slice(0, 4).map((msg) => (
              <Txt size={12.5} tone="danger">{msg}</Txt>
            ))}
          </View>
        ) : null}
        {validation.warnings.length > 0 ? (
          <View testID="theme-editor-warnings" style={{ gap: 2 }}>
            {validation.warnings.slice(0, 2).map((msg) => (
              <Txt size={12} tone="muted">{msg}</Txt>
            ))}
          </View>
        ) : null}
        {editorError() ? <Txt size={13} tone="danger" testID="theme-editor-error">{editorError()}</Txt> : null}

        <DraftPreview />

        <View style={{ gap: 10 }}>
          <SectionTitle label="基本信息" />
          <TextField label="名称" value={d.name} testID="theme-editor-name" onChange={(v) => patchDraft((dd) => { dd.name = v; })} />
          <TextField label="作者" value={d.author ?? ""} placeholder="未署名" testID="theme-editor-author" onChange={(v) => patchDraft((dd) => { const t = v.trim(); if (t) dd.author = v; else delete dd.author; })} />
          {editableId ? (
            <TextField label="主题 ID" value={d.id} testID="theme-editor-id" onChange={(v) => patchDraft((dd) => { dd.id = v.trim(); })} />
          ) : (
            <InfoRow label="主题 ID" value={d.id} testID="theme-editor-id" />
          )}
        </View>

        <View style={{ gap: 10 }}>
          <SectionTitle label="浅色调色板" />
          <ColorEditor mode="light" />
        </View>
        <View style={{ gap: 10 }}>
          <SectionTitle label="深色调色板" />
          <ColorEditor mode="dark" />
        </View>

        <View style={{ gap: 4 }}>
          <SectionTitle label="样式" />
          <Stepper label="圆角" value={style.radius ?? 10} min={0} max={48} step={1} testID="theme-stepper-radius" onChange={(v) => setStyle((s) => { s.radius = v; })} />
          <Stepper label="卡片圆角" value={style.card_radius ?? Math.max(style.radius ?? 10, 14)} min={0} max={48} step={1} testID="theme-stepper-card-radius" onChange={(v) => setStyle((s) => { s.card_radius = v; })} />
          <Stepper label="描边宽度" value={style.border_width ?? 1} min={0} max={4} step={1} testID="theme-stepper-border" onChange={(v) => setStyle((s) => { s.border_width = v; })} />
          <Stepper label="阴影" value={style.shadow ?? 0.6} min={0} max={4} step={0.1} testID="theme-stepper-shadow" onChange={(v) => setStyle((s) => { s.shadow = v; })} />
          <Stepper label="模糊" value={style.blur ?? 0} min={0} max={40} step={1} testID="theme-stepper-blur" onChange={(v) => setStyle((s) => { s.blur = v; })} />
          <ToggleRow label="衬线标题" checked={Boolean(style.serif)} testID="theme-toggle-serif" onChange={(v) => setStyle((s) => { s.serif = v; })} />
          <ToggleRow label="直角风格" checked={Boolean(style.sharp)} testID="theme-toggle-sharp" onChange={(v) => setStyle((s) => { s.sharp = v; })} />
          <TextField label="界面字体" value={style.font_ui ?? ""} placeholder="默认" testID="theme-font-ui" onChange={(v) => setFont("font_ui", v)} />
          <TextField label="正文字体" value={style.font_body ?? ""} placeholder="默认" testID="theme-font-body" onChange={(v) => setFont("font_body", v)} />
          <TextField label="标题字体" value={style.font_title ?? ""} placeholder="默认" testID="theme-font-title" onChange={(v) => setFont("font_title", v)} />
          <TextField label="等宽字体" value={style.font_mono ?? ""} placeholder="默认" testID="theme-font-mono" onChange={(v) => setFont("font_mono", v)} />
        </View>

        <View style={{ gap: 10 }}>
          <SectionTitle label="特效与背景" />
          <ChipsRow
            label="背景特效"
            options={[["none", "无"], ["glow", "光晕"], ["scanlines", "扫描线"], ["grain", "颗粒"], ["ripple", "涟漪"]]}
            value={effects.background ?? "none"}
            testID="theme-effect-bg"
            onSelect={(v) => setEffects((e) => { e.background = v as ThemeEffects["background"]; })}
          />
          <Stepper label="特效强度" value={effects.intensity ?? 0.5} display={`${Math.round((effects.intensity ?? 0.5) * 100)}%`} min={0} max={1} step={0.1} testID="theme-stepper-intensity" onChange={(v) => setEffects((e) => { e.intensity = v; })} />
          <ToggleRow label="封面光晕" checked={effects.cover_glow === true} testID="theme-toggle-cover-glow" onChange={(v) => setEffects((e) => { e.cover_glow = v; })} />

          {images.length > 0 ? (
            <>
              {(["light", "dark"] as ThemeMode[]).map((mode) => {
                const layer = layers[mode];
                const label = mode === "light" ? "浅色背景图" : "深色背景图";
                return (
                  <View style={{ gap: 8 }}>
                    <ChipsRow
                      label={label}
                      options={[["", "无"], ...images.map((id): [string, string] => [id, id])]}
                      value={layer?.asset ?? ""}
                      testID={`theme-bg-${mode}`}
                      onSelect={(v) => {
                        if (!v) clearLayer(mode);
                        else patchLayer(mode, (l) => { l.asset = v; });
                      }}
                    />
                    {layer ? (
                      <>
                        <ChipsRow
                          label="填充方式"
                          options={[["cover", "裁切"], ["contain", "适应"], ["stretch", "拉伸"], ["tile", "平铺"]]}
                          value={layer.fit ?? "cover"}
                          testID={`theme-bg-${mode}-fit`}
                          onSelect={(v) => patchLayer(mode, (l) => { l.fit = v as BackgroundFit; })}
                        />
                        <Stepper label="不透明度" value={layer.opacity ?? 1} display={`${Math.round((layer.opacity ?? 1) * 100)}%`} min={0} max={1} step={0.1} testID={`theme-bg-${mode}-opacity`} onChange={(v) => patchLayer(mode, (l) => { l.opacity = v; })} />
                        <Stepper label="背景模糊" value={layer.blur ?? 0} min={0} max={40} step={1} testID={`theme-bg-${mode}-blur`} onChange={(v) => patchLayer(mode, (l) => { l.blur = v; })} />
                        <Stepper label="压暗" value={layer.dim ?? 0} display={`${Math.round((layer.dim ?? 0) * 100)}%`} min={0} max={1} step={0.1} testID={`theme-bg-${mode}-dim`} onChange={(v) => patchLayer(mode, (l) => { l.dim = v; })} />
                      </>
                    ) : null}
                  </View>
                );
              })}
            </>
          ) : (
            <Txt size={12} tone="dim" testID="theme-editor-no-images">未声明图片资源，背景图需通过主题包导入</Txt>
          )}
        </View>

        {d.schema === 1 ? (
          <View style={{ gap: 8 }}>
            <Txt size={12.5} tone="muted">schema 1 主题不含播放页与歌词样式</Txt>
            <View style={{ flexDirection: "row" }}>
              <PillButton label="升级到 schema 2" testID="theme-editor-upgrade-schema" onPress={() => patchDraft((dd) => { dd.schema = 2; })} />
            </View>
          </View>
        ) : (
          <>
            <View style={{ gap: 12 }}>
              <SectionTitle label="播放页样式" />
              <ChipsRow
                label="版式"
                options={[["cover", "封面"], ["vinyl", "黑胶"], ["poster", "海报"], ["minimal", "极简"]]}
                value={ps.archetype ?? "cover"}
                testID="theme-player-archetype"
                onSelect={(v) => setPlayer((x) => { x.archetype = v as PlayerStyle["archetype"]; })}
              />
              <ChipsRow
                label="封面形状"
                options={[["square", "方形"], ["circle", "圆形"], ["disc", "唱片"], ["hidden", "隐藏"]]}
                value={ps.cover ?? "square"}
                testID="theme-player-cover"
                onSelect={(v) => setPlayer((x) => { x.cover = v as PlayerStyle["cover"]; })}
              />
              <View style={{ gap: 8 }}>
                <Txt size={12.5} tone="muted">控制按钮</Txt>
                <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8 }}>
                  {CONTROL_OPTIONS.map(([id, label]) => (
                    <Chip
                     
                      label={label}
                      selected={selectedControls.includes(id)}
                      testID={`theme-player-control-${id}`}
                      onPress={() => toggleControl(id)}
                    />
                  ))}
                </View>
              </View>
              <ChipsRow
                label="进度条"
                options={[["line", "线条"], ["waveform", "波形"], ["segmented", "分段"], ["hidden", "隐藏"]]}
                value={ps.progress ?? "line"}
                testID="theme-player-progress"
                onSelect={(v) => setPlayer((x) => { x.progress = v as PlayerStyle["progress"]; })}
              />
              <ChipsRow
                label="取色"
                options={[["theme", "跟随主题"], ["cover", "封面取色"]]}
                value={ps.palette ?? "theme"}
                testID="theme-player-palette"
                onSelect={(v) => setPlayer((x) => { x.palette = v as PlayerStyle["palette"]; })}
              />
              <ChipsRow
                label="播放页背景"
                options={[["theme", "主题"], ["cover_blur", "封面模糊"], ["asset", "自定义图片"]]}
                value={ps.background ?? "theme"}
                testID="theme-player-background"
                onSelect={(v) => setPlayer((x) => {
                  x.background = v as PlayerStyle["background"];
                  if (v === "asset") {
                    if ((!x.background_asset || !images.includes(x.background_asset)) && images.length > 0) x.background_asset = images[0];
                  } else {
                    delete x.background_asset;
                  }
                })}
              />
              {ps.background === "asset" ? (
                images.length > 0 ? (
                  <ChipsRow
                    label="背景图片"
                    options={images.map((id): [string, string] => [id, id])}
                    value={ps.background_asset ?? ""}
                    testID="theme-player-background-asset"
                    onSelect={(v) => setPlayer((x) => { x.background_asset = v; })}
                  />
                ) : (
                  <Txt size={12} tone="danger">自定义背景需要图片资源，请先导入主题包</Txt>
                )
              ) : null}
            </View>

            <View style={{ gap: 12 }}>
              <SectionTitle label="歌词样式" />
              <ChipsRow
                label="布局"
                options={[["scroll", "滚动"], ["focus", "聚焦"], ["split", "分栏"], ["paper", "纸质"]]}
                value={ls.layout ?? "scroll"}
                testID="theme-lyric-layout"
                onSelect={(v) => setLyric((x) => { x.layout = v as LyricStyle["layout"]; })}
              />
              <ChipsRow
                label="对齐"
                options={[["center", "居中"], ["left", "左对齐"]]}
                value={ls.align ?? "center"}
                testID="theme-lyric-align"
                onSelect={(v) => setLyric((x) => { x.align = v as LyricStyle["align"]; })}
              />
              <ChipsRow
                label="高亮"
                options={[["line", "行"], ["word", "逐词"], ["word_sweep", "扫过"], ["gradient", "渐变"]]}
                value={ls.highlight ?? "line"}
                testID="theme-lyric-highlight"
                onSelect={(v) => setLyric((x) => { x.highlight = v as LyricStyle["highlight"]; })}
              />
              <ChipsRow
                label="歌词特效"
                options={[["none", "无"], ["glow", "光晕"], ["snow", "雪"], ["sand", "沙"], ["ripple", "涟漪"], ["wave", "波浪"]]}
                value={ls.effect ?? "none"}
                testID="theme-lyric-effect"
                onSelect={(v) => setLyric((x) => { x.effect = v as LyricStyle["effect"]; })}
              />
              <Stepper label="特效强度" value={ls.effect_intensity ?? 0.5} display={`${Math.round((ls.effect_intensity ?? 0.5) * 100)}%`} min={0} max={1} step={0.1} testID="theme-stepper-lyric-intensity" onChange={(v) => setLyric((x) => { x.effect_intensity = v; })} />
              <Stepper label="当前行字号" value={ls.sizes?.current ?? 1.15} display={`${Math.round((ls.sizes?.current ?? 1.15) * 100)}%`} min={0.5} max={2.5} step={0.05} testID="theme-stepper-lyric-current" onChange={(v) => setLyric((x) => { x.sizes = { ...(x.sizes ?? {}), current: v }; })} />
              <Stepper label="其他行字号" value={ls.sizes?.other ?? 1} display={`${Math.round((ls.sizes?.other ?? 1) * 100)}%`} min={0.5} max={2.5} step={0.05} testID="theme-stepper-lyric-other" onChange={(v) => setLyric((x) => { x.sizes = { ...(x.sizes ?? {}), other: v }; })} />
              {fonts.length > 0 ? (
                <ChipsRow
                  label="歌词字体"
                  options={[["", "默认"], ...fonts.map((id): [string, string] => [id, id])]}
                  value={ls.font_asset ?? ""}
                  testID="theme-lyric-font"
                  onSelect={(v) => setLyric((x) => {
                    if (v) x.font_asset = v;
                    else delete x.font_asset;
                  })}
                />
              ) : null}
            </View>
          </>
        )}

        <View style={{ gap: 4 }}>
          <SectionTitle label="资源" />
          {assets.length === 0 ? (
            <Txt size={12.5} tone="muted">未声明资源</Txt>
          ) : (
            assets.map((a) => <InfoRow label={`${a.kind} · ${a.id}`} value={a.path} />)
          )}
        </View>

        {renderActions()}
      </View>
    );
  };
}

// ---------- theme list & gallery ----------

function ThemeRow(props: { spec: ThemeSpec }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const spec = props.spec;
    const active = activeThemeId() === spec.id;
    const builtin = isBuiltinSpec(spec);
    const readonly = isReadonlySpec(spec);
    const bg = spec.light?.bg ?? spec.dark?.bg ?? p.panel2;
    const accent = spec.light?.accent ?? spec.dark?.accent ?? p.accent;
    const ink = spec.light?.ink ?? spec.dark?.ink ?? p.ink;
    const meta = [
      spec.author || "未署名",
      builtin ? "内置" : readonly ? "只读" : "自定义",
      `schema ${spec.schema}`,
      spec.assets && spec.assets.length > 0 ? `${spec.assets.length} 个资源` : "",
    ].filter(Boolean).join(" · ");
    const busy = busyExportId() === spec.id;
    return (
      <View testID={`android-theme-row-${spec.id}`} style={{ gap: 8, paddingVertical: 6 }}>
        <View
          role="button"
          accessibilityLabel={`使用 ${spec.name}`}
          accessibilityState={{ selected: active }}
          testID={`android-theme-select-${spec.id}`}
          onPress={() => setActiveTheme(spec.id)}
          style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 6, ...pressMotion(r) } as any}
          activeStyle={{ opacity: 0.7 } as any}
        >
          <View style={{ flexDirection: "row", width: 46 }}>
            <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: bg }} />
            <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: accent, marginLeft: -12 }} />
            <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: ink, marginLeft: -12 }} />
          </View>
          <View style={{ flex: 1, gap: 2 }}>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
              <Txt size={15.5} weight={600} numberOfLines={1} style={{ flexShrink: 1 }}>{spec.name}</Txt>
              {active ? <Txt size={11.5} weight={600} tone="accent">当前</Txt> : null}
            </View>
            <Txt size={12} tone="muted" numberOfLines={1}>{meta}</Txt>
          </View>
          <Icon name={active ? "check" : "chevron-right"} size={16} color={active ? p.accent : p.dim} />
        </View>
        {active || !readonly ? (
          <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
            <PillButton label="编辑" primary={active} testID={`android-theme-edit-${spec.id}`} onPress={() => beginEdit(spec.id)} />
            <PillButton label="导出 JSON" testID={`android-theme-export-${spec.id}`} onPress={() => void exportThemeJson(spec.id)} />
            <PillButton label={busy ? "打包中" : "分享主题包"} disabled={busy} testID={`android-theme-share-${spec.id}`} onPress={() => void shareThemePackage(spec.id)} />
            {!readonly ? (
              <PillButton label="移除" danger disabled={busy} testID={`android-theme-remove-${spec.id}`} onPress={() => removeTargetId.set(spec.id)} />
            ) : null}
          </View>
        ) : null}
      </View>
    );
  };
}

function repoHost(url: string): string {
  return url.replace(/^https:\/\//, "").replace(/^github\.com\//, "GitHub · ");
}

function GalleryItemRow(props: { item: GalleryItem }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const item = props.item;
    const st = galleryState();
    const key = previewKey(item);
    const url = st.previews[key];
    const loadingPreview = Boolean(previewLoading()[key]);
    const failedPreview = Boolean(previewFailed()[key]);
    if (!url && !loadingPreview && !failedPreview) {
      queueMicrotask(() => ensurePreview(item));
    }
    const downloading = st.downloadingKey === itemKey(item.kind, item.id);
    const selected =
      item.kind === "theme"
        ? activeThemeId() === item.id
        : item.kind === "player"
          ? st.selectedPlayerId === item.id
          : st.selectedLyricId === item.id;
    const onPress = () => {
      clearGalleryActionError(item.kind);
      if (item.kind === "player") void selectRemotePlayer(item);
      else if (item.kind === "lyric") void selectRemoteLyric(item);
      else void activateGalleryTheme(item);
    };
    const subtitle = [item.author, item.repoUrl.replace(/^https:\/\//, "").split("/")[0]].filter(Boolean).join(" · ");
    return (
      <View
        role="button"
        accessibilityLabel={`使用 ${item.name}`}
        accessibilityState={{ selected }}
        testID={`android-gallery-item-${item.kind}-${item.id}`}
        onPress={onPress}
        style={{ flexDirection: "row", alignItems: "center", gap: 12, paddingVertical: 8, ...pressMotion(r) } as any}
        activeStyle={{ opacity: 0.7 } as any}
      >
        <View style={{ width: 76, height: 52, borderRadius: Math.min(r.cardRadius, 12), overflow: "hidden", backgroundColor: p.panel2 }}>
          {url ? (
            <Image src={url} style={{ width: 76, height: 52, objectFit: "cover" } as any} />
          ) : (
            <View style={{ width: 76, height: 52, alignItems: "center", justifyContent: "center", backgroundImage: `linear-gradient(135deg, ${p.panel2}, ${alpha(p.accent, 0.16)})` }}>
              <Icon name={item.kind === "theme" ? "theme" : "disc"} size={22} color={p.muted} />
            </View>
          )}
          {downloading ? (
            <View style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, backgroundColor: alpha(p.bg, 0.62), alignItems: "center", justifyContent: "center" }}>
              <Txt size={11} weight={600} tone="soft">下载中</Txt>
            </View>
          ) : !url && loadingPreview ? (
            <View style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, alignItems: "center", justifyContent: "center" }}>
              <Txt size={10.5} weight={500} tone="muted">加载中</Txt>
            </View>
          ) : !url && failedPreview ? (
            <View style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, alignItems: "center", justifyContent: "center" }}>
              <Txt size={10.5} weight={500} tone="dim">无预览</Txt>
            </View>
          ) : null}
        </View>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={14.5} weight={selected ? 700 : 600} tone={selected ? "accent" : "ink"} numberOfLines={1}>{item.name}</Txt>
          <Txt size={12} tone="muted" numberOfLines={1}>{subtitle || item.id}</Txt>
        </View>
        {selected ? (
          <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: p.accent, alignItems: "center", justifyContent: "center" }}>
            <Icon name="check" size={13} color={p.on_accent} />
          </View>
        ) : null}
      </View>
    );
  };
}

function GallerySection() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const st = galleryState();
    const repos = st.repos;
    const ready = galleryReady();
    const offline = offlineSummary(st);
    const kind = onlineKind();
    const items = st.catalog.filter((i) => i.kind === kind);
    const error = st.actionErrorKind === kind ? st.actionError : null;
    const kinds: Array<[GalleryKind, string]> = [["theme", "主题"], ["player", "播放器样式"], ["lyric", "歌词样式"]];

    return (
      <View style={{ gap: 14 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
          <View style={{ flex: 1 }}>
            <SectionTitle label="主题仓库" />
          </View>
          <Txt size={12} tone="dim">{offline ?? `${repos.length} 个仓库`}</Txt>
          <PillButton label={st.refreshing ? "刷新中" : "刷新"} disabled={st.refreshing} testID="android-gallery-refresh" onPress={() => { if (!st.refreshing) refreshGalleryFresh(); }} />
        </View>

        {offline ? <Txt size={12.5} tone="soft" testID="android-gallery-offline">{offline}</Txt> : null}
        {st.catalogError ? <Txt size={12.5} tone="muted" testID="android-gallery-catalog-error">{st.catalogError}</Txt> : null}

        <View style={{ gap: 4 }}>
          {repos.map((repo, index) => (
            <View testID={`android-gallery-repo-${index}`} style={{ flexDirection: "row", alignItems: "center", gap: 8, paddingVertical: 5 }}>
              <Txt size={12} tone="dim" style={{ width: 16 }}>{index + 1}</Txt>
              <View style={{ flex: 1 }}>
                <Txt size={13.5} weight={600} numberOfLines={1}>{repoHost(repo)}</Txt>
                <Txt size={11.5} tone="dim" numberOfLines={1}>{repo}</Txt>
              </View>
              <View role="button" accessibilityLabel={`上移 ${repo}`} testID={`android-gallery-repo-up-${index}`} onPress={() => { if (ready && moveGalleryRepo(repo, -1)) refreshGalleryFresh(); }} style={{ height: 28, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", opacity: !ready || index === 0 ? 0.4 : 1 }}>
                <Txt size={12} tone="soft">上移</Txt>
              </View>
              <View role="button" accessibilityLabel={`下移 ${repo}`} testID={`android-gallery-repo-down-${index}`} onPress={() => { if (ready && moveGalleryRepo(repo, 1)) refreshGalleryFresh(); }} style={{ height: 28, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", opacity: !ready || index === repos.length - 1 ? 0.4 : 1 }}>
                <Txt size={12} tone="soft">下移</Txt>
              </View>
              <View role="button" accessibilityLabel={`移出 ${repo}`} testID={`android-gallery-repo-remove-${index}`} onPress={() => { if (ready) pendingRepoRemoveId.set(repo); }} style={{ height: 28, paddingHorizontal: 9, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center", opacity: ready ? 1 : 0.4 }}>
                <Txt size={12} tone="muted">移出</Txt>
              </View>
            </View>
          ))}
        </View>

        <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 8 }}>
          <TextField value={repoInput()} placeholder="https://github.com/owner/repo" testID="android-repo-input" onChange={(v) => { repoInput.set(v); repoError.set(null); }} />
          <PillButton label="添加" primary disabled={!ready} testID="android-repo-add" onPress={submitRepo} />
          <PillButton label="默认" disabled={!ready} testID="android-repo-restore-default" onPress={() => { if (ready && restoreDefaultGalleryRepo()) refreshGalleryFresh(); }} />
        </View>
        {repoError() ? <Txt size={12.5} tone="danger" testID="android-repo-error">{repoError()}</Txt> : null}

        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
          {kinds.map(([id, label]) => (
            <Chip label={label} selected={kind === id} testID={`android-gallery-kind-${id}`} onPress={() => onlineKind.set(id)} />
          ))}
        </View>

        {items.length === 0 ? (
          <Txt size={13} tone="muted" testID={`android-gallery-empty-${kind}`}>
            {st.refreshing
              ? "正在加载…"
              : st.catalogError
                ? "仓库暂不可用，检查网络后刷新"
                : kind === "theme" ? "仓库暂无主题" : kind === "player" ? "仓库暂无播放器样式" : "仓库暂无歌词样式"}
          </Txt>
        ) : (
          <View style={{ gap: 2 }}>
            {items.map((item) => (
              <GalleryItemRow item={item} />
            ))}
          </View>
        )}
        {error ? <Txt size={12.5} tone="danger" testID={`android-gallery-error-${kind}`}>{error}</Txt> : null}
      </View>
    );
  };
}

export function AndroidThemeEditorPage() {
  kickoffGallery();
  effect(() => {
    return () => {
      untracked(() => {
        closeEditor();
        importNote.set(null);
        removeTargetId.set(null);
        pendingRepoRemoveId.set(null);
        repoError.set(null);
        repoInput.set("");
        resetPreviewUi();
      });
    };
  });
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const themes = themeSpecs();
    const removeTarget = removeTargetId() ? findTheme(removeTargetId()) : null;
    const repoRemoveTarget = pendingRepoRemoveId();
    const editing = draft() !== null;

    return (
      <View style={{ flex: 1, backgroundColor: p.bg, position: "relative" }}>
        <ScreenHeader
          title="主题与样式"
          onBack={goBack}
          right={
            <View
              role="button"
              accessibilityLabel="导入主题文件"
              testID="android-theme-import"
              onPress={() => void pickThemeFile()}
              style={{ flexDirection: "row", alignItems: "center", gap: 4, height: 36, paddingHorizontal: 14, borderRadius: 999, backgroundColor: p.panel2 }}
            >
              <Icon name="download" size={16} color={p.soft} />
              <Txt size={13.5} weight={600} tone="soft">导入</Txt>
            </View>
          }
        />
        <Scroll style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 2, paddingBottom: 160, gap: 22 }}>
            {importNote() ? <Txt size={13} tone="danger" testID="android-theme-import-error">{importNote()}</Txt> : null}

            {editing ? <EditorForm /> : null}

            <View style={{ gap: 2 }}>
              <SectionTitle label="本地主题" />
              {themes.map((spec) => (
                <ThemeRow spec={spec} />
              ))}
            </View>

            <GallerySection />
          </View>
        </Scroll>

        {removeTarget ? (
          <ConfirmDialog
            testID={`android-theme-remove-dialog-${removeTarget.id}`}
            title={`移除「${removeTarget.name}」`}
            message="主题与随附资源将从本机删除。"
            confirmLabel="移除"
            danger
            onCancel={() => removeTargetId.set(null)}
            onConfirm={confirmRemoveTheme}
          />
        ) : null}
        {repoRemoveTarget ? (
          <ConfirmDialog
            testID="android-gallery-repo-remove-dialog"
            title="移出主题仓库"
            message={`将移出 ${repoRemoveTarget}，并清除它在本机的缓存条目与预览。`}
            confirmLabel="移出"
            danger
            onCancel={() => pendingRepoRemoveId.set(null)}
            onConfirm={confirmRemoveRepo}
          />
        ) : null}
      </View>
    );
  };
}
