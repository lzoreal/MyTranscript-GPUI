// Reusable Android visual base for parity pages: ambient backdrop, glass capsule,
// flat tonal surface and a pressable with the restrained press feedback.

import { View, type ViewStyle } from "nsh";
import { resolvedTheme } from "../../store";
import type { AccessibilityRole } from "nsh";
import {
  ANDROID_CAPSULE_HEIGHT,
  ANDROID_PRESS_ACTIVE,
  ambientLayerStyles,
  androidGlass,
  androidPressMotion,
  androidSurfaceStyle,
} from "./visual";

/** Theme-accent ambient wash behind the content of a page or of the shell. */
export function AndroidAmbient() {
  return () => {
    const r = resolvedTheme();
    const layers = ambientLayerStyles(r);
    return (
      <View
        testID="android-ambient"
        style={{ position: "absolute", left: 0, top: 0, right: 0, bottom: 0, pointerEvents: "none", overflow: "hidden" }}
      >
        <View style={layers.top} />
        <View style={layers.glow} />
      </View>
    );
  };
}

/** Pressable wrapper with the shared fade/scale feedback; use for rows, cards and buttons. */
export function AndroidPressable(props: {
  onPress: () => void;
  children?: any;
  label?: string;
  testID?: string;
  role?: AccessibilityRole;
  disabled?: boolean;
  style?: ViewStyle | ViewStyle[];
  activeStyle?: ViewStyle;
}) {
  return () => {
    const r = resolvedTheme();
    return (
      <View
        role={props.role ?? "button"}
        accessibilityLabel={props.label}
        accessibilityState={props.disabled ? { disabled: true } : undefined}
        testID={props.testID}
        disabled={props.disabled}
        onPress={props.onPress}
        style={[
          { ...androidPressMotion(r) } as ViewStyle,
          ...(Array.isArray(props.style) ? props.style : props.style ? [props.style] : []),
        ]}
        activeStyle={props.activeStyle ?? ANDROID_PRESS_ACTIVE}
      >
        {props.children}
      </View>
    );
  };
}

/** Capsule control: glass floating variant or a flat tonal pill. */
export function AndroidCapsule(props: {
  children?: any;
  onPress?: () => void;
  label?: string;
  testID?: string;
  glass?: boolean;
  role?: AccessibilityRole;
  selected?: boolean;
  style?: ViewStyle | ViewStyle[];
  activeStyle?: ViewStyle;
}) {
  return () => {
    const r = resolvedTheme();
    const base: ViewStyle = {
      height: ANDROID_CAPSULE_HEIGHT,
      paddingHorizontal: 14,
      borderRadius: 999,
      flexDirection: "row",
      alignItems: "center",
      justifyContent: "center",
      gap: 6,
      ...(props.glass ? androidGlass(r, "circle") : { backgroundColor: r.palette.panel2 }),
      ...androidPressMotion(r),
    } as ViewStyle;
    const style = [base, ...(Array.isArray(props.style) ? props.style : props.style ? [props.style] : [])];
    if (props.onPress) {
      return (
        <View
          role={props.role ?? "button"}
          accessibilityLabel={props.label}
          accessibilityState={props.selected !== undefined ? { selected: props.selected } : undefined}
          testID={props.testID}
          onPress={props.onPress}
          style={style}
          activeStyle={props.activeStyle ?? ANDROID_PRESS_ACTIVE}
        >
          {props.children}
        </View>
      );
    }
    return (
      <View testID={props.testID} style={style}>
        {props.children}
      </View>
    );
  };
}

/** Flat tonal card surface (no outline, no divider). */
export function AndroidSurface(props: { children?: any; testID?: string; style?: ViewStyle | ViewStyle[] }) {
  return () => {
    const r = resolvedTheme();
    return (
      <View
        testID={props.testID}
        style={[androidSurfaceStyle(r), ...(Array.isArray(props.style) ? props.style : props.style ? [props.style] : [])]}
      >
        {props.children}
      </View>
    );
  };
}
