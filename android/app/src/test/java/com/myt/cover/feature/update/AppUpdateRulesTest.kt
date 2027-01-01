package com.myt.cover.feature.update

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AppUpdateRulesTest {

    @Test
    fun parseSemVer_acceptsTagsAndSuffixes_andRejectsMalformed() {
        assertEquals(SemVer(0, 1, 0), AppUpdateRules.parseSemVer("0.1.0-mvp"))
        assertEquals(SemVer(0, 2, 3), AppUpdateRules.parseSemVer("v0.2.3"))
        assertEquals(SemVer(1, 10, 0), AppUpdateRules.parseSemVer("V1.10.0-beta.1"))
        assertEquals(SemVer(2, 0, 1), AppUpdateRules.parseSemVer("2.0.1+ci.42"))
        assertNull(AppUpdateRules.parseSemVer(null))
        assertNull(AppUpdateRules.parseSemVer(""))
        assertNull(AppUpdateRules.parseSemVer("0.1"))
        assertNull(AppUpdateRules.parseSemVer("0.1.0.4"))
        assertNull(AppUpdateRules.parseSemVer("release-1"))
        assertNull(AppUpdateRules.parseSemVer("v1.2.x"))
    }

    @Test
    fun isNewer_comparesNumericallyNotLexicographically() {
        assertTrue(AppUpdateRules.isNewer(SemVer(0, 10, 0), SemVer(0, 9, 9)))
        assertTrue(AppUpdateRules.isNewer(SemVer(0, 1, 1), SemVer(0, 1, 0)))
        assertTrue(AppUpdateRules.isNewer(SemVer(1, 0, 0), SemVer(0, 99, 99)))
        assertFalse(AppUpdateRules.isNewer(SemVer(0, 1, 0), SemVer(0, 1, 0)))
        assertFalse(AppUpdateRules.isNewer(SemVer(0, 1, 0), SemVer(0, 1, 1)))
    }

    @Test
    fun versionCodeFor_matchesReleaseWorkflowFormula() {
        assertEquals(100L, AppUpdateRules.versionCodeFor(SemVer(0, 1, 0)))
        assertEquals(101L, AppUpdateRules.versionCodeFor(SemVer(0, 1, 1)))
        assertEquals(10203L, AppUpdateRules.versionCodeFor(SemVer(1, 2, 3)))
        assertEquals(120001L, AppUpdateRules.versionCodeFor(SemVer(12, 0, 1)))
    }

    @Test
    fun parseRelease_readsTagNotesAndAssets() {
        val json = """
            {
              "tag_name": "v0.1.1",
              "name": "MyTranscript 0.1.1",
              "draft": false,
              "prerelease": false,
              "published_at": "2026-12-31T12:00:00Z",
              "html_url": "https://github.com/lzoreal/MyTranscript-GPUI/releases/tag/v0.1.1",
              "body": "## 更新\n\n- 支持自动更新\n\n\n- 修复播放问题  \n",
              "assets": [
                {"name": "MyTranscript-0.1.1-arm64-v8a.apk", "browser_download_url": "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v0.1.1/MyTranscript-0.1.1-arm64-v8a.apk", "size": 24172126},
                {"name": "MyTranscript-0.1.1-x86_64.apk", "browser_download_url": "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v0.1.1/MyTranscript-0.1.1-x86_64.apk", "size": 25000000},
                {"name": "SHA256SUMS.txt", "browser_download_url": "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v0.1.1/SHA256SUMS.txt", "size": 200}
              ]
            }
        """.trimIndent()
        val release = AppUpdateRules.parseRelease(json)
        assertNotNull(release)
        release!!
        assertEquals("v0.1.1", release.tag)
        assertEquals(SemVer(0, 1, 1), release.version)
        assertEquals("0.1.1", release.versionLabel)
        assertEquals("MyTranscript 0.1.1", release.title)
        assertEquals("## 更新\n\n- 支持自动更新\n\n- 修复播放问题", release.notes)
        assertEquals(3, release.assets.size)
        assertEquals(24172126L, release.assets.first().size)
        assertEquals("https://github.com/lzoreal/MyTranscript-GPUI/releases/tag/v0.1.1", release.htmlUrl)
    }

    @Test
    fun parseRelease_rejectsDraftPrereleaseAndInvalidJson() {
        assertNull(AppUpdateRules.parseRelease("not json"))
        assertNull(AppUpdateRules.parseRelease("""{"tag_name":"0.1.1","draft":true}"""))
        assertNull(AppUpdateRules.parseRelease("""{"tag_name":"0.1.1","prerelease":true}"""))
        assertNull(AppUpdateRules.parseRelease("""{"tag_name":"nightly"}"""))
        // 没有 name 时回退 MyTranscript <version>；没有 assets 时为空列表
        val fallback = AppUpdateRules.parseRelease("""{"tag_name":"0.1.1"}""")
        assertNotNull(fallback)
        assertEquals("MyTranscript 0.1.1", fallback!!.title)
        assertTrue(fallback.assets.isEmpty())
        assertEquals("", fallback.notes)
    }

    @Test
    fun cleanNotes_collapsesBlankLinesAndCapsLengthAndLines() {
        assertEquals("", AppUpdateRules.cleanNotes(null))
        assertEquals("", AppUpdateRules.cleanNotes("  \n\n "))
        assertEquals("a\n\nb\nc", AppUpdateRules.cleanNotes("a\r\n\r\n\r\nb\nc  "))

        val manyLines = (1..30).joinToString("\n") { "第 $it 行" }
        val clipped = AppUpdateRules.cleanNotes(manyLines)
        assertTrue(clipped.endsWith("…"))
        assertEquals(AppUpdateRules.MAX_NOTES_LINES + 1, clipped.lines().size)

        val longLine = "x".repeat(1500)
        val clippedChars = AppUpdateRules.cleanNotes(longLine)
        assertEquals(AppUpdateRules.MAX_NOTES_CHARS + 1, clippedChars.length)
        assertTrue(clippedChars.endsWith("…"))
    }

    @Test
    fun assetAbi_andFileNameFor_followReleaseAssetNaming() {
        assertEquals("arm64-v8a", AppUpdateRules.assetAbi("MyTranscript-0.1.1-arm64-v8a.apk"))
        assertEquals("x86_64", AppUpdateRules.assetAbi("MyTranscript-1.2.3-x86_64.apk"))
        assertNull(AppUpdateRules.assetAbi("MyTranscript-0.1.1.apk"))
        assertNull(AppUpdateRules.assetAbi("MyTranscript-0.1.1-arm64-v8a.apk.sha256"))
        assertNull(AppUpdateRules.assetAbi("evil-0.1.1-arm64-v8a.apk"))
        assertNull(AppUpdateRules.assetAbi("MyTranscript-0.1-arm64-v8a.apk"))
        assertEquals("MyTranscript-0.1.1-arm64-v8a.apk", AppUpdateRules.fileNameFor("0.1.1", "arm64-v8a"))
    }

    @Test
    fun pickAsset_choosesByDeviceAbiOrderAndRejectsUntrustedUrls() {
        val base = "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v0.1.1/"
        val arm = ReleaseAsset("MyTranscript-0.1.1-arm64-v8a.apk", base + "MyTranscript-0.1.1-arm64-v8a.apk", 100)
        val x86 = ReleaseAsset("MyTranscript-0.1.1-x86_64.apk", base + "MyTranscript-0.1.1-x86_64.apk", 120)
        val evil = ReleaseAsset("MyTranscript-0.1.1-arm64-v8a.apk", "https://evil.example.com/MyTranscript-0.1.1-arm64-v8a.apk", 130)
        val assets = listOf(ReleaseAsset("SHA256SUMS.txt", base + "SHA256SUMS.txt", 10), x86, arm)

        assertEquals(arm, AppUpdateRules.pickAsset(assets, listOf("arm64-v8a", "armeabi-v7a", "armeabi")))
        assertEquals(x86, AppUpdateRules.pickAsset(assets, listOf("x86_64", "x86")))
        assertNull(AppUpdateRules.pickAsset(assets, listOf("armeabi-v7a")))
        // 设备声明 arm64 在前但只有不可信地址的 arm 包：不能回退到别的 ABI 或信任假地址
        assertNull(AppUpdateRules.pickAsset(listOf(evil), listOf("arm64-v8a")))
        assertEquals(x86, AppUpdateRules.pickAsset(listOf(evil, x86), listOf("arm64-v8a", "x86_64")))
    }

    @Test
    fun isAllowedDownloadUrl_onlyAllowsThisRepoHttpsApk() {
        val ok = "https://github.com/lzoreal/MyTranscript-GPUI/releases/download/v0.1.1/MyTranscript-0.1.1-arm64-v8a.apk"
        assertTrue(AppUpdateRules.isAllowedDownloadUrl(ok))
        assertFalse(AppUpdateRules.isAllowedDownloadUrl(ok.replace("https://", "http://")))
        assertFalse(AppUpdateRules.isAllowedDownloadUrl(ok.replace("github.com", "evil.example.com")))
        assertFalse(AppUpdateRules.isAllowedDownloadUrl(ok.replace("MyTranscript-GPUI", "OtherRepo")))
        assertFalse(AppUpdateRules.isAllowedDownloadUrl(ok.removeSuffix(".apk")))
        assertFalse(AppUpdateRules.isAllowedDownloadUrl(""))
        assertFalse(AppUpdateRules.isAllowedDownloadUrl("not a url"))
    }

    @Test
    fun totalFromContentRange_parsesTotalOrNull() {
        assertEquals(1000L, AppUpdateRules.totalFromContentRange("bytes 100-199/1000"))
        assertEquals(1000L, AppUpdateRules.totalFromContentRange("bytes */1000"))
        assertNull(AppUpdateRules.totalFromContentRange("bytes 100-199/*"))
        assertNull(AppUpdateRules.totalFromContentRange(""))
        assertNull(AppUpdateRules.totalFromContentRange(null))
    }

    @Test
    fun formatBytes_isHumanReadable() {
        assertEquals("0 B", AppUpdateRules.formatBytes(0))
        assertEquals("0 B", AppUpdateRules.formatBytes(-5))
        assertEquals("512 B", AppUpdateRules.formatBytes(512))
        assertEquals("1 KB", AppUpdateRules.formatBytes(1024))
        assertEquals("24.1 MB", AppUpdateRules.formatBytes(25_312_000))
        assertEquals("24.0 MB", AppUpdateRules.formatBytes(25_165_824))
        assertEquals("1.50 GB", AppUpdateRules.formatBytes(1_610_612_736))
    }
}
