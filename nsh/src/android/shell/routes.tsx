// Exhaustive ScreenId -> Android page mapping. Every RouteKey has a renderer; the
// `never` check in the default branch turns a missing route into a compile error.

import type { RouteKey } from "./navigation";
import { AndroidAiPage } from "../ai/AndroidAiPage";
import { AndroidAiSettingsPage } from "../ai/AndroidAiSettingsPage";
import { AndroidAboutPage } from "../ai/AndroidAboutPage";
import { AndroidRulesPage } from "../ai/AndroidRulesPage";
import { AndroidAllShowsPage } from "../home/AndroidAllShowsPage";
import { AndroidCalendarPage } from "../home/AndroidCalendarPage";
import { AndroidDiscoverPage } from "../home/AndroidDiscoverPage";
import { AndroidHomePage } from "../home/AndroidHomePage";
import { AndroidMusicHomePage } from "../home/AndroidMusicHomePage";
import { AndroidSearchPage } from "../home/AndroidSearchPage";
import { AndroidDownloadsPage } from "../library/AndroidDownloadsPage";
import { AndroidEpisodePage } from "../library/AndroidEpisodePage";
import { AndroidFavoritesPage } from "../library/AndroidFavoritesPage";
import { AndroidHistoryPage } from "../library/AndroidHistoryPage";
import { AndroidInboxPage } from "../library/AndroidInboxPage";
import { AndroidLibraryPage } from "../library/AndroidLibraryPage";
import { AndroidLocalFilesPage } from "../library/AndroidLocalFilesPage";
import { AndroidNotesPage } from "../library/AndroidNotesPage";
import { AndroidShowPage } from "../library/AndroidShowPage";
import { AndroidLivePage } from "../player/AndroidLivePage";
import { AndroidPlayerPage } from "../player/AndroidPlayerPage";
import { AndroidQueuePage } from "../player/AndroidQueuePage";
import { AndroidRadioPage } from "../player/AndroidRadioPage";
import { AndroidVideoPage } from "../player/AndroidVideoPage";
import { AndroidAudioSourcesPage } from "../settings/AndroidAudioSourcesPage";
import { AndroidMePage } from "../settings/AndroidMePage";
import { AndroidPluginManagementPage } from "../settings/AndroidPluginManagementPage";
import { AndroidSettingsPage } from "../settings/AndroidSettingsPage";
import { AndroidFeaturesPage } from "../settings/AndroidFeaturesPage";
import { AndroidSharePage } from "../settings/AndroidSharePage";
import { AndroidStatsPage } from "../settings/AndroidStatsPage";
import { AndroidThemeEditorPage } from "../settings/AndroidThemeEditorPage";
import { AndroidYearEndPage } from "../settings/AndroidYearEndPage";
import { AndroidStudyPage } from "../transcript/AndroidStudyPage";
import { AndroidStudyCardsPage } from "../study/AndroidStudyCardsPage";
import { AndroidTranscriptPage } from "../transcript/AndroidTranscriptPage";

export function renderAndroidRoute(route: RouteKey) {
  switch (route) {
    // First-level tabs (screen === "main")
    case "main:home":
      return <AndroidHomePage />;
    case "main:radio":
      return <AndroidRadioPage />;
    case "main:discover":
      return <AndroidDiscoverPage />;
    case "main:music":
      return <AndroidMusicHomePage />;
    // Non-dock page states still reachable from top-bar / other entries
    case "main:library":
      return <AndroidLibraryPage />;
    case "main:me":
      return <AndroidMePage />;

    // Player stack
    case "player":
      return <AndroidPlayerPage />;
    case "android-queue":
      return <AndroidQueuePage />;
    case "android-video":
      return <AndroidVideoPage />;
    case "android-live":
      return <AndroidLivePage />;

    // Transcript / study
    case "transcript":
    case "android-reader":
      return <AndroidTranscriptPage />;
    case "study":
      return <AndroidStudyPage />;
    case "android-cards":
      return <AndroidStudyCardsPage />;

    // Home stream routes
    case "music":
      return <AndroidMusicHomePage />;
    case "android-discover":
      return <AndroidDiscoverPage />;
    case "android-search":
      return <AndroidSearchPage />;
    case "android-all-shows":
      return <AndroidAllShowsPage />;
    case "android-calendar":
      return <AndroidCalendarPage />;

    // Library stream routes
    case "android-favorites":
      return <AndroidFavoritesPage />;
    case "android-history":
      return <AndroidHistoryPage />;
    case "android-downloads":
      return <AndroidDownloadsPage />;
    case "android-inbox":
      return <AndroidInboxPage />;
    case "android-localfiles":
      return <AndroidLocalFilesPage />;
    case "android-notes":
      return <AndroidNotesPage />;
    case "android-show":
      return <AndroidShowPage />;
    case "android-episode":
      return <AndroidEpisodePage />;

    // Settings stream routes
    case "android-settings":
      return <AndroidSettingsPage />;
    case "android-features":
      return <AndroidFeaturesPage />;
    case "plugins":
    case "android-plugin-management":
      return <AndroidPluginManagementPage />;
    case "android-audio-sources":
      return <AndroidAudioSourcesPage />;
    case "themes":
    case "appearance":
    case "android-theme-editor":
      return <AndroidThemeEditorPage />;
    case "share":
      return <AndroidSharePage />;
    case "android-stats":
      return <AndroidStatsPage />;
    case "year-end":
      return <AndroidYearEndPage />;

    // Android AI / settings / rules / about pages
    case "ai":
      return <AndroidAiPage />;
    case "ai-settings":
      return <AndroidAiSettingsPage />;
    case "rules":
      return <AndroidRulesPage />;
    case "about":
      return <AndroidAboutPage />;

    default: {
      const unreachable: never = route;
      void unreachable;
      return null;
    }
  }
}
