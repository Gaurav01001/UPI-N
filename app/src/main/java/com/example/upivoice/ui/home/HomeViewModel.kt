package com.example.upivoice.ui.home

// HomeViewModel — Manages HomeScreen state: service running, permissions OK, last event, TTS status, active app toggles.

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.upivoice.app.ForegroundService
import com.example.upivoice.app.UpiVoiceApplication
import com.example.upivoice.data.PaymentEventRepository
import com.example.upivoice.data.UserSettings
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.notification.CapturedNotification
import com.example.upivoice.notification.NotificationPermissionHelper
import com.example.upivoice.notification.PaymentNotificationListener
import com.example.upivoice.speech.TtsStatus
import com.example.upivoice.ui.activity.HistoryFormatter
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.stateIn

private data class PermissionSnapshot(
    val isNotificationAccessEnabled: Boolean,
    val isPostNotificationsGranted: Boolean,
)

private data class ServiceUiSnapshot(
    val isServiceRunning: Boolean,
    val isListenerConnected: Boolean,
    val lastCapturedNotification: CapturedNotification?,
    val lastPipelineStatus: String?,
    val permissions: PermissionSnapshot,
)

private data class HistorySummary24h(
    val count: Int = 0,
    val totalLabel: String = "₹0",
)

data class HomeUiState(
    val ttsStatus: TtsStatus = TtsStatus.Initializing,
    val settings: UserSettings = UserSettings(),
    val isServiceRunning: Boolean = false,
    val isNotificationAccessEnabled: Boolean = false,
    val isListenerConnected: Boolean = false,
    val isPostNotificationsGranted: Boolean = false,
    val lastCapturedNotification: CapturedNotification? = null,
    val lastPipelineStatus: String? = null,
    val last24HoursCount: Int = 0,
    val last24HoursTotalLabel: String = "₹0",
)

class HomeViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as UpiVoiceApplication
    private val speechManager = app.speechManager

    private val permissionSnapshot = MutableStateFlow(readPermissionSnapshot())
    private val historyCutoffRefresh = MutableStateFlow(System.currentTimeMillis())

    @OptIn(ExperimentalCoroutinesApi::class)
    private val historySummary24h = historyCutoffRefresh
        .flatMapLatest { referenceMillis ->
            combine(
                app.paymentEventRepository.observeLast24Hours(referenceMillis),
                historyCutoffRefresh,
            ) { events, latestMillis ->
                val cutoff = latestMillis - PaymentEventRepository.TWENTY_FOUR_HOURS_MS
                val recent = events.filter { (_, _, receivedAt) -> receivedAt >= cutoff }
                val totalPaise = recent.sumOf(PaymentEvent::amountPaise)
                HistorySummary24h(
                    count = recent.size,
                    totalLabel = HistoryFormatter.formatIndianRupees(totalPaise),
                )
            }
        }

    private val serviceSnapshot = combine(
        ForegroundService.isRunning,
        PaymentNotificationListener.isConnected,
        PaymentNotificationListener.lastCapturedNotification,
        app.paymentPipeline.lastOutcomeSummary,
        permissionSnapshot,
    ) { isServiceRunning, isListenerConnected, lastCaptured, lastPipelineStatus, permissions ->
        ServiceUiSnapshot(
            isServiceRunning = isServiceRunning,
            isListenerConnected = isListenerConnected,
            lastCapturedNotification = lastCaptured,
            lastPipelineStatus = lastPipelineStatus,
            permissions = permissions,
        )
    }

    val uiState: StateFlow<HomeUiState> = combine(
        speechManager.ttsStatus,
        app.currentSettings,
        serviceSnapshot,
        historySummary24h,
    ) {
            ttsStatus,
            settings,
            (isServiceRunning, isListenerConnected, lastCapturedNotification, lastPipelineStatus, permissions),
            (last24HoursCount, last24HoursTotalLabel),
        ->
        HomeUiState(
            ttsStatus = ttsStatus,
            settings = settings,
            isServiceRunning = isServiceRunning,
            isNotificationAccessEnabled = permissions.isNotificationAccessEnabled,
            isListenerConnected = isListenerConnected,
            isPostNotificationsGranted = permissions.isPostNotificationsGranted,
            lastCapturedNotification = lastCapturedNotification,
            lastPipelineStatus = lastPipelineStatus,
            last24HoursCount = last24HoursCount,
            last24HoursTotalLabel = last24HoursTotalLabel,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = HomeUiState(
            settings = app.currentSettings.value,
            isNotificationAccessEnabled = permissionSnapshot.value.isNotificationAccessEnabled,
            isPostNotificationsGranted = permissionSnapshot.value.isPostNotificationsGranted,
        ),
    )

    fun refreshSystemStatus() {
        permissionSnapshot.value = readPermissionSnapshot()
        historyCutoffRefresh.value = System.currentTimeMillis()
        speechManager.refreshAvailability()
        requestListenerRebindIfNeeded()
    }

    fun reconnectListener() {
        permissionSnapshot.value = readPermissionSnapshot()
        ForegroundService.start(app)
        requestListenerRebindIfNeeded()
    }

    private fun requestListenerRebindIfNeeded() {
        val (isNotificationAccessEnabled) = permissionSnapshot.value
        if (isNotificationAccessEnabled && !PaymentNotificationListener.isConnected.value) {
            runCatching {
                NotificationListenerService.requestRebind(
                    ComponentName(app, PaymentNotificationListener::class.java),
                )
            }.onFailure { error ->
                Log.w(TAG, "Failed to request listener rebind on resume", error)
            }
        }
    }

    fun startForegroundService() {
        ForegroundService.start(app)
    }

    fun installTtsData() {
        speechManager.installTtsData(app)
    }

    fun openNotificationAccessSettings() {
        launchSettingsIntent(NotificationPermissionHelper.notificationAccessSettingsIntent())
    }

    fun openAppInfoSettings() {
        launchSettingsIntent(NotificationPermissionHelper.appInfoSettingsIntent(app))
    }

    fun openAppNotificationSettings() {
        launchSettingsIntent(NotificationPermissionHelper.appNotificationSettingsIntent(app))
    }

    private fun launchSettingsIntent(intent: Intent) {
        runCatching {
            app.startActivity(intent)
        }.onFailure {
            runCatching {
                app.startActivity(
                    Intent(Settings.ACTION_SETTINGS).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
        }
    }

    private fun readPermissionSnapshot(): PermissionSnapshot = PermissionSnapshot(
        isNotificationAccessEnabled = NotificationPermissionHelper.isNotificationListenerEnabled(app),
        isPostNotificationsGranted = NotificationPermissionHelper.isPostNotificationsGranted(app),
    )

    companion object {
        private const val TAG = "HomeViewModel"
    }
}
