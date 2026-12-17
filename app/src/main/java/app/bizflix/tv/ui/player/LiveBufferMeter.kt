package app.bizflix.tv.ui.player

import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.media3.common.Player
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Snapshot of the live buffer probe for one tuned channel. */
data class LiveBufferStats(
    val label: String = "",
    val ready: Boolean = false,
    val startupMs: Long = 0L,
    val rebuffers: Int = 0,
    val rebufferMs: Long = 0L,
    val currentBufferMs: Long = 0L,
    val worstMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val aheadMs: Long = 0L
) {
    val totalBufferedMs: Long get() = rebufferMs + currentBufferMs

    companion object {
        fun fmtSecs(ms: Long): String {
            val tenths = ((ms.coerceAtLeast(0L) + 50L) / 100L)
            return "${tenths / 10}.${tenths % 10}s"
        }
    }
}

/**
 * Buffer probe for live TV: counts every rebuffer episode (a return to STATE_BUFFERING after the
 * picture was already running), adds up how long it lasted, and logs a heartbeat so a channel can
 * be left running and checked afterwards.
 *
 *  - Live logcat:   adb logcat -s BizflixBuffer
 *  - Summary file:  adb shell run-as app.bizflix.tv cat files/buffer_stats.log
 */
class LiveBufferMeter(
    context: Context,
    private val onUpdate: (LiveBufferStats) -> Unit
) {
    private val appContext = context.applicationContext ?: context
    private var label = ""
    private var sessionStart = 0L
    private var firstReady = false
    private var startupMs = 0L
    private var rebuffers = 0
    private var rebufferMs = 0L
    private var worstMs = 0L
    private var bufferingSince = 0L
    private var lastTickLog = 0L
    private var finished = false
    private var lastAheadMs = 0L

    @Synchronized
    fun reset(newLabel: String) {
        finishLocked("switch")
        label = newLabel.ifBlank { "channel" }
        sessionStart = SystemClock.elapsedRealtime()
        firstReady = false
        startupMs = 0L
        rebuffers = 0
        rebufferMs = 0L
        worstMs = 0L
        bufferingSince = 0L
        lastTickLog = 0L
        lastAheadMs = 0L
        finished = false
        Log.i(TAG, "[$label] probe start")
        publish()
    }

    @Synchronized
    fun onState(state: Int) {
        if (label.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        when (state) {
            Player.STATE_BUFFERING -> {
                if (firstReady && bufferingSince == 0L) {
                    bufferingSince = now
                    rebuffers++
                    Log.i(TAG, "[$label] rebuffer #$rebuffers start at ${(now - sessionStart) / 1000}s")
                }
            }
            Player.STATE_READY -> {
                if (bufferingSince != 0L) {
                    val dur = (now - bufferingSince).coerceAtLeast(0L)
                    bufferingSince = 0L
                    rebufferMs += dur
                    if (dur > worstMs) worstMs = dur
                    Log.i(
                        TAG,
                        "[$label] rebuffer #$rebuffers ended ${LiveBufferStats.fmtSecs(dur)} " +
                            "(total ${LiveBufferStats.fmtSecs(rebufferMs)}, $rebuffers events)"
                    )
                }
                if (!firstReady) {
                    firstReady = true
                    startupMs = (now - sessionStart).coerceAtLeast(0L)
                    Log.i(TAG, "[$label] first frame after ${LiveBufferStats.fmtSecs(startupMs)}")
                }
            }
            Player.STATE_ENDED -> finishLocked("ended")
        }
        publish()
    }

    /** Called about once a second while tuned. [aheadMs] = bufferedPosition - currentPosition. */
    @Synchronized
    fun tick(aheadMs: Long) {
        if (label.isEmpty() || finished) return
        lastAheadMs = aheadMs.coerceAtLeast(0L)
        val now = SystemClock.elapsedRealtime()
        publish()
        if (now - lastTickLog >= 10_000L) {
            lastTickLog = now
            val cur = if (bufferingSince != 0L) (now - bufferingSince).coerceAtLeast(0L) else 0L
            Log.i(
                TAG,
                "[$label] t=${(now - sessionStart) / 1000}s ready=$firstReady rebuffers=$rebuffers " +
                    "buffered=${LiveBufferStats.fmtSecs(rebufferMs + cur)} worst=${LiveBufferStats.fmtSecs(worstMs)} " +
                    "current=${LiveBufferStats.fmtSecs(cur)} ahead=${LiveBufferStats.fmtSecs(lastAheadMs)} " +
                    "startup=${startupMs}ms"
            )
        }
    }

    /** Append one summary line for the tuned channel to files/buffer_stats.log. */
    @Synchronized
    fun finish(reason: String = "stop") {
        finishLocked(reason)
    }

    private fun finishLocked(reason: String) {
        if (finished || label.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        val cur = if (bufferingSince != 0L) (now - bufferingSince).coerceAtLeast(0L) else 0L
        val total = rebufferMs + cur
        val elapsed = (now - sessionStart).coerceAtLeast(1L)
        val pct = total * 100L / elapsed
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val safeLabel = label.replace('|', '/').replace('\n', ' ')
        val line = "$stamp | $safeLabel | played ${elapsed / 1000}s | rebuffers $rebuffers | " +
            "buffered ${LiveBufferStats.fmtSecs(total)} | worst ${LiveBufferStats.fmtSecs(worstMs)} | " +
            "freeze ${pct}% | startup ${startupMs}ms | $reason\n"
        Log.i(TAG, "SUMMARY $line".trim())
        finished = true
        Thread {
            runCatching {
                val f = File(appContext.filesDir, "buffer_stats.log")
                if (f.exists() && f.length() > 200_000L) {
                    val old = File(appContext.filesDir, "buffer_stats.old.log")
                    runCatching { old.delete() }
                    runCatching { f.renameTo(old) }
                }
                f.appendText(line)
            }
        }.start()
    }

    private fun publish() {
        if (label.isEmpty()) return
        val now = SystemClock.elapsedRealtime()
        val cur = if (bufferingSince != 0L) (now - bufferingSince).coerceAtLeast(0L) else 0L
        onUpdate(
            LiveBufferStats(
                label = label,
                ready = firstReady,
                startupMs = startupMs,
                rebuffers = rebuffers,
                rebufferMs = rebufferMs,
                currentBufferMs = cur,
                worstMs = worstMs,
                elapsedMs = (now - sessionStart).coerceAtLeast(0L),
                aheadMs = lastAheadMs
            )
        )
    }

    companion object {
        const val TAG = "BizflixBuffer"
    }
}
