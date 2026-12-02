package com.example.upivoice.alerts

// AlertPublisher — Posts our app's own notification after a payment event is accepted.

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.example.upivoice.R
import com.example.upivoice.app.MainActivity
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.notification.NotificationPermissionHelper
import com.example.upivoice.speech.SpeechTemplates

fun interface PaymentAlertNotifier {
    fun publish(event: PaymentEvent, appDisplayName: String): Boolean
}

class AlertPublisher(context: Context) : PaymentAlertNotifier {

    private val appContext = context.applicationContext

    fun ensureChannel() {
        val manager = appContext.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return

        val channel = NotificationChannel(
            CHANNEL_ID,
            CHANNEL_NAME,
            NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            description = "Notifications posted when a UPI payment notification is announced."
        }
        manager.createNotificationChannel(channel)
    }

    @SuppressLint("MissingPermission")
    override fun publish(
        event: PaymentEvent,
        appDisplayName: String,
    ): Boolean {
        ensureChannel()
        if (!NotificationPermissionHelper.isPostNotificationsGranted(appContext)) {
            return false
        }

        val amountText = SpeechTemplates.formatAmount(event.amountPaise)
        val body = "₹$amountText · $appDisplayName"

        val launchIntent = Intent(appContext, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_OPEN_SCREEN, SCREEN_ACTIVITY)
        }
        val contentIntent = PendingIntent.getActivity(
            appContext,
            notificationIdFor(event.id),
            launchIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val notification = NotificationCompat.Builder(appContext, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification_service)
            .setContentTitle(NOTIFICATION_TITLE)
            .setContentText(body)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()

        NotificationManagerCompat.from(appContext)
            .notify(notificationIdFor(event.id), notification)
        return true
    }

    companion object {
        const val CHANNEL_ID = "payment_alerts"
        const val EXTRA_OPEN_SCREEN = "extra_open_screen"
        const val SCREEN_ACTIVITY = "activity"
        private const val CHANNEL_NAME = "Payment Alerts"
        private const val NOTIFICATION_TITLE = "Payment notification received"
        private const val BASE_NOTIFICATION_ID = 2_000

        fun notificationIdFor(eventId: Long): Int =
            BASE_NOTIFICATION_ID + (eventId.mod(1_000_000))
    }
}
