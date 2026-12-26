package io.github.hagridlevrai.sidetrip.install

import android.content.Context
import android.content.pm.ServiceInfo
import android.os.Build
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import io.github.hagridlevrai.sidetrip.background.Notifications
import io.github.hagridlevrai.sidetrip.graph

/** One download and its installation, in a queue: Android shows one confirmation at a time. */
class InstallWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val appId = inputData.getString(APP) ?: return Result.success()
        val graph = applicationContext.graph
        try {
            setForeground(getForegroundInfo())
        } catch (e: IllegalStateException) {
            // Started from the background: the download still goes on, without the guarantee.
            Log.i("Sidetrip", "No foreground service for this download", e)
        }
        graph.installs.perform(appId, inputData.getLong(VERSION, 0))
        // A failure would cancel the apps that wait behind this one.
        return Result.success()
    }

    override suspend fun getForegroundInfo(): ForegroundInfo {
        val appId = inputData.getString(APP).orEmpty()
        val name = applicationContext.graph.store.app(appId)?.name ?: appId
        val notification = Notifications.downloading(applicationContext, name)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ForegroundInfo(Notifications.ID_DOWNLOAD, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            ForegroundInfo(Notifications.ID_DOWNLOAD, notification)
        }
    }

    companion object {
        private const val QUEUE = "installs"
        private const val APP = "app"
        private const val VERSION = "version"

        fun enqueue(context: Context, appId: String, versionCode: Long) {
            val request = OneTimeWorkRequestBuilder<InstallWorker>()
                .setInputData(workDataOf(APP to appId, VERSION to versionCode))
                .build()
            WorkManager.getInstance(context).enqueueUniqueWork(QUEUE, ExistingWorkPolicy.APPEND_OR_REPLACE, request)
        }
    }
}
