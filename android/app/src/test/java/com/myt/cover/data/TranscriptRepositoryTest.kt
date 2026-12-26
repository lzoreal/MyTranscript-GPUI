package com.myt.cover.data

import com.myt.cover.model.Episode
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/** 文字稿仓库：没有稿/加载失败时绝不回退到无关示例稿，空稿原样交给 UI 显示真实空态。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class TranscriptRepositoryTest {
    private fun episode(id: String, asset: String? = null, url: String? = null) = Episode(
        id = id,
        showId = "show",
        title = "测试单集",
        dateLabel = "12-26",
        durationSec = 120,
        audioUrl = "https://example.com/$id.mp3",
        transcriptAsset = asset,
        transcriptUrl = url,
    )

    @Test
    fun episodeWithoutTranscriptReturnsEmptyNotSample() = runBlocking {
        val repo = TranscriptRepository(RuntimeEnvironment.getApplication())
        val result = repo.load(episode("repo-no-source"))
        assertTrue(result.lines.isEmpty())
        assertEquals("本集暂无文字稿", result.note)
    }

    @Test
    fun missingAssetReturnsEmptyNotSample() = runBlocking {
        val repo = TranscriptRepository(RuntimeEnvironment.getApplication())
        val result = repo.load(episode("repo-missing-asset", asset = "transcripts/not-exists.json"))
        assertTrue(result.lines.isEmpty())
        assertEquals("文字稿加载失败 · 点重试", result.note)
    }
}