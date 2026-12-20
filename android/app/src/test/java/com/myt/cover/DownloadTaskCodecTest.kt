package com.myt.cover

import com.myt.cover.data.DownloadTask
import com.myt.cover.data.DownloadTaskCodec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DownloadTaskCodecTest {

    @Test
    fun roundTripsTasksPreservingOrderAndFields() {
        val tasks = listOf(
            DownloadTask(
                episodeId = "smartless:5ed092a1-9148-4653-9112-288ddb9007da",
                url = "https://cdn.example.com/a.mp3",
                title = "Bill Hader",
                showName = "SmartLess",
                createdAt = 1_767_000_000_000L,
            ),
            DownloadTask(
                episodeId = "ext:abc123:h1",
                url = "https://cdn.example.com/video.mp4",
                title = "TWiT 视频单集",
                showName = "This Week in Tech",
                createdAt = 1_767_000_001_000L,
            ),
        )
        val decoded = DownloadTaskCodec.decode(DownloadTaskCodec.encode(tasks))
        assertEquals(tasks, decoded)
    }

    @Test
    fun decodeIgnoresMalformedEntriesAndDuplicates() {
        val raw = """
            [
              {"episodeId": "show:1", "url": "https://example.com/1.mp3", "title": "One", "showName": "S", "createdAt": 5},
              {"episodeId": "show:1", "url": "https://example.com/duplicate.mp3", "title": "Dup"},
              {"episodeId": "", "url": "https://example.com/missing-id.mp3"},
              {"episodeId": "show:2"},
              {"episodeId": "show:3", "url": "https://example.com/3.mp3"},
              {"not": "an object"}
            ]
        """.trimIndent()
        val decoded = DownloadTaskCodec.decode(raw)
        assertEquals(2, decoded.size)
        assertEquals("show:1", decoded[0].episodeId)
        assertEquals("One", decoded[0].title)
        assertEquals("S", decoded[0].showName)
        assertEquals(5L, decoded[0].createdAt)
        assertEquals("show:3", decoded[1].episodeId)
        // 缺失标题时回退为 episodeId，避免任务无法展示。
        assertEquals("show:3", decoded[1].title)
        assertEquals("", decoded[1].showName)
    }

    @Test
    fun decodeHandlesEmptyAndCorruptPayloads() {
        assertTrue(DownloadTaskCodec.decode("").isEmpty())
        assertTrue(DownloadTaskCodec.decode("   ").isEmpty())
        assertTrue(DownloadTaskCodec.decode("{not json").isEmpty())
    }
}
