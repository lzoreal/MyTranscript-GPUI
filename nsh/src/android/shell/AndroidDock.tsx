// Android floating dock: glass track with the old four-destination model
// (播客 / 电台 / 发现 / 音乐, filtered by real availability and user config),
// a flat translucent selected lens that glides between slots, and the optional round search button.

import { View, effect, signal } from "nsh";
import { Icon, Txt } from "../../ui";
import { navigateTab, openScreen, resolvedTheme, screen, tab } from "../../store";
import { ensureHomeLayout } from "../home/modules";
import { AndroidGlyph } from "./glyphs";
import {
  activeDockIndex,
  dockLensRect,
  orderedDockTabs,
  type DockIcon,
} from "./navigation";
import { resolveActiveItem, visibleOrder } from "./dockConfig";
import { dockAvailableItems } from "./dockAvailability";
import { dockConfig, ensureDockConfigBoot, syncActiveTabWithDock } from "./dockStore";
import { DockConfigSheet } from "./DockConfigSheet";
import {
  androidGlass,
  androidPressMotion,
  dockInk,
  dockLensTint,
} from "./visual";

export function DockTabIcon(props: { icon: DockIcon; size: number; color: string }) {
  if (props.icon === "headphones") return <AndroidGlyph name="headphones" size={props.size} color={props.color} />;
  if (props.icon === "grid") return <AndroidGlyph name="grid" size={props.size} color={props.color} />;
  if (props.icon === "music") return <AndroidGlyph name="music" size={props.size} color={props.color} />;
  return <Icon name={props.icon} size={props.size} color={props.color} strokeWidth={1.8} />;
}

function DockSearchCircle(props: { label: string; testID: string; onPress: () => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const tint = p.soft;
    return (
      <View
        role="button"
        accessibilityLabel={props.label}
        testID={props.testID}
        onPress={props.onPress}
        style={[
          {
            width: 56,
            height: 56,
            borderRadius: 28,
            alignItems: "center",
            justifyContent: "center",
            ...androidPressMotion(r),
          },
          androidGlass(r, "circle"),
        ]}
        activeStyle={{ opacity: 0.75, transform: [{ scale: 0.94 }] }}
      >
        <Icon name="search" size={22} color={tint} />
      </View>
    );
  };
}

export function AndroidDock() {
  const trackWidth = signal(0);
  void ensureDockConfigBoot();
  void ensureHomeLayout();
  // Realign content + selection whenever the route, dock config or availability changes.
  effect(() => {
    tab();
    screen();
    dockConfig();
    dockAvailableItems();
    queueMicrotask(() => syncActiveTabWithDock());
  });

  return () => {
    const r = resolvedTheme();
    const cfg = dockConfig();
    const visibleIds = visibleOrder(cfg.order, cfg.hidden, dockAvailableItems());
    const tabs = orderedDockTabs(visibleIds);
    const active = resolveActiveItem(tab(), visibleIds);
    const activeIndex = active ? activeDockIndex(active, tabs) : -1;
    const lens = dockLensRect(trackWidth(), activeIndex, tabs.length);
    return (
      <>
        <View
          testID="android-dock"
          role="toolbar"
          accessibilityLabel="主导航"
          style={{ height: 64, flexDirection: "row", alignItems: "center", gap: 12, pointerEvents: "box-none" }}
        >
          <View
            testID="android-dock-track"
            onLayout={(e) => trackWidth.set(e.bounds.size.width)}
            style={[
              {
                flex: 1,
                height: 64,
                borderRadius: 32,
                position: "relative",
                overflow: "hidden",
              },
              androidGlass(r, "dock"),
            ]}
          >
            <View
              testID="android-dock-lens"
              style={{
                position: "absolute",
                left: 0,
                top: lens.y,
                height: lens.height,
                width: lens.width,
                borderRadius: 28,
                backgroundColor: dockLensTint(r),
                transform: [{ translateX: lens.x }],
                transitionProperty: "transform",
                transitionDuration: r.reduceMotion ? 0 : 220,
                transitionTimingFunction: "cubic-bezier(0.22, 0.8, 0.28, 1)",
                pointerEvents: "none",
              }}
            />
            <View
              role="tablist"
              accessibilityLabel="主导航"
              style={{ flex: 1, flexDirection: "row", alignItems: "center", paddingHorizontal: 6 }}
            >
              {tabs.map((item) => {
                const selected = item.id === active;
                const tint = dockInk(r, selected);
                return (
                  <View
                    role="tab"
                    accessibilityLabel={item.label}
                    accessibilityState={{ selected }}
                    testID={item.testID}
                    onPress={() => navigateTab(item.id)}
                    style={{
                      flex: 1,
                      height: 56,
                      alignItems: "center",
                      justifyContent: "center",
                      gap: 3,
                      ...androidPressMotion(r),
                    }}
                    activeStyle={{ opacity: 0.72 }}
                  >
                    <View
                      style={{
                        transform: [{ scale: selected ? 1.04 : 1 }],
                        transitionProperty: "transform",
                        transitionDuration: r.reduceMotion ? 0 : 180,
                        transitionTimingFunction: "ease-out",
                      }}
                    >
                      <DockTabIcon icon={item.icon} size={20} color={tint} />
                    </View>
                    <Txt size={10.5} weight={selected ? 700 : 600} color={tint} numberOfLines={1}>
                      {item.label}
                    </Txt>
                  </View>
                );
              })}
            </View>
          </View>
          {cfg.searchVisible ? (
            <DockSearchCircle label="搜索" testID="android-dock-search" onPress={() => openScreen("android-search")} />
          ) : null}
        </View>
        <DockConfigSheet />
      </>
    );
  };
}
