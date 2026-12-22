package com.myt.cover

import android.os.Process
import android.os.SystemClock
import android.util.Log

/**
 * 冷启动分段计时（对齐桌面端 `[T]` 口径）：以进程启动 uptime 为 0，每次 mark 记录距上次 mark 的增量，
 * 便于 `adb logcat -s MtStartup` 快速定位是 Application / ViewModel / 偏好解码 / 目录读取 / 首帧哪一段慢。
 * 仅写 logcat，不做任何持久化，release 也保留（单行开销可忽略，且是线上启动问题的唯一线索）。
 */
object StartupTrace {
    private val processStartUptime = Process.getStartUptimeMillis()
    private var lastUptime = -1L

    private val onceLabels = HashSet<String>()

    /** 同一进程只记录一次的打点（Compose 重组/多次回调不会重复刷屏）。 */
    fun markOnce(label: String) {
        if (onceLabels.add(label)) mark(label)
    }

    fun mark(label: String) {
        val now = SystemClock.uptimeMillis()
        val sinceStart = (now - processStartUptime).coerceAtLeast(0L)
        val delta = if (lastUptime >= 0L) (now - lastUptime).coerceAtLeast(0L) else 0L
        lastUptime = now
        Log.i("MtStartup", "[T] $label: +${delta}ms (process +${sinceStart}ms)")
    }
}