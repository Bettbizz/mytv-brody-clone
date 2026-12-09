package com.you.mytv.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.AsyncTask
import android.util.Log
import android.widget.Toast
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val GITHUB_API_URL = "https://api.github.com/repos/Bettbizz/mytv-brody-clone/releases/latest"

    fun checkForUpdates(context: Context) {
        object : AsyncTask<Void, Void, ReleaseInfo?>() {
            override fun doInBackground(vararg params: Void?): ReleaseInfo? {
                try {
                    val url = URL(GITHUB_API_URL)
                    val connection = url.openConnection() as HttpURLConnection
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0")
                    connection.setRequestProperty("Accept", "application/vnd.github.v3+json")
                    connection.connectTimeout = 10000
                    connection.readTimeout = 10000

                    if (connection.responseCode == 200) {
                        val reader = BufferedReader(InputStreamReader(connection.inputStream))
                        val response = reader.use { it.readText() }
                        return parseReleaseInfo(response)
                    } else {
                        Log.w(TAG, "Failed to fetch release info: HTTP ${connection.responseCode}")
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Error checking for updates", e)
                }
                return null
            }

            override fun onPostExecute(releaseInfo: ReleaseInfo?) {
                if (releaseInfo == null) {
                    Toast.makeText(context, "Failed to check for updates", Toast.LENGTH_SHORT).show()
                    return
                }

                val currentVersion = getCurrentVersion(context)
                if (currentVersion == null) {
                    Toast.makeText(context, "Could not determine current version", Toast.LENGTH_SHORT).show()
                    return
                }

                if (isNewerVersion(releaseInfo.tagName, currentVersion)) {
                    showUpdateDialog(context, releaseInfo)
                } else {
                    Toast.makeText(context, "App is up to date (v$currentVersion)", Toast.LENGTH_SHORT).show()
                }
            }
        }.execute()
    }

    private fun getCurrentVersion(context: Context): String? {
        return try {
            val packageInfo: PackageInfo = context.packageManager.getPackageInfo(context.packageName, 0)
            packageInfo.versionName
        } catch (e: PackageManager.NameNotFoundException) {
            Log.e(TAG, "Package not found", e)
            null
        }
    }

    private fun isNewerVersion(latestTag: String, currentVersion: String): Boolean {
        try {
            // Remove 'v' prefix if present
            val latest = latestTag.removePrefix("v")
            val current = currentVersion.removePrefix("v")

            val latestParts = latest.split(".").map { it.toInt() }
            val currentParts = current.split(".").map { it.toInt() }

            // Pad with zeros if needed
            val maxParts = maxOf(latestParts.size, currentParts.size)
            val latestPadded = latestParts + List(maxParts - latestParts.size) { 0 }
            val currentPadded = currentParts + List(maxParts - currentParts.size) { 0 }

            for (i in 0 until maxParts) {
                if (latestPadded[i] > currentPadded[i]) return true
                if (latestPadded[i] < currentPadded[i]) return false
            }
            return false
        } catch (e: Exception) {
            Log.e(TAG, "Error comparing versions", e)
            return false
        }
    }

    private fun parseReleaseInfo(json: String): ReleaseInfo? {
        try {
            // Simple JSON parsing without external dependencies
            val tagNameRegex = "\"tag_name\"\\s*:\\s*\"([^\"]+)\"".toRegex()
            val nameRegex = "\"name\"\\s*:\\s*\"([^\"]+)\"".toRegex()
            val bodyRegex = "\"body\"\\s*:\\s*\"([^\"]*)\"".toRegex()
            val htmlUrlRegex = "\"html_url\"\\s*:\\s*\"([^\"]+)\"".toRegex()
            val assetsRegex = "\"assets\"\\s*:\\s*\\[([^\\]]*)\\]".toRegex()

            val tagName = tagNameRegex.find(json)?.groupValues?.get(1)
            val name = nameRegex.find(json)?.groupValues?.get(1)
            val body = bodyRegex.find(json)?.groupValues?.get(1)?.replace("\\n", "\n")?.replace("\\\"", "\"")
            val htmlUrl = htmlUrlRegex.find(json)?.groupValues?.get(1)

            // Parse assets for APK download URL
            var apkDownloadUrl: String? = null
            val assetsMatch = assetsRegex.find(json)
            if (assetsMatch != null) {
                val assetsJson = assetsMatch.groupValues[1]
                val apkRegex = "\"name\"\\s*:\\s*\"mytv-debug\\.apk\"[^}]*\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"".toRegex()
                apkDownloadUrl = apkRegex.find(assetsJson)?.groupValues?.get(1)
            }

            if (tagName != null) {
                return ReleaseInfo(tagName, name ?: tagName, body ?: "", htmlUrl ?: "", apkDownloadUrl)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error parsing release info", e)
        }
        return null
    }

    private fun showUpdateDialog(context: Context, releaseInfo: ReleaseInfo) {
        val message = "A new version (${releaseInfo.tagName.removePrefix("v")}) is available!\n\n${releaseInfo.body}"

        AlertDialog.Builder(context)
            .setTitle("Update Available!")
            .setMessage(message)
            .setPositiveButton("Download & Install") { _, _ ->
                if (releaseInfo.apkDownloadUrl != null) {
                    // Direct download of APK
                    val intent = Intent(Intent.ACTION_VIEW)
                    intent.data = Uri.parse(releaseInfo.apkDownloadUrl!!)
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                } else {
                    // Fallback to GitHub releases page
                    val intent = Intent(Intent.ACTION_VIEW)
                    intent.data = Uri.parse(releaseInfo.htmlUrl)
                    intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    context.startActivity(intent)
                }
            }
            .setNegativeButton("Later", null)
            .setCancelable(true)
            .show()
    }

    private data class ReleaseInfo(
        val tagName: String,
        val name: String,
        val body: String,
        val htmlUrl: String,
        val apkDownloadUrl: String?
    )
}