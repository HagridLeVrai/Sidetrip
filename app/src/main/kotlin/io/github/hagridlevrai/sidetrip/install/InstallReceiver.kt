package io.github.hagridlevrai.sidetrip.install

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import androidx.core.content.IntentCompat
import io.github.hagridlevrai.sidetrip.background.Notifications
import io.github.hagridlevrai.sidetrip.graph

/** Android's answers about an installation. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_STATUS) return
        val appId = intent.getStringExtra(EXTRA_APP) ?: return
        val installs = context.graph.installs
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirm = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java) ?: return
                confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                // Android forbids opening a window from the background: a notification does it on a tap.
                if (context.graph.visible) context.startActivity(confirm) else Notifications.confirmInstall(context, appId, confirm)
            }
            PackageInstaller.STATUS_SUCCESS, PackageInstaller.STATUS_FAILURE_ABORTED -> installs.finished(appId, null)
            else -> installs.finished(appId, errorOf(status, intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)))
        }
    }

    companion object {
        const val ACTION_STATUS = "io.github.hagridlevrai.sidetrip.INSTALL_STATUS"
        const val EXTRA_APP = "app"

        internal fun errorOf(status: Int, message: String?): InstallError = when {
            message?.contains("VERSION_DOWNGRADE") == true -> InstallError.OLDER
            message?.contains("UPDATE_INCOMPATIBLE") == true -> InstallError.OTHER_SIGNATURE
            status == PackageInstaller.STATUS_FAILURE_CONFLICT -> InstallError.OTHER_SIGNATURE
            status == PackageInstaller.STATUS_FAILURE_STORAGE -> InstallError.NO_SPACE
            status == PackageInstaller.STATUS_FAILURE_BLOCKED -> InstallError.BLOCKED
            status == PackageInstaller.STATUS_FAILURE_INVALID -> InstallError.CORRUPTED
            status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> InstallError.INCOMPATIBLE
            else -> InstallError.UNKNOWN
        }
    }
}

/** Android closes an app to update it, and does not open it again: a notification offers to. */
class SelfUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) Notifications.updated(context)
    }
}

/** Keeps the store in step with apps installed or removed elsewhere, while Sidetrip runs. */
class PackageChangeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val graph = context.graph
        graph.store.refreshInstalled()
        val replacing = intent.getBooleanExtra(Intent.EXTRA_REPLACING, false)
        if (intent.action == Intent.ACTION_PACKAGE_REMOVED && !replacing) {
            intent.data?.schemeSpecificPart?.let(graph.installs::removed)
        }
    }
}
