package com.example.upivoice.notification

import android.app.Notification
import com.example.upivoice.adapters.GooglePayAdapter
import com.example.upivoice.adapters.PhonePeAdapter
import com.example.upivoice.alerts.PaymentAlertNotifier
import com.example.upivoice.data.DeduplicationDao
import com.example.upivoice.data.PaymentEventDao
import com.example.upivoice.data.PaymentEventRepository
import com.example.upivoice.data.UserSettings
import com.example.upivoice.domain.AnnouncementStatus
import com.example.upivoice.domain.DeduplicationPolicy
import com.example.upivoice.domain.DeduplicationRecord
import com.example.upivoice.domain.PaymentEvent
import com.example.upivoice.domain.PaymentEventValidator
import com.example.upivoice.speech.SpeechEngine
import com.example.upivoice.speech.SpeechLanguage
import com.example.upivoice.speech.SpeechQueue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PaymentProcessingPipelineTest {

    private class FakePaymentEventDao : PaymentEventDao {
        private var nextId = 1L
        val events = mutableListOf<PaymentEvent>()
        private val flow = MutableStateFlow<List<PaymentEvent>>(emptyList())

        override suspend fun insert(event: PaymentEvent): Long {
            val assigned = event.copy(id = nextId++)
            events.add(assigned)
            flow.value = events.toList()
            return assigned.id
        }

        override suspend fun updateAnnouncementStatus(id: Long, status: String) {
            val index = events.indexOfFirst { (eventId) -> eventId == id }
            if (index >= 0) {
                events[index] = events[index].copy(announcementStatus = status)
                flow.value = events.toList()
            }
        }

        override fun observeIncomingSince(cutoffMillis: Long): Flow<List<PaymentEvent>> = flow

        override suspend fun deleteOlderThan(cutoffMillis: Long): Int = 0
    }

    private class FakeDeduplicationDao : DeduplicationDao {
        private val records = linkedMapOf<String, DeduplicationRecord>()

        override suspend fun existsByKeyHashSince(keyHash: String, minTimestamp: Long): Boolean {
            val (_, _, _, timestamp) = records[keyHash] ?: return false
            return timestamp >= minTimestamp
        }

        override suspend fun existsByPackageAndAmountSince(
            sourcePackage: String,
            amountPaise: Long,
            minTimestamp: Long,
        ): Boolean = records.values.any { (_, pkg, amount, ts) ->
            (pkg == sourcePackage) &&
                (amount == amountPaise) &&
                (ts >= minTimestamp)
        }

        override suspend fun upsert(record: DeduplicationRecord) {
            records[record.keyHash] = record
        }

        override suspend fun purgeOlderThan(cutoffMillis: Long): Int = 0
    }

    private class FakeSpeechEngine : SpeechEngine {
        val spokenTexts = mutableListOf<String>()
        val spokenRates = mutableListOf<Float>()
        private var latestCallback: ((Boolean) -> Unit)? = null

        override fun speak(
            utteranceId: String,
            text: String,
            language: SpeechLanguage,
            speechRate: Float,
            onComplete: (Boolean) -> Unit,
        ) {
            spokenTexts.add(text)
            spokenRates.add(speechRate)
            latestCallback = onComplete
        }

        override fun stop() = Unit

        fun finishLatest(success: Boolean = true) {
            latestCallback?.invoke(success)
        }
    }

    @Test
    fun `pipeline processes GPay and PhonePe, respects toggles, and detects duplicates`() = runBlocking {
        val eventDao = FakePaymentEventDao()
        val dedupDao = FakeDeduplicationDao()
        val speechEngine = FakeSpeechEngine()
        val publishedAlerts = mutableListOf<Pair<Long, String>>()
        var currentSettings = UserSettings(
            language = SpeechLanguage.HINDI,
            speechRate = 1.25f,
            gpayEnabled = true,
            phonepeEnabled = true,
        )
        val notifier = PaymentAlertNotifier { (id), appName ->
            publishedAlerts.add(id to appName)
            true
        }

        val pipeline = PaymentProcessingPipeline(
            validator = PaymentEventValidator(),
            deduplicationPolicy = DeduplicationPolicy(dedupDao),
            repository = PaymentEventRepository(eventDao),
            speechQueue = SpeechQueue(speechEngine),
            alertNotifier = notifier,
            settingsProvider = { currentSettings },
            scope = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined),
        )
        val gpayAdapter = GooglePayAdapter()
        val phonePeAdapter = PhonePeAdapter()

        // 1. Incoming GPay ₹1 -> announced at configured speechRate
        val gpayParse = gpayAdapter.parseFields(
            packageName = PaymentAppRegistry.GPAY_PACKAGE,
            key = "key-gpay-1",
            postTime = 1_000L,
            flags = 0,
            title = "GOURAB SAHA paid you ₹1.00",
            text = "Payment from PhonePe",
        )
        val gpayOutcome = pipeline.processAdapterResult(PaymentApp.GPAY, gpayParse, nowMillis = 100_000L)
        assertTrue(gpayOutcome is PipelineOutcome.Announced)
        assertEquals(listOf("1 rupaye praapt hue"), speechEngine.spokenTexts)
        assertEquals(listOf(1.25f), speechEngine.spokenRates)
        speechEngine.finishLatest(success = true)
        assertEquals(AnnouncementStatus.ANNOUNCED.name, eventDao.events[0].announcementStatus)

        // 2. Incoming PhonePe ₹1 right after -> NOT deduplicated across different apps
        val phonePeParse = phonePeAdapter.parseFields(
            packageName = PaymentAppRegistry.PHONEPE_PACKAGE,
            key = "key-phonepe-1",
            postTime = 2_000L,
            flags = 0,
            title = "Money Received",
            text = "You have received ₹1.00 from Customer",
        )
        val phonePeOutcome = pipeline.processAdapterResult(PaymentApp.PHONEPE, phonePeParse, nowMillis = 101_000L)
        assertTrue(phonePeOutcome is PipelineOutcome.Announced)
        assertEquals(listOf(1L to "GPay", 2L to "PhonePe"), publishedAlerts)
        speechEngine.finishLatest(success = true)
        assertEquals(AnnouncementStatus.ANNOUNCED.name, eventDao.events[1].announcementStatus)

        // 3. Duplicate GPay repost within 60s -> dropped
        val duplicateOutcome = pipeline.processAdapterResult(PaymentApp.GPAY, gpayParse, nowMillis = 110_000L)
        assertTrue(duplicateOutcome is PipelineOutcome.Duplicate)
        assertEquals(2, eventDao.events.size)

        // 4. PhonePe toggle disabled -> skipped cleanly without saving or speaking
        currentSettings = currentSettings.copy(phonepeEnabled = false)
        val disabledOutcome = pipeline.processAdapterResult(PaymentApp.PHONEPE, phonePeParse, nowMillis = 200_000L)
        assertTrue(disabledOutcome is PipelineOutcome.Disabled)
        assertEquals(2, eventDao.events.size)
        assertEquals(2, speechEngine.spokenTexts.size)
    }

    @Test
    fun `detects summary notifications via flag or key marker`() {
        assertTrue(PaymentNotificationListener.isSummaryNotification(Notification.FLAG_GROUP_SUMMARY, "plain-key"))
        assertTrue(PaymentNotificationListener.isSummaryNotification(0, "0|pkg|0|123::SUMMARY::chime_default_group|1000"))
        assertFalse(PaymentNotificationListener.isSummaryNotification(0, "0|pkg|0|PAYMENT_RECEIVED|1000"))
    }
}
