// Android-first Downloads: storage summary, current-episode download, queue controls.

import { View, effect, signal } from "nsh";
import { resolvedTheme, showToast, track } from "../../store";
import { Txt } from "../../ui";
import { ActionPill, AndroidPage, EmptyState, EpisodeCover, IconAction, ProgressLine, SectionTitle, ToggleRow } from "./ui";
import {
  clearDownloads,
  currentNetwork,
  deleteDownload,
  downloadFor,
  downloadNetworkHint,
  downloadNetworkLabel,
  downloadPrefs,
  downloadedBytes,
  downloads,
  evaluateDownloadNetwork,
  findEpisodeRef,
  formatBytes,
  formatDuration,
  openEpisode,
  pauseDownload,
  refreshDownloadNetwork,
  resumeDownload,
  retryDownload,
  startDownload,
  updateDownloadPrefs,
  type DownloadRecord,
} from "./state";

const confirmClearDownloads = signal(false);
const confirmDeleteDownload = signal<string | null>(null);

function CurrentEpisodeDownload() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const t = track();
    const ref = t?.kind === "podcast" && t.podcastId && t.episodeGuid ? findEpisodeRef(t.podcastId, t.episodeGuid) : null;
    if (!ref) {
      return (
        <View style={{ gap: 8, padding: 14, borderRadius: 18, backgroundColor: p.panel2 }}>
          <Txt size={13} tone="muted">
            当前没有播放中的播客单集
          </Txt>
        </View>
      );
    }
    const rec = downloadFor(ref.sub.id, ref.item.guid);
    const hasSource = Boolean(ref.item.audioUrl || ref.item.videoUrl);
    const label =
      rec?.status === "done"
        ? "已下载"
        : rec?.status === "downloading"
          ? "下载中"
          : rec?.status === "paused"
            ? "继续下载"
            : rec?.status === "error"
              ? "重试下载"
              : "下载当前单集";
    return (
      <View style={{ gap: 10, padding: 14, borderRadius: 18, backgroundColor: p.panel2 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
          <EpisodeCover title={ref.item.title} artwork={ref.item.imageUrl || ref.sub.imageUrl} toneId={ref.sub.id} size={48} radius={13} />
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={13.5} weight={600} numberOfLines={1}>
              {ref.item.title}
            </Txt>
            <Txt size={12} tone="dim" numberOfLines={1}>
              {`${ref.sub.title}${ref.item.durationSec > 0 ? ` · ${formatDuration(ref.item.durationSec)}` : ""}`}
            </Txt>
          </View>
          <ActionPill
            label={label}
            small
            primary={!rec || rec.status === "error" || rec.status === "paused"}
            disabled={!hasSource || rec?.status === "downloading" || rec?.status === "done"}
            testID="downloads-current-start"
            onPress={() => {
              if (!hasSource) {
                showToast("该集没有可下载的音频或视频地址");
                return;
              }
              void refreshDownloadNetwork();
              if (rec?.status === "error") retryDownload(ref.key);
              else if (rec?.status === "paused") resumeDownload(ref.key);
              else startDownload(ref);
            }}
          />
        </View>
        {!hasSource ? (
          <Txt size={12} tone="dim">
            该集没有可下载的音频或视频地址
          </Txt>
        ) : null}
        {rec?.status === "error" && rec.error ? (
          <Txt size={12} tone="danger">
            {rec.error}
          </Txt>
        ) : null}
      </View>
    );
  };
}

function DownloadRow(props: { rec: DownloadRecord }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const rec = props.rec;
    const ref = findEpisodeRef(rec.subId, rec.guid);
    const confirming = confirmDeleteDownload() === rec.key;
    const pct = rec.total > 0 ? rec.received / rec.total : 0;
    const meta =
      rec.status === "downloading"
        ? `下载中 ${rec.total > 0 ? `${Math.min(99, Math.round(pct * 100))}%` : formatBytes(rec.received)}`
        : rec.status === "paused"
          ? `已暂停 · ${formatBytes(rec.received)}`
          : rec.status === "done"
            ? `${formatBytes(rec.bytes)}${rec.durationSec > 0 ? ` · ${formatDuration(rec.durationSec)}` : ""}${rec.includeTranscript ? (rec.transcriptSaved ? " · 含文字稿" : " · 无可用文字稿") : ""}`
            : "下载失败";
    return (
      <View testID={`download-row-${rec.key}`} style={{ gap: 8, paddingVertical: 10 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
          <View
            role="button"
            accessibilityLabel={`打开 ${rec.title}`}
            onPress={() => {
              if (rec.status !== "done") {
                showToast(rec.status === "downloading" ? "正在下载中，完成后可打开单集" : "下载完成后可打开单集");
                return;
              }
              if (ref) openEpisode(ref.sub.id, ref.item.guid);
              else showToast("该单集已不在当前订阅");
            }}
            style={{ flexDirection: "row", alignItems: "center", gap: 12, flex: 1 }}
          >
            <EpisodeCover title={rec.title} artwork={ref?.item.imageUrl || rec.artwork} toneId={rec.subId} size={48} radius={13} />
            <View style={{ flex: 1, gap: 3 }}>
              <Txt size={14.5} weight={600} numberOfLines={2}>
                {rec.title}
              </Txt>
              <Txt size={12} tone={rec.status === "error" ? "danger" : rec.status === "done" ? "dim" : "muted"} numberOfLines={2}>
                {`${meta}${rec.show ? ` · ${rec.show}` : ""}`}
              </Txt>
            </View>
          </View>
          {rec.status === "downloading" ? (
            <ActionPill label="暂停" small testID={`download-pause-${rec.key}`} onPress={() => pauseDownload(rec.key)} />
          ) : rec.status === "paused" ? (
            <ActionPill label="继续" small primary testID={`download-resume-${rec.key}`} onPress={() => resumeDownload(rec.key)} />
          ) : rec.status === "error" ? (
            <ActionPill label="重试" small primary testID={`download-retry-${rec.key}`} onPress={() => retryDownload(rec.key)} />
          ) : null}
          {confirming ? null : (
            <IconAction
              icon="close"
              label={`删除下载 ${rec.title}`}
              testID={`download-delete-${rec.key}`}
              onPress={() => {
                confirmClearDownloads.set(false);
                confirmDeleteDownload.set(rec.key);
              }}
            />
          )}
        </View>
        {confirming ? (
          <View style={{ flexDirection: "row", justifyContent: "flex-end", alignItems: "center", gap: 8 }}>
            <ActionPill label="取消" small testID={`download-delete-cancel-${rec.key}`} onPress={() => confirmDeleteDownload.set(null)} />
            <ActionPill
              label="确认删除"
              small
              primary
              testID={`download-delete-confirm-${rec.key}`}
              onPress={() => {
                deleteDownload(rec.key);
                confirmDeleteDownload.set(null);
              }}
            />
          </View>
        ) : null}
        {rec.status === "downloading" || rec.status === "paused" ? <ProgressLine value={pct} /> : null}
        {rec.status === "error" && rec.error ? (
          <Txt size={12} tone="danger" testID={`download-error-${rec.key}`}>
            {rec.error}
          </Txt>
        ) : null}
      </View>
    );
  };
}

export function AndroidDownloadsPage() {
  effect(() => {
    queueMicrotask(() => {
      confirmClearDownloads.set(false);
      confirmDeleteDownload.set(null);
      void refreshDownloadNetwork();
    });
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const list = downloads();
    const prefs = downloadPrefs();
    const net = currentNetwork();
    const netDecision = evaluateDownloadNetwork(prefs.wifiOnly, net);
    const netHint = downloadNetworkHint(prefs, net);
    const doneCount = list.filter((d) => d.status === "done").length;
    const confirming = confirmClearDownloads();
    return (
      <AndroidPage title="下载" testID="android-downloads-page">
        <View style={{ flexDirection: "row", alignItems: "flex-end", gap: 12, paddingTop: 4 }}>
          <View style={{ flex: 1, gap: 2 }}>
            <Txt font="title" size={30} weight={800}>
              {formatBytes(downloadedBytes())}
            </Txt>
            <Txt size={12.5} tone="dim">
              {`${doneCount} 集已下载${list.length > doneCount ? ` · ${list.length - doneCount} 个任务` : ""}`}
            </Txt>
          </View>
          {list.length > 0 ? (
            confirming ? (
              <View style={{ flexDirection: "row", gap: 8 }}>
                <ActionPill label="取消" small testID="downloads-clear-cancel" onPress={() => confirmClearDownloads.set(false)} />
                <ActionPill
                  label="确认删除"
                  small
                  primary
                  testID="downloads-clear-confirm"
                  onPress={() => {
                    clearDownloads();
                    confirmClearDownloads.set(false);
                    confirmDeleteDownload.set(null);
                  }}
                />
              </View>
            ) : (
              <ActionPill
                label="全部删除"
                small
                testID="downloads-clear"
                onPress={() => {
                  confirmDeleteDownload.set(null);
                  confirmClearDownloads.set(true);
                }}
              />
            )
          ) : null}
        </View>

        <ToggleRow
          label="连文字稿一起存"
          checked={prefs.includeTranscript}
          testID="downloads-pref-transcript"
          onChange={(v) => updateDownloadPrefs({ includeTranscript: v })}
        />
        <ToggleRow
          label="只在 Wi-Fi 下下载"
          checked={prefs.wifiOnly}
          testID="downloads-pref-wifi"
          onChange={(v) => {
            updateDownloadPrefs({ wifiOnly: v });
            void refreshDownloadNetwork();
          }}
        />
        <View style={{ gap: 3 }}>
          <Txt size={13} tone="muted" testID="downloads-network-status">
            {`当前网络：${downloadNetworkLabel(net)}`}
          </Txt>
          {netHint ? (
            <Txt size={12} tone={netDecision.allow ? "dim" : "danger"} testID="downloads-network-hint">
              {netHint}
            </Txt>
          ) : null}
        </View>

        <View style={{ gap: 8 }}>
          <SectionTitle title="当前单集" />
          <CurrentEpisodeDownload />
        </View>

        {list.length === 0 ? (
          <EmptyState testID="downloads-empty" title="还没有下载" />
        ) : (
          <View style={{ gap: 4 }}>
            <SectionTitle title="下载任务" />
            {list.map((rec) => (
              <DownloadRow rec={rec} />
            ))}
          </View>
        )}
      </AndroidPage>
    );
  };
}

