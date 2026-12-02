package com.example.upivoice.notification

// PaymentNotificationListener — Extends NotificationListenerService. Receives notification callbacks from Android, handles group summaries, filters for GPay/PhonePe only.

import android.app.Notification
import android.content.pm.ApplicationInfo
import android.os.Bundle
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.upivoice.app.UpiVoiceApplication
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class CapturedNotification(
    val app: PaymentApp,
    val packageName: String,
    val key: String,
    val groupKey: String?,
    val isGroup: Boolean,
    val postTime: Long,
    val category: String?,
    val title: String?,
    val text: String?,
    val bigText: String?,
    val subText: String?,
    val infoText: String?,
    val extras: Map<String, String>,
)

class PaymentNotificationListener : NotificationListenerService() {

    override fun onListenerConnected() {
        super.onListenerConnected()
        _isConnected.value = true
        Log.i(TAG, "Notification listener connected")
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        _isConnected.value = false
        Log.w(TAG, "Notification listener disconnected")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        if (sbn == null) return
        val packageName = sbn.packageName
        val app = PaymentAppRegistry.resolve(packageName) ?: return

        val notification = sbn.notification
        val flags = notification?.flags ?: 0
        if (isSummaryNotification(flags = flags, key = sbn.key)) {
            processGroupChildren(summary = sbn, app = app)
            return
        }

        handleSingleNotification(sbn = sbn, app = app)
    }

    override fun onNotificationRemoved(
        sbn: StatusBarNotification?,
        rankingMap: RankingMap?,
        reason: Int,
    ) {
        if (sbn == null) return
        val app = PaymentAppRegistry.resolve(sbn.packageName) ?: return
        if (isDebugBuild()) {
            Log.d(
                TAG,
                "Notification removed: app=${app.displayName}, key=${sbn.key}, reason=$reason",
            )
        } else {
            Log.i(TAG, "Notification removed: app=${app.displayName}, reason=$reason")
        }
    }

    private fun processGroupChildren(
        summary: StatusBarNotification,
        app: PaymentApp,
    ) {
        val active = runCatching { activeNotifications }.getOrNull()
        val children = filterGroupChildren(
            summaryPackage = summary.packageName,
            summaryGroupKey = summary.groupKey,
            summaryKey = summary.key,
            candidates = active,
        )
        if (isDebugBuild()) {
            Log.d(
                TAG,
                "Skipped group summary for ${app.displayName}; found ${children.size} child notification(s)",
            )
        }
        children.forEach { child ->
            handleSingleNotification(sbn = child, app = app)
        }
    }

    private fun handleSingleNotification(
        sbn: StatusBarNotification,
        app: PaymentApp,
    ) {
        val notification = sbn.notification
        val extras = notification?.extras
        val captured = CapturedNotification(
            app = app,
            packageName = sbn.packageName,
            key = sbn.key,
            groupKey = sbn.groupKey,
            isGroup = sbn.isGroup,
            postTime = sbn.postTime,
            category = notification?.category,
            title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString(),
            text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString(),
            bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString(),
            subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString(),
            infoText = extras?.getCharSequence(Notification.EXTRA_INFO_TEXT)?.toString(),
            extras = extractExtras(extras),
        )

        _lastCapturedNotification.value = captured
        logPostedNotification(captured)

        val appInstance = (application as? UpiVoiceApplication) ?: return
        appInstance.paymentPipeline.onNotificationPosted(
            sbn = sbn,
            isDebugBuild = isDebugBuild(),
        )
    }

    private fun logPostedNotification(captured: CapturedNotification) {
        if (isDebugBuild()) {
            Log.d(
                TAG,
                "Notification posted: app=${captured.app.displayName}, " +
                    "pkg=${captured.packageName}, key=${captured.key}, " +
                    "groupKey=${captured.groupKey}, isGroup=${captured.isGroup}, " +
                    "category=${captured.category}, title=${captured.title}, " +
                    "text=${captured.text}, bigText=${captured.bigText}, " +
                    "subText=${captured.subText}, infoText=${captured.infoText}, " +
                    "extras=${captured.extras}",
            )
        } else {
            Log.i(
                TAG,
                "Notification posted: app=${captured.app.displayName}, " +
                    "isGroup=${captured.isGroup}, category=${captured.category}, " +
                    "extraKeys=${captured.extras.keys}",
            )
        }
    }

    private fun isDebugBuild(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    @Suppress("DEPRECATION")
    private fun extractExtras(extras: Bundle?): Map<String, String> {
        if ((extras == null) || extras.isEmpty) return emptyMap()
        val result = LinkedHashMap<String, String>(extras.size())
        for (extraKey in extras.keySet()) {
            val value = runCatching { extras[extraKey] }.getOrNull()
            result[extraKey] = formatExtraValue(value)
        }
        return result
    }

    private fun formatExtraValue(value: Any?): String = when (value) {
        null -> "null"
        is CharSequence -> value.toString()
        is Array<*> -> value.joinToString(prefix = "[", postfix = "]") { it?.toString() ?: "null" }
        else -> value.toString()
    }

    companion object {
        private const val TAG = "PaymentNotificationListener"
        private const val SUMMARY_KEY_MARKER = "::SUMMARY::"

        private val _isConnected = MutableStateFlow(value = false)
        val isConnected: StateFlow<Boolean> = _isConnected.asStateFlow()

        private val _lastCapturedNotification = MutableStateFlow<CapturedNotification?>(null)
        val lastCapturedNotification: StateFlow<CapturedNotification?> =
            _lastCapturedNotification.asStateFlow()

        internal fun isSummaryNotification(flags: Int, key: String): Boolean =
            ((flags and Notification.FLAG_GROUP_SUMMARY) != 0) ||
                key.contains(SUMMARY_KEY_MARKER, ignoreCase = true)

        internal fun filterGroupChildren(
            summaryPackage: String,
            summaryGroupKey: String?,
            summaryKey: String,
            candidates: Array<StatusBarNotification>?,
        ): List<StatusBarNotification> {
            if (candidates.isNullOrEmpty()) return emptyList()
            return candidates.filter { candidate ->
                val flags = candidate.notification?.flags ?: 0
                (candidate.packageName == summaryPackage) &&
                    (candidate.key != summaryKey) &&
                    !isSummaryNotification(flags = flags, key = candidate.key) &&
                    ((summaryGroupKey == null) || (candidate.groupKey == summaryGroupKey))
            }
        }
    }
}
