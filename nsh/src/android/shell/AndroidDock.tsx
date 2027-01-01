// Android floating dock: glass track with the four tab() destinations, a flat translucent
// selected lens that glides between slots, and the standalone round search / music buttons.

import { View, signal } from "nsh";
import { Icon, Txt } from "../../ui";
import { navigateTab, openScreen, resolvedTheme, tab } from "../../store";
import { mediaHomeAvailable } from "../../plugins";
import { AndroidGlyph } from "./glyphs";
import {
  DOCK_TABS,
  activeDockIndex,
  dockExtras,
  dockLensRect,
  type DockIcon,
} from "./navigation";
import {
  androidGlass,
  androidPressMotion,
  dockInk,
  dockLensTint,
} from "./visual";

function DockTabIcon(props: { icon: DockIcon; size: number; color: string }) {
  if (props.icon === "me") return <AndroidGlyph name="person" size={props.size} color={props.color} />;
  return <Icon name={props.icon} size={props.size} color={props.color} strokeWidth={1.8} />;
}

function DockCircle(props: { kind: "search" | "music"; label: string; testID: string; onPress: () => void }) {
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
        {props.kind === "music" ? (
          <AndroidGlyph name="music" size={22} color={tint} />
        ) : (
          <Icon name="search" size={22} color={tint} />
        )}
      </View>
    );
  };
}

export function AndroidDock() {
  const trackWidth = signal(0);

  return () => {
    const r = resolvedTheme();
    const active = tab();
    const activeIndex = activeDockIndex(active);
    const extras = dockExtras(mediaHomeAvailable());
    const lens = dockLensRect(trackWidth(), activeIndex, DOCK_TABS.length);
    return (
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
            {DOCK_TABS.map((item) => {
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
        {extras.music ? (
          <DockCircle kind="music" label="音乐" testID="android-dock-music" onPress={() => openScreen("music")} />
        ) : null}
        {extras.search ? (
          <DockCircle kind="search" label="搜索" testID="android-dock-search" onPress={() => openScreen("android-search")} />
        ) : null}
      </View>
    );
  };
}
