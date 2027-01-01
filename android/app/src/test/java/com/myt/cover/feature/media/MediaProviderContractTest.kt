package com.myt.cover.feature.media

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.concurrent.atomic.AtomicBoolean

/** 广义媒体契约验收：标识前缀兼容、提供者可替换、控制器只依赖 MediaProvider。 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class MediaProviderContractTest {
    @Test
    fun mediaEpisodeIds_useGenericPrefix_andStillRecognizeLegacyIds() {
        assertEquals("media:netease:wy:1", mediaEpisodeId("netease", "wy:1"))
        assertEquals("media:qq:周杰伦", mediaShowId("qq", "周杰伦"))
        assertTrue(isMediaId("media:netease:wy:1"))
        assertTrue(isMediaId("music:netease:wy:1"))
        assertFalse(isMediaId("episode-1"))
        assertFalse(isMediaId(null))
    }

    @Test
    fun registry_installsAndRestoresProvider() {
        val fake = FakeMediaProvider()
        try {
            MediaProviders.install(fake)
            assertEquals(fake, MediaProviders.current())
        } finally {
            MediaProviders.install(UnavailableMediaProvider)
        }
        assertFalse(MediaProviders.current().available())
    }

    @Test
    fun controller_readsFromInjectedProvider_withoutPluginBridge() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val fake = FakeMediaProvider()
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
        try {
            val controller = MediaHomeController(
                scope = scope,
                onPlayTrack = { _, _ -> "" },
                onToast = {},
                io = Dispatchers.Unconfined,
                contextProvider = { context },
                mediaProvider = fake,
            )
            controller.onProviderRevisionChanged()
            assertTrue(controller.available)
            assertTrue(fake.accountsCalled.get())
            assertEquals(listOf("acct"), controller.accounts.map { it.provider })
        } finally {
            scope.cancel()
        }
    }

    private class FakeMediaProvider : MediaProvider {
        override val id: String = "fake"
        override val revision: Int = 1
        val accountsCalled = AtomicBoolean(false)

        override fun available(): Boolean = true
        override fun ensureInstalled(context: Context) = Unit
        override fun refresh(context: Context) = Unit
        override fun accounts(context: Context): List<MediaAccount> {
            accountsCalled.set(true)
            return listOf(
                MediaAccount(
                    provider = "acct",
                    label = "Fake",
                    loggedIn = true,
                    uid = "1",
                    nickname = "tester",
                    avatarUrl = "",
                ),
            )
        }
        override fun loginQr(context: Context, provider: String): MediaQr =
            MediaQr(provider, "", "", "")
        override fun loginPoll(context: Context, provider: String, key: String): MediaPoll =
            MediaPoll("waiting", "")
        override fun logout(context: Context, provider: String) = Unit
        override fun playlists(context: Context, provider: String): List<MediaPlaylist> = emptyList()
        override fun recommended(context: Context, provider: String): List<MediaPlaylist> = emptyList()
        override fun playlistTracks(context: Context, provider: String, id: String): List<MediaTrack> = emptyList()
        override fun search(context: Context, provider: String, query: String): List<MediaTrack> = emptyList()
        override fun searchAll(context: Context, query: String): MediaSearchAll =
            MediaSearchAll(emptyList(), emptyList(), emptyList())
        override fun artistTracks(context: Context, provider: String, id: String): List<MediaTrack> = emptyList()
        override fun albumTracks(context: Context, provider: String, id: String): List<MediaTrack> = emptyList()
        override fun lyrics(context: Context, track: MediaTrack): String = ""
        override fun resolveStream(context: Context, track: MediaTrack): String = ""
    }
}
