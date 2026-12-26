package io.github.hagridlevrai.sidetrip.background

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.github.hagridlevrai.sidetrip.data.Problem
import io.github.hagridlevrai.sidetrip.data.ReportStatus
import io.github.hagridlevrai.sidetrip.graph
import java.util.concurrent.TimeUnit

/** Looks for new versions and for Claude's answers while Sidetrip is closed. */
class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val graph = applicationContext.graph
        if (graph.settings.current.account == null) return Result.success()
        val outcome = graph.sync.sync()
        if (outcome.problem == Problem.OFFLINE || outcome.problem == Problem.BUSY) return Result.retry()

        // On screen, the lists already show it.
        if (!graph.visible) {
            val fixes = outcome.news.map { it.report }.filter { it.status == ReportStatus.TO_VALIDATE }
            val told = outcome.releases.flatMap { new ->
                // One notification for the version and for the reports it answers.
                val answered = fixes.filter { it.appId == new.appId && (it.fixedIn ?: Long.MAX_VALUE) <= new.release.versionCode }
                Notifications.newRelease(applicationContext, new, answered)
                answered
            }
            (outcome.news.map { it.report } - told.toSet()).forEach { report ->
                Notifications.report(applicationContext, report, report.appId?.let { graph.store.app(it)?.name })
            }
        }
        return Result.success()
    }

    companion object {
        private const val NAME = "sync"

        /** Android never goes below 15 minutes, and may wait longer to spare the battery. */
        fun schedule(context: Context, minutes: Int) {
            val manager = WorkManager.getInstance(context)
            if (minutes <= 0) {
                manager.cancelUniqueWork(NAME)
                return
            }
            val request = PeriodicWorkRequestBuilder<SyncWorker>(minutes.toLong(), TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            manager.enqueueUniquePeriodicWork(NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
        }
    }
}
