package com.example.upivoice.notification

// PaymentProcessingPipeline — Runs Listener -> Registry -> Adapter -> Validator -> Dedup -> Repository -> Speech + Alert.

import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.upivoice.adapters.AdapterResult
import com.example.upivoice.alerts.PaymentAlertNotifier
import com.example.upivoice.data.PaymentEventRepository
import com.example.upivoice.data.UserSettings
import com.example.upivoice.domain.AnnouncementStatus
import com.example.upivoice.domain.DeduplicationDecision
import com.example.upivoice.domain.DeduplicationPolicy
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.domain.PaymentEventValidator
import com.example.upivoice.domain.ValidationResult
import com.example.upivoice.speech.SpeechLanguage
import com.example.upivoice.speech.SpeechQueue
import com.example.upivoice.speech.SpeechTemplates
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

sealed class PipelineOutcome {
    data class Announced(val event: PaymentEvent) : PipelineOutcome()
    data class Muted(val event: PaymentEvent) : PipelineOutcome()
    data class Disabled(val app: PaymentApp) : PipelineOutcome()
    data class Rejected(val reason: String) : PipelineOutcome()
    data class Duplicate(val reason: String) : PipelineOutcome()
}

class PaymentProcessingPipeline(
    private val validator: PaymentEventValidator,
    private val deduplicationPolicy: DeduplicationPolicy,
    private val repository: PaymentEventRepository,
    private val speechQueue: SpeechQueue,
    private val alertNotifier: PaymentAlertNotifier,
    private val settingsProvider: () -> UserSettings,
    private val languageResolver: (SpeechLanguage) -> SpeechLanguage = { it },
    private val onEventRecorded: suspend (Long) -> Unit = {},
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {

    private val _lastOutcomeSummary = MutableStateFlow<String?>(null)
    val lastOutcomeSummary: StateFlow<String?> = _lastOutcomeSummary.asStateFlow()

    fun onNotificationPosted(
        sbn: StatusBarNotification,
        isDebugBuild: Boolean,
    ) {
        val app = PaymentAppRegistry.resolve(sbn.packageName) ?: return
        val adapter = PaymentAppRegistry.adapterFor(sbn.packageName) ?: return

        val adapterResult = adapter.parse(sbn)
        scope.launch {
            val outcome = processAdapterResult(
                app = app,
                adapterResult = adapterResult,
                nowMillis = System.currentTimeMillis(),
            )
            logOutcome(app = app, outcome = outcome, isDebugBuild = isDebugBuild)
        }
    }

    suspend fun processAdapterResult(
        app: PaymentApp,
        adapterResult: AdapterResult,
        nowMillis: Long = System.currentTimeMillis(),
    ): PipelineOutcome {
        val (_, languageSetting, speechRate, gpayEnabled, phonepeEnabled, muteActive) =
            settingsProvider()
        val isAppEnabled = when (app) {
            PaymentApp.GPAY -> gpayEnabled
            PaymentApp.PHONEPE -> phonepeEnabled
        }
        if (!isAppEnabled) {
            _lastOutcomeSummary.value = "${app.displayName} disabled in Settings"
            return PipelineOutcome.Disabled(app)
        }

        val parsedEvent = when (adapterResult) {
            is AdapterResult.Rejected -> {
                _lastOutcomeSummary.value = "${app.displayName} ignored: ${adapterResult.reason}"
                return PipelineOutcome.Rejected(adapterResult.reason)
            }
            is AdapterResult.Accepted -> adapterResult.event
        }

        val validEvent = when (val validation = validator.validate(parsedEvent)) {
            is ValidationResult.Invalid -> {
                _lastOutcomeSummary.value = "${app.displayName} ignored: ${validation.reason}"
                return PipelineOutcome.Rejected(validation.reason)
            }
            is ValidationResult.Valid -> validation.event
        }

        when (val dedup = deduplicationPolicy.checkAndRecord(validEvent, nowMillis)) {
            is DeduplicationDecision.Duplicate -> {
                _lastOutcomeSummary.value = "${app.displayName} duplicate dropped: ${dedup.reason}"
                return PipelineOutcome.Duplicate(dedup.reason)
            }
            DeduplicationDecision.Unique -> Unit
        }

        val initialStatus = if (muteActive) {
            AnnouncementStatus.SKIPPED.name
        } else {
            AnnouncementStatus.QUEUED.name
        }
        val savedId = repository.recordEvent(validEvent.copy(announcementStatus = initialStatus))
        val savedEvent = validEvent.copy(id = savedId, announcementStatus = initialStatus)
        onEventRecorded(savedEvent.receivedAt)

        val amountText = SpeechTemplates.formatAmount(savedEvent.amountPaise)
        alertNotifier.publish(savedEvent, app.displayName)

        if (muteActive) {
            _lastOutcomeSummary.value = "Muted ₹$amountText · ${app.displayName}"
            return PipelineOutcome.Muted(savedEvent)
        }

        _lastOutcomeSummary.value = "Accepted ₹$amountText · ${app.displayName}"
        val language = languageResolver(languageSetting)
        speechQueue.enqueuePayment(
            amountPaise = savedEvent.amountPaise,
            language = language,
            speechRate = speechRate,
        ) { spoken ->
            val status = if (spoken) AnnouncementStatus.ANNOUNCED else AnnouncementStatus.FAILED
            scope.launch {
                repository.updateAnnouncementStatus(savedId, status)
            }
            _lastOutcomeSummary.value = if (spoken) {
                "Announced ₹$amountText · ${app.displayName}"
            } else {
                "Speech failed ₹$amountText · ${app.displayName}"
            }
        }
        return PipelineOutcome.Announced(savedEvent)
    }

    private fun logOutcome(
        app: PaymentApp,
        outcome: PipelineOutcome,
        isDebugBuild: Boolean,
    ) {
        when (outcome) {
            is PipelineOutcome.Announced -> {
                if (isDebugBuild) {
                    val amount = SpeechTemplates.formatAmount(outcome.event.amountPaise)
                    Log.i(TAG, "Accepted & queued: app=${app.displayName}, id=${outcome.event.id}, amount=₹$amount")
                } else {
                    Log.i(TAG, "Accepted & queued: app=${app.displayName}, id=${outcome.event.id}")
                }
            }
            is PipelineOutcome.Muted ->
                Log.i(TAG, "Muted payment saved: app=${app.displayName}, id=${outcome.event.id}")
            is PipelineOutcome.Disabled ->
                Log.i(TAG, "Ignored disabled app=${app.displayName}")
            is PipelineOutcome.Duplicate ->
                Log.i(TAG, "Dropped duplicate: app=${app.displayName}, reason=${outcome.reason}")
            is PipelineOutcome.Rejected ->
                Log.i(TAG, "Rejected notification: app=${app.displayName}, reason=${outcome.reason}")
        }
    }

    companion object {
        private const val TAG = "PaymentPipeline"
    }
}
