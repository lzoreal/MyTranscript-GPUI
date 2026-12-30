package com.myt.cover.playback

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.os.Build
import android.os.Process
import android.util.Log
import org.lsposed.hiddenapibypass.HiddenApiBypass
import java.lang.reflect.Method

/**
 * HyperOS 焦点通知白名单校验的短时旁路：只切换 com.xiaomi.xmsf 的 UID 规则，
 * 通知发布完成后无条件恢复；不修改其他应用、不依赖 Root/Shizuku。
 * 实现参考 Apache-2.0 的 HuberHaYu/Xiaomi-SuperIsland-Playground。
 */
internal class XiaomiAurogonNetworkGate(context: Context) {
    private val appContext = context.applicationContext
    private val connectivityManager: ConnectivityManager? =
        appContext.getSystemService(ConnectivityManager::class.java)
    private var cachedXmsfUid: Int? = null
    private var cachedSupported: Boolean? = null
    private var blockedByThisInstance = false

    @Synchronized
    fun isSupported(): Boolean {
        cachedSupported?.let { return it }
        val supported = connectivityManager != null && resolveXmsfUid() != null && hasAurogonMethod()
        cachedSupported = supported
        return supported
    }

    @Synchronized
    fun setXmsfBlocked(blocked: Boolean): Boolean {
        val manager = connectivityManager
        val uid = resolveXmsfUid()
        if (manager == null || uid == null || Build.VERSION.SDK_INT < 28 || !isSupported()) {
            return false
        }
        if (blocked) blockedByThisInstance = true
        return try {
            HiddenApiBypass.invoke(
                ConnectivityManager::class.java,
                manager,
                "updateAurogonUidRule",
                uid,
                blocked,
            )
            if (!blocked) blockedByThisInstance = false
            true
        } catch (error: Throwable) {
            Log.w(TAG, "Unable to ${if (blocked) "arm" else "restore"} XMSF validation", error)
            false
        }
    }

    @Synchronized
    fun restoreIfNeeded(): Boolean = !blockedByThisInstance || setXmsfBlocked(false)

    private fun hasAurogonMethod(): Boolean {
        if (Build.VERSION.SDK_INT < 28) return false
        return try {
            val method: Method = HiddenApiBypass.getDeclaredMethod(
                ConnectivityManager::class.java,
                "updateAurogonUidRule",
                Int::class.javaPrimitiveType!!,
                Boolean::class.javaPrimitiveType!!,
            )
            method.returnType == Void.TYPE
        } catch (error: Throwable) {
            Log.i(TAG, "HyperOS Aurogon API is unavailable", error)
            false
        }
    }

    private fun resolveXmsfUid(): Int? {
        cachedXmsfUid?.let { return it }
        return try {
            val pm = appContext.packageManager
            val info: ApplicationInfo = if (Build.VERSION.SDK_INT >= 33) {
                pm.getApplicationInfo(XMSF_PACKAGE, PackageManager.ApplicationInfoFlags.of(0L))
            } else {
                @Suppress("DEPRECATION")
                pm.getApplicationInfo(XMSF_PACKAGE, 0)
            }
            if (info.uid < Process.FIRST_APPLICATION_UID) return null
            cachedXmsfUid = info.uid
            info.uid
        } catch (error: PackageManager.NameNotFoundException) {
            Log.i(TAG, "XMSF is not visible on this device", error)
            null
        } catch (error: RuntimeException) {
            Log.i(TAG, "XMSF is not visible on this device", error)
            null
        }
    }

    companion object {
        private const val TAG = "XiaomiAurogonGate"
        private const val XMSF_PACKAGE = "com.xiaomi.xmsf"
    }
}