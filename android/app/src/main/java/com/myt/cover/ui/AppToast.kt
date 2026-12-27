package com.myt.cover.ui

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.concurrent.atomic.AtomicLong

/** 一次应用内 Toast 事件；[id] 用于区分同文案的连续提示并重新触发入场动效。 */
data class AppToastEvent(val id: Long, val message: String)

/**
 * 应用内 Toast 总线：表现力主题挂载自绘宿主后，[com.myt.cover.AppViewModel.toast] 与分享面板都走它；
 * 没有宿主（如经典回退或重置数据前）时自动退回系统 Toast。仅保存最新一条，避免排队刷屏。
 */
object AppToastBus {
    private val main = Handler(Looper.getMainLooper())
    private val seq = AtomicLong(0L)

    @Volatile
    private var hostActive = false

    var current by mutableStateOf<AppToastEvent?>(null)
        private set

    fun attachHost() {
        hostActive = true
    }

    fun detachHost() {
        hostActive = false
        current = null
    }

    /** 交给主题内宿主时返回 true；没有宿主或空文案返回 false。 */
    fun show(message: String): Boolean {
        if (message.isBlank() || !hostActive) return false
        val event = AppToastEvent(seq.incrementAndGet(), message)
        if (Looper.myLooper() == Looper.getMainLooper()) {
            current = event
        } else {
            main.post { if (hostActive) current = event }
        }
        return true
    }

    fun consume(event: AppToastEvent) {
        if (current?.id == event.id) current = null
    }
}

/** 统一提示入口：主题内宿主在就用自绘 Toast，否则退回系统 Toast。 */
fun showAppToast(context: Context, message: String) {
    if (!AppToastBus.show(message)) {
        Toast.makeText(context.applicationContext, message, Toast.LENGTH_SHORT).show()
    }
}