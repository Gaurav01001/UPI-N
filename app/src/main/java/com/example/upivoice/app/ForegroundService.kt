package com.example.upivoice.app

// ForegroundService — Persistent service that keeps the app alive on MIUI 14 / HyperOS. Shows 'Listening for payments' notification.

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.upivoice.R
import com.example.upivoice.notification.NotificationPermissionHelper
import com.example.upivoice.notification.PaymentNotificationListener
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class ForegroundService : Service() {

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel()
        val notification = buildNotification()
        val foregroundType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
        } else {
            0
        }
        ServiceCompat.startForeground(this, NOTIFICATION_ID, notification, foregroundType)
        _isRunning.value = true

        if (
            NotificationPermissionHelper.isNotificationListenerEnabled(this) &&
            !PaymentNotificationListener.isConnected.value
        ) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(this, PaymentNotificationListener::class.java),
                )
            }.onFailure { error ->
                Log.w(TAG, "Failed to request listener rebind", error)
            }
        }

        Log.i(TAG, "ForegroundService active")
        return START_STICKY
    }

    override fun onDestroy() {
        _isRunning.value = false
        Log.i(TAG, "ForegroundService destroyed")
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun ensureChannel() {
        val manager = getSystemService(NotificationManager::class.java) ?: return
        val existing = manager.getNotificationChannel(CHANNEL_ID)
        if (existing != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "Keeps UPI Voice Assistant running in the background to announce payments."
            setShowBadge(false)
            enableLights(false)
            enableVibration(false)
            setSound(null, null)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val contentIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_service)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("Listening for payments")
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(contentIntent)
            .build()
    }

    companion object {
        private const val TAG = "ForegroundService"
        const val CHANNEL_ID = "service_status"
        private const val CHANNEL_NAME = "Service Status"
        const val NOTIFICATION_ID = 1001

        private val _isRunning = MutableStateFlow(value = false)
        val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

        fun start(context: Context) {
            val serviceIntent = Intent(context, ForegroundService::class.java)
            runCatching {
                ContextCompat.startForegroundService(context, serviceIntent)
            }.onFailure { error ->
                Log.w(TAG, "Unable to start ForegroundService", error)
            }
        }
    }
}
