package com.myt.nshhost

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle

/**
 * Invisible activity that asks the system for a runtime permission (POST_NOTIFICATIONS or
 * RECORD_AUDIO) and reports the answer to the pending host.call.
 */
class HostPermissionActivity : Activity() {
    private var handled = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return
        val permission = intent?.getStringExtra(EXTRA_PERMISSION) ?: Manifest.permission.POST_NOTIFICATIONS
        if (checkSelfPermission(permission) == PackageManager.PERMISSION_GRANTED) {
            done("granted")
            return
        }
        try {
            requestPermissions(arrayOf(permission), REQUEST_CODE)
        } catch (error: Throwable) {
            done("denied")
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode != REQUEST_CODE) return
        val granted = grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED
        done(if (granted) "granted" else "denied")
    }

    override fun onDestroy() {
        super.onDestroy()
        if (!handled) {
            handled = true
            HostRuntime.completePermission("cancelled")
        }
    }

    private fun done(status: String) {
        if (handled) return
        handled = true
        HostRuntime.completePermission(status)
        finish()
        overridePendingTransition(0, 0)
    }

    companion object {
        private const val REQUEST_CODE = 4202
        const val EXTRA_PERMISSION = "permission"

        fun launch(context: Context, permission: String) {
            val intent = Intent(context, HostPermissionActivity::class.java)
                .putExtra(EXTRA_PERMISSION, permission)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_NO_ANIMATION)
            context.startActivity(intent)
        }
    }
}
