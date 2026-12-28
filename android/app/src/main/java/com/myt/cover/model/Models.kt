package com.myt.cover.model

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color

@Immutable
data class Show(
    val id: String,
    val slug: String?,
    val name: String,
    val host: String,
    val freq: String,
    val cat: String,
    val c1: Long,
    val c2: Long,
    val mono: String,
    val unread: Int,
    val description: String = "",
    val latestDurationSec: Int? = null,
    val feedUrl: String = "",
    val imageUrl: String = "",
    val external: Boolean = false,
) {
    val c1Color: Color get() = Color(c1)
    val c2Color: Color get() = Color(c2)
}

@Immutable
data class Chapter(
    val title: String,
    val startSec: Int,
)

@Immutable
data class Person(
    val name: String,
    val role: String = "",
    val group: String = "",
)

@Immutable
data class Alternate(
    val video: Boolean = false,
    val title: String = "",
    val kind: String = "",
    val bytes: Long = 0L,
    val uri: String = "",
)

@Immutable
data class Episode(
    val id: String,
    val showId: String,
    val title: String,
    val dateLabel: String,
    val durationSec: Int,
    val audioUrl: String?,
    val description: String = "",
    val transcriptUrl: String? = null,
    val transcriptAsset: String? = null,
    val isSample: Boolean = false,
    val chapters: List<Chapter> = emptyList(),
    val chaptersUrl: String? = null,
    val chaptersOrigin: String = "",
    val videoUrl: String? = null,
    val external: Boolean = false,
    val persons: List<Person> = emptyList(),
    val alternates: List<Alternate> = emptyList(),
    /** 发布时间（catalog 的 date / RSS 的 pubDate，毫秒时间戳）；解析不到时为 null。更新日历按它推算发布节奏。 */
    val pubDateMs: Long? = null,
) {
    val hasAudio: Boolean get() = !audioUrl.isNullOrBlank() || !videoUrl.isNullOrBlank()
    val hasVideo: Boolean get() = !videoUrl.isNullOrBlank()
    val playableUrl: String? get() = audioUrl?.takeIf { it.isNotBlank() } ?: videoUrl?.takeIf { it.isNotBlank() }
}

@Immutable
data class WordTime(
    val text: String,
    val startSec: Double,
    val endSec: Double,
)

@Immutable
data class TranscriptLine(
    val index: Int,
    val startSec: Double,
    val endSec: Double,
    val en: String,
    val zh: String,
    val words: List<WordTime>,
)

enum class TranscriptSource { LOCAL, REMOTE, SAMPLE, ASR }

@Immutable
data class TranscriptResult(
    val lines: List<TranscriptLine>,
    val source: TranscriptSource,
    val note: String,
)

sealed interface TranscriptUiState {
    data object Idle : TranscriptUiState
    data object Loading : TranscriptUiState
    data class Ready(val result: TranscriptResult) : TranscriptUiState
    data class Error(val message: String) : TranscriptUiState
}

@Immutable
data class AppData(
    val shows: List<Show>,
    val episodesByShow: Map<String, List<Episode>>,
    val episodesById: Map<String, Episode>,
    val showsById: Map<String, Show>,
)

sealed interface Screen {
    data object Wall : Screen
    data class ShowDetail(val showId: String) : Screen
    data class EpisodeDetail(val episodeId: String) : Screen
    data class Reader(val episodeId: String) : Screen
    data object Settings : Screen
    data object Downloads : Screen
    data object Stats : Screen
    data class Video(val episodeId: String) : Screen
    data object PluginCards : Screen
    data object Radio : Screen
    data object Excerpts : Screen
    data object Queue : Screen
    data object Inbox : Screen
    data object History : Screen
    data object Favorites : Screen
    data object Bookmarks : Screen
    data object Notes : Screen
    data object LocalFiles : Screen
    data object Listening : Screen
    data object Discover : Screen
}

enum class WallSegment(val label: String) {
    New("新"),
    Shows("节目"),
    Episodes("单集"),
    Hosts("主播"),
}
