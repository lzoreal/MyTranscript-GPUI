// Android home module customization sheet: top-bar entry, layout editor (reorder / remove /
// reset) and add-component gallery with category chips and style-variant cards.
// Every action commits to the persisted home layout immediately and the home page re-renders.

import { Canvas, Scroll, View, safeArea, signal, windowSize } from "nsh";
import { resolvedTheme, screen, track } from "../../store";
import { Icon, Txt, pressMotion } from "../../ui";
import { alpha, luminance } from "../../theme/color";
import type { IconName } from "../../ui";
import { chromeState, chromeTopOffset } from "../shell/navigation";
import { musicAvailability } from "./adapters";
import {
  HOME_CATEGORIES,
  HOME_MODULES,
  allVariants,
  dropHomeModule,
  enabledCount,
  excludedSet,
  homeLayoutState,
  isDefaultLayout,
  isFixedModule,
  isHomeModuleKey,
  moduleDef,
  moveHomeModuleVisible,
  parseHidden,
  resetHomeModules,
  setHomeModuleStyle,
  styleOf,
  toggleHomeModule,
  visibleLayout,
  type HomeModuleCategory,
  type HomeModuleKey,
} from "./modules";

export const homeModulesSheetOpen = signal(false);
export const homeModulesSheetView = signal<"layout" | "gallery">("layout");
export const homeGalleryCategory = signal<HomeModuleCategory | "all">("all");
const dragOverKey = signal<HomeModuleKey | null>(null);

/** Bottom padding that keeps the sheet footer above the floating dock / mini player. */
function sheetBottomPad(): number {
  const insets = safeArea();
  const chrome = chromeState(screen(), track() !== null);
  return Math.max(insets.bottom, 10) + 8 + chromeTopOffset(chrome);
}

function sheetMaxHeight(): number {
  return Math.max(340, Math.round(windowSize().height * 0.84));
}

export function openHomeModulesSheet(): void {
  homeModulesSheetView.set("layout");
  homeGalleryCategory.set("all");
  dragOverKey.set(null);
  homeModulesSheetOpen.set(true);
}

export function closeHomeModulesSheet(): void {
  homeModulesSheetOpen.set(false);
  dragOverKey.set(null);
}

/** Modules that are currently blocked by a missing parent capability (real availability). */
function blockedModules(): Set<HomeModuleKey> {
  const out = new Set<HomeModuleKey>();
  if (!musicAvailability().available) out.add("Music");
  return out;
}

function blockedLabelOf(key: HomeModuleKey): string | null {
  if (key === "Music" && !musicAvailability().available) return "音乐插件未启用";
  return null;
}

const MODULE_ICONS: Record<HomeModuleKey, IconName> = {
  Hero: "play",
  Resume: "play",
  Queue: "queue",
  Inbox: "library",
  Shows: "library",
  Latest: "queue",
  Replay: "repeat",
  Shortcuts: "heart",
  Discover: "search",
  Calendar: "info",
  Stats: "queue",
  Vocab: "library",
  Music: "disc",
  Radio: "radio",
  Heatmap: "queue",
  Milestone: "info",
  Categories: "library",
  Achievements: "check",
  YearMonths: "queue",
  RandomPick: "shuffle",
};

function GridGlyph() {
  return () => {
    return (
      <Canvas
        style={{ width: 18, height: 18 }}
        draw={(cx: any, size: any) => {
          const p = resolvedTheme().palette;
          const s = Math.min(size.width, size.height);
          cx.clearRect(0, 0, size.width, size.height);
          cx.save();
          cx.scale(s / 24, s / 24);
          cx.fillStyle = p.soft;
          cx.fillRect(4, 4, 7, 7);
          cx.fillRect(13, 4, 7, 7);
          cx.fillRect(4, 13, 7, 7);
          cx.fillRect(13, 13, 7, 7);
          cx.restore();
        }}
      />
    );
  };
}

function GripGlyph() {
  return () => {
    return (
      <Canvas
        style={{ width: 16, height: 16 }}
        draw={(cx: any, size: any) => {
          const p = resolvedTheme().palette;
          const s = Math.min(size.width, size.height);
          cx.clearRect(0, 0, size.width, size.height);
          cx.save();
          cx.scale(s / 16, s / 16);
          cx.fillStyle = alpha(p.soft, 0.72);
          for (const x of [5, 11]) {
            for (const y of [4, 8, 12]) {
              cx.beginPath();
              cx.arc(x, y, 1.35, 0, Math.PI * 2);
              cx.fill();
            }
          }
          cx.restore();
        }}
      />
    );
  };
}

/** Top-bar circle button opening the home module sheet. */
export function HomeModulesEntryButton() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const layout = homeLayoutState();
    const blocked = blockedModules();
    const total = HOME_MODULES.length;
    const enabled = enabledCount(layout, blocked);
    return (
      <View
        role="button"
        accessibilityLabel={`自定义首页，已开启 ${enabled} 个，共 ${total} 个模块`}
        testID="android-home-modules-entry"
        onPress={openHomeModulesSheet}
        style={
          {
            width: 40,
            height: 40,
            borderRadius: 20,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
            ...pressMotion(r),
          } as any
        }
        activeStyle={{ opacity: 0.65, transform: [{ scale: 0.94 }] } as any}
      >
        <GridGlyph />
      </View>
    );
  };
}

function SheetHeader(props: {
  title: string;
  showBack?: boolean;
  showReset?: boolean;
  testID?: string;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 4, paddingLeft: props.showBack ? 8 : 20, paddingRight: 8, height: 52 }}>
        {props.showBack ? (
          <View
            role="button"
            accessibilityLabel="返回调整布局"
            testID="android-home-gallery-back"
            onPress={() => {
              dragOverKey.set(null);
              homeModulesSheetView.set("layout");
            }}
            style={{ width: 40, height: 40, borderRadius: 20, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
            activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as any}
          >
            <Icon name="back" size={18} color={p.soft} />
          </View>
        ) : null}
        <Txt font="title" size={18} weight={700} testID={props.testID} style={{ flex: 1 }} numberOfLines={1}>
          {props.title}
        </Txt>
        {props.showReset ? (
          <View
            role="button"
            accessibilityLabel="恢复默认首页模块"
            testID="android-home-mod-reset"
            onPress={resetHomeModules}
            style={{ paddingHorizontal: 10, paddingVertical: 8, borderRadius: 999, ...pressMotion(r) } as any}
            activeStyle={{ opacity: 0.6 } as any}
          >
            <Txt size={13} weight={600} color={p.accent}>
              恢复默认
            </Txt>
          </View>
        ) : null}
        <View
          role="button"
          accessibilityLabel="关闭首页模块"
          testID="android-home-modules-close"
          onPress={closeHomeModulesSheet}
          style={{ width: 40, height: 40, borderRadius: 20, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
          activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as any}
        >
          <Icon name="close" size={18} color={p.soft} />
        </View>
      </View>
    );
  };
}

function LayoutRow(props: {
  module: HomeModuleKey;
  visible: HomeModuleKey[];
  order: HomeModuleKey[];
  excluded: Set<HomeModuleKey>;
  styles: Record<string, string>;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const module = props.module;
    const def = moduleDef(module);
    const fixed = isFixedModule(module);
    const variants = allVariants(module);
    const variant = variants.find((v) => v.key === styleOf(props.styles, module)) ?? variants[0];
    const index = props.visible.indexOf(module);
    const canUp = !fixed && index > 1;
    const canDown = !fixed && index >= 0 && index < props.visible.length - 1;
    const draggingOver = dragOverKey() === module;

    const moveBy = (delta: number) => {
      const blocked = blockedModules();
      moveHomeModuleVisible(module, delta, blocked);
    };

    return (
      <View
        testID={`android-home-mod-${module}`}
        onDragOver={(e: any) => {
          const v = e?.value;
          if (typeof v === "string" && v.startsWith("home-module:") && dragOverKey() !== module) dragOverKey.set(module);
        }}
        onDragLeave={() => {
          if (dragOverKey() === module) dragOverKey.set(null);
        }}
        onDrop={(e: any) => {
          const v = e?.value;
          if (typeof v === "string" && v.startsWith("home-module:")) {
            const dragged = v.slice("home-module:".length);
            if (isHomeModuleKey(dragged)) {
              const after = typeof e?.y === "number" && typeof e?.height === "number" ? e.y > e.height / 2 : true;
              dropHomeModule(dragged, module, after);
            }
          }
          if (dragOverKey() === module) dragOverKey.set(null);
        }}
        style={
          {
            minHeight: 56,
            flexDirection: "row",
            alignItems: "center",
            gap: 2,
            paddingHorizontal: 4,
            borderRadius: 16,
            backgroundColor: draggingOver ? p.panel2 : "transparent",
            ...pressMotion(r),
          } as any
        }
      >
        {fixed ? (
          <View style={{ width: 34, height: 44, alignItems: "center", justifyContent: "center" }}>
            <Icon name={MODULE_ICONS[module]} size={15} color={p.dim} />
          </View>
        ) : (
          <View
            role="button"
            accessibilityLabel={`拖动排序${def.label}`}
            accessibilityActions={[
              { name: "moveUp", label: `上移${def.label}` },
              { name: "moveDown", label: `下移${def.label}` },
            ]}
            onAccessibilityAction={(e: any) => {
              if (e?.actionName === "moveUp") moveBy(-1);
              else if (e?.actionName === "moveDown") moveBy(1);
            }}
            testID={`android-home-mod-drag-${module}`}
            dragValue={`home-module:${module}`}
            dragPreview={
              <View style={{ flexDirection: "row", alignItems: "center", gap: 6, paddingHorizontal: 12, paddingVertical: 8, borderRadius: 14, backgroundColor: p.panel2 }}>
                <Icon name={MODULE_ICONS[module]} size={14} color={p.soft} />
                <Txt size={13} weight={600} color={p.ink} numberOfLines={1}>
                  {def.label}
                </Txt>
              </View>
            }
            style={{ width: 34, height: 44, alignItems: "center", justifyContent: "center" } as any}
          >
            <GripGlyph />
          </View>
        )}
        <View style={{ width: 32, height: 32, borderRadius: 16, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}>
          <Icon name={MODULE_ICONS[module]} size={15} color={p.soft} />
        </View>
        <View style={{ flex: 1, gap: 1, paddingLeft: 8 }}>
          <Txt size={15} weight={600} numberOfLines={1}>
            {def.label}
          </Txt>
          {variants.length > 1 ? (
            <Txt size={11.5} tone="muted" numberOfLines={1}>
              {variant.label}
            </Txt>
          ) : null}
        </View>
        {fixed ? (
          <Txt size={11.5} tone="dim" style={{ paddingHorizontal: 8 }}>
            固定
          </Txt>
        ) : (
          <>
            <View
              role="button"
              accessibilityLabel={`上移${def.label}`}
              accessibilityState={{ disabled: !canUp }}
              testID={`android-home-mod-move-up-${module}`}
              disabled={!canUp}
              onPress={() => moveBy(-1)}
              style={
                {
                  width: 32,
                  height: 32,
                  borderRadius: 16,
                  backgroundColor: p.panel2,
                  alignItems: "center",
                  justifyContent: "center",
                  opacity: canUp ? 1 : 0.32,
                  ...pressMotion(r),
                } as any
              }
              activeStyle={canUp ? ({ opacity: 0.62, transform: [{ scale: 0.94 }] } as any) : undefined}
            >
              <Txt size={15} weight={700} tone="soft">
                ↑
              </Txt>
            </View>
            <View
              role="button"
              accessibilityLabel={`下移${def.label}`}
              accessibilityState={{ disabled: !canDown }}
              testID={`android-home-mod-move-down-${module}`}
              disabled={!canDown}
              onPress={() => moveBy(1)}
              style={
                {
                  width: 32,
                  height: 32,
                  borderRadius: 16,
                  backgroundColor: p.panel2,
                  alignItems: "center",
                  justifyContent: "center",
                  opacity: canDown ? 1 : 0.32,
                  ...pressMotion(r),
                } as any
              }
              activeStyle={canDown ? ({ opacity: 0.62, transform: [{ scale: 0.94 }] } as any) : undefined}
            >
              <Txt size={15} weight={700} tone="soft">
                ↓
              </Txt>
            </View>
            <View
              role="button"
              accessibilityLabel={`移除${def.label}`}
              testID={`android-home-mod-remove-${module}`}
              onPress={() => toggleHomeModule(module)}
              style={{ width: 38, height: 40, borderRadius: 20, alignItems: "center", justifyContent: "center", ...pressMotion(r) } as any}
              activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as any}
            >
              <Icon name="close" size={16} color={p.dim} />
            </View>
          </>
        )}
      </View>
    );
  };
}

function LayoutView() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const layout = homeLayoutState();
    const hidden = parseHidden(layout.hidden);
    const blocked = blockedModules();
    const excluded = excludedSet(hidden, blocked);
    const order = visibleLayout(layout.order, excluded);
    const visible = order;
    const enabled = enabledCount(layout, blocked);
    const total = HOME_MODULES.length;
    const changed = !isDefaultLayout(layout);
    const listMaxH = Math.max(160, sheetMaxHeight() - 140 - sheetBottomPad());
    return (
      <>
        <SheetHeader title="调整布局" showReset={changed} testID="android-home-modules-title" />
        <Scroll
          testID="android-home-module-sheet-list"
          style={{ maxHeight: listMaxH }}
          contentStyle={{ paddingHorizontal: 10, paddingBottom: 8, gap: 2 } as any}
        >
          {visible.length === 0 ? (
            <Txt size={14} tone="muted" testID="android-home-mod-empty" style={{ paddingHorizontal: 12, paddingVertical: 24 }}>
              首页暂无模块
            </Txt>
          ) : (
            visible.map((module) => (
              <LayoutRow module={module} visible={visible} order={layout.order} excluded={excluded} styles={layout.styles} />
            ))
          )}
        </Scroll>
        <View style={{ paddingHorizontal: 18, paddingTop: 8, paddingBottom: 6, alignItems: "center", gap: 8 }}>
          <View
            role="button"
            accessibilityLabel="添加组件"
            testID="android-home-mod-add"
            onPress={() => {
              dragOverKey.set(null);
              homeGalleryCategory.set("all");
              homeModulesSheetView.set("gallery");
            }}
            style={
              {
                width: "100%",
                height: 48,
                borderRadius: 24,
                backgroundColor: p.panel2,
                flexDirection: "row",
                alignItems: "center",
                justifyContent: "center",
                gap: 8,
                ...pressMotion(r),
              } as any
            }
            activeStyle={{ opacity: 0.75, transform: [{ scale: 0.98 }] } as any}
          >
            <Icon name="plus" size={16} color={p.accent} />
            <Txt size={15} weight={600} color={p.accent}>
              添加组件
            </Txt>
          </View>
          <Txt size={11.5} tone="muted" testID="android-home-mod-count">
            {`已开启 ${enabled} / ${total} 个模块`}
          </Txt>
        </View>
      </>
    );
  };
}

function VariantPreview(props: { module: HomeModuleKey; variant: string }) {
  return () => {
    const p = resolvedTheme().palette;
    const ink = (o: number, h: number, w: any = 8, r = 3) => (
      <View style={{ width: w, height: h, borderRadius: r, backgroundColor: p.ink, opacity: o }} />
    );
    const accent = (o: number, h: number, w: any = 8, r = 3) => (
      <View style={{ width: w, height: h, borderRadius: r, backgroundColor: p.accent, opacity: o }} />
    );
    const cover = (size: number) => (
      <View style={{ width: size, height: size, borderRadius: Math.round(size * 0.24), backgroundColor: p.ink, opacity: 0.2 }} />
    );
    const row = (children: any, extra: any = {}) => (
      <View style={{ flexDirection: "row", alignItems: "center", gap: 6, ...extra } as any}>{children}</View>
    );
    const col = (children: any, extra: any = {}) => (
      <View style={{ gap: 5, ...extra } as any}>{children}</View>
    );
    const lines = (widths: string[]) => col(widths.map((w, i) => ink(i === 0 ? 0.3 : 0.16, i === 0 ? 5 : 4, w)));

    switch (props.module) {
      case "Hero":
        return col([<View style={{ width: "100%", height: 44, borderRadius: 8, backgroundColor: p.ink, opacity: 0.16 }} />, row([ink(0.4, 5, 30), ink(0.18, 5, 48)])]);
      case "Resume":
        if (props.variant === "stack") {
          return col([
            ink(0.16, 5, "76%", 4),
            ink(0.24, 5, "88%", 4),
            row([cover(28), col([ink(0.3, 5, 64), ink(0.14, 4, 42), accent(0.75, 3, 52)])]),
          ]);
        }
        if (props.variant === "compact") {
          return col([
            row([cover(20), col([ink(0.3, 5, 78), accent(0.7, 3, 52)])]),
            row([cover(20), col([ink(0.2, 4, 62), ink(0.12, 3, 38)])]),
          ]);
        }
        return row([
          col([cover(32), ink(0.3, 4, 30), accent(0.7, 3, 22)]),
          col([cover(32), ink(0.22, 4, 26), accent(0.5, 3, 14)]),
        ]);
      case "Queue":
        if (props.variant === "cards") {
          return row([col([cover(34), ink(0.28, 4, 30)]), col([cover(34), ink(0.18, 4, 22)])]);
        }
        return col([
          row([cover(20), col([ink(0.3, 4, 64), ink(0.14, 3, 40)]), ink(0.16, 4, 14)]),
          row([cover(20), col([ink(0.22, 4, 52), ink(0.12, 3, 32)]), ink(0.12, 4, 14)]),
        ]);
      case "Inbox":
        return row([ink(0.36, 22, 24, 6), col([ink(0.28, 5, 68), ink(0.14, 4, 44)])]);
      case "Shows":
        return row(
          [0, 1, 2, 3].map(() => <View style={{ flex: 1, height: 36, borderRadius: 8, backgroundColor: p.ink, opacity: 0.18 }} />),
        );
      case "Latest":
        return col([
          row([cover(20), col([ink(0.3, 5, 70), ink(0.14, 4, 42)])]),
          row([cover(20), col([ink(0.22, 4, 58), ink(0.12, 3, 34)])]),
        ]);
      case "Replay":
        return row(
          [0, 1, 2].map((i) => col([<View style={{ width: "100%", height: 30, borderRadius: 8, backgroundColor: p.ink, opacity: 0.18 }} />, ink(i === 0 ? 0.26 : 0.16, 4, "82%")], { flex: 1 })),
        );
      case "Shortcuts":
        return (
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 6 }}>
            {[0, 1, 2, 3].map(() => (
              <View style={{ width: "46%", height: 22, borderRadius: 7, backgroundColor: p.ink, opacity: 0.14 }} />
            ))}
          </View>
        );
      case "Discover":
      case "Music":
        return row([<View style={{ width: 26, height: 26, borderRadius: 13, backgroundColor: p.ink, opacity: 0.16 }} />, col([ink(0.3, 5, 70), ink(0.14, 4, 44)])]);
      case "Radio":
        return col([
          row([cover(20), col([ink(0.3, 5, 66), ink(0.14, 4, 40)])]),
          row([cover(20), col([ink(0.2, 4, 54), ink(0.12, 3, 32)])]),
        ]);
      case "Calendar":
        if (props.variant === "week") {
          return col([
            row(
              [0, 1, 2, 3, 4, 5, 6].map((i) => (
                <View style={{ width: 13, height: 13, borderRadius: 7, backgroundColor: i === 2 ? p.accent : p.ink, opacity: i === 2 ? 0.9 : 0.15 }} />
              )),
              { gap: 4 },
            ),
            row([cover(18), ink(0.26, 4, 64)]),
          ]);
        }
        return col([
          row([cover(20), col([ink(0.3, 4, 66), ink(0.14, 3, 40)])]),
          row([cover(20), col([ink(0.22, 4, 54), ink(0.12, 3, 32)])]),
        ]);
      case "Stats":
        if (props.variant === "ring") {
          return row([
            <View style={{ width: 36, height: 36, borderRadius: 18, backgroundColor: p.ink, opacity: 0.16, alignItems: "center", justifyContent: "center" }}>
              <View style={{ width: 22, height: 22, borderRadius: 11, backgroundColor: p.panel2 }} />
            </View>,
            col([ink(0.3, 5, 56), ink(0.14, 4, 40)]),
          ]);
        }
        if (props.variant === "bars") {
          const heights = [10, 18, 26, 14, 22, 8, 32];
          return row(
            heights.map((h, i) => (
              <View style={{ width: 6, height: h, borderRadius: 3, backgroundColor: i === 6 ? p.accent : p.ink, opacity: i === 6 ? 0.9 : 0.18 }} />
            )),
            { alignItems: "flex-end", gap: 4 },
          );
        }
        return row(
          [0, 1, 2].map(() => col([ink(0.34, 16, 20, 4), ink(0.14, 4, 22)], { flex: 1 })),
          { gap: 8 },
        );
      case "Vocab":
        return col([ink(0.34, 12, 46, 4), ink(0.22, 5, "86%"), ink(0.12, 4, 60)]);
      case "Heatmap": {
        const levels = [0.2, 0.15, 0.55, 0.15, 0.35, 0.15, 0.15, 0.86, 0.4, 0.15, 0.6, 0.28, 0.15, 0.3, 1, 0.5, 0.2, 0.15, 0.45, 0.7, 0.15, 0.25, 0.15, 0.15];
        return (
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 3 }}>
            {levels.map((o) => (
              <View style={{ width: 10, height: 10, borderRadius: 3, backgroundColor: p.accent, opacity: o }} />
            ))}
          </View>
        );
      }
      case "Milestone":
        return col([
          row([ink(0.36, 18, 34, 4), ink(0.18, 6, 18, 3)], { alignItems: "flex-end", gap: 4 }),
          ink(0.14, 4, 46),
          row(
            [0, 1, 2].map(() =>
              col([ink(0.32, 9, 18, 3), ink(0.12, 3, 16)], { flex: 1 }),
            ),
            { gap: 8, marginTop: 2 } as any,
          ),
        ]);
      case "Categories":
        return col([
          row([ink(0.3, 5, 48), ink(0.14, 4, 22)], { justifyContent: "space-between" } as any),
          accent(0.85, 4, "100%", 2),
          row([ink(0.24, 5, 36), ink(0.14, 4, 20)], { justifyContent: "space-between" } as any),
          accent(0.4, 4, "64%", 2),
          row([ink(0.2, 5, 30), ink(0.14, 4, 18)], { justifyContent: "space-between" } as any),
          accent(0.22, 4, "42%", 2),
        ]);
      case "Achievements":
        return col([
          ink(0.16, 4, 58),
          row(
            [0, 1, 2].map((i) =>
              col(
                [
                  <View
                    style={{
                      width: 24,
                      height: 24,
                      borderRadius: 12,
                      backgroundColor: i === 0 ? p.accent : p.ink,
                      opacity: i === 0 ? 0.32 : 0.12,
                    }}
                  />,
                  ink(0.16, 4, 18),
                ],
                { flex: 1, alignItems: "center" } as any,
              ),
            ),
            { gap: 6, marginTop: 2 } as any,
          ),
        ]);
      case "YearMonths": {
        const bars = [6, 10, 16, 8, 22, 14, 26, 12, 18, 9, 20, 14];
        return row(
          bars.map((h, i) => (
            <View
              style={{
                width: 5,
                height: h,
                borderRadius: 3,
                backgroundColor: i === 10 ? p.accent : p.ink,
                opacity: i === 10 ? 0.9 : 0.22,
              }}
            />
          )),
          { alignItems: "flex-end", gap: 3 },
        );
      }
      case "RandomPick":
        return row([
          cover(30),
          col([ink(0.3, 5, 54), ink(0.14, 4, 38)], { flex: 1 }),
          <View style={{ width: 20, height: 20, borderRadius: 10, backgroundColor: p.accent, opacity: 0.9 }} />,
        ]);
      default:
        return col([ink(0.28, 5, "82%"), ink(0.16, 4, "58%")]);
    }
  };
}

function GalleryCard(props: { module: HomeModuleKey; variant: string }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const module = props.module;
    const def = moduleDef(module);
    const variant = allVariants(module).find((v) => v.key === props.variant) ?? allVariants(module)[0];
    const layout = homeLayoutState();
    const blockedLabel = blockedLabelOf(module);
    const blocked = blockedLabel !== null;
    const hidden = parseHidden(layout.hidden).has(module);
    const added = !hidden && !blocked;
    const selected = added && styleOf(layout.styles, module) === variant.key;
    const label = allVariants(module).length > 1 ? `${def.label} · ${variant.label}` : def.label;
    const description = blocked ? blockedLabel! : variant.description || def.description;

    const choose = () => {
      if (blocked) return;
      if (selected) {
        toggleHomeModule(module);
        return;
      }
      const cur = homeLayoutState();
      const isHidden = parseHidden(cur.hidden).has(module);
      if (isHidden) toggleHomeModule(module);
      if (styleOf(cur.styles, module) !== variant.key) setHomeModuleStyle(module, variant.key);
    };

    return (
      <View
        role="button"
        accessibilityLabel={blocked ? `${def.label}，${blockedLabel}` : selected ? `${def.label} ${variant.label}，已添加` : `${def.label} ${variant.label}，点击添加`}
        accessibilityState={{ selected, disabled: blocked }}
        testID={`android-home-gallery-${module}-${variant.key}`}
        disabled={blocked}
        onPress={choose}
        style={{ width: "48%", flexGrow: 1, gap: 6, ...pressMotion(r) } as any}
        activeStyle={blocked ? undefined : ({ opacity: 0.78 } as any)}
      >
        <View style={{ height: 104, borderRadius: 16, backgroundColor: p.panel2, padding: 9 }}>
          {blocked ? (
            <View style={{ flex: 1, alignItems: "center", justifyContent: "center" }}>
              <Txt size={12} weight={500} tone="muted" numberOfLines={1}>
                {blockedLabel}
              </Txt>
            </View>
          ) : (
            <VariantPreview module={module} variant={variant.key} />
          )}
          <View
            style={{
              position: "absolute",
              right: 6,
              bottom: 6,
              width: 26,
              height: 26,
              borderRadius: 13,
              backgroundColor: selected ? p.accent : blocked ? p.panel : p.bg,
              alignItems: "center",
              justifyContent: "center",
            }}
          >
            <Icon name={selected ? "check" : "plus"} size={13} color={selected ? p.on_accent : blocked ? p.dim : p.soft} />
          </View>
        </View>
        <Txt size={13.5} weight={600} numberOfLines={1} style={{ paddingHorizontal: 2 }}>
          {label}
        </Txt>
        <Txt size={11} weight={500} color={selected ? p.accent : p.muted} numberOfLines={1} style={{ paddingHorizontal: 2 }}>
          {description}
        </Txt>
      </View>
    );
  };
}

function GalleryView() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const category = homeGalleryCategory();
    const cells = HOME_MODULES.filter((m) => !isFixedModule(m.key))
      .filter((m) => category === "all" || m.category === category)
      .flatMap((m) => allVariants(m.key).map((v) => ({ module: m.key, variant: v.key })));
    const gridMaxH = Math.max(180, sheetMaxHeight() - 140 - sheetBottomPad());
    const tabs: Array<{ key: HomeModuleCategory | "all"; label: string }> = [
      { key: "all", label: "全部" },
      ...HOME_CATEGORIES,
    ];
    return (
      <>
        <SheetHeader title="添加组件" showBack testID="android-home-gallery-title" />
        <Scroll
          testID="android-home-gallery-tabs"
          horizontal
          style={{ width: "100%", flexGrow: 0, flexShrink: 0 }}
          contentStyle={{ flexDirection: "row", alignItems: "center", gap: 8, paddingHorizontal: 18, paddingVertical: 6 } as any}
        >
          {tabs.map((tab) => {
            const selected = category === tab.key;
            return (
              <View
                role="button"
                accessibilityLabel={tab.label}
                accessibilityState={{ selected }}
                testID={`android-home-gallery-tab-${tab.key}`}
                onPress={() => homeGalleryCategory.set(tab.key)}
                style={
                  {
                    paddingHorizontal: 14,
                    paddingVertical: 7,
                    borderRadius: 999,
                    backgroundColor: selected ? p.accent : p.panel2,
                    ...pressMotion(r),
                  } as any
                }
                activeStyle={{ opacity: 0.75 } as any}
              >
                <Txt size={12.5} weight={600} color={selected ? p.on_accent : p.soft}>
                  {tab.label}
                </Txt>
              </View>
            );
          })}
        </Scroll>
        <Scroll
          testID="android-home-gallery-grid"
          style={{ maxHeight: gridMaxH }}
          contentStyle={{ paddingHorizontal: 14, paddingTop: 6, paddingBottom: 16 } as any}
        >
          <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 12 }}>
            {cells.map((cell) => (
              <GalleryCard module={cell.module} variant={cell.variant} />
            ))}
          </View>
        </Scroll>
      </>
    );
  };
}

export function HomeModulesSheet() {
  return () => {
    if (!homeModulesSheetOpen()) return null;
    const r = resolvedTheme();
    const p = r.palette;
    const insets = safeArea();
    const dark = luminance(p.bg) < 0.5;
    const maxH = sheetMaxHeight();
    const view = homeModulesSheetView();
    return (
      <View style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, zIndex: 40 } as any}>
        <View
          accessibilityLabel="关闭首页模块"
          onPress={closeHomeModulesSheet}
          style={{ position: "absolute", left: 0, right: 0, top: 0, bottom: 0, backgroundColor: alpha("#000000", dark ? 0.55 : 0.32) } as any}
        />
        <View
          testID="android-home-modules-sheet"
          style={
            {
              position: "absolute",
              left: 0,
              right: 0,
              bottom: 0,
              maxHeight: maxH,
              backgroundColor: p.bg,
              borderTopLeftRadius: 26,
              borderTopRightRadius: 26,
              paddingTop: 6,
              paddingBottom: Math.max(insets.bottom, 10) + 8 + chromeTopOffset(chromeState(screen(), track() !== null)),
            } as any
          }
        >
          {view === "layout" ? <LayoutView /> : <GalleryView />}
        </View>
      </View>
    );
  };
}
