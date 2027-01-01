// Android root shell: theme backdrop layer, safe-area content stage with a restrained
// page-enter motion, floating dock, mini player capsule and toast clearance.
//
// The same shell is the mobile shell on every platform whose `currentUiShell()` is "mobile"
// (Android, iOS, and the mobile layout of the web). Everything Android-host specific stays
// behind platform checks in `src/platform/android.ts`; only the back button needs a guard here
// because the web and iOS provide it through `nsh/mobile` too, and a host without it must not
// take the shell down.

import { View, computed, createMotion, effect, untracked, type MotionSpec } from "nsh";
import { BackHandler } from "nsh/mobile";
import { goBack, resolvedTheme, screen, tab, track } from "../store";
import { AndroidDock } from "./shell/AndroidDock";
import { AndroidMiniPlayer } from "./shell/AndroidMiniPlayer";
import { AndroidAmbient } from "./shell/primitives";
import { renderAndroidRoute } from "./shell/routes";
import {
  CHROME_BOTTOM,
  CHROME_GAP,
  CHROME_GUTTER,
  chromeState,
  routeKeyOf,
  backOutcome,
  toastBottomOffset,
} from "./shell/navigation";
import { SAFE_AREA_PADDING } from "./shell/visual";

const PAGE_ENTER: MotionSpec = {
  keyframes: { opacity: [0, 1], translateY: [10, 0] },
  duration: 220,
  easing: "easeOut",
};

/** Bottom offset the shared ToastOverlay uses on Android to clear dock and/or mini player. */
export const androidToastOffset = computed<number>(() => {
  const state = chromeState(screen(), track() !== null);
  return toastBottomOffset(state);
});

type BackPressListener = () => boolean | void;
type BackPressHost = { on?: (event: "press", listener: BackPressListener) => (() => void) | void };

/**
 * Listens for the system back button without assuming the host has one: `nsh/mobile`'s
 * BackHandler is absent on platforms built outside nsh and may throw where back is unsupported.
 * A listener registered while a component renders still stops with that component.
 */
function onBackPress(listener: BackPressListener): () => void {
  const handler = BackHandler as unknown as BackPressHost | undefined;
  if (!handler || typeof handler.on !== "function") return () => {};
  try {
    const off = handler.on("press", listener);
    return typeof off === "function" ? off : () => {};
  } catch {
    return () => {};
  }
}

export function AndroidShell() {
  // Root back listener is registered while the shell renders (before page children add
  // their own listeners), so page-level back handlers run first and the shell only handles
  // what is left: leave a secondary screen, or return from a non-home tab to the home tab.
  // On the web this is the browser's back / Escape while the app listens.
  onBackPress(() => {
    if (backOutcome(screen(), tab()) === "back") {
      goBack();
      return true;
    }
    return false;
  });

  const pageMotion = createMotion({ initial: { opacity: 0, translateY: 10 } });
  effect(() => {
    // Track the route (screen + tab); replay a short fade/rise on every destination change.
    routeKeyOf(screen(), tab());
    const reduced = untracked(() => resolvedTheme().reduceMotion);
    if (reduced) {
      pageMotion.opacity.set(1);
      pageMotion.translateY.set(0);
      return;
    }
    void pageMotion.play(PAGE_ENTER);
  });

  return () => {
    const curScreen = screen();
    const curTab = tab();
    const route = routeKeyOf(curScreen, curTab);
    const chrome = chromeState(curScreen, track() !== null);

    return (
      <View testID="android-shell" style={{ flex: 1, position: "relative", overflow: "hidden" }}>
        <AndroidAmbient />
        <View testID="android-content" style={{ flex: 1, position: "relative", ...SAFE_AREA_PADDING }}>
          <View testID="android-page-stage" style={[{ flex: 1 }, pageMotion.style as any]}>
            {renderAndroidRoute(route)}
          </View>
        </View>
        {chrome.dock || chrome.mini ? (
          <View
            testID="android-chrome"
            style={{
              position: "absolute",
              left: 0,
              right: 0,
              bottom: 0,
              paddingBottom: "env(safe-area-inset-bottom)",
              paddingLeft: "env(safe-area-inset-left)",
              paddingRight: "env(safe-area-inset-right)",
              pointerEvents: "box-none",
            }}
          >
            <View
              style={{
                paddingLeft: CHROME_GUTTER,
                paddingRight: CHROME_GUTTER,
                paddingBottom: CHROME_BOTTOM,
                gap: CHROME_GAP,
                pointerEvents: "box-none",
              }}
            >
              {chrome.mini ? <AndroidMiniPlayer /> : null}
              {chrome.dock ? <AndroidDock /> : null}
            </View>
          </View>
        ) : null}
      </View>
    );
  };
}
