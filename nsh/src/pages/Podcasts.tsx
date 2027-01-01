import { Picker, View, signal } from "nsh";
import { Input } from "nsh/base";
import type { PodcastSubscription, RssItem } from "../content/podcast";
import {
  addPodcastFeedByUrl,
  copyPodcastOpml,
  importPodcastOpmlText,
  playEpisode,
  podcastError,
  podcastLoading,
  podcastNotice,
  podcastRefreshingId,
  podcastSubscriptions,
  refreshPodcastSubscription,
  removePodcastSubscription,
  reportPodcastError,
  resolvedTheme,
} from "../store";
import { Chip, Cover, IconButton, Txt } from "../ui";

export const podcastFeedInput = signal<string>("");
const podcastExpanded = signal<Record<string, boolean>>({});

function formatDuration(seconds: number): string {
  if (!Number.isFinite(seconds) || seconds <= 0) return "";
  const total = Math.round(seconds);
  const h = Math.floor(total / 3600);
  const m = Math.floor((total % 3600) / 60);
  const s = total % 60;
  if (h > 0) return `${h}:${String(m).padStart(2, "0")}:${String(s).padStart(2, "0")}`;
  return `${m}:${String(s).padStart(2, "0")}`;
}

function formatDate(ms: number | null): string {
  if (!ms || !Number.isFinite(ms)) return "";
  const d = new Date(ms);
  if (Number.isNaN(d.getTime())) return "";
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, "0")}-${String(d.getDate()).padStart(2, "0")}`;
}

function episodePlayable(item: RssItem): boolean {
  return Boolean(item.audioUrl || item.videoUrl);
}

function podcastTone(id: string): string {
  let h = 0;
  for (let i = 0; i < id.length; i++) h = (h * 33 + id.charCodeAt(i)) % 360;
  return `hsl(${h}, 38%, 38%)`;
}

function EpisodeRow(props: { sub: PodcastSubscription; item: RssItem }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const { sub, item } = props;
    const playable = episodePlayable(item);
    const duration = formatDuration(item.durationSec);
    const date = formatDate(item.pubDateMillis);
    const meta = [date, duration].filter(Boolean).join(" · ");
    return (
      <View
        role="button"
        accessibilityLabel={`播放 ${item.title}`}
        accessibilityState={{ disabled: !playable }}
        testID={`podcast-episode-${sub.id}-${encodeURIComponent(item.guid)}`}
        onPress={() => {
          if (playable) playEpisode(sub.id, item.guid, { openPlayer: true });
        }}
        style={{
          flexDirection: "row",
          alignItems: "center",
          gap: 10,
          paddingVertical: 8,
          opacity: playable ? 1 : 0.45,
        }}
      >
        <View
          style={{
            width: 34,
            height: 34,
            borderRadius: 17,
            backgroundColor: p.panel2,
            alignItems: "center",
            justifyContent: "center",
          }}
        >
          <Txt size={13} tone={playable ? "accent" : "dim"} weight={700}>
            {playable ? "播" : "—"}
          </Txt>
        </View>
        <View style={{ flex: 1, gap: 2 }}>
          <Txt size={14.5} weight={600} numberOfLines={2}>
            {item.title}
          </Txt>
          {meta ? (
            <Txt size={12} tone="dim" numberOfLines={1}>
              {meta}
            </Txt>
          ) : null}
        </View>
      </View>
    );
  };
}

function SubscriptionBlock(props: { sub: PodcastSubscription }) {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const sub = props.sub;
    const refreshing = podcastRefreshingId() === sub.id;
    const expanded = podcastExpanded()[sub.id] === true;
    const visible = expanded ? sub.items : sub.items.slice(0, 6);
    const hiddenCount = Math.max(0, sub.items.length - visible.length);
    return (
      <View style={{ gap: 6 }}>
        <View style={{ flexDirection: "row", alignItems: "center", gap: 12 }}>
          <Cover
            title={sub.title}
            artwork={sub.imageUrl || undefined}
            size={52}
            shape="square"
            radius={14}
            glyphSize={20}
            tone={podcastTone(sub.id)}
          />
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={16} weight={700} numberOfLines={1}>
              {sub.title}
            </Txt>
            <Txt size={12.5} tone="muted" numberOfLines={1}>
              {sub.items.length} 集
            </Txt>
          </View>
          <View
            role="button"
            accessibilityLabel={`刷新 ${sub.title}`}
            accessibilityState={{ disabled: refreshing }}
            testID={`podcast-refresh-${sub.id}`}
            onPress={() => {
              if (!refreshing) void refreshPodcastSubscription(sub.id);
            }}
            style={{ paddingHorizontal: 10, height: 32, borderRadius: 999, backgroundColor: p.panel2, alignItems: "center", justifyContent: "center" }}
          >
            <Txt size={12.5} weight={600} tone={refreshing ? "dim" : "soft"}>
              {refreshing ? "刷新中" : "刷新"}
            </Txt>
          </View>
          <IconButton
            icon="trash"
            label={`取消订阅 ${sub.title}`}
            testID={`podcast-remove-${sub.id}`}
            size={34}
            iconSize={16}
            color={p.dim}
            onPress={() => removePodcastSubscription(sub.id)}
          />
        </View>
        {sub.items.length === 0 ? (
          <Txt size={13} tone="dim" style={{ paddingLeft: 64 }}>
            暂无单集
          </Txt>
        ) : (
          <View style={{ paddingLeft: 8 }}>
            {visible.map((item) => (
              <EpisodeRow sub={sub} item={item} />
            ))}
            {hiddenCount > 0 || expanded ? (
              <View
                role="button"
                accessibilityLabel={expanded ? "收起单集" : "展开全部单集"}
                testID={`podcast-expand-${sub.id}`}
                onPress={() => podcastExpanded.update((m) => ({ ...m, [sub.id]: !expanded }))}
                style={{ alignSelf: "flex-start", paddingVertical: 6, paddingHorizontal: 8 }}
              >
                <Txt size={12.5} weight={600} tone="accent">
                  {expanded ? "收起" : `展开其余 ${hiddenCount} 集`}
                </Txt>
              </View>
            ) : null}
          </View>
        )}
      </View>
    );
  };
}

function PodcastAddBar() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const loading = podcastLoading();
    const subs = podcastSubscriptions();
    return (
      <View style={{ gap: 10 }}>
        <View style={{ flexDirection: "row", gap: 8, alignItems: "center" }}>
          <View style={{ flex: 1 }}>
            <Input
              testID="podcast-feed-url"
              value={podcastFeedInput()}
              placeholder="RSS 地址"
              onChange={(e: { value: string }) => podcastFeedInput.set(e.value)}
              style={{
                height: 42,
                paddingHorizontal: 14,
                borderRadius: 999,
                backgroundColor: p.panel2,
                color: p.ink,
                placeholderColor: p.dim,
                caretColor: p.accent,
                fontSize: 14,
                fontFamily: r.typography.ui,
              }}
            />
          </View>
          <Chip
            label={loading ? "处理中" : "添加"}
            selected={!loading}
            testID="podcast-add-feed"
            onPress={() => {
              if (loading) return;
              const url = podcastFeedInput().trim();
              if (!url) {
                reportPodcastError("请输入有效的 RSS 地址");
                return;
              }
              void addPodcastFeedByUrl(url).then((sub) => {
                if (sub) podcastFeedInput.set("");
              });
            }}
          />
        </View>
        <View style={{ flexDirection: "row", flexWrap: "wrap", gap: 8, alignItems: "center" }}>
          <Chip
            label="导入 OPML"
            testID="podcast-import-opml"
            onPress={() => {
              if (loading) return;
              void (async () => {
                try {
                  const files = await Picker.pickFiles({
                    filters: [{ name: "OPML", extensions: ["opml", "xml"] }],
                  });
                  if (files.length === 0) return;
                  const file = files[0].file;
                  if (!file) throw new Error("文件过大");
                  const xml = await file.text();
                  await importPodcastOpmlText(xml);
                } catch (err) {
                  reportPodcastError(err instanceof Error ? err.message : "OPML 导入失败");
                }
              })();
            }}
          />
          <Chip
            label="复制 OPML"
            testID="podcast-export-opml"
            onPress={() => {
              if (subs.length === 0) {
                reportPodcastError("还没有订阅");
                return;
              }
              void copyPodcastOpml();
            }}
          />
          {podcastNotice() ? (
            <Txt size={12.5} tone="muted" testID="podcast-notice">
              {podcastNotice()}
            </Txt>
          ) : null}
        </View>
        {podcastError() ? (
          <Txt size={12.5} tone="danger" testID="podcast-error">
            {podcastError()}
          </Txt>
        ) : null}
      </View>
    );
  };
}

function PodcastList() {
  return () => {
    const subs = podcastSubscriptions();
    const loading = podcastLoading();
    if (subs.length === 0) {
      return (
        <View style={{ paddingVertical: 24, alignItems: "center", gap: 8 }}>
          <Txt size={15} weight={600} tone="soft">
            {loading ? "正在获取订阅" : "还没有播客订阅"}
          </Txt>
        </View>
      );
    }
    return (
      <View style={{ gap: 20 }}>
        {subs.map((sub) => (
          <SubscriptionBlock sub={sub} />
        ))}
      </View>
    );
  };
}

export function PodcastLibrary() {
  return () => {
    return (
      <View style={{ gap: 16 }}>
        <PodcastAddBar />
        <PodcastList />
      </View>
    );
  };
}
