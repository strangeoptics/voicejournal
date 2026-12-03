package com.example.voicejournal.worker

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.voicejournal.di.Injector
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/**
 * WorkManager worker that retries cached offline Google Cloud Speech recordings once network
 * connectivity ([NetworkType.CONNECTED]) is available again.
 */
class PendingSpeechRetryWorker(
    private val appContext: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        return try {
            val processor = Injector.providePendingSpeechProcessor(appContext)
            val summary = processor.processPendingQueue()
            Log.d(
                TAG,
                "Processed pending speech queue: succeeded=${summary.succeededCount}, " +
                    "discarded=${summary.discardedEmptyCount}, remaining=${summary.remainingCount}, " +
                    "shouldRetry=${summary.shouldRetry}, missingApiKey=${summary.missingApiKey}"
            )
            if (summary.shouldRetry) {
                Result.retry()
            } else {
                Result.success()
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected error while processing pending speech queue", e)
            Result.retry()
        }
    }

    companion object {
        private const val TAG = "PendingSpeechRetryWorker"
        const val WORK_NAME = "PendingSpeechRetryWorker"
        private const val INITIAL_BACKOFF_SECONDS = 30L

        fun enqueue(
            context: Context,
            replaceExisting: Boolean = false
        ) {
            val appContext = context.applicationContext
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()

            val workRequest = OneTimeWorkRequestBuilder<PendingSpeechRetryWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(
                    BackoffPolicy.EXPONENTIAL,
                    INITIAL_BACKOFF_SECONDS,
                    TimeUnit.SECONDS
                )
                .build()

            val policy = if (replaceExisting) {
                ExistingWorkPolicy.REPLACE
            } else {
                ExistingWorkPolicy.APPEND_OR_REPLACE
            }

            WorkManager.getInstance(appContext).enqueueUniqueWork(
                WORK_NAME,
                policy,
                workRequest
            )
        }
    }
}
