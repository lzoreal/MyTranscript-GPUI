import { expect, test } from "nsh/test";
import { floatingCaptionWindowOptions } from "./floatingCaptions";

test("floating caption window is draggable, accepts pointer input and restores its saved bounds", () => {
  const options = floatingCaptionWindowOptions();
  expect(options.kind).toBe("overlay");
  expect(options.movable).toBe(true);
  expect(options.restoreBounds).toBe(true);
  expect(options.pointerEvents).toBe("auto");
  expect(options.frame).toBe("none");
  expect(options.transparent).toBe(true);
  expect(options.taskbar).toBe(false);
});
