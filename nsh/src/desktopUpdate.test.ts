import { expect, test } from "nsh/test";
import {
  UPDATE_UNAVAILABLE_TEXT,
  bytesLabel,
  classifyUpdateError,
  downloadPercent,
  formatUpdateProgress,
  initialUpdateState,
  updateStatusText,
  type UpdateInfo,
} from "./desktopUpdateState";

const SAMPLE_UPDATE: UpdateInfo = {
  version: "0.2.0",
  notes: "修复若干问题",
  url: "https://example.com/MyTranscript-0.2.0-windows-x86_64.zip",
  canInstall: true,
  shell: false,
};

test("update state: byte and progress labels", () => {
  expect(bytesLabel(0)).toBe("0 B");
  expect(bytesLabel(-5)).toBe("0 B");
  expect(bytesLabel(512)).toBe("512 B");
  expect(bytesLabel(1024)).toBe("1.0 KB");
  expect(bytesLabel(1024 * 1024 * 2.5)).toBe("2.5 MB");
  expect(downloadPercent(512, 1024)).toBe(50);
  expect(downloadPercent(2000, 1024)).toBe(100);
  expect(downloadPercent(100, 0)).toBeNull();
  expect(downloadPercent(100, null)).toBeNull();
  expect(formatUpdateProgress(512, 1024)).toBe("正在下载 50% · 512 B / 1.0 KB");
  expect(formatUpdateProgress(2048, null)).toBe("正在下载 2.0 KB");
});

test("update state: errors are classified without faking success", () => {
  const abort = classifyUpdateError({ name: "AbortError", code: "ABORT_ERR" }, "download");
  expect(abort.cancelled).toBe(true);
  expect(abort.message).toBe("已取消下载");

  expect(classifyUpdateError({ code: "ERR_NSH_UPDATE_NOT_DOWNLOADED" }, "install").message).toBe(
    "安装失败：更新尚未下载完成",
  );
  expect(classifyUpdateError({ code: "ERR_FEATURE_UNAVAILABLE_ON_PLATFORM" }, "download").message).toBe(
    "下载失败：当前构建不支持应用内安装",
  );
  expect(classifyUpdateError({ code: "ERR_ACCESS_DENIED" }, "install").message).toBe("安装失败：系统拒绝了更新操作");
  expect(classifyUpdateError(new TypeError("Failed to fetch"), "check").message).toBe("检查失败：无法连接更新服务器");
  expect(classifyUpdateError(new Error("boom"), "download").message).toBe("下载失败：boom");
  expect(classifyUpdateError(null, "check").message).toBe("检查失败：检查更新失败");
  expect(classifyUpdateError(null, "install").message).toBe("安装失败：安装更新失败");
});

test("update state: status text per phase and missing source", () => {
  expect(updateStatusText(initialUpdateState(), false)).toBe(UPDATE_UNAVAILABLE_TEXT);
  expect(updateStatusText({ ...initialUpdateState(), phase: "unavailable" }, false)).toBe(UPDATE_UNAVAILABLE_TEXT);
  expect(updateStatusText(initialUpdateState(), true)).toBe("尚未检查");
  expect(updateStatusText({ ...initialUpdateState(), phase: "checking" }, true)).toBe("正在检查更新…");
  expect(updateStatusText({ ...initialUpdateState(), phase: "up-to-date" }, true)).toBe("已是最新版本");

  const available = { ...initialUpdateState(), phase: "available" as const, available: SAMPLE_UPDATE };
  expect(updateStatusText(available, true)).toBe("发现新版本 v0.2.0");
  expect(updateStatusText({ ...available, phase: "downloading", received: 512, total: 1024 }, true)).toBe(
    "正在下载 50% · 512 B / 1.0 KB",
  );
  expect(updateStatusText({ ...available, phase: "downloaded", downloaded: true }, true)).toBe(
    "v0.2.0 已下载，可安装",
  );
  expect(updateStatusText({ ...available, phase: "installing" }, true)).toBe("正在安装 v0.2.0…");
  expect(updateStatusText({ ...available, phase: "install-on-quit" }, true)).toBe("v0.2.0 将在退出时安装");
  expect(
    updateStatusText(
      { ...initialUpdateState(), phase: "error", error: "检查失败：无法连接更新服务器", failedAt: "check" },
      true,
    ),
  ).toBe("检查失败：无法连接更新服务器");
  expect(updateStatusText({ ...initialUpdateState(), phase: "unavailable" }, true)).toBe(UPDATE_UNAVAILABLE_TEXT);
});
