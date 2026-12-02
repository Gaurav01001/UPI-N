package com.example.upivoice.notification

// BootReceiver — Listens for BOOT_COMPLETED broadcast. Restarts ForegroundService after phone reboot.

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.example.upivoice.app.ForegroundService

class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context?, intent: Intent?) {
        if ((context == null) || (intent?.action != Intent.ACTION_BOOT_COMPLETED)) {
            return
        }
        Log.i(TAG, "BOOT_COMPLETED received; starting ForegroundService")
        ForegroundService.start(context.applicationContext)
    }

    companion object {
        private const val TAG = "BootReceiver"
    }
}
