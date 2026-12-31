package com.myt.cover.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class RepoUrlsTest {
    @Test
    fun defaults_are_github_repos_and_expand_to_three_mirrors() {
        assertEquals("https://github.com/lzoreal/MyTranscript-Themes", RepoUrls.DEFAULT_THEME_REPO)
        assertEquals("https://github.com/lzoreal/MyTranscript-Plugins", RepoUrls.DEFAULT_PLUGIN_REPO)
        val mirrors = RepoUrls.mirrors(RepoUrls.DEFAULT_THEME_REPO)
        assertEquals(3, mirrors.size)
        assertTrue(mirrors[0].startsWith("https://cdn.jsdelivr.net/gh/lzoreal/MyTranscript-Themes@main/"))
        assertTrue(mirrors[1].startsWith("https://fastly.jsdelivr.net/gh/lzoreal/MyTranscript-Themes@main/"))
        assertTrue(mirrors[2].startsWith("https://raw.githubusercontent.com/lzoreal/MyTranscript-Themes/main/"))
    }

    @Test
    fun github_url_normalizes_trailing_slash_git_suffix_and_branch() {
        assertEquals(
            "https://github.com/lzoreal/MyTranscript-Plugins",
            RepoUrls.normalizeRepoUrl(" https://github.com/lzoreal/MyTranscript-Plugins.git/ "),
        )
        val branch = "https://github.com/owner/repo/tree/feature/repo"
        assertEquals(branch, RepoUrls.normalizeRepoUrl("$branch/"))
        val mirrors = RepoUrls.mirrors(branch)
        assertTrue(mirrors.any { it.contains("/gh/owner/repo@feature/repo/") })
        assertTrue(mirrors.any { it.contains("/owner/repo/feature/repo/") })
        // 分支名带 .. 必须拒绝
        assertNull(RepoUrls.normalizeRepoUrl("https://github.com/owner/repo/tree/../evil"))
    }

    @Test
    fun custom_https_base_uses_single_mirror() {
        val url = "https://mirror.example.com/myt/"
        assertEquals("https://mirror.example.com/myt", RepoUrls.normalizeRepoUrl(url))
        assertEquals(listOf("https://mirror.example.com/myt/"), RepoUrls.mirrors(url))
        assertTrue(RepoUrls.mirrors(RepoUrls.DEFAULT_PLUGIN_REPO).isNotEmpty())
    }

    @Test
    fun invalid_urls_are_rejected_and_empty_input_uses_default() {
        val bad = listOf(
            "http://github.com/a/b",
            "javascript:alert(1)",
            "https://github.com/only-owner",
            "https://github.com/a/b/blob/main",
            "https://user:pass@github.com/a/b",
            "https://github.com/a/b?x=1",
            "https://github.com/a/b#frag",
            "https://",
            "not a url",
        )
        bad.forEach { raw -> assertNull("应拒绝：$raw", RepoUrls.normalizeInput(raw, RepoUrls.DEFAULT_PLUGIN_REPO)) }
        assertEquals(RepoUrls.DEFAULT_PLUGIN_REPO, RepoUrls.normalizeInput("   ", RepoUrls.DEFAULT_PLUGIN_REPO))
        assertEquals(RepoUrls.DEFAULT_THEME_REPO, RepoUrls.normalizeInput("", RepoUrls.DEFAULT_THEME_REPO))
    }
}
