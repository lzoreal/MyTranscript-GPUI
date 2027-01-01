package com.myt.nshhost

import android.Manifest
import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.Base64
import android.util.Log
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.webkit.MimeTypeMap
import com.longbridge.nsh.NshHostReply
import com.longbridge.nsh.NshView
import java.io.File
import java.lang.ref.WeakReference

/**
 * Native host runtime living inside the NSH-packaged Android app process.
 *
 * NSH's `nsh package --target android` produces an APK whose activity is NSH's own
 * `com.longbridge.nsh.AppActivity` hosting a `com.longbridge.nsh.NshView`. This library is
 * merged into that APK (`nsh/android-host/` → `android.libraries`):
 *
 * - `HostInitProvider` runs before the activity and calls [init];
 * - an [Application.ActivityLifecycleCallbacks] finds the `NshView` when the activity is
 *   created and registers `handle(name, …)` handlers on it for the app's `host.call(...)`;
 * - events (`myt.android.transport`, `myt.android.deeplink`, `myt.android.audiofocus`) are sent
 *   back with `NshView.send(name, data)`. Events sent while the view is not attached yet are
 *   queued and flushed as soon as it is.
 */
object HostRuntime {
    private const val TAG = "MytHost"
    const val HOST_VERSION = "1.0"
    private const val NSH_VIEW_CLASS = "com.longbridge.nsh.NshView"
    const val DEEP_LINK_SCHEME = "myt"

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var initialized = false
    private var appContext: Context? = null
    private var store: HostStore? = null
    private var lyricsPublisher: LyricsPublisher? = null

    private var registeredView: NshView? = null
    private var currentView: NshView? = null
    private var hostActivityRef: WeakReference<Activity>? = null
    private var currentActivityRef: WeakReference<Activity>? = null

    private var pendingDeepLink: String? = null
    private val pendingEvents = ArrayList<Pair<String, Any?>>()
    private var pendingPermissionReply: NshHostReply? = null
    private var pendingPermissionName: String = "notifications"
    private var startedActivities = 0
    @Volatile
    private var foregroundState = false
    private var pendingPickerReply: NshHostReply? = null
    private var pendingSave: PendingSave? = null

    private class PendingSave(
        val name: String,
        val mime: String,
        val text: String,
        val base64: String,
        val sourcePath: String,
        val reply: NshHostReply,
    )

    private val lifecycle = object : Application.ActivityLifecycleCallbacks {
        override fun onActivityCreated(activity: Activity, savedInstanceState: Bundle?) {
            attachActivity(activity)
        }

        override fun onActivityStarted(activity: Activity) {
            attachActivity(activity)
            startedActivities += 1
            if (startedActivities == 1) setForeground(true)
        }

        override fun onActivityResumed(activity: Activity) {
            attachActivity(activity)
        }

        override fun onActivityPaused(activity: Activity) {}

        override fun onActivityStopped(activity: Activity) {
            startedActivities = (startedActivities - 1).coerceAtLeast(0)
            if (startedActivities == 0) setForeground(false)
        }

        override fun onActivitySaveInstanceState(activity: Activity, outState: Bundle) {}

        override fun onActivityDestroyed(activity: Activity) {
            detachActivity(activity)
        }
    }

    @Synchronized
    fun init(context: Context) {
        if (initialized) return
        val app = context.applicationContext
        appContext = app
        store = HostStore(app)
        lyricsPublisher = LyricsPublisher(app)
        if (app is Application) app.registerActivityLifecycleCallbacks(lifecycle)
        initialized = true
        Log.i(TAG, "host initialized sdk=${Build.VERSION.SDK_INT} device=${Build.MANUFACTURER} ${Build.MODEL}")
    }

    private fun ensureInit(context: Context?) {
        if (!initialized && context != null) init(context)
    }

    private fun setForeground(value: Boolean) {
        if (foregroundState == value) return
        foregroundState = value
        send(
            EVENT_LIFECYCLE,
            mapOf(
                "state" to if (value) "foreground" else "background",
                "at" to System.currentTimeMillis(),
            ),
        )
    }

    private fun lifecycleState(): String = if (foregroundState) "foreground" else "background"

    private fun permissionFor(name: String): Pair<String, String>? = when (name) {
        "notifications" -> "notifications" to Manifest.permission.POST_NOTIFICATIONS
        "microphone", "record_audio" -> "microphone" to Manifest.permission.RECORD_AUDIO
        else -> null
    }

    private fun permissionStatus(context: Context, name: String): String = when (name) {
        "notifications" -> notificationPermission(context)
        "microphone" -> if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
            "granted"
        } else {
            "prompt"
        }
        else -> "unsupported"
    }

    private fun store(): HostStore? = store
    private fun publisher(): LyricsPublisher? = lyricsPublisher

    @Suppress("DEPRECATION")
    private fun currentActivity(): Activity? = currentActivityRef?.get()

    // ---------- NSH view attachment ----------

    private fun attachActivity(activity: Activity) {
        if (!initialized) init(activity.applicationContext)
        val root = activity.window?.decorView ?: return
        val view = findNshView(root) ?: return
        currentActivityRef = WeakReference(activity)
        if (view === registeredView && view === currentView) return
        registeredView = view
        currentView = view
        hostActivityRef = WeakReference(activity)
        Log.i(TAG, "NshView attached (${activity.javaClass.name})")
        registerHandlers(view)
        flushPending(view)
    }

    private fun detachActivity(activity: Activity) {
        if (hostActivityRef?.get() === activity || currentActivityRef?.get() === activity) {
            if (currentActivityRef?.get() === activity) currentActivityRef = null
        }
        if (hostActivityRef?.get() === activity) {
            hostActivityRef = null
            registeredView = null
            currentView = null
        }
    }

    private fun findNshView(root: View?): NshView? {
        if (root == null) return null
        if (root.javaClass.name == NSH_VIEW_CLASS) return root as? NshView
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                val hit = findNshView(root.getChildAt(i))
                if (hit != null) return hit
            }
        }
        return null
    }

    private fun flushPending(view: NshView) {
        val link = pendingDeepLink
        if (link != null) {
            pendingDeepLink = null
            runCatching { view.send(EVENT_DEEPLINK, mapOf("url" to link)) }
                .onFailure { Log.w(TAG, "Unable to deliver pending deep link", it) }
        }
        if (pendingEvents.isNotEmpty()) {
            val copy = ArrayList(pendingEvents)
            pendingEvents.clear()
            for ((name, data) in copy) {
                runCatching { view.send(name, data) }
                    .onFailure { Log.w(TAG, "Unable to deliver pending event $name", it) }
            }
        }
    }

    // ---------- host.call handlers ----------

    private fun registerHandlers(view: NshView) {
        reg(view, "myt.android.status") { _, reply ->
            reply.resolve(statusMap())
        }
        reg(view, "myt.android.system.info") { _, reply ->
            reply.resolve(systemInfoMap())
        }
        reg(view, "myt.android.network.status") { _, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            reply.resolve(HostNetwork.status(ctx))
        }
        reg(view, "myt.android.session.update") { data, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            val session = HostJson.toMap(data)?.let { SessionState.fromMap(it, System.currentTimeMillis()) } ?: SessionState()
            store()?.saveSession(session)
            if (!session.hasTrack) {
                store()?.clearLyrics()
                publisher()?.cancel()
            }
            PlaybackService.onSessionChanged(ctx, session)
            HostFloatingOverlay.syncWithSession(ctx, session)
            PlaybackWidgetProvider.refreshAll(ctx)
            reply.resolve(
                mapOf(
                    "ok" to true,
                    "serviceRunning" to (PlaybackService.instance != null),
                    "notificationPermission" to notificationPermission(ctx),
                )
            )
        }
        reg(view, "myt.android.session.state") { _, reply ->
            reply.resolve(store()?.loadSession()?.toMap() ?: emptyMap<String, Any?>())
        }
        reg(view, "myt.android.lyrics.update") { data, reply ->
            val result = handleLyricsUpdate(HostJson.toMap(data))
            FloatingSubtitleService.requestRefresh()
            reply.resolve(result)
        }
        reg(view, "myt.android.overlay.status") { _, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            reply.resolve(HostFloatingOverlay.status(ctx))
        }
        reg(view, "myt.android.overlay.settings") { _, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            reply.resolve(HostFloatingOverlay.openSettings(ctx))
        }
        reg(view, "myt.android.overlay.setEnabled") { data, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            val enabled = HostJson.boolean(HostJson.toMap(data), "enabled")
            reply.resolve(HostFloatingOverlay.setEnabled(ctx, enabled))
        }
        reg(view, "myt.android.overlay.update") { data, reply ->
            reply.resolve(HostFloatingOverlay.update(HostJson.toMap(data)))
        }
        reg(view, "myt.android.lyrics.state") { _, reply ->
            val publisher = publisher()
            reply.resolve(
                mapOf(
                    "protocol" to (publisher?.protocolName() ?: "none"),
                    "hyperOs" to (publisher?.isHyperOs() ?: false),
                    "available" to (publisher?.isAvailable() ?: false),
                )
            )
        }
        reg(view, "myt.android.permissions.status") { data, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            val name = HostJson.string(HostJson.toMap(data), "name", "notifications")
            val status = permissionStatus(ctx, name)
            reply.resolve(
                mapOf(
                    "name" to name,
                    "status" to status,
                    "notificationsEnabled" to (ctx.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: false),
                )
            )
        }
        reg(view, "myt.android.permissions.request") { data, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            val name = HostJson.string(HostJson.toMap(data), "name", "notifications")
            val target = permissionFor(name)
            if (target == null) {
                reply.reject("unsupported_permission")
                return@reg
            }
            val canonicalName = target.first
            val androidPermission = target.second
            if (permissionStatus(ctx, canonicalName) == "granted") {
                reply.resolve(mapOf("name" to canonicalName, "status" to "granted"))
                return@reg
            }
            if (pendingPermissionReply != null) {
                reply.reject("permission_request_in_progress")
                return@reg
            }
            pendingPermissionReply = reply
            pendingPermissionName = canonicalName
            try {
                HostPermissionActivity.launch(ctx, androidPermission)
            } catch (error: Throwable) {
                pendingPermissionReply = null
                throw error
            }
        }
        reg(view, "myt.android.lifecycle.state") { _, reply ->
            reply.resolve(mapOf("state" to lifecycleState()))
        }
        reg(view, "myt.android.files.pick") { data, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            if (pendingPickerReply != null) {
                reply.reject("picker_in_progress")
                return@reg
            }
            val map = HostJson.toMap(data)
            val mimeTypes = HostJson.toList(map?.get("mimeTypes")).mapNotNull { it as? String }
            pendingPickerReply = reply
            try {
                HostPickerActivity.launch(
                    context = ctx,
                    mimeTypes = mimeTypes,
                    multiple = HostJson.boolean(map, "multiple"),
                    maxBytes = HostJson.long(map, "maxBytes", if (HostJson.boolean(map, "cacheFile")) HostPickerActivity.DEFAULT_CACHE_MAX_BYTES else HostPickerActivity.DEFAULT_MAX_BYTES),
                    cacheFile = HostJson.boolean(map, "cacheFile"),
                )
            } catch (error: Throwable) {
                pendingPickerReply = null
                throw error
            }
        }
        reg(view, "myt.android.files.save") { data, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            if (pendingSave != null) {
                reply.reject("save_in_progress")
                return@reg
            }
            val map = HostJson.toMap(data)
            val rawName = HostJson.string(map, "name", "export.bin")
            val name = rawName.map { ch -> if (ch == '/' || ch == '\\' || ch.isISOControl()) '_' else ch }
                .joinToString("").trim().take(120).ifBlank { "export.bin" }
            val mimeInput = HostJson.string(map, "mime").trim()
            val mime = if (mimeInput.isNotBlank()) mimeInput else guessMime(name)
            val text = HostJson.string(map, "text")
            val base64 = HostJson.string(map, "base64")
            val path = HostJson.string(map, "path").trim()
            when {
                base64.isBlank() && text.isEmpty() && path.isBlank() -> {
                    reply.reject("no_content")
                    return@reg
                }
                base64.isNotBlank() && base64.length.toLong() > MAX_SAVE_BASE64_BYTES * 4 / 3 + 16 -> {
                    reply.reject("file_too_large")
                    return@reg
                }
                text.length.toLong() > MAX_SAVE_TEXT_BYTES -> {
                    reply.reject("file_too_large")
                    return@reg
                }
                path.isNotBlank() -> {
                    val source = File(path).canonicalFile
                    val cacheRoot = ctx.cacheDir.canonicalFile
                    val filesRoot = ctx.filesDir.canonicalFile
                    val allowed = source.path.startsWith(cacheRoot.path + File.separator) ||
                        source.path.startsWith(filesRoot.path + File.separator)
                    if (!allowed || !source.isFile) {
                        reply.reject("file_not_saveable")
                        return@reg
                    }
                    if (source.length() > MAX_SAVE_COPY_BYTES) {
                        reply.reject("file_too_large")
                        return@reg
                    }
                }
            }
            pendingSave = PendingSave(name, mime, text, base64, path, reply)
            try {
                HostSaveActivity.launch(ctx, name, mime)
            } catch (error: Throwable) {
                pendingSave = null
                throw error
            }
        }
        reg(view, "myt.android.share.text") { data, reply ->
            reply.resolve(shareText(appContext ?: throw IllegalStateException("host_not_initialized"), HostJson.toMap(data)))
        }
        reg(view, "myt.android.share.file") { data, reply ->
            reply.resolve(shareFile(appContext ?: throw IllegalStateException("host_not_initialized"), HostJson.toMap(data)))
        }
        reg(view, "myt.android.dictionary.lookup") { data, reply ->
            val map = HostJson.toMap(data)
            val word = HostJson.string(map, "word")
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            reply.resolve(HostDictionary.open(ctx, word))
        }
        reg(view, "myt.android.deeplink.current") { _, reply ->
            reply.resolve(mapOf("url" to (store()?.lastDeepLink() ?: "")))
        }
        reg(view, "myt.android.widget.refresh") { _, reply ->
            appContext?.let { PlaybackWidgetProvider.refreshAll(it) }
            reply.resolve(mapOf("ok" to true))
        }
        reg(view, "myt.android.media.status") { _, reply ->
            reply.resolve(HostMedia.status())
        }
        regAsync(view, "myt.android.media.probe") { ctx, map -> HostMedia.probe(ctx, map) }
        regAsync(view, "myt.android.media.frame") { ctx, map -> HostMedia.frame(ctx, map) }
        regAsync(view, "myt.android.media.analyze") { ctx, map -> HostMedia.analyze(ctx, map) }
        regAsync(view, "myt.android.media.wav16k") { ctx, map -> HostMedia.wav16k(ctx, map) }
        regAsync(view, "myt.android.asr.status") { ctx, _ -> HostAsr.status(ctx) }
        regAsync(view, "myt.android.asr.start") { ctx, map -> HostAsr.start(ctx, map) }
        reg(view, "myt.android.asr.poll") { data, reply ->
            val map = HostJson.toMap(data)
            reply.resolve(HostAsr.poll(HostJson.string(map, "jobId")))
        }
        reg(view, "myt.android.asr.cancel") { data, reply ->
            val jobId = HostJson.string(HostJson.toMap(data), "jobId")
            reply.resolve(mapOf("ok" to true, "cancelled" to HostAsr.cancel(jobId)))
        }
    }

    internal fun postMain(block: () -> Unit) {
        mainHandler.post(block)
    }

    /** Runs [work] on a daemon worker thread and resolves the reply on the main thread. */
    private fun regAsync(view: NshView, name: String, work: (Context, Map<String, Any?>?) -> Map<String, Any?>) {
        reg(view, name) { data, reply ->
            val ctx = appContext ?: throw IllegalStateException("host_not_initialized")
            val map = HostJson.toMap(data)
            Thread({
                val result = try {
                    work(ctx, map)
                } catch (error: Throwable) {
                    Log.w(TAG, "host async $name failed", error)
                    mapOf("ok" to false, "errorCode" to "internal", "error" to (error.message ?: "host_error"))
                }
                mainHandler.post {
                    runCatching { reply.resolve(result) }
                        .onFailure { Log.w(TAG, "host async $name reply failed", it) }
                }
            }, "myt-host-$name").apply { isDaemon = true }.start()
        }
    }

    private fun reg(view: NshView, name: String, block: (Any?, NshHostReply) -> Unit) {
        view.handle(
            name,
            NshView.HostHandler { data, reply ->
                try {
                    block(data, reply)
                } catch (error: Throwable) {
                    Log.w(TAG, "host handler $name failed", error)
                    runCatching { reply.reject(error.message ?: "host_error") }
                }
            },
        )
    }

    private fun handleLyricsUpdate(map: Map<String, Any?>?): Map<String, Any?> {
        val publisher = publisher() ?: return mapOf("published" to false, "protocol" to "none", "reason" to "not_initialized")
        val spec = LyricsSpec.fromMap(map)
        store()?.saveLyrics(spec)
        val frame = if (spec.enabled) {
            HostLyricRules.frameFor(spec.lines, spec.synced, spec.positionMs, spec.trackTitle, spec.artist, spec.stationName)
        } else {
            null
        }
        val result = if (frame == null) {
            publisher.cancel()
            LyricPublishResult(
                published = false,
                protocol = publisher.protocolName(),
                reason = if (spec.enabled) "no_lines" else "disabled",
            )
        } else {
            publisher.publish(frame)
        }
        return mapOf(
            "published" to result.published,
            "protocol" to result.protocol,
            "reason" to result.reason,
            "hyperOs" to publisher.isHyperOs(),
            "activeLine" to (frame?.lineIndex ?: -1),
        )
    }

    // ---------- helper activity results ----------

    fun completePermission(status: String) {
        val reply = pendingPermissionReply
        val name = pendingPermissionName
        pendingPermissionReply = null
        pendingPermissionName = "notifications"
        if (reply == null) return
        val ctx = appContext
        runCatching {
            reply.resolve(
                mapOf(
                    "name" to name,
                    "status" to status,
                    "notificationsEnabled" to (ctx?.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: false),
                )
            )
        }
    }

    fun completePick(files: List<Map<String, Any?>>, error: String?) {
        val reply = pendingPickerReply
        pendingPickerReply = null
        if (reply == null) return
        runCatching {
            if (error != null) reply.reject(error) else reply.resolve(mapOf("files" to files))
        }
    }

    /** Called by [HostSaveActivity] with the chosen document Uri (null = cancelled/unavailable). */
    fun completeSave(uri: Uri?) {
        val pending = pendingSave
        pendingSave = null
        if (pending == null) return
        val ctx = appContext
        if (uri == null || ctx == null) {
            runCatching { pending.reply.resolve(mapOf("saved" to false, "cancelled" to true)) }
            return
        }
        Thread({
            val result = writeSavedContent(ctx, uri, pending)
            mainHandler.post { runCatching { pending.reply.resolve(result) } }
        }, "myt-host-save").apply { isDaemon = true }.start()
    }

    private fun writeSavedContent(context: Context, uri: Uri, pending: PendingSave): Map<String, Any?> {
        return try {
            var written = 0L
            val stream = context.contentResolver.openOutputStream(uri, "w")
                ?: return mapOf("saved" to false, "cancelled" to false, "errorCode" to "io_error", "error" to "无法打开输出文件")
            stream.use { out ->
                when {
                    pending.sourcePath.isNotBlank() -> {
                        val source = File(pending.sourcePath)
                        if (source.length() > MAX_SAVE_COPY_BYTES) throw IllegalArgumentException("文件超过大小上限")
                        source.inputStream().use { input ->
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                out.write(buffer, 0, read)
                                written += read
                            }
                        }
                    }
                    pending.base64.isNotBlank() -> {
                        val bytes = Base64.decode(pending.base64, Base64.DEFAULT)
                        if (bytes.size.toLong() > MAX_SAVE_BASE64_BYTES) throw IllegalArgumentException("内容超过大小上限")
                        out.write(bytes)
                        written = bytes.size.toLong()
                    }
                    else -> {
                        val bytes = pending.text.toByteArray(Charsets.UTF_8)
                        if (bytes.size.toLong() > MAX_SAVE_TEXT_BYTES) throw IllegalArgumentException("内容超过大小上限")
                        out.write(bytes)
                        written = bytes.size.toLong()
                    }
                }
                out.flush()
            }
            linkedMapOf(
                "saved" to true,
                "cancelled" to false,
                "uri" to uri.toString(),
                "name" to pending.name,
                "mime" to pending.mime,
                "size" to written,
            )
        } catch (error: Throwable) {
            linkedMapOf(
                "saved" to false,
                "cancelled" to false,
                "errorCode" to "io_error",
                "error" to "写入文件失败：${error.message ?: "未知错误"}",
            )
        }
    }

    private fun guessMime(name: String): String {
        val extension = name.substringAfterLast('.', "").lowercase()
        if (extension.isEmpty()) return "application/octet-stream"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
    }

    // ---------- events to the app ----------

    fun send(event: String, data: Any?): Boolean {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { send(event, data) }
            return true
        }
        val view = currentView
        if (view == null) {
            if (pendingEvents.size < 64) pendingEvents.add(event to data)
            return false
        }
        return runCatching { view.send(event, data) }
            .onFailure { Log.w(TAG, "Unable to send event $event", it) }
            .getOrDefault(false)
    }

    /** Transport command from notification, lock screen, media button or audio focus loss. */
    fun dispatchTransport(action: String, positionMs: Long? = null) {
        val data = LinkedHashMap<String, Any?>()
        data["action"] = action
        if (positionMs != null) data["positionMs"] = positionMs
        data["at"] = System.currentTimeMillis()
        mainHandler.post {
            val view = currentView
            if (view != null) {
                runCatching { view.send(EVENT_TRANSPORT, data) }
                    .onFailure { Log.w(TAG, "Unable to send transport $action", it) }
            } else {
                if (pendingEvents.size < 64) pendingEvents.add(EVENT_TRANSPORT to data)
                appContext?.let { launchApp(it) }
            }
        }
    }

    fun dispatchAudioFocus(state: String, extra: Map<String, Any?> = emptyMap()) {
        val data = LinkedHashMap<String, Any?>()
        data["state"] = state
        data.putAll(extra)
        send(EVENT_AUDIO_FOCUS, data)
    }

    /** Called by [DeepLinkActivity] for a `myt://` link. */
    fun deliverDeepLink(context: Context, rawUrl: String) {
        ensureInit(context.applicationContext)
        val url = rawUrl.trim().take(2048)
        if (!url.startsWith("$DEEP_LINK_SCHEME://") && !url.startsWith("$DEEP_LINK_SCHEME:")) {
            Log.i(TAG, "Ignored unsupported deep link")
            return
        }
        if (url.any { it.isISOControl() }) return
        store()?.saveLastDeepLink(url)
        mainHandler.post {
            val app = appContext ?: context.applicationContext
            val view = currentView
            if (view != null) {
                runCatching { view.send(EVENT_DEEPLINK, mapOf("url" to url)) }
                    .onFailure { Log.w(TAG, "Unable to send deep link", it) }
            } else {
                pendingDeepLink = url
            }
            launchApp(app)
        }
    }

    private fun launchApp(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
            ?: Intent().setClassName(context.packageName, "com.longbridge.nsh.AppActivity")
        launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        runCatching { context.startActivity(launch) }
            .onFailure { Log.w(TAG, "Unable to launch app", it) }
    }

    // ---------- sharing ----------

    private fun shareText(context: Context, map: Map<String, Any?>?): Map<String, Any?> {
        val text = HostJson.string(map, "text")
        if (text.isBlank()) throw IllegalArgumentException("empty_text")
        val title = HostJson.string(map, "title", "分享").take(120)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
            .putExtra(Intent.EXTRA_SUBJECT, title)
        val chooser = Intent.createChooser(send, title)
        val activity = currentActivity()
        if (activity != null && !activity.isFinishing) {
            activity.startActivity(chooser)
        } else {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
        return mapOf("shared" to true, "via" to "chooser")
    }

    private fun shareFile(context: Context, map: Map<String, Any?>?): Map<String, Any?> {
        val rawName = HostJson.string(map, "name", "share.bin")
        val name = rawName.map { ch -> if (ch == '/' || ch == '\\' || ch.isISOControl()) '_' else ch }
            .joinToString("").trim().take(120).ifBlank { "share.bin" }
        val base64 = HostJson.string(map, "base64")
        val path = HostJson.string(map, "path")
        val dir = File(context.cacheDir, "host-share")
        if (!dir.exists() && !dir.mkdirs()) throw IllegalStateException("share_dir_unavailable")
        val target = File(dir, name)
        // Keep only the newest shared file set small: drop older files with the same target name only.
        when {
            base64.isNotBlank() -> {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                if (bytes.size > MAX_SHARE_BYTES) throw IllegalArgumentException("file_too_large")
                target.writeBytes(bytes)
            }
            path.isNotBlank() -> {
                val source = File(path).canonicalFile
                val cacheRoot = context.cacheDir.canonicalFile
                val filesRoot = context.filesDir.canonicalFile
                val allowed = source.path.startsWith(cacheRoot.path + File.separator) ||
                    source.path.startsWith(filesRoot.path + File.separator)
                if (!allowed || !source.isFile) throw SecurityException("file_not_shareable")
                if (source.length() > MAX_SHARE_BYTES) throw IllegalArgumentException("file_too_large")
                source.copyTo(target, overwrite = true)
            }
            else -> throw IllegalArgumentException("no_content")
        }
        val extension = name.substringAfterLast('.', "").lowercase()
        val mime = if (extension.isEmpty()) "application/octet-stream"
        else MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
        val uri = Uri.parse("content://${context.packageName}.hostfiles/${Uri.encode(name)}")
        val send = Intent(Intent.ACTION_SEND)
            .setType(mime)
            .putExtra(Intent.EXTRA_STREAM, uri)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val chooser = Intent.createChooser(send, null)
        chooser.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        val activity = currentActivity()
        if (activity != null && !activity.isFinishing) {
            activity.startActivity(chooser)
        } else {
            chooser.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
        return mapOf("shared" to true, "uri" to uri.toString(), "name" to name, "mime" to mime)
    }

    // ---------- status ----------

    fun notificationPermission(context: Context): String {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return "granted"
        return if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED) {
            "granted"
        } else {
            "prompt"
        }
    }

    private fun statusMap(): Map<String, Any?> {
        val ctx = appContext
        val publisher = publisher()
        val session = store()?.loadSession() ?: SessionState()
        val result = LinkedHashMap<String, Any?>()
        result["hostVersion"] = HOST_VERSION
        result["packageName"] = ctx?.packageName ?: ""
        result["sdkInt"] = Build.VERSION.SDK_INT
        result["androidRelease"] = Build.VERSION.RELEASE ?: ""
        result["manufacturer"] = Build.MANUFACTURER ?: ""
        result["brand"] = Build.BRAND ?: ""
        result["model"] = Build.MODEL ?: ""
        result["hyperOs"] = publisher?.isHyperOs() ?: false
        result["focusProtocol"] = publisher?.protocolName() ?: "none"
        result["lyricsAvailable"] = publisher?.isAvailable() ?: false
        result["notificationPermission"] = ctx?.let { notificationPermission(it) } ?: "unavailable"
        result["notificationsEnabled"] = ctx?.getSystemService(NotificationManager::class.java)?.areNotificationsEnabled() ?: false
        result["mediaServiceRunning"] = PlaybackService.instance != null
        result["mediaSessionActive"] = PlaybackService.instance != null
        result["deepLinkScheme"] = DEEP_LINK_SCHEME
        result["fileProviderAuthority"] = "${ctx?.packageName ?: ""}.hostfiles"
        result["hasTrack"] = session.hasTrack
        result["playbackStatus"] = session.status
        result["lifecycle"] = lifecycleState()
        result["limitations"] = limitations(publisher)
        return result
    }

    private fun limitations(publisher: LyricsPublisher?): List<String> {
        val items = ArrayList<String>()
        items.add("lockscreen_lyrics: 标准 Android 锁屏/通知栏只显示 MediaSession 标题与歌手；逐行歌词与 AOD 息屏歌词仅在 HyperOS 焦点通知协议下发送")
        if (publisher?.isHyperOs() != true) {
            items.add("hyperos_focus_unavailable: 当前设备非小米 HyperOS，不发送锁屏歌词通知")
        } else if (publisher.protocol == XiaomiFocusProtocol.FOCUS_TEMPLATE_V3) {
            items.add("focus_v3_whitelist: HyperOS 2+ 焦点通知/超级岛是否展示取决于系统白名单；未移植旧版 XMSF 校验旁路（隐藏 API）")
        }
        items.add("dynamic_island: 灵动岛/超级岛文字仅随 HyperOS 焦点通知载荷提供（bigIslandArea/smallIslandArea），不保证第三方应用生效")
        items.add("audio_decoding: 音频解码与流媒体仍由 nsh AudioPlayer 在应用进程完成；前台服务负责保活、播控、音频焦点与系统集成，进程被系统强杀后不会从原生侧恢复播放")
        items.add("widget_cold_start: 应用进程不在时，小组件只拉起应用并投递 transport 事件，不能直接起播")
        return items
    }

    private fun systemInfoMap(): Map<String, Any?> {
        val ctx = appContext
        val result = LinkedHashMap<String, Any?>(statusMap())
        if (ctx == null) return result
        val navigationMode = runCatching {
            Settings.Secure.getInt(ctx.contentResolver, "navigation_mode", 0)
        }.getOrDefault(0)
        result["navigationMode"] = when (navigationMode) {
            1 -> "gesture"
            2 -> "gesture_two_button"
            0 -> "buttons"
            else -> "unknown"
        }
        val configuration = ctx.resources.configuration
        result["screenWidthDp"] = configuration.screenWidthDp
        result["screenHeightDp"] = configuration.screenHeightDp
        result["densityDpi"] = configuration.densityDpi
        result["locale"] = if (configuration.locales.isEmpty) "" else configuration.locales[0].toLanguageTag()
        val activity = currentActivity()
        val density = ctx.resources.displayMetrics.density.coerceAtLeast(1f)
        if (activity != null) {
            val root = activity.window?.decorView
            val insets = root?.rootWindowInsets
            if (insets != null) {
                result["insets"] = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                    mapOf(
                        "leftDp" to (bars.left / density).toInt(),
                        "topDp" to (bars.top / density).toInt(),
                        "rightDp" to (bars.right / density).toInt(),
                        "bottomDp" to (bars.bottom / density).toInt(),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    mapOf(
                        "leftDp" to (insets.systemWindowInsetLeft / density).toInt(),
                        "topDp" to (insets.systemWindowInsetTop / density).toInt(),
                        "rightDp" to (insets.systemWindowInsetRight / density).toInt(),
                        "bottomDp" to (insets.systemWindowInsetBottom / density).toInt(),
                    )
                }
                result["windowFocused"] = root?.hasWindowFocus() ?: false
            }
        }
        result["safeAreaNote"] = "AppActivity/NshView owns edge-to-edge and predictive back; the app lays out with safe-area env insets. Host helper activities are translucent and leave back to cancel."
        return result
    }

    fun resetForTest() {
        pendingPickerReply = null
        pendingPermissionReply = null
        pendingPermissionName = "notifications"
        pendingSave = null
        startedActivities = 0
        foregroundState = false
    }

    const val EVENT_TRANSPORT = "myt.android.transport"
    const val EVENT_AUDIO_FOCUS = "myt.android.audiofocus"
    const val EVENT_DEEPLINK = "myt.android.deeplink"
    const val EVENT_LIFECYCLE = "myt.android.lifecycle"
    private const val MAX_SHARE_BYTES = 32L * 1024 * 1024
    private const val MAX_SAVE_BASE64_BYTES = 64L * 1024 * 1024
    private const val MAX_SAVE_TEXT_BYTES = 32L * 1024 * 1024
    private const val MAX_SAVE_COPY_BYTES = 512L * 1024 * 1024
}
