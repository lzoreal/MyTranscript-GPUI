package com.myt.cover.feature.playback

import android.content.Context
import android.provider.Settings
import com.myt.cover.subtitle.FloatingSubtitleService

class AndroidFloatingGateway(context: Context) : FloatingSubtitleGateway {
    private val app = context.applicationContext

    override fun canDrawOverlays(): Boolean = Settings.canDrawOverlays(app)

    override fun startService() {
        FloatingSubtitleService.start(app)
    }

    override fun stopService() {
        FloatingSubtitleService.stop(app)
    }
}