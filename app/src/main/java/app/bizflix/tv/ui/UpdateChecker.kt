package app.bizflix.tv.ui

import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL

/**
 * Checks for a newer build using the public releases **atom feed** (no API rate limit),
 * compares it with the installed version, and opens [UpdateActivity] when one is available.
 * All failures are silent — a transient network problem must never nag the user.
 */
object UpdateChecker {

    private const val TAG = "UpdateChecker"
    private const val REPO = "Bettbizz/mytv-brody-clone"
    private const val FEED_URL = "https://github.com/$REPO/releases.atom"

    fun checkForUpdates(context: Context) {
        val appContext = context.applicationContext
        Thread {
            try {
                val conn = URL(FEED_URL).openConnection() as HttpURLConnection
                conn.setRequestProperty("User-Agent", "Bizflix")
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                if (conn.responseCode != 200) {
                    Log.w(TAG, "feed HTTP ${conn.responseCode}")
                    return@Thread
                }
                val body = conn.inputStream.bufferedReader().use { it.readText() }
                val latest = Regex("releases/tag/v(\\d+)")
                    .findAll(body)
                    .mapNotNull { it.groupValues[1].toIntOrNull() }
                    .maxOrNull() ?: return@Thread

                val current = currentVersion(appContext) ?: return@Thread
                if (latest <= current) {
                    Log.i(TAG, "up to date (v$current, latest v$latest)")
                    return@Thread
                }

                val tag = "v$latest"
                Handler(Looper.getMainLooper()).post {
                    runCatching {
                        appContext.startActivity(
                            Intent(appContext, UpdateActivity::class.java).apply {
                                putExtra("tag", tag)
                                putExtra("apkUrl", "https://github.com/$REPO/releases/download/$tag/bizflix-debug.apk")
                                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            }
                        )
                    }.onFailure { Log.w(TAG, "cannot open update screen", it) }
                }
            } catch (e: Exception) {
                Log.w(TAG, "update check failed: ${e.message}")
            }
        }.start()
    }

    private fun currentVersion(context: Context): Int? = try {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
            ?.removePrefix("v")?.toIntOrNull()
    } catch (e: Exception) {
        Log.e(TAG, "version unknown", e)
        null
    }
}
