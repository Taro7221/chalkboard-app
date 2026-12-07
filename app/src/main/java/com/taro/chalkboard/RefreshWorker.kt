package com.taro.chalkboard

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/**
 * 備援：每 15 分鐘（Android 規定的最短間隔）檢查一次新黑板。
 * 平常靠即時推播；推播沒到、或雲端函式被關掉時，這裡會補上並跳通知。
 */
class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = try {
        BoardSync.sync(applicationContext)
        Result.success()
    } catch (e: Exception) {
        Result.retry()
    }

    companion object {
        private val networkConstraint =
            Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(ctx: Context) {
            val request = PeriodicWorkRequestBuilder<RefreshWorker>(15, TimeUnit.MINUTES)
                .setConstraints(networkConstraint)
                .build()
            WorkManager.getInstance(ctx).enqueueUniquePeriodicWork(
                "refresh-board", ExistingPeriodicWorkPolicy.KEEP, request,
            )
        }

        /** 推播當下沒抓成功時，排一次「有網路就馬上抓」。 */
        fun runSoon(ctx: Context) {
            val request = OneTimeWorkRequestBuilder<RefreshWorker>()
                .setConstraints(networkConstraint)
                .build()
            WorkManager.getInstance(ctx).enqueueUniqueWork(
                "refresh-board-now", ExistingWorkPolicy.REPLACE, request,
            )
        }
    }
}
