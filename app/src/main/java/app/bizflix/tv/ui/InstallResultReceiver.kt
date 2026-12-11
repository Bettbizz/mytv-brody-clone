package app.bizflix.tv.ui

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import android.util.Log

/**
 * Receives PackageInstaller session results and the system's MY_PACKAGE_REPLACED broadcast.
 *
 * Android kills the app process while it replaces its own APK. A direct startActivity from this
 * receiver is blocked on Android 12+ ("Abort background activity starts"), so the relaunch is
 * handed to AlarmManager: a PendingIntent sent by the system is allowed to bring the app back.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Log.i("InstallResult", "package replaced, scheduling relaunch")
            relaunch(context)
            return
        }
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1)
        Log.i("InstallResult", "status=$status")
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            confirm?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(it) }
            }
        } else if (status == PackageInstaller.STATUS_SUCCESS) {
            relaunch(context)
        }
    }

    private fun relaunch(context: Context) {
        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        // Best effort; on Android 12+ this is usually aborted, and the alarm below does the job.
        runCatching { context.startActivity(launch) }
            .onFailure { Log.i("InstallResult", "direct relaunch failed: ${it.message}") }

        val pending = PendingIntent.getActivity(
            context,
            7211,
            launch,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarms = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val at = System.currentTimeMillis() + 900
        val scheduled = runCatching {
            if (Build.VERSION.SDK_INT >= 31 && !alarms.canScheduleExactAlarms()) {
                alarms.set(AlarmManager.RTC_WAKEUP, at, pending)
            } else {
                alarms.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
            }
        }.isSuccess
        Log.i("InstallResult", "relaunch alarm scheduled=$scheduled")
    }
}
