package com.myt.cover

import android.app.Application
import com.myt.cover.rust.RustSelfCheck

class CoverApp : Application() {
    override fun onCreate() {
        super.onCreate()
        StartupTrace.mark("Application.onCreate")
        // 调试包自检共享 Rust 内核与 Kotlin 回退是否一致；结果看 logcat -s MtRustCore
        if (BuildConfig.DEBUG) RustSelfCheck.runAsync(this)
    }
}