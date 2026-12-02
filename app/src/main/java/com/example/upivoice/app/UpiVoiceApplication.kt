package com.example.upivoice.app

// UpiVoiceApplication — Runs once on app start. Initializes Room database, DataStore settings, TTS, and payment pipeline.

import android.app.Application
import com.example.upivoice.alerts.AlertPublisher
import com.example.upivoice.data.AppDatabase
import com.example.upivoice.data.PaymentCleanupWorker
import com.example.upivoice.data.PaymentEventRepository
import com.example.upivoice.data.SettingsStore
import com.example.upivoice.data.UserSettings
import com.example.upivoice.domain.DeduplicationPolicy
import com.example.upivoice.domain.PaymentEventValidator
import com.example.upivoice.notification.PaymentProcessingPipeline
import com.example.upivoice.speech.SpeechManager
import com.example.upivoice.speech.SpeechQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class UpiVoiceApplication : Application() {

    private val applicationScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val settingsStore: SettingsStore by lazy { SettingsStore(this) }
    val currentSettings: StateFlow<UserSettings> by lazy {
        settingsStore.settingsFlow.stateIn(
            scope = applicationScope,
            started = SharingStarted.Eagerly,
            initialValue = UserSettings(),
        )
    }

    val database: AppDatabase by lazy { AppDatabase.getInstance(this) }
    val paymentEventRepository: PaymentEventRepository by lazy {
        PaymentEventRepository(database.paymentEventDao())
    }
    val paymentEventValidator: PaymentEventValidator by lazy { PaymentEventValidator() }
    val deduplicationPolicy: DeduplicationPolicy by lazy {
        DeduplicationPolicy(database.deduplicationDao())
    }
    val alertPublisher: AlertPublisher by lazy { AlertPublisher(this) }

    val speechManager: SpeechManager by lazy { SpeechManager(this) }
    val speechQueue: SpeechQueue by lazy { SpeechQueue(speechManager) }

    val paymentPipeline: PaymentProcessingPipeline by lazy {
        PaymentProcessingPipeline(
            validator = paymentEventValidator,
            deduplicationPolicy = deduplicationPolicy,
            repository = paymentEventRepository,
            speechQueue = speechQueue,
            alertNotifier = alertPublisher,
            settingsProvider = { currentSettings.value },
            languageResolver = speechManager::resolveLanguageOrFallback,
            onEventRecorded = settingsStore::setLastEventTime,
            scope = applicationScope,
        )
    }

    override fun onCreate() {
        super.onCreate()
        speechManager.initialize()
        alertPublisher.ensureChannel()
        currentSettings
        applicationScope.launch {
            paymentEventRepository.deleteOlderThan48Hours()
            deduplicationPolicy.purgeExpired()
        }
        PaymentCleanupWorker.schedule(this)
    }
}
