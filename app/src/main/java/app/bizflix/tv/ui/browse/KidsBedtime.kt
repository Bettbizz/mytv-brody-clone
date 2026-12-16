package app.bizflix.tv.ui.browse

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class KidsMode { DAY, BEDTIME }

/**
 * Kids day/bedtime schedule.
 *
 * Bedtime runs from 19:00 local time until 06:00 the next morning, then the normal
 * storybook screen returns automatically. During bedtime the Kids screen is intentionally
 * empty except for a countdown to 06:00 (no rows, no stories, no autoplay).
 */
object KidsBedtime {
    const val ACTION_DEBUG = "app.bizflix.tv.DEBUG_KIDS_BEDTIME"
    const val BEDTIME_START_HOUR = 19
    const val BEDTIME_END_HOUR = 6

    /** Length of the whole bedtime window (19:00 -> 06:00 = 11 h). */
    const val BEDTIME_WINDOW_MS = (24 - BEDTIME_START_HOUR + BEDTIME_END_HOUR) * 3_600_000L

    private const val TAG = "BizflixKids"
    private const val PREFS = "bizflix_kids"
    private const val KEY_OVERRIDE = "bedtime_override"

    private val _override = MutableStateFlow("auto")
    val override: StateFlow<String> = _override
    private val _revision = MutableStateFlow(0)
    val revision: StateFlow<Int> = _revision

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun init(context: Context) {
        _override.value = prefs(context).getString(KEY_OVERRIDE, "auto") ?: "auto"
    }

    fun isBedtimeHour(hour: Int): Boolean = hour >= BEDTIME_START_HOUR || hour < BEDTIME_END_HOUR

    fun modeFor(now: Long, override: String): KidsMode {
        return when (override.lowercase(Locale.US)) {
            "bedtime" -> KidsMode.BEDTIME
            "day" -> KidsMode.DAY
            else -> {
                val hour = Calendar.getInstance().apply { timeInMillis = now }.get(Calendar.HOUR_OF_DAY)
                if (isBedtimeHour(hour)) KidsMode.BEDTIME else KidsMode.DAY
            }
        }
    }

    /** Milliseconds until 06:00 local time; 0 when the clock is outside the bedtime window. */
    fun timeUntilBedtimeEndsMs(now: Long = System.currentTimeMillis()): Long {
        val nowCal = Calendar.getInstance().apply { timeInMillis = now }
        if (!isBedtimeHour(nowCal.get(Calendar.HOUR_OF_DAY))) return 0L
        val end = Calendar.getInstance().apply {
            timeInMillis = now
            set(Calendar.HOUR_OF_DAY, BEDTIME_END_HOUR)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= now) add(Calendar.DAY_OF_YEAR, 1)
        }
        return (end.timeInMillis - now).coerceAtLeast(0L)
    }

    /**
     * adb test override:
     *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_BEDTIME --es mode bedtime
     *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_BEDTIME --es mode day
     *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_BEDTIME --es mode auto
     * Also accepts --ez enabled true (bedtime) / false (auto).
     */
    fun onDebugBroadcast(context: Context, intent: Intent) {
        val modeExtra = intent.getStringExtra("mode")?.lowercase(Locale.US)
        val enabled = if (intent.hasExtra("enabled")) intent.getBooleanExtra("enabled", false) else null
        val target = when {
            modeExtra == "bedtime" || modeExtra == "night" -> "bedtime"
            modeExtra == "day" || modeExtra == "off" -> "day"
            modeExtra == "auto" || modeExtra == "clock" -> "auto"
            enabled == true -> "bedtime"
            enabled == false -> "auto"
            else -> null
        }
        if (target == null) {
            Log.w(TAG, "debug broadcast ignored: pass --es mode bedtime|day|auto or --ez enabled true|false")
            return
        }
        prefs(context).edit().putString(KEY_OVERRIDE, target).apply()
        _override.value = target
        _revision.value += 1
        val now = System.currentTimeMillis()
        Log.i(
            TAG,
            "bedtime debug: override=${_override.value} mode=${modeFor(now, _override.value)} " +
                "untilEndMs=${timeUntilBedtimeEndsMs(now)}"
        )
    }
}

@Composable
fun rememberKidsMode(): KidsMode {
    val override by KidsBedtime.override.collectAsState()
    val revision by KidsBedtime.revision.collectAsState()
    var now by remember { mutableStateOf(System.currentTimeMillis()) }
    LaunchedEffect(revision) {
        now = System.currentTimeMillis()
        while (true) {
            delay(15_000)
            now = System.currentTimeMillis()
        }
    }
    return remember(now, override, revision) { KidsBedtime.modeFor(now, override) }
}

@Composable
fun rememberBedtimeRemaining(): Long {
    val revision by KidsBedtime.revision.collectAsState()
    var remaining by remember { mutableStateOf(KidsBedtime.timeUntilBedtimeEndsMs()) }
    LaunchedEffect(revision) {
        remaining = KidsBedtime.timeUntilBedtimeEndsMs()
        while (true) {
            delay(5_000)
            remaining = KidsBedtime.timeUntilBedtimeEndsMs()
        }
    }
    return remaining
}
