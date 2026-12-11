package app.bizflix.tv.ui

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Handler
import android.os.Looper
import android.util.Log

/**
 * Receives PackageInstaller session results and the system's MY_PACKAGE_REPLACED broadcast.
 *
 * Android kills the app process while it replaces its own APK, so without this the user is left
 * on the launcher after an update. On success (or when the replacement broadcast arrives) we
 * bring the app back up.
 */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) {
            Log.i("InstallResult", "package replaced, relaunching")
            relaunch(context, delayMs = 350)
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
            relaunch(context, delayMs = 1_200)
        }
    }

    private fun relaunch(context: Context, delayMs: Long) {
        val launch = Intent(context, MainActivity::class.java).apply {
            addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_SINGLE_TOP
            )
        }
        Handler(Looper.getMainLooper()).postDelayed({
            val started = runCatching { context.startActivity(launch) }.isSuccess
            Log.i("InstallResult", "relaunch started=$started")
        }, delayMs)
    }
}
