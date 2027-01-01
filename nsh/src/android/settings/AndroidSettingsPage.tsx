// Android 设置页：外观、播放、系统与通知、下载入口、AI/转写入口、数据与存储、关于；所有开关写入真实 state/store。
import { Scroll, Storage, View, effect, signal, untracked } from "nsh";
import { Slider } from "nsh/base";
import {
  a11y,
  activeThemeId,
  appearance,
  appVersionLabel,
  customThemes,
  findTheme,
  goBack,
  openScreen,
  playbackRate,
  resetAppearance,
  resolvedTheme,
  setAppearance,
  setPlaybackRate,
  showToast,
  themeSpecs,
  updateA11y,
} from "../../store";
import type { Appearance } from "../../store";
import { KEYS } from "../../study/store";
import { excerptStore, bootstrapAiState, settings, studyStore } from "../../ai/state";
import { adPlayerSettings, updateAdPlayerSettings } from "../../ai/adplayer_state";
import { adLevelLabel } from "../../ai/adplayer";
import { PROVIDERS } from "../../ai/llm";
import { ruleEntries } from "../../ai/rules_state";
import { emptyLog } from "../../study/listening";
import { listeningLog, resetListeningBaseline } from "../../study/listening_store";
import { pluginDisplayStatus } from "../../plugins/manager";
import { plugins } from "../../plugins/registry";
import { Chip, ScreenHeader, Txt } from "../../ui";
import { ConfirmDialog, formatMinutes, InfoRow, NavRow, PillButton, SectionTitle, ToggleRow } from "./parts";
import { computeListeningStats } from "./stats";
import { SystemSection } from "./systemSection";
import { invalidateSystemStatus, refreshSystemStatus } from "./systemState";
import { ensureLibraryBoot } from "../library/state";
import { bootstrapAndroidTranscript } from "../transcript/transcriptState";
import { bootStudyCardsPref, setStudyCardsEnabled, studyCardsEnabled } from "../study/cards";
import { backupOverview } from "./backupRuntime";
import { backupBusy, backupNotice, clearBackupNotice, runBackupExport, runBackupImport } from "./backupActions";
import { clearWebDavNotice, loadWebDavConfig } from "./webdavActions";
import { BackupWebDavSection } from "./backupWebDavSection";

type PendingConfirm = "listening" | "appearance";

const pendingConfirm = signal<PendingConfirm | null>(null);
const RATE_OPTIONS = [0.75, 1, 1.25, 1.5, 1.75, 2];
const AD_LEVELS: Array<["ads" | "ads_promo" | "all", string]> = [
  ["ads", "仅广告"],
  ["ads_promo", "广告和推广"],
  ["all", "含填充片段"],
];
const TRANSLATE_ENGINES: Record<string, string> = {
  mymemory: "MyMemory",
  google: "Google",
  microsoft: "微软",
  openai: "OpenAI",
};

function FontScaleSlider() {
  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    return (
      <Slider
        testID="android-settings-font-scale"
        accessibilityLabel="界面字号"
        value={a11y().fontScale}
        min={0.8}
        max={1.6}
        step={0.05}
        onChange={(e) => updateA11y({ fontScale: Number(e.value) })}
        style={{ width: "100%", height: 36 }}
        trackStyle={{ backgroundColor: p.track, height: 4, borderRadius: 2 }}
        indicatorStyle={{ backgroundColor: p.accent }}
        thumbStyle={{ backgroundColor: p.accent, width: 20, height: 20, borderRadius: 10 }}
      />
    );
  };
}

function AppearanceSection() {
  return () => {
    const r = resolvedTheme();
    const current = appearance();
    const a = a11y();
    const theme = findTheme(activeThemeId());
    const modes: Array<{ id: Appearance; label: string }> = [
      { id: "system", label: "跟随系统" },
      { id: "light", label: "浅色" },
      { id: "dark", label: "深色" },
    ];
    return (
      <View style={{ gap: 6 }}>
        <SectionTitle label="外观" />
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", paddingBottom: 4 }}>
          {modes.map((m) => (
            <Chip label={m.label} selected={current === m.id} testID={`android-settings-mode-${m.id}`} onPress={() => setAppearance(m.id)} />
          ))}
        </View>
        <NavRow icon="theme" label="主题与样式" value={theme ? theme.name : undefined} testID="android-settings-themes" onPress={() => openScreen("android-theme-editor")} />
        <ToggleRow label="高对比度" hint="加强文字与强调色对比" checked={a.highContrast} testID="android-settings-high-contrast" onChange={(v) => updateA11y({ highContrast: v })} />
        <ToggleRow label="E-Ink 模式" hint="灰度配色，关闭背景图与模糊" checked={a.eink} testID="android-settings-eink" onChange={(v) => updateA11y({ eink: v })} />
        <ToggleRow label="减少动效" checked={a.reduceMotion} testID="android-settings-reduce-motion" onChange={(v) => updateA11y({ reduceMotion: v })} />
        <View style={{ gap: 2, paddingTop: 6 }}>
          <View style={{ flexDirection: "row", alignItems: "center", justifyContent: "space-between" }}>
            <Txt size={14.5} tone="soft">界面字号</Txt>
            <Txt size={13.5} weight={600} tone="accent" testID="android-settings-font-scale-value">{Math.round(a.fontScale * 100)}%</Txt>
          </View>
          <FontScaleSlider />
          <View style={{ flexDirection: "row", justifyContent: "space-between" }}>
            <Txt size={11.5} tone="dim">80%</Txt>
            <Txt size={11.5} tone="dim">160%</Txt>
          </View>
        </View>
        <View style={{ flexDirection: "row", paddingTop: 4 }}>
          <PillButton label="重置外观" testID="android-settings-reset-appearance" onPress={() => pendingConfirm.set("appearance")} />
        </View>
      </View>
    );
  };
}

function PlaybackSection() {
  return () => {
    const rate = playbackRate();
    const ad = adPlayerSettings();
    return (
      <View style={{ gap: 6 }}>
        <SectionTitle label="播放" />
        <View style={{ gap: 8, paddingTop: 2 }}>
          <Txt size={12.5} tone="muted">播放速度</Txt>
          <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
            {RATE_OPTIONS.map((option) => (
              <Chip
               
                label={`${option}×`}
                selected={Math.abs(rate - option) < 0.001}
                testID={`android-settings-rate-${option}`}
                onPress={() => {
                  setPlaybackRate(option);
                  showToast(`播放速度 ${option}×`);
                }}
              />
            ))}
          </View>
        </View>

        <View style={{ gap: 2, paddingTop: 8 }}>
          <Txt size={13.5} weight={600} tone="soft">跳过广告</Txt>
          <ToggleRow
            label="自动跳过"
            checked={ad.autoSkip}
            testID="android-settings-ad-autoskip"
            onChange={(v) => updateAdPlayerSettings({ ...ad, autoSkip: v })}
          />
          <View style={{ gap: 8, paddingBottom: 4 }}>
            <Txt size={12.5} tone="muted">跳过范围</Txt>
            <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap" }}>
              {AD_LEVELS.map(([id, label]) => (
                <Chip
                 
                  label={label}
                  selected={ad.level === id}
                  testID={`android-settings-ad-level-${id}`}
                  onPress={() => updateAdPlayerSettings({ ...ad, level: id })}
                />
              ))}
            </View>
            <Txt size={12} tone="dim" testID="android-settings-ad-level-value">{`当前：${adLevelLabel(ad.level)}`}</Txt>
          </View>
          <ToggleRow
            label="仅强命中"
            hint="只跳过强特征或 AI 确认的片段"
            checked={ad.strongOnly}
            testID="android-settings-ad-strong-only"
            onChange={(v) => updateAdPlayerSettings({ ...ad, strongOnly: v })}
          />
          <ToggleRow
            label="标记广告行"
            hint="在播放页字幕中标出广告与推广"
            checked={ad.mark}
            testID="android-settings-ad-mark"
            onChange={(v) => updateAdPlayerSettings({ ...ad, mark: v })}
          />
        </View>
      </View>
    );
  };
}

function AiSection() {
  return () => {
    const s = settings();
    const providerLabel = PROVIDERS.find((x) => x.id === s.llm.provider)?.label ?? s.llm.provider;
    const engineLabel = TRANSLATE_ENGINES[s.translate.engine] ?? s.translate.engine;
    const rules = ruleEntries();
    const enabledRules = rules.filter((e) => e.enabled).length;
    return (
      <View style={{ gap: 2 }}>
        <SectionTitle label="AI 与转写" />
        <NavRow
          icon="search"
          label="模型服务"
          value={`${providerLabel}${s.llm.model ? ` · ${s.llm.model}` : ""}`}
          testID="android-settings-ai"
          onPress={() => openScreen("ai-settings")}
        />
        <NavRow
          icon="info"
          label="AI 助手"
          value={s.llm.model ? "打开" : "未配置模型"}
          testID="android-settings-ai-page"
          onPress={() => openScreen("ai")}
        />
        <NavRow
          icon="theme"
          label="翻译"
          value={`${engineLabel} · ${s.lang}`}
          testID="android-settings-translate"
          onPress={() => openScreen("ai-settings")}
        />
        <NavRow
          icon="settings"
          label="智能规则"
          value={`${enabledRules} / ${rules.length} 启用`}
          testID="android-settings-rules"
          onPress={() => openScreen("rules")}
        />
        <NavRow icon="queue" label="转写与字幕" testID="android-settings-transcript" onPress={() => openScreen("transcript")} />
      </View>
    );
  };
}

function StudySection() {
  return () => {
    const enabled = studyCardsEnabled();
    return (
      <View style={{ gap: 2 }}>
        <SectionTitle label="学习" />
        <ToggleRow
          label="学习卡片"
          hint="从当前单集文字稿里均匀挑 4 句做卡片"
          checked={enabled}
          testID="android-settings-cards"
          onChange={(v) => {
            setStudyCardsEnabled(v);
            showToast(v ? "已启用学习卡片" : "已停用学习卡片");
          }}
        />
        <NavRow
          icon="library"
          label="打开学习卡片"
          value={enabled ? "可用" : "已停用"}
          testID="android-settings-cards-open"
          onPress={() => {
            if (enabled) openScreen("android-cards");
            else showToast("学习卡片已停用");
          }}
        />
      </View>
    );
  };
}

function DataSection() {
  return () => {
    const log = listeningLog();
    const stats = computeListeningStats(log);
    const study = studyStore();
    const excerpts = excerptStore();
    const list = plugins();
    const enabledPlugins = list.filter((pl) => pluginDisplayStatus(pl) === "running").length;
    const overview = backupOverview();
    const busy = backupBusy();
    const notice = backupNotice();
    const noticeTone = notice?.kind === "error" ? "danger" : notice?.kind === "success" ? "accent" : "muted";
    return (
      <View testID="android-settings-backup-section" style={{ gap: 6 }}>
        <SectionTitle label="数据与备份" />
        <View style={{ gap: 0 }}>
          <InfoRow label="播客订阅" value={`${overview.subscriptions} 个`} testID="android-settings-backup-subscriptions" />
          <InfoRow label="关注 / 收藏" value={`${overview.following} / ${overview.favorites}`} testID="android-settings-backup-favorites" />
          <InfoRow label="历史" value={`${overview.history} 条`} testID="android-settings-backup-history" />
          <InfoRow label="播放进度" value={`${overview.playbackRecords} 集`} testID="android-settings-backup-playback" />
          <InfoRow
            label="单集收藏 / 书签"
            value={`${overview.episodeFavorites} / ${overview.libraryBookmarks + overview.readingBookmarks}`}
            testID="android-settings-backup-bookmarks"
          />
          <InfoRow label="收听记录" value={`${log.entries.length} 条 · ${formatMinutes(stats.totalSeconds)}`} testID="android-settings-data-listening" />
          <InfoRow label="生词" value={`${study.vocab.length} 个`} />
          <InfoRow label="摘录" value={`${excerpts.items.length} 条`} />
          <InfoRow label="主题" value={`${themeSpecs().length} 套 · 自定义 ${customThemes().length}`} />
          <InfoRow label="插件" value={`${list.length} 个 · 启用 ${enabledPlugins}`} />
        </View>
        <View style={{ flexDirection: "row", gap: 8, flexWrap: "wrap", paddingTop: 4 }}>
          <PillButton
            label={busy === "export" ? "导出中…" : "导出备份"}
            primary
            disabled={busy !== "idle"}
            testID="android-settings-backup-export"
            onPress={() => {
              void runBackupExport();
            }}
          />
          <PillButton
            label={busy === "import" ? "导入中…" : "导入备份"}
            disabled={busy !== "idle"}
            testID="android-settings-backup-import"
            onPress={() => {
              void runBackupImport();
            }}
          />
          <PillButton
            label="清空收听记录"
            danger
            disabled={log.entries.length === 0 && log.finished.length === 0}
            testID="android-settings-clear-listening"
            onPress={() => pendingConfirm.set("listening")}
          />
        </View>
        {notice ? (
          <Txt size={12} tone={noticeTone} testID="android-settings-backup-notice">
            {notice.text}
          </Txt>
        ) : null}
        <BackupWebDavSection />
      </View>
    );
  };
}

function AboutSection() {
  return () => {
    return (
      <View style={{ gap: 4 }}>
        <SectionTitle label="关于" />
        <InfoRow label="版本" value={appVersionLabel()} testID="android-settings-version" />
        <NavRow icon="info" label="关于 MyTranscript" testID="android-settings-about" onPress={() => openScreen("about")} />
      </View>
    );
  };
}

export function AndroidSettingsPage() {
  effect(() => {
    queueMicrotask(() => {
      untracked(() => {
        pendingConfirm.set(null);
        clearBackupNotice();
        clearWebDavNotice();
        void loadWebDavConfig();
        void ensureLibraryBoot();
        void bootstrapAndroidTranscript();
        void bootStudyCardsPref();
        void bootstrapAiState();
        void refreshSystemStatus();
      });
    });
    return () => {
      untracked(() => {
        pendingConfirm.set(null);
        invalidateSystemStatus();
      });
    };
  });

  return () => {
    const r = resolvedTheme();
    const p = r.palette;
    const pending = pendingConfirm();
    const confirmListening = () => {
      listeningLog.set(emptyLog());
      resetListeningBaseline();
      void Storage.removeItem(KEYS.listening);
      pendingConfirm.set(null);
      showToast("已清空收听记录");
    };
    const confirmAppearance = () => {
      resetAppearance();
      pendingConfirm.set(null);
    };
    return (
      <View style={{ flex: 1, backgroundColor: p.bg, position: "relative" }}>
        <ScreenHeader title="设置" onBack={goBack} />
        <Scroll testID="android-settings-scroll" style={{ flex: 1 }} contentStyle={{ alignItems: "stretch" }}>
          <View style={{ width: "100%", alignSelf: "center", paddingHorizontal: 18, paddingTop: 2, paddingBottom: 150, gap: 26 }}>
            <AppearanceSection />
            <PlaybackSection />
            <SystemSection />
            <View style={{ gap: 2 }}>
              <SectionTitle label="下载与离线" />
              <NavRow icon="download" label="下载管理" testID="android-settings-downloads" onPress={() => openScreen("android-downloads")} />
            </View>
            <StudySection />
            <AiSection />
            <DataSection />
            <AboutSection />
          </View>
        </Scroll>

        {pending === "listening" ? (
          <ConfirmDialog
            testID="android-settings-clear-listening-dialog"
            title="清空收听记录"
            message="将删除本机全部收听记录、听完记录与统计，不影响收藏和订阅。"
            confirmLabel="清空"
            danger
            onCancel={() => pendingConfirm.set(null)}
            onConfirm={confirmListening}
          />
        ) : null}
        {pending === "appearance" ? (
          <ConfirmDialog
            testID="android-settings-reset-appearance-dialog"
            title="重置外观"
            message="将恢复显示模式、字号与辅助显示的默认设置，并清除远程样式选择。"
            confirmLabel="重置"
            onCancel={() => pendingConfirm.set(null)}
            onConfirm={confirmAppearance}
          />
        ) : null}
      </View>
    );
  };
}
