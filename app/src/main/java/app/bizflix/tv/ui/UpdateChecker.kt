package app.bizflix.tv.ui

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.database.Cursor
import android.net.Uri
import android.os.AsyncTask
import android.os.Build
import android.os.Environment
import android.util.Log
import android.widget.Toast
import androidx.core.content.FileProvider
import java.io.BufferedReader
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL

object UpdateChecker {
    private const val TAG = "UpdateChecker"
    private const val GITHUB_API_URL = "https://api.github.com/repos/Bettbizz/mytv-brody-clone/releases/latest"
    private const val ASSET_NAME = "bizflix-debug.apk"
    private const val PROVIDER_AUTHORITY = "app.bizflix.tv.fileprovider"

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
                    Log.i(TAG, "App is up to date (v$currentVersion)")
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
            val latest = latestTag.removePrefix("v")
            val current = currentVersion.removePrefix("v")

            val latestParts = latest.split(".").map { it.toInt() }
            val currentParts = current.split(".").map { it.toInt() }

            val maxParts = maxOf(latestParts.size, currentParts.size)
            val latestPadded = List(maxParts) { i -> latestParts.getOrElse(i) { 0 } }
            val currentPadded = List(maxParts) { i -> currentParts.getOrElse(i) { 0 } }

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
            val tagNameRegex = "\"tag_name\"\\s*:\\s*\"([^\"]+)\"".toRegex()
            val nameRegex = "\"name\"\\s*:\\s*\"([^\"]+)\"".toRegex()
            val bodyRegex = "\"body\"\\s*:\\s*\"([^\"]*)\"".toRegex()
            val htmlUrlRegex = "\"html_url\"\\s*:\\s*\"([^\"]+)\"".toRegex()
            val assetsRegex = "\"assets\"\\s*:\\s*\\[([^\\]]*)\\]".toRegex()

            val tagName = tagNameRegex.find(json)?.groupValues?.get(1)
            val name = nameRegex.find(json)?.groupValues?.get(1)
            val body = bodyRegex.find(json)?.groupValues?.get(1)?.replace("\\n", "\n")?.replace("\\\"", "\"")
            val htmlUrl = htmlUrlRegex.find(json)?.groupValues?.get(1)

            var apkDownloadUrl: String? = null
            val assetsMatch = assetsRegex.find(json)
            if (assetsMatch != null) {
                val assetsJson = assetsMatch.groupValues[1]
                val apkRegex = "\"name\"\\s*:\\s*\"$ASSET_NAME\"[^}]*\"browser_download_url\"\\s*:\\s*\"([^\"]+)\"".toRegex()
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
                    downloadAndInstallApk(context, releaseInfo.apkDownloadUrl!!)
                } else {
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

    private fun downloadAndInstallApk(context: Context, downloadUrl: String) {
        Toast.makeText(context, "Downloading update...", Toast.LENGTH_LONG).show()

        val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val request = DownloadManager.Request(Uri.parse(downloadUrl))
            .setTitle("Bizflix Update")
            .setDescription("Downloading new version...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, ASSET_NAME)
            .setMimeType("application/vnd.android.package-archive")

        val downloadId = downloadManager.enqueue(request)

        // Poll for completion and then install
        object : AsyncTask<Void, Void, File?>() {
            override fun doInBackground(vararg params: Void?): File? {
                var downloading = true
                while (downloading) {
                    val query = DownloadManager.Query().setFilterById(downloadId)
                    val cursor = downloadManager.query(query)
                    if (cursor.moveToFirst()) {
                        val status = cursor.getInt(cursor.getColumnIndex(DownloadManager.COLUMN_STATUS))
                        when (status) {
                            DownloadManager.STATUS_SUCCESSFUL -> {
                                cursor.close()
                                // Return the downloaded file
                                return File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), ASSET_NAME)
                            }
                            DownloadManager.STATUS_FAILED, DownloadManager.STATUS_PAUSED -> {
                                cursor.close()
                                return null
                            }
                        }
                    }
                    cursor.close()
                    Thread.sleep(1000)
                }
                return null
            }

            override fun onPostExecute(file: File?) {
                if (file != null && file.exists()) {
                    installApk(context, file)
                } else {
                    Toast.makeText(context, "Download failed", Toast.LENGTH_SHORT).show()
                }
            }
        }.execute()
    }

    private fun installApk(context: Context, file: File) {
        if (!file.exists()) {
            Toast.makeText(context, "APK file not found", Toast.LENGTH_SHORT).show()
            return
        }

        val uri: Uri
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            try {
                uri = FileProvider.getUriForFile(context, PROVIDER_AUTHORITY, file)
            } catch (e: IllegalArgumentException) {
                Log.e(TAG, "FileProvider failed for $file", e)
                Toast.makeText(context, "Install failed: FileProvider error", Toast.LENGTH_LONG).show()
                return
            }
        } else {
            uri = Uri.fromFile(file)
        }

        // Use ACTION_VIEW with explicit MIME type - works on TV where INSTALL_PACKAGE may not resolve
        val intent = Intent(Intent.ACTION_VIEW)
        intent.setDataAndType(uri, "application/vnd.android.package-archive")
        intent.flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK

        if (intent.resolveActivity(context.packageManager) != null) {
            context.startActivity(intent)
        } else {
            Log.e(TAG, "No activity handles APK install")
            Toast.makeText(context, "Cannot install: no package installer found", Toast.LENGTH_LONG).show()
        }
    }

    private data class ReleaseInfo(
        val tagName: String,
        val name: String,
        val body: String,
        val htmlUrl: String,
        val apkDownloadUrl: String?
    )
}