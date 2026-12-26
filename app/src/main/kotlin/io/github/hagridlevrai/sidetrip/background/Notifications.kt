package io.github.hagridlevrai.sidetrip.background

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import io.github.hagridlevrai.sidetrip.BuildConfig
import io.github.hagridlevrai.sidetrip.MainActivity
import io.github.hagridlevrai.sidetrip.R
import io.github.hagridlevrai.sidetrip.data.NewRelease
import io.github.hagridlevrai.sidetrip.data.Report
import io.github.hagridlevrai.sidetrip.data.ReportStatus
import io.github.hagridlevrai.sidetrip.graph

object Notifications {
    const val ID_DOWNLOAD = 1
    private const val UPDATES = "updates"
    private const val REPORTS = "reports"
    private const val DOWNLOADS = "downloads"

    fun createChannels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannels(
            listOf(
                NotificationChannel(UPDATES, context.getString(R.string.channel_updates), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(REPORTS, context.getString(R.string.channel_reports), NotificationManager.IMPORTANCE_DEFAULT),
                NotificationChannel(DOWNLOADS, context.getString(R.string.channel_downloads), NotificationManager.IMPORTANCE_LOW),
            ),
        )
    }

    fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun downloading(context: Context, name: String): Notification =
        base(context, DOWNLOADS)
            .setContentTitle(context.getString(R.string.notification_downloading, name))
            .setProgress(0, 0, true)
            .setOngoing(true)
            .setContentIntent(open(context, 0, MainActivity.homeIntent(context)))
            .build()

    /** @param answered reports this version fixes, which wait for the tester's word. */
    fun newRelease(context: Context, new: NewRelease, answered: List<Report> = emptyList()) {
        val only = answered.singleOrNull()
        val intent = if (only != null) MainActivity.threadIntent(context, only.number) else MainActivity.appIntent(context, new.appId)
        val install = MainActivity.appIntent(context, new.appId, install = true)
        val text = when {
            only != null -> context.getString(R.string.notification_to_validate, only.title)
            answered.isNotEmpty() -> context.getString(R.string.notification_several_to_validate, answered.size)
            else -> new.release.summary ?: new.release.changes.firstOrNull()
        }
        post(
            context,
            "app:${new.appId}",
            base(context, UPDATES)
                .setContentTitle(context.getString(R.string.notification_ready, new.appName, new.release.versionName))
                .setContentText(text?.replaceFirstChar(Char::uppercase))
                .setContentIntent(open(context, new.appId.hashCode(), intent))
                .addAction(0, context.getString(R.string.install), open(context, new.appId.hashCode() + 1, install))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun report(context: Context, report: Report, appName: String?) {
        val subject = appName ?: report.title
        val question = report.question
        val (title, text) = when {
            report.status == ReportStatus.QUESTION ->
                context.getString(R.string.notification_question, subject) to question?.text
            else -> context.getString(R.string.notification_to_validate, report.title) to report.messages.lastOrNull()?.text
        }
        post(
            context,
            "report:${report.number}",
            base(context, REPORTS)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open(context, report.number, MainActivity.threadIntent(context, report.number)))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun confirmInstall(context: Context, appId: String, confirm: Intent) {
        val name = context.graph.store.app(appId)?.name ?: appId
        post(
            context,
            "confirm:$appId",
            base(context, UPDATES)
                .setContentTitle(context.getString(R.string.notification_confirm, name))
                .setContentText(context.getString(R.string.notification_confirm_text))
                .setContentIntent(open(context, appId.hashCode() + 2, confirm))
                .setAutoCancel(true)
                .build(),
        )
    }

    /** Sidetrip has just updated itself. */
    fun updated(context: Context) {
        post(
            context,
            "updated",
            base(context, UPDATES)
                .setContentTitle(context.getString(R.string.notification_updated, BuildConfig.VERSION_NAME))
                .setContentText(context.getString(R.string.notification_updated_text))
                .setContentIntent(open(context, 0, MainActivity.homeIntent(context)))
                .setAutoCancel(true)
                .build(),
        )
    }

    fun cancelFor(context: Context, appId: String) {
        val manager = NotificationManagerCompat.from(context)
        manager.cancel("app:$appId", 0)
        manager.cancel("confirm:$appId", 0)
    }

    fun cancelReport(context: Context, number: Int) {
        NotificationManagerCompat.from(context).cancel("report:$number", 0)
    }

    private fun base(context: Context, channel: String) =
        NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setColor(context.getColor(R.color.launcher_background))

    private fun open(context: Context, code: Int, intent: Intent): PendingIntent =
        PendingIntent.getActivity(context, code, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

    @Suppress("MissingPermission")
    private fun post(context: Context, tag: String, notification: Notification) {
        if (allowed(context)) NotificationManagerCompat.from(context).notify(tag, 0, notification)
    }
}
