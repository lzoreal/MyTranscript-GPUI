package com.myt.nshhost

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle

/**
 * Invisible trampoline that opens the system document creator (ACTION_CREATE_DOCUMENT)
 * for `myt.android.files.save`. The actual bytes are kept in [HostRuntime] pending state
 * (never passed through Intent extras) and written to the returned Uri on a worker thread.
 */
class HostSaveActivity : Activity() {
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val name = intent?.getStringExtra(EXTRA_NAME)?.take(120)?.ifBlank { "export.bin" } ?: "export.bin"
        val mime = intent?.getStringExtra(EXTRA_MIME)?.ifBlank { null } ?: "application/octet-stream"
        val picker = Intent(Intent.ACTION_CREATE_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType(mime)
            .putExtra(Intent.EXTRA_TITLE, name)
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(picker, REQUEST_CODE)
        } catch (_: Throwable) {
            finishWith(null)
        }
    }

    @Deprecated("Activity result API without AndroidX; the host module has no dependencies")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQUEST_CODE) return
        val uri: Uri? = if (resultCode == RESULT_OK) data?.data else null
        finishWith(uri)
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!handled) {
            handled = true
            HostRuntime.completeSave(null)
        }
    }

    private fun finishWith(uri: Uri?) {
        if (handled) return
        handled = true
        HostRuntime.completeSave(uri)
        if (!isFinishing) finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val REQUEST_CODE = 4204
        const val EXTRA_NAME = "name"
        const val EXTRA_MIME = "mime"

        fun launch(context: Context, name: String, mime: String) {
            val intent = Intent(context, HostSaveActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
                .putExtra(EXTRA_NAME, name)
                .putExtra(EXTRA_MIME, mime)
            context.startActivity(intent)
        }
    }
}
