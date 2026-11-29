package ru.redpillcloud.redshift.service

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

object AutoRefreshScheduler {

    private const val WORK_NAME = "subscription_auto_refresh_v2"

    /**
     * Name used before the package rename (ru.redpillcloud.redshift → ru.redpillcloud.redshift). WorkManager
     * stores the worker class name and cannot UPDATE a unique work to a different class, so the
     * old entry would keep failing with ClassNotFound. It is cancelled and replaced instead.
     */
    private const val LEGACY_WORK_NAME = "subscription_auto_refresh"

    fun schedule(context: Context, intervalHours: Long = 6) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<SubscriptionRefreshWorker>(
            intervalHours, TimeUnit.HOURS
        )
            .setConstraints(constraints)
            .addTag(WORK_NAME)
            .build()

        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(LEGACY_WORK_NAME)
        workManager.enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancel(context: Context) {
        val workManager = WorkManager.getInstance(context)
        workManager.cancelUniqueWork(WORK_NAME)
        workManager.cancelUniqueWork(LEGACY_WORK_NAME)
    }
}
