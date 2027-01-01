// Android dock configuration sheet: reorder tabs with real up/down buttons, toggle each
// tab's visibility (home stays fixed), toggle the standalone search button and reset defaults.
// Every change applies immediately to the live dock and persists through dockStore.

import { Scroll, View, effect, safeArea, windowSize } from "nsh";
import { BackHandler } from "nsh/mobile";
import { Switch } from "nsh/base";
import { resolvedTheme } from "../../store";
import { Icon, Txt } from "../../ui";
import { AndroidGlyph } from "./glyphs";
import { DockTabIcon } from "./AndroidDock";
import { orderedDockTabs, type DockTab } from "./navigation";
import { FIXED_ITEM, isDefaultDockConfig, normalizeOrder, type DockItem } from "./dockConfig";
import { dockAvailableItems } from "./dockAvailability";
import {
  closeDockConfig,
  dockConfig,
  dockConfigOpen,
  moveDockItem,
  resetDockConfig,
  setDockSearchVisible,
  toggleDockItem,
} from "./dockStore";
import { androidPressMotion } from "./visual";

function DockSwitch(props: {
  checked: boolean;
  disabled?: boolean;
  label: string;
  testID: string;
  onChange?: (next: boolean) => void;
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const on = props.checked;
    const disabled = Boolean(props.disabled);
    return (
      <Switch
        testID={props.testID}
        accessibilityLabel={props.label}
        checked={on}
        disabled={disabled}
        onChange={(e: any) => {
          if (!disabled) props.onChange?.(Boolean(e.checked));
        }}
        style={{ width: 46, height: 28, opacity: disabled ? 0.45 : 1 } as any}
        trackStyle={{
          width: 46,
          height: 28,
          borderRadius: 14,
          backgroundColor: on ? p.accent : p.track,
        }}
        thumbStyle={{
          width: 22,
          height: 22,
          borderRadius: 11,
          backgroundColor: on ? p.on_accent : p.bright,
          transform: `translateX(${on ? 18 : 0}px)`,
        }}
      />
    );
  };
}

function MoveButton(props: { item: DockTab; direction: "up" | "down"; disabled: boolean; onPress: () => void }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { direction, item, disabled } = props;
    const action = direction === "up" ? "上移" : "下移";
    return (
      <View
        role="button"
        accessibilityLabel={`${action}${item.label}`}
        accessibilityState={{ disabled }}
        testID={`android-dock-config-${direction}-${item.id}`}
        disabled={disabled}
        onPress={disabled ? undefined : props.onPress}
        style={
          {
            width: 34,
            height: 34,
            borderRadius: 17,
            alignItems: "center",
            justifyContent: "center",
            opacity: disabled ? 0.26 : 1,
            ...androidPressMotion(r),
          } as any
        }
        activeStyle={disabled ? undefined : ({ opacity: 0.66, transform: [{ scale: 0.94 }] } as any)}
      >
        <AndroidGlyph name={direction} size={17} color={p.soft} />
      </View>
    );
  };
}

function DockConfigRow(props: {
  item: DockTab;
  index: number;
  hidden: boolean;
  blocked: boolean;
  fullOrder: readonly DockItem[];
  sheetOrder: readonly DockItem[];
}) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { item, index, hidden, blocked, fullOrder, sheetOrder } = props;
    const fixed = item.id === FIXED_ITEM;
    const moveBy = (direction: "up" | "down") => {
      const target = sheetOrder[index + (direction === "up" ? -1 : 1)];
      if (!target) return;
      // Translate the visible-row step into a full-order delta so a hidden/unavailable music row is skipped.
      const fullDelta = fullOrder.indexOf(target) - fullOrder.indexOf(item.id);
      if (fullDelta !== 0) moveDockItem(item.id, fullDelta);
    };
    const upDisabled = index <= 0;
    const downDisabled = index >= sheetOrder.length - 1;
    return (
      <View
        testID={`android-dock-config-row-${item.id}`}
        style={{ height: 56, flexDirection: "row", alignItems: "center", gap: 10 }}
      >
        <View style={{ width: 70, flexDirection: "row", alignItems: "center", gap: 2 }}>
          <MoveButton item={item} direction="up" disabled={upDisabled} onPress={() => moveBy("up")} />
          <MoveButton item={item} direction="down" disabled={downDisabled} onPress={() => moveBy("down")} />
        </View>
        <View style={{ width: 24, alignItems: "center", justifyContent: "center" }}>
          <DockTabIcon icon={item.icon} size={20} color={p.soft} />
        </View>
        <Txt size={15} weight={600} color={p.ink} numberOfLines={1} style={{ flex: 1 }}>
          {item.label}
        </Txt>
        {fixed ? (
          <View style={{ flexDirection: "row", alignItems: "center", gap: 6 }}>
            <Txt size={12} weight={500} color={p.dim} testID="android-dock-config-fixed-home">
              固定
            </Txt>
            <DockSwitch checked disabled label="播客固定显示" testID="android-dock-config-toggle-home" />
          </View>
        ) : blocked ? (
          <Txt size={12} weight={500} color={p.dim} style={{ paddingHorizontal: 10 }} testID={`android-dock-config-blocked-${item.id}`}>
            模块已关闭
          </Txt>
        ) : (
          <DockSwitch
            checked={!hidden}
            label={(hidden ? "显示" : "隐藏") + item.label}
            testID={`android-dock-config-toggle-${item.id}`}
            onChange={() => toggleDockItem(item.id)}
          />
        )}
      </View>
    );
  };
}

export function DockConfigSheet() {
  // The sheet is mounted with the dock: listen for system back only while it is open.
  effect(() => {
    if (!dockConfigOpen()) return;
    return BackHandler.on("press", () => {
      closeDockConfig();
      return true;
    });
  });

  return () => {
    if (!dockConfigOpen()) return null;
    const r = resolvedTheme();
    const p = r.palette;
    const dark = r.mode === "dark";
    const insets = safeArea();
    const ws = windowSize();
    const maxH = Math.max(320, Math.round(ws.height * 0.84));
    const cfg = dockConfig();
    const availableItems = dockAvailableItems();
    const fullOrder = normalizeOrder(cfg.order);
    const musicAvailable = availableItems.includes("music");
    // Music has no row at all while no real provider is usable; Discover stays as a blocked status row.
    const sheetOrder = fullOrder.filter((item) => item !== "music" || musicAvailable);
    const tabs = orderedDockTabs(sheetOrder);
    const hiddenSet = new Set(cfg.hidden);
    const changed = !isDefaultDockConfig(cfg);
    return (
      <View
        testID="android-dock-config-layer"
        style={{ position: "fixed", left: 0, right: 0, top: 0, bottom: 0, zIndex: 40 } as any}
      >
        <View
          role="button"
          accessibilityLabel="关闭底栏设置"
          testID="android-dock-config-scrim"
          onPress={closeDockConfig}
          style={{
            position: "absolute",
            left: 0,
            top: 0,
            right: 0,
            bottom: 0,
            backgroundColor: dark ? "rgba(0,0,0,0.55)" : "rgba(0,0,0,0.32)",
          } as any}
        />
        <View
          testID="android-dock-config-sheet"
          style={{
            position: "absolute",
            left: 0,
            right: 0,
            bottom: 0,
            maxHeight: maxH,
            backgroundColor: p.bg,
            borderTopLeftRadius: 26,
            borderTopRightRadius: 26,
            paddingTop: 6,
            paddingBottom: Math.max(insets.bottom, 10) + 8,
            overflow: "hidden",
          } as any}
        >
          <View style={{ flexDirection: "row", alignItems: "center", paddingLeft: 20, paddingRight: 8, height: 52 }}>
            <Txt font="title" size={18} weight={700} color={p.ink} style={{ flex: 1 }} testID="android-dock-config-title">
              底栏
            </Txt>
            {changed ? (
              <View
                role="button"
                accessibilityLabel="恢复默认底栏"
                testID="android-dock-config-reset"
                onPress={resetDockConfig}
                style={
                  {
                    height: 36,
                    paddingHorizontal: 12,
                    borderRadius: 18,
                    alignItems: "center",
                    justifyContent: "center",
                    ...androidPressMotion(r),
                  } as any
                }
                activeStyle={{ opacity: 0.65, transform: [{ scale: 0.96 }] } as any}
              >
                <Txt size={13} weight={600} color={p.accent}>
                  恢复默认
                </Txt>
              </View>
            ) : null}
            <View
              role="button"
              accessibilityLabel="关闭底栏设置"
              testID="android-dock-config-close"
              onPress={closeDockConfig}
              style={
                {
                  width: 42,
                  height: 42,
                  borderRadius: 21,
                  alignItems: "center",
                  justifyContent: "center",
                  ...androidPressMotion(r),
                } as any
              }
              activeStyle={{ opacity: 0.6, transform: [{ scale: 0.94 }] } as any}
            >
              <Icon name="close" size={18} color={p.muted} />
            </View>
          </View>
          <Scroll
            testID="android-dock-config-scroll"
            style={{ maxHeight: Math.max(240, Math.round(ws.height * 0.66)) }}
            contentStyle={{ paddingBottom: 6 }}
          >
            <View style={{ paddingHorizontal: 12 }}>
              {tabs.map((item, index) => (
                <DockConfigRow
                  item={item}
                  index={index}
                  hidden={hiddenSet.has(item.id)}
                  blocked={item.id !== FIXED_ITEM && !availableItems.includes(item.id)}
                  fullOrder={fullOrder}
                  sheetOrder={sheetOrder}
                />
              ))}
              <View
                testID="android-dock-config-search-row"
                style={{ height: 56, flexDirection: "row", alignItems: "center", gap: 10 }}
              >
                <View style={{ width: 70 }} />
                <View style={{ width: 24, alignItems: "center", justifyContent: "center" }}>
                  <Icon name="search" size={18} color={p.soft} />
                </View>
                <Txt size={15} weight={600} color={p.ink} numberOfLines={1} style={{ flex: 1 }}>
                  搜索按钮
                </Txt>
                <DockSwitch
                  checked={cfg.searchVisible}
                  label={cfg.searchVisible ? "隐藏搜索按钮" : "显示搜索按钮"}
                  testID="android-dock-config-search-toggle"
                  onChange={setDockSearchVisible}
                />
              </View>
            </View>
          </Scroll>
        </View>
      </View>
    );
  };
}
