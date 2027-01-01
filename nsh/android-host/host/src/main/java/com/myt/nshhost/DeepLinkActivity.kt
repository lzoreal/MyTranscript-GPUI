package com.myt.nshhost

import android.app.Activity
import android.content.Intent
import android.os.Bundle

/** Exported trampoline for `myt://` links: hands the URL to the host and finishes with no UI. */
class DeepLinkActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        HostRuntime.init(applicationContext)
        val url = intent?.dataString?.trim().orEmpty()
        if (url.isNotEmpty()) HostRuntime.deliverDeepLink(applicationContext, url)
        finish()
        overridePendingTransition(0, 0)
    }
}
