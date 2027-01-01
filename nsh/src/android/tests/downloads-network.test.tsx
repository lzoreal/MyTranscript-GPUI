import { expect, open, test } from "nsh/test";
import type { PodcastSubscription, RssItem } from "../../content/podcast";
import type { AndroidNetworkKind, AndroidNetworkStatus } from "../../platform/android";
import { toast } from "../../store";
import {
  currentNetwork,
  deleteDownload,
  downloadFor,
  downloadNetworkHint,
  downloadNetworkLabel,
  downloadPrefs,
  downloads,
  episodeKey,
  evaluateDownloadNetwork,
  networkKindLabel,
  resetDownloadNetworkForTest,
  retryDownload,
  setDownloadNetworkProbeForTest,
  startDownload,
  type EpisodeRef,
} from "../library/state";

function net(kind: AndroidNetworkKind, metered = false, validated = true, vpn = false): AndroidNetworkStatus {
  return { kind, metered, validated, vpn };
}

function item(overrides: Partial<RssItem> & { guid: string; title: string }): RssItem {
  return {
    pubDateMillis: null,
    durationSec: 0,
    audioUrl: "https://cdn.example.com/a.mp3",
    videoUrl: null,
    videoMime: null,
    description: "",
    link: "",
    transcriptUrl: null,
    chapters: [],
    chaptersUrl: null,
    imageUrl: "",
    persons: [],
    alternates: [],
    ...overrides,
  };
}

function sub(id: string, title: string, items: RssItem[]): PodcastSubscription {
  return {
    id,
    title,
    feedUrl: `https://example.com/${id}.xml`,
    htmlUrl: "",
    imageUrl: "",
    description: "",
    link: "",
    lastFetchedAt: 0,
    items,
  };
}

function refOf(s: PodcastSubscription, it: RssItem): EpisodeRef {
  return { key: episodeKey(s.id, it.guid), sub: s, item: it };
}

async function waitFor(predicate: () => boolean, attempts = 40): Promise<void> {
  for (let i = 0; i < attempts; i++) {
    if (predicate()) return;
    await new Promise((resolve) => setTimeout(resolve, 0));
  }
}

async function withNavigator<T>(connectionType: string | undefined, run: () => Promise<T>): Promise<T> {
  const g = globalThis as any;
  const descriptor = Object.getOwnPropertyDescriptor(g, "navigator");
  try {
    Object.defineProperty(g, "navigator", {
      value: connectionType === undefined ? undefined : { connection: { type: connectionType } },
      configurable: true,
      writable: true,
    });
  } catch {
    /* navigator is read-only in this runtime; the test assertions still hold without it */
  }
  try {
    return await run();
  } finally {
    try {
      if (descriptor) Object.defineProperty(g, "navigator", descriptor);
      else delete g.navigator;
    } catch {
      /* ignored */
    }
  }
}

function resetDownloads(): void {
  resetDownloadNetworkForTest();
  downloads.set([]);
  downloadPrefs.set({ includeTranscript: false, wifiOnly: true });
  toast.set(null);
}

test("Wi-Fi-only policy allows Wi-Fi, rejects cellular/metered/other and cancels unknown conservatively", () => {
  const unknown = net("unknown", false, false);
  expect(evaluateDownloadNetwork(false, unknown).allow).toBe(true);
  expect(evaluateDownloadNetwork(false, net("cellular", true)).allow).toBe(true);

  const wifi = evaluateDownloadNetwork(true, net("wifi"));
  expect(wifi.allow).toBe(true);
  if (wifi.allow) expect(wifi.kind).toBe("wifi");

  const meteredWifi = evaluateDownloadNetwork(true, net("wifi", true, false));
  expect(meteredWifi.allow).toBe(false);
  if (!meteredWifi.allow) {
    expect(meteredWifi.reason).toBe("metered");
    expect(meteredWifi.message).toContain("按流量计费");
    expect(meteredWifi.recordError).toBe("当前网络按流量计费");
  }

  const cellular = evaluateDownloadNetwork(true, net("cellular", true));
  expect(cellular.allow).toBe(false);
  if (!cellular.allow) {
    expect(cellular.reason).toBe("cellular");
    expect(cellular.message).toBe("仅 Wi-Fi 下载已开启，当前为移动网络");
    expect(cellular.recordError).toBe("当前为移动网络");
  }

  const other = evaluateDownloadNetwork(true, net("other", true, false, true));
  expect(other.allow).toBe(false);
  if (!other.allow) {
    expect(other.reason).toBe("other");
    expect(other.message).toBe("仅 Wi-Fi 下载已开启，当前不是 Wi-Fi 网络");
    expect(other.recordError).toBe("当前不是 Wi-Fi 网络");
  }

  const trulyUnknown = evaluateDownloadNetwork(true, unknown);
  expect(trulyUnknown.allow).toBe(false);
  if (!trulyUnknown.allow) {
    expect(trulyUnknown.reason).toBe("unknown");
    expect(trulyUnknown.message).toBe("无法确认当前网络，已取消下载");
    expect(trulyUnknown.recordError).toBe("无法确认当前网络");
  }
});

test("network labels and Wi-Fi-only hints describe real status without inventing connectivity", () => {
  expect(networkKindLabel("wifi")).toBe("Wi-Fi");
  expect(networkKindLabel("cellular")).toBe("移动网络");
  expect(networkKindLabel("other")).toBe("其他网络");
  expect(networkKindLabel("unknown")).toBe("未知");

  expect(downloadNetworkLabel(net("wifi"))).toBe("Wi-Fi");
  expect(downloadNetworkLabel(net("wifi", true))).toBe("Wi-Fi（按流量计费）");
  expect(downloadNetworkLabel(net("cellular"))).toBe("移动网络");
  expect(downloadNetworkLabel(net("other"))).toBe("其他网络");
  expect(downloadNetworkLabel(net("unknown", false, false))).toBe("未知");

  const off = { includeTranscript: false, wifiOnly: false };
  const on = { includeTranscript: false, wifiOnly: true };
  expect(downloadNetworkHint(off, net("unknown", false, false))).toBe("");
  expect(downloadNetworkHint(on, net("wifi"))).toBe("仅 Wi-Fi 下载已开启，当前网络可下载");
  expect(downloadNetworkHint(on, net("cellular", true))).toBe("仅 Wi-Fi 下载已开启，当前为移动网络");
  expect(downloadNetworkHint(on, net("wifi", true, false))).toBe("当前 Wi-Fi 按流量计费，仅 Wi-Fi 下载已取消");
  expect(downloadNetworkHint(on, net("unknown", false, false))).toBe("无法确认当前网络，已取消下载");
});

test("downloads prefer the Android host network over navigator.connection", async () => {
  const s = sub("s-net", "Show", [item({ guid: "g-net", title: "Net" })]);
  const ref = refOf(s, s.items[0]);
  resetDownloads();
  try {
    // navigator claims cellular, but the host reports unmetered Wi-Fi → download starts.
    setDownloadNetworkProbeForTest(async () => net("wifi"));
    await withNavigator("cellular", async () => {
      toast.set(null);
      startDownload(ref);
      await waitFor(() => toast() === "开始下载");
      expect(toast()).toBe("开始下载");
      const rec = downloadFor("s-net", "g-net");
      expect(rec !== null).toBe(true);
      expect(rec?.error).not.toBe("无法确认当前网络");
      expect(rec?.error).not.toBe("当前为移动网络");
      expect(currentNetwork().kind).toBe("wifi");
      deleteDownload(ref.key);
      expect(downloadFor("s-net", "g-net")).toBeNull();
    });
    downloads.set([]);
    resetDownloadNetworkForTest();

    // navigator claims Wi-Fi, but the host reports cellular → rejected with a toast and no record.
    setDownloadNetworkProbeForTest(async () => net("cellular", true));
    await withNavigator("wifi", async () => {
      toast.set(null);
      startDownload(ref);
      await waitFor(() => toast() !== null);
      expect(toast()).toBe("仅 Wi-Fi 下载已开启，当前为移动网络");
      expect(downloads()).toEqual([]);
      expect(currentNetwork().kind).toBe("cellular");
    });
    resetDownloadNetworkForTest();
  } finally {
    downloads.set([]);
    resetDownloadNetworkForTest();
    downloadPrefs.set({ includeTranscript: false, wifiOnly: false });
  }
});

test("unknown host network and bridge failure keep the conservative cancel and share retry logic", async () => {
  const s = sub("s-unk", "Show", [item({ guid: "g-unk", title: "Unk" })]);
  const ref = refOf(s, s.items[0]);
  resetDownloads();
  try {
    // Bridge failure (rejected promise) → unknown → conservative cancel with an error record.
    setDownloadNetworkProbeForTest(() => Promise.reject(new Error("bridge_unavailable")));
    await withNavigator("wifi", async () => {
      toast.set(null);
      startDownload(ref);
      await waitFor(() => downloads().length > 0);
      expect(toast()).toBe("无法确认当前网络，已取消下载");
      const rec = downloadFor("s-unk", "g-unk");
      expect(rec?.status).toBe("error");
      expect(rec?.error).toBe("无法确认当前网络");
      expect(rec?.received).toBe(0);
      expect(currentNetwork().kind).toBe("unknown");

      // Retry uses the same decision: cellular rejects and rewrites the record error.
      setDownloadNetworkProbeForTest(async () => net("cellular", true));
      toast.set(null);
      retryDownload(ref.key);
      await waitFor(() => downloadFor("s-unk", "g-unk")?.error === "当前为移动网络");
      expect(toast()).toBe("仅 Wi-Fi 下载已开启，当前为移动网络");
      expect(downloadFor("s-unk", "g-unk")?.status).toBe("error");

      // Retry on unmetered Wi-Fi starts the download again.
      setDownloadNetworkProbeForTest(() => net("wifi"));
      retryDownload(ref.key);
      expect(downloadFor("s-unk", "g-unk")?.status).toBe("downloading");
      expect(downloadFor("s-unk", "g-unk")?.error).toBe("");
      expect(currentNetwork().kind).toBe("wifi");
      deleteDownload(ref.key);
      expect(downloadFor("s-unk", "g-unk")).toBeNull();
    });
  } finally {
    downloads.set([]);
    resetDownloadNetworkForTest();
    downloadPrefs.set({ includeTranscript: false, wifiOnly: false });
  }
});

test("downloads page shows current network and Wi-Fi-only hint from real state", async () => {
  const app = await open("../../../App.tsx", { platform: "android" });
  await app.waitFor("id:android-topbar-me");
  await app.press("id:android-topbar-me");
  await app.waitFor("id:android-me-stats");
  await app.press("id:android-me-downloads");
  await app.waitFor("id:android-downloads-page");
  await app.waitFor("id:downloads-network-status");
  // Headless test host has no native network bridge: the page must say unknown, not Wi-Fi.
  expect(app.texts("id:downloads-network-status").join(" ")).toBe("当前网络：未知");
  expect(app.viewStyle("id:downloads-network-hint")).toBeNull();

  await app.press("id:downloads-pref-wifi");
  await app.waitFor("id:downloads-network-hint");
  expect(app.texts("id:downloads-network-hint").join(" ")).toBe("无法确认当前网络，已取消下载");
  expect(app.texts("id:downloads-network-status").join(" ")).toBe("当前网络：未知");

  await app.press("id:downloads-pref-wifi");
  expect(app.viewStyle("id:downloads-network-hint")).toBeNull();
});
