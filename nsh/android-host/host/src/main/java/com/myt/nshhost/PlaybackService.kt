package com.myt.nshhost

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.AudioFocusRequest
import android.media.AudioManager
import android.media.MediaMetadata
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Base64
import android.util.Log
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

/**
 * Foreground playback service owned by the native host. NSH's AudioPlayer decodes and streams
 * the audio inside the app process; this service keeps that process alive while playing and
 * publishes the system-visible playback surface the JS layer drives through nsh's host channel:
 *
 * - android.media.session.MediaSession (metadata, playback state, actions, headset keys);
 * - a MediaStyle notification in the foreground while playing (prev / play-pause / next / stop);
 * - audio route changes: pauses when audio becomes noisy (headphones unplugged);
 * - the home screen widget state.
 *
 * Transport commands coming back from the notification, lock screen, Bluetooth headset or audio
 * route changes are forwarded to the app as `myt.android.transport` / `myt.android.audiofocus`
 * events.
 *
 * Audio focus itself is owned by nsh's AudioPlayer, which requests and abandons
 * AUDIOFOCUS_GAIN for the audio it actually decodes. A second focus request from this service
 * in the same process makes the two clients knock each other off focus on every play (observed
 * on the Android 15 emulator: the service was granted focus, the player asked for focus, the
 * service lost it and paused the app immediately), so the native side deliberately does not
 * request focus again.
 */
class PlaybackService : Service() {

    private lateinit var mediaSession: MediaSession
    private lateinit var notificationManager: NotificationManager
    private lateinit var audioManager: AudioManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()

    @Volatile
    private var latest: SessionState = SessionState()
    private var isForeground = false
    private var released = false

    private var artworkKey: String = ""
    private var artworkBitmap: Bitmap? = null

    private val noisyReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != AudioManager.ACTION_AUDIO_BECOMING_NOISY) return
            HostRuntime.dispatchAudioFocus("becomingNoisy")
            pauseBecauseOfSystem()
        }
    }

    private val sessionCallback = object : MediaSession.Callback() {
        override fun onPlay() = HostRuntime.dispatchTransport("play")

        override fun onPause() = HostRuntime.dispatchTransport("pause")

        override fun onSkipToNext() = HostRuntime.dispatchTransport("next")

        override fun onSkipToPrevious() = HostRuntime.dispatchTransport("prev")

        override fun onStop() = HostRuntime.dispatchTransport("stop")

        override fun onSeekTo(pos: Long) = HostRuntime.dispatchTransport("seek", pos)

        @Suppress("DEPRECATION")
        override fun onMediaButtonEvent(mediaButtonIntent: Intent): Boolean {
            val event = mediaButtonIntent.getParcelableExtra<android.view.KeyEvent>(Intent.EXTRA_KEY_EVENT)
                ?: return super.onMediaButtonEvent(mediaButtonIntent)
            if (event.action != android.view.KeyEvent.ACTION_DOWN) return true
            val action = when (event.keyCode) {
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY -> "play"
                android.view.KeyEvent.KEYCODE_MEDIA_PAUSE -> "pause"
                android.view.KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
                android.view.KeyEvent.KEYCODE_HEADSETHOOK,
                -> "toggle"
                android.view.KeyEvent.KEYCODE_MEDIA_NEXT,
                android.view.KeyEvent.KEYCODE_MEDIA_SKIP_FORWARD,
                android.view.KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                -> "next"
                android.view.KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                android.view.KeyEvent.KEYCODE_MEDIA_SKIP_BACKWARD,
                android.view.KeyEvent.KEYCODE_MEDIA_REWIND,
                -> "prev"
                android.view.KeyEvent.KEYCODE_MEDIA_STOP -> "stop"
                else -> return super.onMediaButtonEvent(mediaButtonIntent)
            }
            if (event.repeatCount == 0) HostRuntime.dispatchTransport(action)
            return true
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        HostRuntime.init(applicationContext)
        instance = this
        notificationManager = getSystemService(NotificationManager::class.java)
        audioManager = getSystemService(AudioManager::class.java)
        ensureChannel()
        mediaSession = MediaSession(this, "myt-playback").apply {
            setCallback(sessionCallback, mainHandler)
            setActive(true)
        }
        val noisyFilter = IntentFilter(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(noisyReceiver, noisyFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(noisyReceiver, noisyFilter)
        }
        latest = HostStore(this).loadSession()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                shutdown()
                return START_NOT_STICKY
            }
            else -> {
                latest = HostStore(this).loadSession()
                if (!latest.hasTrack) {
                    shutdown()
                    return START_NOT_STICKY
                }
                if (latest.isPlaying) {
                    try {
                        val notification = buildNotification(latest)
                        startForegroundCompat(notification)
                        isForeground = true
                    } catch (error: Throwable) {
                        Log.w(TAG, "Unable to enter foreground", error)
                    }
                }
                applySession(latest)
            }
        }
        return START_NOT_STICKY
    }

    /** Applies the latest reported session: metadata, playback state, notification, focus, widget. */
    fun applySession(session: SessionState) {
        if (released) return
        latest = session
        if (!session.hasTrack) {
            shutdown()
            return
        }
        loadArtworkIfNeeded(session)
        updateMediaSession(session)
        val notification = buildNotification(session)
        if (session.isPlaying) {
            try {
                startForegroundCompat(notification)
                isForeground = true
            } catch (error: Throwable) {
                Log.w(TAG, "Unable to enter foreground", error)
                runCatching { if (canPost()) notificationManager.notify(NOTIFICATION_ID, notification) }
            }
        } else {
            if (isForeground) {
                stopForeground(STOP_FOREGROUND_DETACH)
                isForeground = false
            }
            runCatching { if (canPost()) notificationManager.notify(NOTIFICATION_ID, notification) }
        }
        PlaybackWidgetProvider.refreshAll(this)
    }

    private fun pauseBecauseOfSystem() {
        if (latest.isPlaying) HostRuntime.dispatchTransport("pause")
    }

    private fun updateMediaSession(session: SessionState) {
        val builder = MediaMetadata.Builder()
            .putString(MediaMetadata.METADATA_KEY_TITLE, session.title)
            .putString(MediaMetadata.METADATA_KEY_ARTIST, session.artist.ifBlank { session.album })
            .putString(MediaMetadata.METADATA_KEY_ALBUM, session.album)
        if (!session.isLive && session.durationMs > 0) {
            builder.putLong(MediaMetadata.METADATA_KEY_DURATION, session.durationMs)
        }
        artworkBitmap?.let { builder.putBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART, it) }
        runCatching { mediaSession.setMetadata(builder.build()) }

        val state = when (session.status) {
            "playing" -> PlaybackState.STATE_PLAYING
            "loading" -> PlaybackState.STATE_BUFFERING
            "paused" -> PlaybackState.STATE_PAUSED
            "ended" -> PlaybackState.STATE_STOPPED
            "error" -> PlaybackState.STATE_ERROR
            else -> PlaybackState.STATE_NONE
        }
        var actions = PlaybackState.ACTION_PLAY or PlaybackState.ACTION_PAUSE or
            PlaybackState.ACTION_PLAY_PAUSE or PlaybackState.ACTION_STOP
        if (session.canNext) actions = actions or PlaybackState.ACTION_SKIP_TO_NEXT
        if (session.canPrev) actions = actions or PlaybackState.ACTION_SKIP_TO_PREVIOUS
        if (!session.isLive && session.durationMs > 0) actions = actions or PlaybackState.ACTION_SEEK_TO
        val playbackState = PlaybackState.Builder()
            .setActions(actions)
            .setState(state, session.positionMs.coerceAtLeast(0L), if (session.status == "playing") 1f else 0f)
            .build()
        runCatching { mediaSession.setPlaybackState(playbackState) }
    }

    private fun ensureChannel() {
        if (notificationManager.getNotificationChannel(CHANNEL_ID) != null) return
        val channel = NotificationChannel(
            CHANNEL_ID,
            "播放控制",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "播放中的电台与控制"
            setSound(null, null)
            enableVibration(false)
            enableLights(false)
            setShowBadge(false)
            lockscreenVisibility = Notification.VISIBILITY_PUBLIC
        }
        notificationManager.createNotificationChannel(channel)
    }

    private fun buildNotification(session: SessionState): Notification {
        val builder = Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(resId("ic_stat_myt", "drawable"))
            .setContentTitle(session.title.ifBlank { "MyTranscript" })
            .setContentText(subtitleText(session))
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_TRANSPORT)
            .setShowWhen(false)
            .setOnlyAlertOnce(true)
            .setOngoing(session.isPlaying)
            .setDeleteIntent(transportPending("stop", 91))
        openAppPending()?.let { builder.setContentIntent(it) }
        artworkBitmap?.let { builder.setLargeIcon(it) }

        val actions = ArrayList<Notification.Action>()
        var prevIndex: Int? = null
        if (session.canPrev) {
            actions.add(
                action(
                    iconRes = resId("ic_widget_prev", "drawable"),
                    title = "上一首",
                    transport = "prev",
                    requestCode = 11,
                )
            )
            prevIndex = actions.size - 1
        }
        val toggleTransport = if (session.isPlaying) "pause" else "play"
        actions.add(
            action(
                iconRes = resId(if (session.isPlaying) "ic_widget_pause" else "ic_widget_play", "drawable"),
                title = if (session.isPlaying) "暂停" else "播放",
                transport = toggleTransport,
                requestCode = 12,
            )
        )
        val toggleIndex = actions.size - 1
        var nextIndex: Int? = null
        if (session.canNext) {
            actions.add(
                action(
                    iconRes = resId("ic_widget_next", "drawable"),
                    title = "下一首",
                    transport = "next",
                    requestCode = 13,
                )
            )
            nextIndex = actions.size - 1
        }
        actions.add(
            action(
                iconRes = resId("ic_stat_myt", "drawable"),
                title = "停止",
                transport = "stop",
                requestCode = 14,
            )
        )
        val compact = ArrayList<Int>()
        if (prevIndex != null) compact.add(prevIndex)
        compact.add(toggleIndex)
        if (nextIndex != null) compact.add(nextIndex)
        for (item in actions) builder.addAction(item)
        val style = Notification.MediaStyle()
            .setMediaSession(mediaSession.sessionToken)
            .setShowActionsInCompactView(*compact.take(3).toIntArray())
        builder.setStyle(style)
        return builder.build()
    }

    private fun action(iconRes: Int, title: String, transport: String, requestCode: Int): Notification.Action {
        val icon = Icon.createWithResource(this, if (iconRes != 0) iconRes else android.R.drawable.ic_media_play)
        return Notification.Action.Builder(icon, title, transportPending(transport, requestCode)).build()
    }

    private fun transportPending(transport: String, requestCode: Int): PendingIntent {
        val intent = Intent(this, TransportReceiver::class.java)
            .setAction(TransportReceiver.ACTION_TRANSPORT)
            .putExtra(TransportReceiver.EXTRA_TRANSPORT, transport)
        return PendingIntent.getBroadcast(
            this,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun openAppPending(): PendingIntent? {
        val launch = packageManager.getLaunchIntentForPackage(packageName) ?: return null
        launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        return PendingIntent.getActivity(
            this,
            10,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun subtitleText(session: SessionState): String {
        if (session.isLive) {
            return listOf("直播中", session.artist).filter { it.isNotBlank() }.joinToString(" · ").take(120)
        }
        return session.artist.ifBlank { session.album }.take(120)
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun loadArtworkIfNeeded(session: SessionState) {
        val key = session.artwork.trim()
        if (key == artworkKey) return
        artworkKey = key
        artworkBitmap = null
        if (key.isEmpty()) return
        ioExecutor.execute {
            val bitmap = decodeArtwork(key)
            if (bitmap == null) return@execute
            mainHandler.post {
                if (released || artworkKey != key) return@post
                artworkBitmap = bitmap
                val current = latest
                if (current.hasTrack) {
                    updateMediaSession(current)
                    val updated = buildNotification(current)
                    if (current.isPlaying && isForeground) {
                        runCatching { startForegroundCompat(updated) }
                    } else {
                        runCatching { if (canPost()) notificationManager.notify(NOTIFICATION_ID, updated) }
                    }
                }
            }
        }
    }

    private fun decodeArtwork(key: String): Bitmap? {
        return try {
            val bytes: ByteArray = when {
                key.startsWith("data:", ignoreCase = true) -> {
                    val comma = key.indexOf(',')
                    if (comma < 0) return null
                    Base64.decode(key.substring(comma + 1), Base64.DEFAULT)
                }
                key.startsWith("http://", ignoreCase = true) || key.startsWith("https://", ignoreCase = true) -> {
                    val connection = URL(key).openConnection() as HttpURLConnection
                    connection.connectTimeout = 4000
                    connection.readTimeout = 4000
                    connection.instanceFollowRedirects = true
                    try {
                        if (connection.responseCode !in 200..299) return null
                        val maxBytes = 2 * 1024 * 1024
                        connection.inputStream.use { input ->
                            val out = ByteArrayOutputStream()
                            val buffer = ByteArray(16 * 1024)
                            var total = 0
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > maxBytes) return null
                                out.write(buffer, 0, read)
                            }
                            out.toByteArray()
                        }
                    } finally {
                        connection.disconnect()
                    }
                }
                else -> return null
            }
            if (bytes.isEmpty()) return null
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            val maxSide = maxOf(bounds.outWidth, bounds.outHeight)
            var sample = 1
            while (maxSide / sample > 1024) sample *= 2
            val options = BitmapFactory.Options().apply { inSampleSize = sample }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } catch (error: Throwable) {
            Log.i(TAG, "Artwork unavailable: ${error.message}")
            null
        }
    }

    private fun canPost(): Boolean = LyricsPublisher.canPost(this)

    private fun resId(name: String, type: String): Int = resources.getIdentifier(name, type, packageName)

    fun shutdown() {
        if (released) return
        released = true
        runCatching { unregisterReceiver(noisyReceiver) }
        runCatching { mediaSession.isActive = false }
        runCatching { mediaSession.release() }
        runCatching { stopForeground(STOP_FOREGROUND_REMOVE) }
        runCatching { notificationManager.cancel(NOTIFICATION_ID) }
        if (instance === this) instance = null
        isForeground = false
        stopSelf()
    }

    override fun onDestroy() {
        if (!released) {
            released = true
            runCatching { unregisterReceiver(noisyReceiver) }
            runCatching { mediaSession.isActive = false }
            runCatching { mediaSession.release() }
            if (instance === this) instance = null
        }
        ioExecutor.shutdownNow()
        super.onDestroy()
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val session = HostStore(this).loadSession()
        if (!session.isPlaying) shutdown()
        super.onTaskRemoved(rootIntent)
    }

    companion object {
        private const val TAG = "MytHostPlayback"
        const val ACTION_SYNC = "com.myt.nshhost.action.SYNC"
        const val ACTION_STOP = "com.myt.nshhost.action.STOP"
        const val NOTIFICATION_ID = 4201
        const val CHANNEL_ID = "myt_playback"

        @Volatile
        var instance: PlaybackService? = null
            private set

        /**
         * Called on the main thread after the app reported a new session. Starts the foreground
         * service when playing; reuses the running instance when pausing/updating; tears it down
         * when nothing is playing any more.
         */
        fun onSessionChanged(context: Context, session: SessionState) {
            val app = context.applicationContext
            val running = instance
            if (!session.hasTrack) {
                if (running != null) running.shutdown() else runCatching {
                    app.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID)
                }
                PlaybackWidgetProvider.refreshAll(app)
                return
            }
            if (session.isPlaying) {
                val intent = Intent(app, PlaybackService::class.java).setAction(ACTION_SYNC)
                try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                        app.startForegroundService(intent)
                    } else {
                        app.startService(intent)
                    }
                } catch (error: Throwable) {
                    Log.w(TAG, "Unable to start foreground service", error)
                    running?.applySession(session)
                }
            } else if (running != null) {
                running.applySession(session)
            } else {
                PlaybackWidgetProvider.refreshAll(app)
            }
        }
    }
}
