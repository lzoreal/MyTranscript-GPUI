package com.myt.nshhost

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Receives notification actions (MediaStyle buttons, swipe-away stop) and forwards them to the app. */
class TransportReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        HostRuntime.init(context.applicationContext)
        if (intent.action != ACTION_TRANSPORT) return
        val transport = intent.getStringExtra(EXTRA_TRANSPORT) ?: return
        HostRuntime.dispatchTransport(transport)
    }

    companion object {
        const val ACTION_TRANSPORT = "com.myt.nshhost.action.TRANSPORT"
        const val EXTRA_TRANSPORT = "transport"
    }
}
