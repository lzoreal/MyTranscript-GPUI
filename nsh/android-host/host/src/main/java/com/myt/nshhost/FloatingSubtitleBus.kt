package com.myt.nshhost

/**
 * In-process holder of the subtitle frame pushed by the app (`myt.android.overlay.update`).
 * The foreground [FloatingSubtitleService] renders from here whenever it is attached; the
 * host runtime asks it to refresh when session or lyrics change.
 */
internal object FloatingSubtitleBus {
    private val lock = Any()
    private var pushed: FloatingSubtitleRules.Pushed? = null
    private val listeners = ArrayList<(FloatingSubtitleRules.Pushed?) -> Unit>()

    fun current(): FloatingSubtitleRules.Pushed? = synchronized(lock) { pushed }

    fun publish(title: String, frame: FloatingSubtitleRules.Frame) {
        val next = FloatingSubtitleRules.Pushed(FloatingSubtitleRules.clean(title, FloatingSubtitleRules.MAX_TITLE), frame)
        val changed = synchronized(lock) {
            if (pushed == next) {
                false
            } else {
                pushed = next
                true
            }
        }
        if (changed) notifyListeners()
    }

    /** Clears the pushed frame (switch turned off or permission revoked). */
    fun reset() {
        val changed = synchronized(lock) {
            if (pushed == null) {
                false
            } else {
                pushed = null
                true
            }
        }
        if (changed) notifyListeners()
    }

    fun addListener(listener: (FloatingSubtitleRules.Pushed?) -> Unit) {
        synchronized(lock) {
            if (listeners.none { it === listener }) listeners.add(listener)
        }
    }

    fun removeListener(listener: (FloatingSubtitleRules.Pushed?) -> Unit) {
        synchronized(lock) { listeners.remove(listener) }
    }

    private fun notifyListeners() {
        val snapshot = synchronized(lock) { listeners.toList() }
        val value = current()
        for (listener in snapshot) {
            runCatching { listener(value) }
        }
    }
}
