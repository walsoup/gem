package com.walsoup.gemwallet.work

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.walsoup.gemwallet.GemApp
import java.util.concurrent.TimeUnit

/** Posts repeating entries twice a day so the ledger is right even if the app isn't opened. */
class RecurringWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        (applicationContext as GemApp).ledger.postDue()
        Result.success()
    } catch (e: android.database.sqlite.SQLiteException) {
        if (runAttemptCount < 3) Result.retry() else Result.failure()
    }

    companion object {
        fun schedule(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                "recurring", ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<RecurringWorker>(12, TimeUnit.HOURS).build(),
            )
        }
    }
}
