package com.example.upivoice.data

// PaymentCleanupWorker — Periodic WorkManager job (every 6h) that deletes payment events older than 48h and expired dedup records.

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.upivoice.app.UpiVoiceApplication
import java.util.concurrent.TimeUnit

class PaymentCleanupWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = (applicationContext as? UpiVoiceApplication) ?: return Result.success()
        return runCatching {
            app.paymentEventRepository.deleteOlderThan48Hours()
            app.deduplicationPolicy.purgeExpired()
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "payment_history_cleanup"
        private const val REPEAT_INTERVAL_HOURS = 6L

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<PaymentCleanupWorker>(
                REPEAT_INTERVAL_HOURS,
                TimeUnit.HOURS,
            ).build()

            WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request,
            )
        }
    }
}
