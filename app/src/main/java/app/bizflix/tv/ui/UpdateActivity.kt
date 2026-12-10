package app.bizflix.tv.ui

import android.content.Intent
import android.app.PendingIntent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.util.concurrent.TimeUnit

private enum class UpdatePhase { AVAILABLE, DOWNLOADING, INSTALLING, ERROR }

/**
 * Full-screen, remote-friendly update screen: shows the new version, downloads it with a live
 * progress bar, then hands off to the system installer. Replaces the old AlertDialog/Toast flow.
 */
class UpdateActivity : ComponentActivity() {

    private val phase = mutableStateOf(UpdatePhase.AVAILABLE)
    private val progress = mutableStateOf(0)
    private val downloadedMb = mutableStateOf(0.0)
    private val totalMb = mutableStateOf(0.0)
    private val errorText = mutableStateOf("")

    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    private var tag = "v?"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        tag = intent.getStringExtra("tag") ?: "v?"
        val apkUrl = intent.getStringExtra("apkUrl")
            ?: "https://github.com/Bettbizz/mytv-brody-clone/releases/download/$tag/bizflix-debug.apk"

        setContent {
            BackHandler { finish() }
            MaterialTheme {
                UpdateScreen(
                    version = tag.removePrefix("v"),
                    phase = phase.value,
                    progress = progress.value,
                    downloadedMb = downloadedMb.value,
                    totalMb = totalMb.value,
                    error = errorText.value,
                    onUpdate = { startDownload(apkUrl) },
                    onRetry = { startDownload(apkUrl) },
                    onLater = { finish() }
                )
            }
        }
    }

    private fun startDownload(url: String) {
        phase.value = UpdatePhase.DOWNLOADING
        progress.value = 0
        lifecycleScope.launch {
            val file = withContext(Dispatchers.IO) { download(url) }
            if (file != null && file.exists() && file.length() > 0) {
                phase.value = UpdatePhase.INSTALLING
                withContext(Dispatchers.IO) { install(file) }
            } else {
                errorText.value = "Download failed. Check your connection and try again."
                phase.value = UpdatePhase.ERROR
            }
        }
    }

    private fun download(url: String): File? {
        return try {
            val request = Request.Builder().url(url).header("User-Agent", "Bizflix").build()
            val target = File(cacheDir, "bizflix-update.apk")
            if (target.exists()) target.delete()
            var expected = -1L
            var ok = true
            client.newCall(request).execute().use { resp ->
                if (!resp.isSuccessful) {
                    ok = false
                } else {
                    val body = resp.body
                    if (body == null) {
                        ok = false
                    } else {
                        val total = body.contentLength()
                        expected = total
                        totalMb.value = if (total > 0) total / 1024.0 / 1024.0 else 0.0
                        body.byteStream().use { input ->
                            target.outputStream().use { out ->
                                val buf = ByteArray(64 * 1024)
                                var read = 0L
                                var lastTick = 0L
                                while (true) {
                                    val n = input.read(buf)
                                    if (n < 0) break
                                    out.write(buf, 0, n)
                                    read += n
                                    if (read - lastTick > 300 * 1024 || (total > 0 && read >= total)) {
                                        lastTick = read
                                        downloadedMb.value = read / 1024.0 / 1024.0
                                        if (total > 0) progress.value = ((read * 100) / total).toInt().coerceIn(0, 100)
                                    }
                                }
                            }
                        }
                    }
                }
            }
            if (!ok) return null
            progress.value = 100
            // Validate it is a real, complete APK (ZIP magic "PK" + expected size).
            val len = target.length()
            if (len < 500_000) return null
            if (expected > 0 && len != expected) return null
            val magic = ByteArray(2)
            java.io.FileInputStream(target).use { it.read(magic) }
            if (magic[0] != 0x50.toByte() || magic[1] != 0x4B.toByte()) return null
            target
        } catch (e: Exception) {
            null
        }
    }

    private fun install(file: File) {
        try {
            val pi = packageManager.packageInstaller
            val params = android.content.pm.PackageInstaller.SessionParams(
                android.content.pm.PackageInstaller.SessionParams.MODE_FULL_INSTALL
            )
            params.setAppPackageName("app.bizflix.tv")
            val sessionId = pi.createSession(params)
            val session = pi.openSession(sessionId)
            session.openWrite("base.apk", 0, file.length()).use { out ->
                file.inputStream().use { it.copyTo(out) }
                session.fsync(out)
            }
            val resultIntent = Intent(this, InstallResultReceiver::class.java).setPackage(packageName)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (android.os.Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pending = PendingIntent.getBroadcast(this, sessionId, resultIntent, flags)
            session.commit(pending.intentSender)
            session.close()
        } catch (e: Exception) {
            // Fallback to the system installer if a session can't be created.
            runCatching {
                val uri: Uri = FileProvider.getUriForFile(this, "app.bizflix.tv.fileprovider", file)
                startActivity(
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, "application/vnd.android.package-archive")
                        flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                )
            }.onFailure {
                errorText.value = "Install failed: ${it.message ?: "unknown"}"
                phase.value = UpdatePhase.ERROR
            }
        }
    }
}

@Composable
private fun UpdateScreen(
    version: String,
    phase: UpdatePhase,
    progress: Int,
    downloadedMb: Double,
    totalMb: Double,
    error: String,
    onUpdate: () -> Unit,
    onRetry: () -> Unit,
    onLater: () -> Unit
) {
    Box(
        Modifier.fillMaxSize().background(
            Brush.verticalGradient(listOf(Color(0xFF17070A), Color(0xFF0B0B0D)))
        ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .width(760.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(Color(0xFF141518))
                .border(1.dp, Color(0xFF2A2A2E), RoundedCornerShape(18.dp))
                .padding(40.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("BIZFLIX", color = Color(0xFFE50914), fontSize = 20.sp, fontWeight = FontWeight.Black, letterSpacing = 3.sp)
            Spacer(Modifier.height(18.dp))

            when (phase) {
                UpdatePhase.AVAILABLE -> {
                    Text("Update available", color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(8.dp))
                    Text("Version $version is ready to install.", color = Color(0xFFB3B3B3), fontSize = 17.sp)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "It installs over your current app — nothing is lost.",
                        color = Color(0xFF8A8A8A), fontSize = 14.sp
                    )
                    Spacer(Modifier.height(28.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ActionButton("Update now", primary = true, focusFirst = true, onClick = onUpdate)
                        ActionButton("Later", primary = false, onClick = onLater)
                    }
                }

                UpdatePhase.DOWNLOADING -> {
                    Text("Downloading update", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(22.dp))
                    ProgressRow(progress)
                    Spacer(Modifier.height(14.dp))
                    val sizeText = if (totalMb > 0) "%.1f / %.1f MB".format(downloadedMb, totalMb) else "%.1f MB".format(downloadedMb)
                    Text("$progress%   ·   $sizeText", color = Color(0xFFB3B3B3), fontSize = 15.sp)
                }

                UpdatePhase.INSTALLING -> {
                    Text("Installing…", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(14.dp))
                    Text(
                        "Follow the on-screen installer to finish. The app reopens automatically.",
                        color = Color(0xFFB3B3B3), fontSize = 15.sp
                    )
                    Spacer(Modifier.height(10.dp))
                    PhaseDots(0)
                    Spacer(Modifier.height(8.dp))
                    Text("When the new version opens, you're updated.", color = Color(0xFF46D369), fontSize = 14.sp, fontWeight = FontWeight.Bold)
                }

                UpdatePhase.ERROR -> {
                    Text("Update failed", color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
                    Spacer(Modifier.height(12.dp))
                    Text(error.ifBlank { "Something went wrong." }, color = Color(0xFFFF6B73), fontSize = 15.sp)
                    Spacer(Modifier.height(26.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        ActionButton("Try again", primary = true, focusFirst = true, onClick = onRetry)
                        ActionButton("Close", primary = false, onClick = onLater)
                    }
                }
            }
        }
    }
}

@Composable
private fun ProgressRow(progress: Int) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(14.dp)
            .clip(RoundedCornerShape(7.dp))
            .background(Color(0xFF26272C))
    ) {
        Box(
            Modifier
                .fillMaxWidth(progress.coerceIn(0, 100) / 100f)
                .fillMaxHeight()
                .clip(RoundedCornerShape(7.dp))
                .background(Brush.horizontalGradient(listOf(Color(0xFFE50914), Color(0xFFFF5252))))
        )
    }
}

@Composable
private fun PhaseDots(active: Int) {
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        repeat(3) { i ->
            Box(
                Modifier
                    .width(if (i == active) 28.dp else 10.dp)
                    .height(10.dp)
                    .clip(RoundedCornerShape(5.dp))
                    .background(if (i == active) Color(0xFFE50914) else Color(0xFF3A3A3E))
            )
        }
    }
}

@Composable
private fun ActionButton(label: String, primary: Boolean, focusFirst: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    LaunchedEffect(Unit) { if (focusFirst) runCatching { requester.requestFocus() } }
    Row(
        Modifier
            .focusRequester(requester)
            .height(54.dp)
            .onFocusChanged { focused = it.isFocused }
            .clip(RoundedCornerShape(27.dp))
            .background(if (primary) Color(0xFFE50914) else Color(0xFF26272C))
            .border(
                width = if (focused) 3.dp else 0.dp,
                color = Color.White,
                shape = RoundedCornerShape(27.dp)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 34.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        Text(label, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    }
}
