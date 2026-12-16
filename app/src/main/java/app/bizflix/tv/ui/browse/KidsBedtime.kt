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
import androidx.compose.ui.platform.LocalContext
import java.util.Calendar
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class KidsMode { DAY, BEDTIME }

/**
 * Kids day/bedtime schedule + wind-down timer.
 *
 * Bedtime runs from 19:00 local time until 06:00 the next morning, then the normal
 * storybook screen returns automatically. The 20-minute wind-down timer is stored per
 * night (the night date is anchored to the evening before 06:00 so it survives midnight).
 */
object KidsBedtime {
    const val ACTION_DEBUG = "app.bizflix.tv.DEBUG_KIDS_BEDTIME"
    const val BEDTIME_START_HOUR = 19
    const val BEDTIME_END_HOUR = 6
    const val DEFAULT_SESSION_MINUTES = 20

    private const val TAG = "BizflixKids"
    private const val PREFS = "bizflix_kids"
    private const val KEY_OVERRIDE = "bedtime_override"
    private const val KEY_SESSION_DAY = "session_day"
    private const val KEY_SESSION_START = "session_start"
    private const val KEY_SESSION_MINUTES = "session_minutes"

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

    private fun nightKey(now: Long): String {
        val cal = Calendar.getInstance().apply { timeInMillis = now }
        if (cal.get(Calendar.HOUR_OF_DAY) < BEDTIME_END_HOUR) {
            cal.add(Calendar.DAY_OF_YEAR, -1)
        }
        return String.format(
            Locale.US, "%04d-%02d-%02d",
            cal.get(Calendar.YEAR), cal.get(Calendar.MONTH) + 1, cal.get(Calendar.DAY_OF_MONTH)
        )
    }

    fun sessionMinutes(context: Context): Int =
        prefs(context).getInt(KEY_SESSION_MINUTES, DEFAULT_SESSION_MINUTES)
            .coerceIn(1, 180)

    fun sessionTotalMs(context: Context): Long = sessionMinutes(context) * 60_000L

    fun sessionRemainingMs(context: Context, now: Long = System.currentTimeMillis()): Long {
        val p = prefs(context)
        val today = nightKey(now)
        if (p.getString(KEY_SESSION_DAY, null) != today) {
            p.edit().putString(KEY_SESSION_DAY, today).putLong(KEY_SESSION_START, now).apply()
            return sessionTotalMs(context)
        }
        val start = p.getLong(KEY_SESSION_START, now)
        return (start + sessionTotalMs(context) - now).coerceAtLeast(0L)
    }

    fun resetSession(context: Context, now: Long = System.currentTimeMillis()) {
        prefs(context).edit()
            .putString(KEY_SESSION_DAY, nightKey(now))
            .putLong(KEY_SESSION_START, now)
            .apply()
    }

    private fun setOverride(context: Context, value: String, reset: Boolean) {
        prefs(context).edit().putString(KEY_OVERRIDE, value).apply()
        _override.value = value
        if (reset) resetSession(context)
        _revision.value += 1
    }

    /**
     * adb test override:
     *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_BEDTIME --es mode bedtime
     *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_BEDTIME --es mode day
     *   am broadcast -a app.bizflix.tv.DEBUG_KIDS_BEDTIME --es mode auto
     * Also accepts --ez enabled true (bedtime) / false (auto), --ez reset true,
     * and --ei minutes N to shorten the session for a countdown test.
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
        val minutes = intent.getIntExtra("minutes", -1)
        if (target != null) {
            if (target == "auto" && minutes < 0) {
                prefs(context).edit().remove(KEY_SESSION_MINUTES).apply()
            }
            setOverride(context, target, reset = target == "bedtime")
        }
        if (minutes in 1..180) {
            prefs(context).edit().putInt(KEY_SESSION_MINUTES, minutes).apply()
            resetSession(context)
        }
        if (intent.getBooleanExtra("reset", false)) {
            resetSession(context)
        }
        if (target == null && minutes < 0 && !intent.getBooleanExtra("reset", false)) {
            Log.w(TAG, "debug broadcast ignored: no mode/enabled/minutes/reset extra")
            return
        }
        val now = System.currentTimeMillis()
        _revision.value += 1
        Log.i(
            TAG,
            "bedtime debug: override=${_override.value} mode=${modeFor(now, _override.value)} " +
                "minutes=${sessionMinutes(context)} remainingMs=${sessionRemainingMs(context, now)}"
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
    val context = LocalContext.current
    val revision by KidsBedtime.revision.collectAsState()
    var remaining by remember { mutableStateOf(KidsBedtime.sessionRemainingMs(context)) }
    LaunchedEffect(revision) {
        remaining = KidsBedtime.sessionRemainingMs(context)
        while (true) {
            delay(1_000)
            remaining = KidsBedtime.sessionRemainingMs(context)
        }
    }
    return remaining
}
