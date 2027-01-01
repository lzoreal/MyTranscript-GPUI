// In-card now-playing + LRCLIB lyrics block for the Android radio page.
// Shows only real provider results; empty / unsupported / failed / unmatched
// states are rendered as status text without fabricating metadata or lyrics.

import { View, effect, signal } from "nsh";
import type { RadioStation } from "../../../data/radio";
import { resolvedTheme, playbackActive } from "../../../store";
import { Chip, Cover, Txt } from "../../../ui";
import { nowPlayingSecondary } from "./nowplaying";
import {
  activeRadioLyricIndex,
  radioLyricPositionSec,
  radioLyricVersionTitle,
} from "./lyrics";
import { nextRadioLyricsVersion, radioNowPlayingState, retryRadioLyrics } from "./session";

const lyricClock = signal(0);

export function RadioNowPlayingPanel(props: { station: RadioStation }) {
  effect(() => {
    const state = radioNowPlayingState();
    const playing = playbackActive();
    const version = state.lyrics.versions[state.lyrics.index];
    if (!playing || state.lyrics.phase !== "ready" || !version || !version.synced) return;
    const timer = setInterval(() => {
      lyricClock.update((n) => (n + 1) % 1_000_000);
    }, 500);
    return () => clearInterval(timer);
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const s = props.station;
    const playing = playbackActive();
    const state = radioNowPlayingState();
    lyricClock();
    const nowMs = Date.now();
    const owned = state.stationId === s.id;
    const phase = owned ? state.phase : "idle";
    const np = owned ? state.nowPlaying : null;
    const error = owned ? state.error : null;
    const lyrics = owned ? state.lyrics : null;
    const secondary = np ? nowPlayingSecondary(np) : "";

    let statusNode: any = null;
    if (phase === "loading" || (phase === "idle" && playing)) {
      statusNode = (
        <Txt size={12.5} tone="muted" testID="android-radio-np-status">
          正在获取在播信息…
        </Txt>
      );
    } else if (phase === "unsupported") {
      statusNode = (
        <Txt size={12.5} tone="muted" testID="android-radio-np-status">
          该电台未提供在播信息
        </Txt>
      );
    } else if (phase === "invalid-config") {
      statusNode = (
        <Txt size={12.5} tone="muted" testID="android-radio-np-status">
          在播配置无效
        </Txt>
      );
    } else if (phase === "empty") {
      statusNode = (
        <Txt size={12.5} tone="muted" testID="android-radio-np-status">
          暂无在播信息
        </Txt>
      );
    } else if (phase === "error") {
      statusNode = (
        <View style={{ gap: 2 }}>
          <Txt size={12.5} tone="danger" testID="android-radio-np-status">
            在播信息获取失败
          </Txt>
          {error ? (
            <Txt size={11} tone="dim" testID="android-radio-np-error">
              {error}
            </Txt>
          ) : null}
        </View>
      );
    } else if (phase === "idle" && !playing) {
      statusNode = (
        <Txt size={12.5} tone="muted" testID="android-radio-np-status">
          已暂停
        </Txt>
      );
    }

    const nowPlayingNode =
      phase === "ready" && np ? (
        <View style={{ flexDirection: "row", alignItems: "center", gap: 10 }}>
          {np.coverUrl ? (
            <Cover title={np.title} artwork={np.coverUrl} size={40} testID="android-radio-np-cover" />
          ) : null}
          <View style={{ flex: 1, gap: 2 }}>
            <Txt size={14.5} weight={700} numberOfLines={1} testID="android-radio-np-title">
              {np.title}
            </Txt>
            {secondary ? (
              <Txt size={12} tone="muted" numberOfLines={1} testID="android-radio-np-secondary">
                {secondary}
              </Txt>
            ) : null}
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              {np.source ? (
                <Txt size={11} tone="dim" numberOfLines={1} testID="android-radio-np-source">
                  {np.source}
                </Txt>
              ) : null}
              {error ? (
                <Txt size={11} tone="danger" numberOfLines={1} testID="android-radio-np-error">
                  更新失败
                </Txt>
              ) : null}
            </View>
          </View>
        </View>
      ) : (
        statusNode
      );

    let lyricsNode: any = null;
    if (phase === "ready" && np && lyrics && lyrics.phase !== "idle") {
      if (lyrics.phase === "loading") {
        lyricsNode = (
          <Txt size={12} tone="muted" testID="android-radio-lyrics-status">
            正在匹配歌词…
          </Txt>
        );
      } else if (lyrics.phase === "error") {
        lyricsNode = (
          <View style={{ gap: 4 }}>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <Txt size={12} tone="muted" testID="android-radio-lyrics-status">
                歌词匹配失败
              </Txt>
              {playing ? (
                <Chip
                  label="重试"
                  testID="android-radio-lyric-retry"
                  onPress={retryRadioLyrics}
                  style={{ height: 30, paddingHorizontal: 12 }}
                />
              ) : null}
            </View>
            {lyrics.error ? (
              <Txt size={11} tone="dim" testID="android-radio-lyric-error">
                {lyrics.error}
              </Txt>
            ) : null}
          </View>
        );
      } else if (lyrics.phase === "ready" && lyrics.versions.length === 0) {
        lyricsNode = (
          <Txt size={12} tone="muted" testID="android-radio-lyrics-status">
            未匹配到歌词
          </Txt>
        );
      } else if (lyrics.phase === "ready" && lyrics.versions.length > 0) {
        const index = Math.min(Math.max(0, lyrics.index), lyrics.versions.length - 1);
        const version = lyrics.versions[index]!;
        const base = np.fetchedAt > 0 ? np.fetchedAt : nowMs;
        const positionSec = radioLyricPositionSec(base, nowMs, s.lyricsOffsetMs ?? 0);
        const active = activeRadioLyricIndex(version, positionSec);
        const lineCount = version.lines.length;
        lyricsNode = (
          <View style={{ gap: 6 }}>
            <View style={{ flexDirection: "row", alignItems: "center", gap: 8 }}>
              <Txt
                size={11.5}
                weight={600}
                tone="soft"
                numberOfLines={1}
                testID="android-radio-lyric-version"
                style={{ flex: 1 }}
              >
                {radioLyricVersionTitle(version)}
              </Txt>
              {!version.synced ? (
                <Txt size={11} tone="dim" testID="android-radio-lyric-kind">
                  纯文本
                </Txt>
              ) : null}
              {lyrics.versions.length > 1 ? (
                <Txt size={11} tone="dim" testID="android-radio-lyric-version-index">
                  {`${index + 1}/${lyrics.versions.length}`}
                </Txt>
              ) : null}
              {lyrics.versions.length > 1 ? (
                <Chip
                  label="换一版"
                  testID="android-radio-lyric-next"
                  onPress={nextRadioLyricsVersion}
                  style={{ height: 30, paddingHorizontal: 12 }}
                />
              ) : null}
            </View>
            {version.synced ? (
              <View style={{ gap: 2 }}>
                {active > 0 && active - 1 < lineCount ? (
                  <Txt size={12} tone="dim" numberOfLines={1} testID="android-radio-lyric-prev">
                    {version.lines[active - 1]!.text}
                  </Txt>
                ) : null}
                {active >= 0 && active < lineCount ? (
                  <Txt size={15} weight={700} numberOfLines={2} testID="android-radio-lyric-active">
                    {version.lines[active]!.text}
                  </Txt>
                ) : null}
                {active >= 0 && active + 1 < lineCount ? (
                  <Txt size={12} tone="muted" numberOfLines={1} testID="android-radio-lyric-next-line">
                    {version.lines[active + 1]!.text}
                  </Txt>
                ) : null}
                {active < 0 && lineCount > 0 ? (
                  <Txt size={14} tone="muted" numberOfLines={2} testID="android-radio-lyric-upcoming">
                    {version.lines[0]!.text}
                  </Txt>
                ) : null}
              </View>
            ) : (
              <View style={{ gap: 2 }}>
                {version.lines.slice(0, 2).map((line, i) => (
                  <Txt size={13} tone="soft" numberOfLines={2} testID={`android-radio-lyric-plain-${i}`}>
                    {line.text}
                  </Txt>
                ))}
              </View>
            )}
          </View>
        );
      }
    }

    return (
      <View testID="android-radio-nowplaying" style={{ gap: 8 }}>
        {nowPlayingNode}
        {lyricsNode ? (
          <View testID="android-radio-lyrics" style={{ gap: 4 }}>
            {lyricsNode}
          </View>
        ) : null}
      </View>
    );
  };
}
